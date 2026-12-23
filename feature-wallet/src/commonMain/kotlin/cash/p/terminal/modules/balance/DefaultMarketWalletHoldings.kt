package cash.p.terminal.modules.balance

import cash.p.terminal.core.isCustom
import cash.p.terminal.core.storage.ExcludedFromTotalWalletStorage
import cash.p.terminal.modules.market.data.HoldingWallet
import cash.p.terminal.modules.market.data.MarketHolding
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.MarketWalletHoldings
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.balance.BalanceService
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.imageUrl
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.shareIn
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.qualifier.named
import java.math.BigDecimal

class DefaultMarketWalletHoldings(
    private val accountManager: IAccountManager,
    private val excludedFromTotalWalletStorage: ExcludedFromTotalWalletStorage,
    private val balanceHiddenManager: IBalanceHiddenManager,
    private val currencyManager: CurrencyManager,
    private val dispatcherProvider: DispatcherProvider,
    private val hardwareCardVerificationManager: HardwareCardVerificationManager,
) : MarketWalletHoldings, KoinComponent {

    // One balance service for all market screens: each service writes the balance caches on its own.
    private val holdings = flow<MarketHoldings> {
        get<BalanceService>(named("wallet")).use { service ->
            service.start()
            emitAll(observeHoldings(service).hideLockedAccount())
        }
    }
        .distinctUntilChanged()
        .flowOn(dispatcherProvider.default)
        .shareIn(dispatcherProvider.applicationScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), 1)

    override fun observe(): Flow<MarketHoldings> = holdings.conflate()

    private fun observeHoldings(service: BalanceService): Flow<MarketHoldings> = combine(
        service.balanceItemsFlow,
        accountManager.activeAccountStateFlow,
        excludedFromTotalWalletStorage.observeForActiveAccount(accountManager.activeAccountStateFlow),
        balanceHiddenManager.anyWalletVisibilityChangedFlow,
        currencyManager.baseCurrencyUpdatedFlow.onSubscription { emit(Unit) },
    ) { items, accountState, (excludedAccountId, excludedIds), _, _ ->
        val accountId = (accountState as? ActiveAccountState.ActiveAccount)?.account?.id
        // The sources switch accounts one by one: never mix the wallets of one with the exclusions of another.
        val accountItems = items?.takeIf { loaded ->
            accountId != null && accountId == excludedAccountId && loaded.all { it.wallet.account.id == accountId }
        }
        val currencyCode = accountItems.orEmpty().priceCurrencyCode(currencyManager.baseCurrency.code)
        MarketHoldings(
            accountId = accountId,
            currencyCode = currencyCode,
            isTotalHidden = balanceHiddenManager.balanceHidden,
            items = accountItems.orEmpty().toHoldings(excludedIds, currencyCode),
            isLoading = accountItems == null && !accountState.isNoAccount(),
        )
    }

    /** A wallet locked until its Tangem card is scanned shows nothing, as if there were no account. */
    private fun Flow<MarketHoldings>.hideLockedAccount() =
        combine(hardwareCardVerificationManager.activeAccountLockStateFlow) { holdings, _ ->
            val accountId = holdings.accountId
            if (accountId != null && hardwareCardVerificationManager.isAccountLocked(accountId)) {
                MarketHoldings(null, holdings.currencyCode, holdings.isTotalHidden, emptyList())
            } else {
                holdings
            }
        }

    private fun ActiveAccountState.isNoAccount() = this is ActiveAccountState.ActiveAccount && account == null

    /** Right after a currency switch the items still carry the old prices, and the code must describe those. */
    private fun List<BalanceItem>.priceCurrencyCode(baseCurrencyCode: String): String {
        val codes = mapNotNull { it.coinPrice?.currencyCode }
        return if (baseCurrencyCode in codes) baseCurrencyCode else codes.firstOrNull() ?: baseCurrencyCode
    }

    private fun List<BalanceItem>.toHoldings(excludedIds: Set<String>, currencyCode: String): List<MarketHolding> =
        groupBy { it.wallet.coin.uid }.values.map { it.toHolding(excludedIds, currencyCode) }

    private fun List<BalanceItem>.toHolding(excludedIds: Set<String>, currencyCode: String): MarketHolding {
        val coin = first().wallet.coin
        val isCustom = first().wallet.token.isCustom
        val counted = filterNot { it.wallet.tokenQueryId in excludedIds }
        val amount = totalAmount()
        val price = price(currencyCode)
        val wallets = map { it.toHoldingWallet() }
        return MarketHolding(
            coinUid = coin.uid,
            symbol = coin.code,
            name = coin.name,
            imageUrl = if (isCustom) coin.image else coin.imageUrl,
            isCustom = isCustom,
            amount = amount,
            price = price,
            value = price?.let { amount * it },
            countedValue = price?.let { counted.totalAmount() * it },
            isPartlyExcluded = counted.size < size,
            isHidden = wallets.any { it.isHidden },
            wallets = wallets,
        )
    }

    private fun BalanceItem.toHoldingWallet() = HoldingWallet(
        wallet = wallet,
        isSynced = state is AdapterState.Synced,
        isEmpty = balanceData.total.signum() == 0 && balanceData.minimumBalance.signum() == 0,
        amount = toTotalServiceItem().value,
        isHidden = balanceHiddenManager.isWalletBalanceHidden(wallet.tokenQueryId),
    )

    /** The same amount the balance screen sums up. */
    private fun List<BalanceItem>.totalAmount(): BigDecimal = sumOf { it.toTotalServiceItem().value }

    private fun List<BalanceItem>.price(currencyCode: String): BigDecimal? =
        firstNotNullOfOrNull { item ->
            item.coinPrice?.takeIf { it.currencyCode == currencyCode && it.value.signum() > 0 }?.value
        }
}
