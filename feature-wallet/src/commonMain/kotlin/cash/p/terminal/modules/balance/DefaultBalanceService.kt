package cash.p.terminal.modules.balance

import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.isCustom
import cash.p.terminal.core.isNative
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.canonicalTonJettonKey
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TonAsset
import cash.p.terminal.wallet.entities.tonAsset
import cash.p.terminal.wallet.balance.BalanceService
import cash.p.terminal.wallet.balance.BalanceXRateRepository
import cash.p.terminal.wallet.models.CoinPrice
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.useCases.IRemoveMoneroWalletFilesUseCase
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.asFlow
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal
import kotlin.concurrent.Volatile

class DefaultBalanceService private constructor(
    private val activeWalletRepository: BalanceActiveWalletRepository,
    private val xRateRepository: BalanceXRateRepository,
    private val adapterRepository: BalanceAdapterRepository,
    private val localStorage: BalanceSettingsStorage,
    private val connectivityManager: IConnectivityManager,
    private val balanceSorter: BalanceSorter,
    private val accountManager: IAccountManager,
    private val checkPremiumUseCase: CheckPremiumUseCase,
) : BalanceService, AutoCloseable {

    private val removeMoneroWalletFilesUseCase: IRemoveMoneroWalletFilesUseCase by inject(
        IRemoveMoneroWalletFilesUseCase::class.java
    )
    private val router: StorageRouter by inject(StorageRouter::class.java)

    override val networkAvailable: Boolean
        get() = connectivityManager.isConnected.value
    override val baseCurrency by xRateRepository::baseCurrency

    @Volatile
    private var selectedSortType: BalanceSortType = localStorage.sortType

    override var sortType: BalanceSortType
        get() = selectedSortType
        set(value) {
            selectedSortType = value
            localStorage.sortType = value
            isPremium = readPremium()
            resort()
        }

    // Not read per sort: getPremiumType() may start a background re-check.
    @Volatile
    var isPremium: Boolean = readPremium()
        private set

    /** What the list is sorted by: [sortType] unless it needs Premium the account lacks. */
    val effectiveSortType: BalanceSortType
        get() = sortType.effective(isPremium)

    @Volatile
    private var manualOrderAccountId: String? = null

    @Volatile
    private var manualOrder: List<String> = emptyList()

    private var _isWatchAccount = false

    override val isWatchAccount: Boolean
        get() = _isWatchAccount

    override val account: Account?
        get() = accountManager.activeAccount

    private var hideZeroBalances = false
    private var started: Boolean = false

    // Replace CopyOnWriteArrayList with StateFlow
    private val _balanceItemsState = MutableStateFlow<List<BalanceItem>?>(null)
    override val balanceItemsFlow = _balanceItemsState.asStateFlow()

    private val walletsLoaded = CompletableDeferred<Unit>()

    private val coroutineScope = CoroutineScope(Dispatchers.Default)

    override fun start() {
        if (started) return
        started = true

        coroutineScope.launch {
            activeWalletRepository.itemsObservable.asFlow().collect { wallets ->
                handleWalletsUpdate(wallets)
            }
        }
        coroutineScope.launch {
            xRateRepository.itemObservable.asFlow().collect { latestRates ->
                handleXRateUpdate(latestRates)
            }
        }
        coroutineScope.launch {
            adapterRepository.readyObservable.asFlow().collect {
                handleAdaptersReady()
            }
        }
        coroutineScope.launch {
            adapterRepository.updatesObservable.asFlow().collect {
                handleAdapterUpdate(it)
            }
        }
    }

    /**
     * Safe balance list update with automatic sorting and filtering
     */
    private fun updateBalanceItems(
        transform: (current: List<BalanceItem>) -> List<BalanceItem>
    ) {
        _balanceItemsState.update { currentItems -> currentItems?.let { normalized(transform(it)) } }
    }

    private fun normalized(items: List<BalanceItem>): List<BalanceItem> {
        // First deduplicate by contract address (for virtual + real tokens like USDT/BSC-USD)
        val contractDeduped = deduplicateByContract(items)
        val uniqueItems = contractDeduped.distinctBy { it.wallet.token.tokenQuery.id }
        val sortedItems = balanceSorter.sort(uniqueItems, effectiveSortType, manualOrder)
        return getFilteredItems(sortedItems)
    }

    /**
     * Deduplicate tokens with same contract address on same blockchain.
     * Prefers catalog (priced) tokens, then canonical positive-decimal TON jettons, then positive decimals, then first added.
     */
    private fun deduplicateByContract(items: List<BalanceItem>): List<BalanceItem> {
        return items
            .groupBy { extractContractKey(it.wallet) }
            .map { (_, group) ->
                if (group.size == 1) {
                    group.first()
                } else {
                    group.firstOrNull { !it.wallet.token.isCustom }
                        ?: group.firstOrNull { it.wallet.decimal > 0 && it.wallet.token.isCanonicalTonJetton() }
                        ?: group.firstOrNull { it.wallet.decimal > 0 }
                        ?: group.first()
                }
            }
    }

    private fun Token.isCanonicalTonJetton(): Boolean {
        val jetton = tonAsset as? TonAsset.Jetton ?: return false
        return jetton.masterAddress == canonicalTonJettonKey()?.second
    }

    private fun extractContractKey(wallet: Wallet): String {
        val eip20Address = (wallet.token.type as? TokenType.Eip20)?.address
        if (eip20Address != null) return "${wallet.token.blockchainType.uid}|$eip20Address"
        val tonKey = wallet.token.canonicalTonJettonKey()
        if (tonKey != null) return "${wallet.token.blockchainType.uid}|${tonKey.first}|${tonKey.second}"
        return wallet.token.tokenQuery.id
    }

    /**
     * Applies filtering for zero balances
     */
    private fun getFilteredItems(items: List<BalanceItem>): List<BalanceItem> {
        return if (hideZeroBalances) {
            items.filter { it.wallet.token.type.isNative || it.balanceData.total > BigDecimal.ZERO }
        } else {
            items
        }
    }

    private fun handleAdaptersReady() {
        updateBalanceItems { currentItems ->
            currentItems.map { balanceItem ->
                balanceItem.copy(
                    balanceData = adapterRepository.balanceData(balanceItem.wallet),
                    state = adapterRepository.state(balanceItem.wallet),
                    sendAllowed = adapterRepository.sendAllowed(balanceItem.wallet),
                    transactionsSyncState = adapterRepository.transactionsSyncState(balanceItem.wallet),
                )
            }
        }
    }

    private fun handleAdapterUpdate(wallet: Wallet) {
        updateBalanceItems { currentItems ->
            currentItems.map { item ->
                if (item.wallet == wallet) {
                    item.copy(
                        balanceData = adapterRepository.balanceData(wallet),
                        state = adapterRepository.state(wallet),
                        sendAllowed = adapterRepository.sendAllowed(wallet),
                        transactionsSyncState = adapterRepository.transactionsSyncState(wallet),
                    )
                } else {
                    item
                }
            }
        }
    }

    private fun handleXRateUpdate(latestRates: Map<String, CoinPrice?>) {
        updateBalanceItems { currentItems ->
            currentItems.map { balanceItem ->
                if (latestRates.containsKey(balanceItem.wallet.coin.uid)) {
                    balanceItem.copy(coinPrice = latestRates[balanceItem.wallet.coin.uid])
                } else {
                    balanceItem
                }
            }
        }
    }

    private fun handleWalletsUpdate(wallets: List<Wallet>) {
        // Update account state
        _isWatchAccount = accountManager.activeAccount?.isWatchAccount == true
        hideZeroBalances = accountManager.activeAccount?.type?.hideZeroBalances == true
        isPremium = readPremium()
        val accountId = wallets.firstOrNull()?.account?.id ?: accountManager.activeAccount?.id
        manualOrderAccountId = accountId
        manualOrder = accountId?.let(localStorage::manualAssetOrder).orEmpty()

        // Configure repositories
        adapterRepository.setWallet(wallets)
        xRateRepository.setCoinUids(wallets.map { it.coin.uid })
        val latestRates = xRateRepository.getLatestRates()

        // Complete replacement of balance list
        _balanceItemsState.update {
            normalized(
                wallets.map { wallet ->
                    BalanceItem(
                        wallet = wallet,
                        balanceData = adapterRepository.balanceData(wallet),
                        state = adapterRepository.state(wallet),
                        sendAllowed = adapterRepository.sendAllowed(wallet),
                        coinPrice = latestRates[wallet.coin.uid],
                        transactionsSyncState = adapterRepository.transactionsSyncState(wallet),
                    )
                }
            )
        }
        walletsLoaded.complete(Unit)
    }

    suspend fun awaitWalletsLoaded() = walletsLoaded.await()

    /** Re-reads Premium; the list is re-sorted when it changed. */
    fun refreshPremium() {
        val premium = readPremium()
        if (premium == isPremium) return
        isPremium = premium
        resort()
    }

    fun saveManualOrder(accountId: String, tokenQueryIds: List<String>) {
        localStorage.setManualAssetOrder(accountId, tokenQueryIds)
        if (accountId != manualOrderAccountId) return
        manualOrder = tokenQueryIds
        resort()
    }

    val cachedPremiumTypeFlow get() = checkPremiumUseCase.cachedPremiumTypeFlow

    /** Only a gain: a cached NONE is not a confirmed loss, which the regular re-read picks up. */
    fun applyCachedPremium(type: PremiumType) {
        if (!type.isPremium() || isPremium) return
        isPremium = true
        resort()
    }

    private fun readPremium() = checkPremiumUseCase.getPremiumType().isPremium()

    private fun resort() = updateBalanceItems { it }

    override suspend fun refresh() {
        xRateRepository.refresh()
        adapterRepository.refresh()
    }

    /**
     * Re-reads balance data from adapters without triggering network refresh.
     * Called when returning to balance screen to pick up any changes from token page.
     */
    fun resyncBalanceItems() {
        updateBalanceItems { currentItems ->
            currentItems.map { balanceItem ->
                balanceItem.copy(
                    balanceData = adapterRepository.balanceData(balanceItem.wallet),
                    state = adapterRepository.state(balanceItem.wallet),
                    sendAllowed = adapterRepository.sendAllowed(balanceItem.wallet),
                    transactionsSyncState = adapterRepository.transactionsSyncState(balanceItem.wallet),
                )
            }
        }
    }

    override val disabledWalletSubject = PublishSubject.create<Wallet>()

    override suspend fun disable(wallet: Wallet) {
        activeWalletRepository.disable(wallet)
        deleteMoneroRecords(wallet)
        disabledWalletSubject.onNext(wallet)
    }

    /**
     * Deletes Monero wallet files if the wallet is a Monero wallet and removes the associated record from the database.
     */
    private suspend fun deleteMoneroRecords(wallet: Wallet) = withContext(Dispatchers.IO) {
        if (removeMoneroWalletFilesUseCase(wallet.account)) {
            router.account(wallet.account.id)?.moneroFileDao()?.deleteAssociatedRecord(wallet.account.id)
        }
    }

    override fun close() {
        coroutineScope.cancel()
        xRateRepository.clear()
        adapterRepository.clear()
        started = false
        // Clear state
        _balanceItemsState.value = emptyList()
    }

    companion object {
        fun getInstance(tag: String): DefaultBalanceService {
            return DefaultBalanceService(
                BalanceActiveWalletRepository(
                    getKoinInstance(),
                    getKoinInstance(),
                    getKoinInstance(),
                    getKoinInstance(),
                    getKoinInstance()
                ),
                DefaultBalanceXRateRepository(tag, getKoinInstance(), getKoinInstance()),
                getKoinInstance(),
                getKoinInstance(),
                getKoinInstance(),
                BalanceSorter(),
                getKoinInstance(),
                getKoinInstance(),
            )
        }
    }
}
