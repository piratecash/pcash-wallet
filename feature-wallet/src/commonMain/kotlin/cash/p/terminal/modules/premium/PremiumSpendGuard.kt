package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.PremiumReserveSettings
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.reserve.PremiumReserveCheck
import cash.p.terminal.premium.domain.reserve.PremiumReserveService
import cash.p.terminal.premium.domain.reserve.PremiumSpend
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** What has to stay on the balance for Premium; [free] can be spent without losing it. */
data class PremiumReserve(
    val free: BigDecimal,
    val reserve: BigDecimal,
    val safeFree: BigDecimal = free,
    internal val coin: PremiumCoin? = null,
    internal val check: PremiumReserveCheck? = null,
) {
    /** Null when nothing is reserved. */
    fun hint(
        amount: BigDecimal?,
        returnedCoin: PremiumCoin? = null,
        returnedAmount: BigDecimal? = null,
        recipient: String? = null,
    ): PremiumAmountHintState? {
        if (reserve.signum() <= 0) return null
        val ruleCheck = check?.takeIf { it.status != null && it.live != null }
        val exceeds = when {
            amount == null -> false
            ruleCheck != null && coin != null -> {
                val spend = PremiumSpend(
                    coin = coin,
                    units = amount.toUnits(RoundingMode.UP),
                    returned = returnedHoldings(returnedCoin, returnedAmount),
                    receiver = recipient,
                )
                ruleCheck.wouldLose(spend)
            }
            else -> amount > safeFree
        }
        return PremiumAmountHintState(
            free = free,
            reserve = reserve,
            amountExceedsFree = exceeds,
        )
    }
}

/** The Premium reserve and loss warnings of the wallet a send or swap spends from. */
class PremiumSpendGuard(
    private val reserveService: PremiumReserveService,
    private val settings: PremiumReserveSettings,
) {
    /** What "Max" and "100%" fill in: the free part of [balance] while the reserve is kept. */
    fun maxSpend(reserve: PremiumReserve, balance: BigDecimal): BigDecimal =
        if (settings.reserveEnabled) reserve.free.min(balance) else balance

    /**
     * Null when [token] is no Premium coin, the account takes no part in Premium or the reserve is unknown. An unknown
     * reserve is published, then read again until known, for as long as the caller collects.
     */
    fun reserve(account: Account, token: Token): Flow<PremiumReserve?> = flow {
        val coin = token.premiumCoin() ?: return@flow emit(null)
        while (true) {
            val check = reserveService.check(account, PremiumSpend.NONE)
            val free = check?.free?.get(coin)
            val held = check?.live?.get(coin)
            val reserve = if (free != null && held != null) {
                PremiumReserve(
                    free = free.toCoins(),
                    reserve = (held - free).toCoins(),
                    safeFree = (check.safeFree[coin] ?: free).toCoins(),
                    coin = coin,
                    check = check,
                )
            } else {
                null
            }
            emit(reserve)
            if (check == null || reserve != null) return@flow
            delay(RESERVE_RETRY_MS)
        }
    }

    suspend fun sendLossSheet(
        account: Account,
        token: Token,
        amount: BigDecimal,
        recipient: String,
    ): PremiumLossSheetState? {
        val coin = token.premiumCoin() ?: return null
        val returned = Holdings.of(coin, amount.toUnits(RoundingMode.UP))
        return lossSheet(account, token, amount, PremiumLossOperation.SEND, recipient, returned)
    }

    /** [amountOutMin] is null for an off-chain swap: nothing comes back on BSC. [recipient] null is the sender. */
    suspend fun swapLossSheet(
        account: Account,
        tokenIn: Token,
        amountIn: BigDecimal,
        tokenOut: Token,
        amountOutMin: BigDecimal?,
        recipient: String?,
    ): PremiumLossSheetState? = lossSheet(
        account = account,
        token = tokenIn,
        amount = amountIn,
        operation = PremiumLossOperation.SWAP,
        receiver = recipient,
        returned = returnedHoldings(tokenOut.premiumCoin(), amountOutMin),
        checkBudget = SWAP_CHECK_BUDGET,
    )

    /** Null when nothing is lost, warnings are off or [token] is no Premium coin. */
    private suspend fun lossSheet(
        account: Account,
        token: Token,
        amount: BigDecimal,
        operation: PremiumLossOperation,
        receiver: String?,
        returned: Holdings,
        checkBudget: Duration = Duration.INFINITE,
    ): PremiumLossSheetState? {
        if (!settings.warnEnabled) return null
        val coin = token.premiumCoin() ?: return null
        val units = amount.toUnits(RoundingMode.UP)
        val budgetMs = if (checkBudget.isFinite()) {
            checkBudget.inWholeMilliseconds
        } else {
            PremiumReserveService.DEFAULT_CHECK_TIMEOUT_MS
        }
        val check = try {
            withTimeout(checkBudget) {
                reserveService.check(account, PremiumSpend(coin, units, returned, receiver), budgetMs)
            }
        } catch (_: TimeoutCancellationException) {
            PremiumReserveCheck.UNVERIFIED
        }
        val kind = check?.loss ?: return null
        val base = PremiumLossSheetState(
            kind = kind,
            operation = operation,
            coin = coin,
            amount = amount,
            free = check.free[coin]?.toCoins(),
            remaining = check.after?.get(coin)?.max(BigInteger.ZERO)?.toCoins() ?: BigDecimal.ZERO,
        )
        return check.details(base)
    }

    private companion object {
        const val RESERVE_RETRY_MS = 15_000L

        // An on-chain quote lives 10 s: a slower check is shown as unverified while the quote can still be sent.
        val SWAP_CHECK_BUDGET = 5.seconds
    }
}

internal fun Token.premiumCoin(): PremiumCoin? {
    if (blockchainType != BlockchainType.BinanceSmartChain) return null
    val contract = (type as? TokenType.Eip20)?.address ?: return null
    return PremiumCoin.entries.firstOrNull { it.contract.equals(contract, ignoreCase = true) }
}

internal fun PremiumCoin.bscTokenQueryId(): String =
    TokenQuery.eip20(BlockchainType.BinanceSmartChain, contract).id

internal fun Token?.isOtherPremiumBalanceHidden(balanceHiddenManager: IBalanceHiddenManager): Boolean =
    this?.premiumCoin()?.other
        ?.let { balanceHiddenManager.isWalletBalanceHidden(it.bscTokenQueryId()) }
        ?: balanceHiddenManager.balanceHidden

internal fun BigDecimal?.isSameAmount(other: BigDecimal?): Boolean =
    if (this == null || other == null) this == other else compareTo(other) == 0

private fun returnedHoldings(coin: PremiumCoin?, amount: BigDecimal?): Holdings =
    if (coin != null && amount != null && amount.signum() >= 0) {
        Holdings.of(coin, amount.toUnits(RoundingMode.DOWN))
    } else {
        Holdings.ZERO
    }

private fun BigDecimal.toUnits(rounding: RoundingMode): BigInteger =
    multiply(BigDecimal(UNITS_PER_COIN)).setScale(0, rounding).toBigIntegerExact()

private fun PremiumReserveCheck.details(state: PremiumLossSheetState): PremiumLossSheetState {
    val legacyMinimum = CoinAmount(state.coin, state.coin.legacyMinimumCoins)
    return when (state.kind) {
        PremiumLossKind.PREMIUM_OFF -> premiumOffDetails(state)
        PremiumLossKind.LEGACY_GONE -> state.copy(minimum = legacyMinimum)
        PremiumLossKind.PROMO_OFF, PremiumLossKind.SNAPSHOT_AT_RISK -> state.copy(
            minimum = legacyMinimum,
            rebuy = after?.get(state.coin)?.let { legacyRebuy(state.coin, it) },
            snapshotDate = snapshotMillis?.let(Instant::fromEpochMilliseconds),
        )
        PremiumLossKind.UNKNOWN_PRICE, PremiumLossKind.UNVERIFIED -> state
    }
}

/** Whole coins up to the promo threshold: what keeps Premium before the snapshot. */
private fun legacyRebuy(coin: PremiumCoin, held: BigInteger): CoinAmount =
    CoinAmount(coin, coin.legacyShortfallUnits(held).toCoins().setScale(0, RoundingMode.CEILING))

/** Amounts stay unset, and the sheet shows the generic text, when a price they need is missing. */
private fun PremiumReserveCheck.premiumOffDetails(state: PremiumLossSheetState): PremiumLossSheetState {
    val price = prices[state.coin] ?: return state
    val other = state.coin.other
    val otherPrice = prices[other] ?: return state
    val afterSpend = after ?: return state
    val otherHeld = afterSpend[other]
    return state.copy(
        minimum = CoinAmount(state.coin, PremiumRule.requiredCoins(price).toBigDecimal(), PremiumRule.USD_PER_COIN),
        rebuy = rebuy(state.coin, afterSpend[state.coin], price),
        otherRebuy = rebuy(other, otherHeld, otherPrice),
        otherCoinSufficient = PremiumRule.worthMinimum(otherHeld, otherPrice),
    )
}

/** What has to be bought for [held] units to reach the requirement at [price]; null when the rule accepts them. */
private fun rebuy(coin: PremiumCoin, held: BigInteger, price: BigDecimal): CoinAmount? {
    if (PremiumRule.worthMinimum(held, price)) return null
    val missing = PremiumRule.requiredCoins(price).toBigDecimal() - held.max(BigInteger.ZERO).toCoins()
    return CoinAmount(coin, missing, missing * price).takeIf { missing.signum() > 0 }
}
