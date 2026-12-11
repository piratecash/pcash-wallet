package cash.p.terminal.premium.domain.usecase

import cash.p.terminal.premium.data.config.PremiumConfig
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.premium.domain.status.PremiumChain
import cash.p.terminal.premium.domain.status.SnapshotPhase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.eligibleForPremium
import cash.p.terminal.wallet.isCosanta
import cash.p.terminal.wallet.isPirateCash
import cash.p.terminal.wallet.tokenQueryId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.math.BigDecimal

/** The active account's adapter balances: a provisional positive only, never a NONE. */
internal interface CheckAdapterPremiumBalanceUseCase {
    operator fun invoke(): Premium?

    /** Emits when a PIRATE or COSA balance of the active account grows; a wallet's first balance is its baseline. */
    val activeBalanceIncreases: Flow<Unit>

    data class Premium(
        val account: Account,
        val wallet: Wallet,
        val address: String,
        val coinType: String,
        val premiumType: PremiumType
    )
}

internal class CheckAdapterPremiumBalanceUseCaseImpl(
    private val accountManager: IAccountManager,
    private val walletManager: IWalletManager,
    private val adapterManager: IAdapterManager,
    private val premiumChain: PremiumChain,
) : CheckAdapterPremiumBalanceUseCase {

    override fun invoke(): CheckAdapterPremiumBalanceUseCase.Premium? {
        // After the snapshot the status depends on the history, which only the chain evaluation has;
        // an unknown phase may already be past it.
        if (premiumChain.snapshotPhase != SnapshotPhase.PROMO) return null
        val activeAccount = accountManager.activeAccount ?: return null
        if (!activeAccount.eligibleForPremium()) return null

        return walletManager.activeWallets
            .filter { it.account.id == activeAccount.id }
            .firstNotNullOfOrNull { premiumOf(activeAccount, it) }
    }

    override val activeBalanceIncreases: Flow<Unit> = flow {
        // Keyed by ids: a Wallet holds its Account with the mnemonic, which must not outlive the wallet.
        val lastSeen = mutableMapOf<Pair<String, String>, BigDecimal>()
        adapterManager.walletBalanceUpdatedFlow.collect { wallet ->
            if (wallet.premiumCoin() == null) return@collect
            val balance = availableBalance(wallet) ?: return@collect
            val previous = lastSeen.put(wallet.account.id to wallet.tokenQueryId, balance)
            if (previous != null && balance > previous && wallet.account.id == accountManager.activeAccount?.id) {
                emit(Unit)
            }
        }
    }

    private fun premiumOf(account: Account, wallet: Wallet): CheckAdapterPremiumBalanceUseCase.Premium? {
        val coin = wallet.premiumCoin() ?: return null
        val available = availableBalance(wallet) ?: return null
        val receiveAddress = adapterManager.getReceiveAdapterForWallet(wallet)?.receiveAddress ?: return null
        val units = (available * BigDecimal(UNITS_PER_COIN)).toBigInteger()
        if (PremiumRule.promoStatus(Holdings.of(coin, units)) != PremiumRuleStatus.LEGACY) return null

        val isPirate = coin == PremiumCoin.PIRATE
        return CheckAdapterPremiumBalanceUseCase.Premium(
            account = account,
            wallet = wallet,
            address = receiveAddress,
            coinType = if (isPirate) PremiumConfig.COIN_TYPE_PIRATE else PremiumConfig.COIN_TYPE_COSANTA,
            premiumType = if (isPirate) PremiumType.PIRATE else PremiumType.COSA,
        )
    }

    private fun availableBalance(wallet: Wallet): BigDecimal? =
        adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet)?.balanceData?.available

    private fun Wallet.premiumCoin(): PremiumCoin? = when {
        isPirateCash() -> PremiumCoin.PIRATE
        isCosanta() -> PremiumCoin.COSA
        else -> null
    }
}
