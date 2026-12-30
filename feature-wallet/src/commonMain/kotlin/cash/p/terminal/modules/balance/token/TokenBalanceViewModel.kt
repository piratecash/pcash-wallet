package cash.p.terminal.modules.balance.token

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.ISendMoneroAdapter
import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.adapters.zcash.convertZatoshiToZec
import cash.p.terminal.core.adapters.zcash.session.ZcashAddressSearch
import cash.p.terminal.core.adapters.zcash.session.ZcashSyncScheduler
import cash.p.terminal.core.adapters.zcash.session.ZcashAddressSearchState
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.isCustom
import cash.p.terminal.core.isEligibleForMoneroFullWalletRecovery
import cash.p.terminal.core.isNative
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.HistoryRescanManager
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.managers.PriceManager
import cash.p.terminal.core.managers.SaplingPauseWarning
import cash.p.terminal.core.managers.SaplingPauseWarningProvider
import cash.p.terminal.core.managers.StackingManager
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.core.managers.broadcasting
import cash.p.terminal.core.managers.offlineKey
import cash.p.terminal.core.managers.supportsHistoryRescan
import cash.p.terminal.core.managers.warningSanitized
import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.core.requiresTrezorPreparation
import cash.p.terminal.core.storage.ExcludedFromTotalWalletStorage
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.core.storage.toRecordUidMap
import cash.p.terminal.core.usecase.UpdateSwapProviderTransactionsStatusUseCase
import cash.p.terminal.core.zcashAddressSpecs
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.wallet.stackingType
import cash.p.terminal.modules.balance.BackupRequiredError
import cash.p.terminal.modules.balance.BalanceViewItem
import cash.p.terminal.modules.balance.BalanceViewItemFactory
import cash.p.terminal.modules.balance.BalanceViewModel
import cash.p.terminal.modules.balance.TotalBalance
import cash.p.terminal.modules.balance.TotalService
import cash.p.terminal.modules.balance.monero.MoneroAwaitingInfo
import cash.p.terminal.modules.balance.monero.awaitingInfo
import cash.p.terminal.modules.balance.monero.moneroAwaitingInfo
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanUiState
import cash.p.terminal.modules.balance.token.TokenBalanceModule.StakingStatus
import cash.p.terminal.modules.balance.token.TokenBalanceModule.TokenBalanceUiState
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.modules.multiswap.providers.isZcashShielded
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.fee.getWarningThreshold
import cash.p.terminal.modules.send.hardwareWalletUserMessageRes
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.modules.send.isInFlightOrSent
import cash.p.terminal.modules.send.zcash.zcashPendingDraft
import cash.p.terminal.modules.send.zcash.zcashSendCaution
import cash.p.terminal.modules.transactions.AmlStatus
import cash.p.terminal.modules.transactions.Filter
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.SearchScanState
import cash.p.terminal.modules.transactions.forQuery
import cash.p.terminal.modules.transactions.pausedCountText
import cash.p.terminal.modules.transactions.showsOnlySpinner
import cash.p.terminal.modules.transactions.TransactionItem
import cash.p.terminal.modules.transactions.TransactionCalendarController
import cash.p.terminal.modules.transactions.TransactionPeriod
import cash.p.terminal.modules.transactions.TransactionSearchController
import cash.p.terminal.modules.transactions.hiddenFlagChanges
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.modules.transactions.TransactionViewItemFactory
import cash.p.terminal.modules.transactions.addressMetadataChangesFlow
import cash.p.terminal.modules.transactions.isVisibleFor
import cash.p.terminal.modules.transactions.requestNextPageIfAllFilteredOut
import cash.p.terminal.modules.transactions.withClearedAmlStatus
import cash.p.terminal.modules.transactions.withUpdatedAmlStatus
import cash.p.terminal.premium.domain.PremiumSettings
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.hardware_connect_device_to_sync
import cash.p.terminal.resources.token_balance_need_native_coin_body
import cash.p.terminal.resources.token_balance_need_native_coin_other_network_hint
import cash.p.terminal.resources.token_balance_need_native_coin_title
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.balance.BalanceWarning
import cash.p.terminal.wallet.balance.BalanceViewType
import cash.p.terminal.wallet.balance.DeemedValue
import cash.p.terminal.wallet.canSwap
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.nativeTokenQuery
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import cash.p.terminal.wallet.isBackedUpOrNotRequired
import cash.p.terminal.wallet.latestAccountOr
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.requiresBackupForActions
import cash.p.terminal.wallet.tokenQueryId
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.helpers.DateHelper
import io.horizontalsystems.core.hoursUntil
import io.horizontalsystems.core.logger.AppLogger
import java.math.BigDecimal
import java.time.Instant
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import io.horizontalsystems.core.Translator
import org.jetbrains.compose.resources.StringResource

@Suppress("LongParameterList")
class TokenBalanceViewModel(
    private val totalBalance: TotalBalance,
    private val wallet: Wallet,
    private val balanceService: TokenBalanceService,
    private val balanceViewItemFactory: BalanceViewItemFactory,
    private val transactionsService: TokenTransactionsService,
    private val transactionViewItem2Factory: TransactionViewItemFactory,
    private val balanceHiddenManager: IBalanceHiddenManager,
    private val connectivityManager: IConnectivityManager,
    private val accountManager: IAccountManager,
    private val transactionHiddenManager: TransactionHiddenManager,
    private val premiumSettings: PremiumSettings,
    private val amlStatusManager: AmlStatusManager,
    private val marketFavoritesManager: MarketFavoritesManager,
    private val stackingManager: StackingManager,
    private val priceManager: PriceManager,
    private val balanceSettings: BalanceSettingsStorage,
    private val transactionSettings: TransactionSettingsStorage,
    private val networkSettings: NetworkSettingsStorage,
    private val numberFormatter: IAppNumberFormatter,
    private val contactsRepository: ContactsRepository,
    private val offlineModeManager: OfflineModeManager,
    private val historyRescanManager: HistoryRescanManager,
    private val excludedFromTotalWalletStorage: ExcludedFromTotalWalletStorage,
    private val walletManager: IWalletManager,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModelUiState<TokenBalanceUiState>(), TransactionSearchController.Host, TransactionCalendarController.Host {

    private val logger = AppLogger("TokenBalanceViewModel-${wallet.coin.code}")
    private val stackingType: StackingType? = wallet.stackingType()
    private val isStakingCoin = stackingType != null
    private val updateSwapProviderTransactionsStatusUseCase: UpdateSwapProviderTransactionsStatusUseCase =
        getKoinInstance()
    private val adapterManager: IAdapterManager = getKoinInstance()
    private val swapProviderTransactionsStorage: SwapProviderTransactionsStorage = getKoinInstance()
    private val marketKit: MarketKitWrapper = getKoinInstance()
    private val poisonAddressManager: PoisonAddressManager = getKoinInstance()
    private val addressLabelManager: AddressLabelManager = getKoinInstance()
    private val pendingRegistrar: PendingTransactionRegistrar = getKoinInstance()
    private val evmBlockchainManager: EvmBlockchainManager = getKoinInstance()
    private val saplingPauseWarningProvider: SaplingPauseWarningProvider = getKoinInstance()

    private val title = wallet.token.coin.name

    private val searchController = TransactionSearchController(viewModelScope, this)
    private val calendarController = TransactionCalendarController(viewModelScope, this)
    private var appliedSearchQuery = ""
    private var historyExhausted = false
    private var searchScanState: SearchScanState = SearchScanState.Idle

    private var balanceViewItem: BalanceViewItem? = null
    private var transactions: Map<String, List<TransactionViewItem>>? = null
    private var transactionsLoadFailed: Boolean = transactionsService.recordsLoadFailedFlow.value
    private var syncing: Boolean = isSyncing(
        syncing = transactionsService.syncingFlow.value,
        recordsLoaded = transactionsService.recordsLoadedFlow.value,
        recordsLoadFailed = transactionsLoadFailed,
    )
    private var hasHiddenTransactions: Boolean = false
    private var amlPromoAlertEnabled = premiumSettings.getAmlCheckShowAlert()

    // Reflects whether the wallet has transactions, updated only on non-search loads. This keeps
    // the AML promo banner from blinking out (and shifting the pinned search panel) on every
    // keystroke, since a search transiently empties the transaction list while scanning.
    private var walletHasTransactions = false
    private var lastAddressPoisoningViewMode = transactionSettings.addressPoisoningViewMode
    private var lastSmartMiddleEnabled = transactionSettings.smartMiddleEnabled

    // Maps transaction record UID to SwapProviderTransaction for reactive updates
    private var swapStatusMap = emptyMap<String, SwapProviderTransaction>()

    private var statusCheckerJob: Job? = null
    private var moneroReadinessJob: Job? = null
    private var moneroKeyImageSyncJob: Job? = null
    private var moneroAwaiting: MoneroAwaitingInfo? = null
    private var saplingPauseWarning: SaplingPauseWarning? = null
    private var observedMoneroAdapter: ISendMoneroAdapter? = null
    private var moneroHardwareWallet = false
    private var moneroSpendReadiness: MoneroSpendReadiness? = null
    private var moneroKeyImageSyncInProgress = false
    private var pendingMoneroSendIntent = false
    private var moneroKeyImageSyncError: StringResource? = null
    private var moneroFullWalletRecoveryAvailable = false

    private val _events = Channel<TokenBalanceModule.Event>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    var sendResult by mutableStateOf<SendResult?>(null)
        private set

    private var shieldingQuote by mutableStateOf<ZcashAdapter.ShieldingQuote?>(null)
    private var shieldingQuoteJob: Job? = null
    private val isPostQuantumWallet =
        (wallet.token.type as? TokenType.AddressSpecTyped)?.type == TokenType.AddressSpecType.PostQuantum

    /** Non-null while the post-quantum Shield quote waits for the user's confirmation. */
    val shieldingConfirmation: ShieldingConfirmation?
        get() = shieldingQuote?.toConfirmation()

    var secondaryValue by mutableStateOf(DeemedValue(""))
        private set

    var refreshing by mutableStateOf(false)
        private set

    private var showCurrencyAsSecondary = true
    private var isFavorite = false
    private var stakingStatus: StakingStatus? = null
    private var stakingUnpaid: String? = null
    private var nextAccrualAt: Instant? = null
    private var stakingAddress: String? = null

    private var displayDiffPricePeriod = balanceSettings.displayDiffPricePeriod
    private var displayDiffOptionType = balanceSettings.displayDiffOptionType
    private var isRoundingAmount = balanceSettings.isRoundingAmountMainPage
    private var transactionFiltersEnabled = transactionSettings.transactionFiltersEnabled
    private var selectedTransactionType = FilterTransactionType.All
    private var hasReachedSynced = false
    private var networkFeeWarning: TokenBalanceModule.NetworkFeeWarningBannerData? = null
    private var networkFeeWarningDismissed =
        networkSettings.isNetworkFeeWarningDismissed(wallet.token.blockchainType.uid)
    private val networkKey = wallet.offlineKey
    private var offlineSince: Long? = null
    private var historyRescan: HistoryRescanUiState? = null
    private var persistedExcludedFromTotal = false
    private var excludedFromTotal = false
    private var excludeUpdateRequestId = 0L
    private var completedExcludeRequestId = 0L
    private var isWalletActive = isCurrentWalletActive(walletManager.activeWallets)
    private val excludeWriteRequests = Channel<ExcludeWriteRequest>(Channel.CONFLATED)

    private val addressSearchSupported = wallet.token.blockchainType == BlockchainType.Zcash &&
        TokenType.AddressSpecType.Transparent in wallet.account.type.zcashAddressSpecs()
    private var addressSearchState: ZcashAddressSearchState? = null
    private var addressSearchMore = ZcashAddressSearch.DEFAULT_MORE.toString()

    /** Null hides the row: not a transparent Zcash wallet, or the search has no starting point yet. */
    var addressSearchUiState by mutableStateOf<ZcashAddressSearchUiState?>(null)
        private set

    init {
        observeMoneroAdapter()
        if (wallet.token.blockchainType == BlockchainType.Zcash) observePostQuantumShieldable()
        if (wallet.token.isZcashShielded) observeSaplingPauseWarning()
        if (addressSearchSupported) observeAddressSearch()
        if (wallet.token.blockchainType.supportsHistoryRescan) observeHistoryRescan()

        viewModelScope.launch {
            marketFavoritesManager.favoriteCoinUids.collect { uids ->
                isFavorite = wallet.coin.uid in uids
                emitState()
            }
        }

        viewModelScope.launch {
            excludedFromTotalWalletStorage.observeTokenQueryIds(wallet.account.id).collect { ids ->
                val excluded = wallet.tokenQueryId in ids
                persistedExcludedFromTotal = excluded
                if (completedExcludeRequestId == excludeUpdateRequestId) {
                    excludedFromTotal = excluded
                    emitState()
                }
            }
        }

        viewModelScope.launch {
            walletManager.activeWalletsFlow.collect { wallets ->
                val active = isCurrentWalletActive(wallets)
                if (active != isWalletActive) {
                    isWalletActive = active
                    emitState()
                }
            }
        }

        viewModelScope.launch {
            for (request in excludeWriteRequests) {
                persistExclusion(request)
            }
        }

        viewModelScope.launch {
            balanceService.start()
            transactionsService.start()
            evmBlockchainManager.getBlockchain(wallet.token)?.let {
                evmBlockchainManager.syncTransactionHistory(it.type)
            }
            if (isStakingCoin) {
                stakingAddress = adapterManager.getReceiveAdapterForWallet(wallet)?.receiveAddress
                refreshStaking()
            }

            balanceService.balanceItemFlow.collect { balanceItem ->
                observeMoneroAdapter()
                balanceItem?.let {
                    updateNetworkFeeWarning()
                    updateBalanceViewItem(
                        balanceItem = it,
                        isSwappable = isSwappable()
                    )
                    updateMoneroAwaiting(it)
                    if (isStakingCoin) {
                        checkStakingStatus(it)
                        refreshStaking()
                    }
                }
            }
        }

        viewModelScope.launch {
            balanceHiddenManager.walletBalanceHiddenFlow(wallet.tokenQueryId).collect {
                balanceService.balanceItem?.let {
                    updateBalanceViewItem(
                        balanceItem = it,
                        isSwappable = isSwappable()
                    )
                    transactionViewItem2Factory.updateBalanceHidden()
                    transactionsService.refreshList()
                }
            }
        }

        viewModelScope.launch {
            nativeBalanceProvider?.nativeBalanceUpdatedFlow?.collect {
                if (balanceService.balanceItem == null) return@collect
                updateNetworkFeeWarning()
                emitState()
            }
        }

        // A paused chain stops emitting balance items, so nothing else would recompute the view item.
        viewModelScope.launch {
            offlineModeManager.stateFlow.collect { rows ->
                offlineSince = rows[networkKey]
                    ?.takeIf { it.offline }
                    ?.let { it.lastSyncedAt ?: it.enabledAt }
                balanceService.balanceItem
                    ?.let { updateBalanceViewItem(balanceItem = it, isSwappable = isSwappable()) }
                    ?: emitState()
            }
        }

        // A backup completed from the dialog repaints the buttons without reopening the screen.
        viewModelScope.launch {
            accountManager.accountsFlow.collect {
                balanceService.balanceItem
                    ?.let { updateBalanceViewItem(balanceItem = it, isSwappable = isSwappable()) }
                    ?: emitState()
            }
        }

        viewModelScope.launch {
            merge(
                priceManager.displayPricePeriodFlow.map {},
                priceManager.displayDiffOptionTypeFlow.map {},
            ).collect {
                val newPeriod = priceManager.displayPricePeriod
                val newOptionType = priceManager.displayDiffOptionType
                if (newPeriod == displayDiffPricePeriod && newOptionType == displayDiffOptionType) return@collect
                displayDiffPricePeriod = newPeriod
                displayDiffOptionType = newOptionType
                balanceService.balanceItem?.let {
                    updateBalanceViewItem(
                        balanceItem = it,
                        isSwappable = isSwappable()
                    )
                }
            }
        }

        viewModelScope.launch {
            combine(
                transactionsService.transactionItemsFlow, transactionsService.searchScanStateFlow, ::updateTransactions
            )
                .collect { }
        }

        viewModelScope.launch {
            combine(
                transactionsService.syncingFlow,
                transactionsService.recordsLoadedFlow,
                transactionsService.recordsLoadFailedFlow,
            ) { syncing, recordsLoaded, recordsLoadFailed ->
                isSyncing(syncing, recordsLoaded, recordsLoadFailed) to recordsLoadFailed
            }.collect { (newSyncing, loadFailed) ->
                val wasSyncing = syncing
                syncing = newSyncing
                transactionsLoadFailed = loadFailed
                if (wasSyncing && !newSyncing && transactions == null) {
                    updateTransactions(
                        transactionsService.transactionItemsFlow.value, transactionsService.searchScanStateFlow.value
                    )
                }
                emitState()
            }
        }

        viewModelScope.launch {
            transactionHiddenManager.transactionHiddenFlow.collectLatest {
                transactionsService.refreshList()
                refreshTransactionsFromCache()
            }
        }

        viewModelScope.launch {
            transactionHiddenManager.transactionHiddenFlow.hiddenFlagChanges().collect { hidden ->
                // A re-hidden screen must not keep showing the revealed history through a period or search.
                if (hidden) {
                    calendarController.onLeave()
                    searchController.onSearchClose()
                }
                emitState()
            }
        }

        viewModelScope.launch {
            transactionsService.historyExhaustedFlow.collect {
                historyExhausted = it
                emitState()
            }
        }

        viewModelScope.launch {
            totalBalance.stateFlow.collectLatest { totalBalanceValue ->
                updateSecondaryValue(totalBalanceValue)
            }
        }

        viewModelScope.launch {
            balanceHiddenManager.anyTransactionVisibilityChangedFlow.collect {
                refreshTransactionsFromCache()
            }
        }

        viewModelScope.launch {
            transactionSettings.smartMiddleEnabledFlow.drop(1).collect {
                lastSmartMiddleEnabled = transactionSettings.smartMiddleEnabled
                transactionViewItem2Factory.updateSmartMiddle()
                refreshTransactionsFromCache()
            }
        }

        viewModelScope.launch {
            addressMetadataChangesFlow(
                contactsFlow = contactsRepository.contactsFlow,
                poisonAddressesChangedFlow = poisonAddressManager.poisonDbChangedFlow,
                labelsChangedFlow = addressLabelManager.labelsChangedFlow,
            ).collect {
                transactionViewItem2Factory.clearCache()
                refreshTransactionsFromCache()
            }
        }

        viewModelScope.launch {
            amlStatusManager.statusUpdates.collect { update ->
                updateTransactionAmlStatus(update.uid, update.status)
            }
        }

        viewModelScope.launch {
            amlStatusManager.enabledStateFlow.collect { enabled ->
                if (enabled) {
                    // Trigger AML checks for currently loaded transactions
                    transactions?.values?.flatten()?.forEach { viewItem ->
                        fetchAmlStatusIfNeeded(viewItem.uid)
                    }
                } else {
                    // Remove AML status from all transactions
                    transactions = transactions?.withClearedAmlStatus()
                }
                emitState()
            }
        }

        viewModelScope.launch {
            swapProviderTransactionsStorage.observeAllByAccount(wallet.account.id)
                .collect { swaps ->
                    swapStatusMap = swaps.toRecordUidMap()
                    refreshTransactionsFromCache()
                }
        }

        totalBalance.start(viewModelScope)

        if (isStakingCoin) {
            viewModelScope.launch {
                stackingManager.infoFlow(wallet).collect { info ->
                    stakingUnpaid = info?.unpaid?.let { value ->
                        if (value > BigDecimal.ZERO) {
                            numberFormatter.formatCoinShort(value, wallet.coin.code, wallet.decimal)
                        } else null
                    }
                    nextAccrualAt = info?.nextAccrualAt
                    emitState()
                }
            }
        }
    }

    private fun updateSecondaryValue(totalBalanceValue: TotalService.State = totalBalance.stateFlow.value) {
        val oldBalanceViewItem = balanceViewItem ?: return
        val fallbackValue = oldBalanceViewItem.secondaryValue.value

        val updatedValue = when (totalBalanceValue) {
            is TotalService.State.Visible -> {
                if (showCurrencyAsSecondary) {
                    totalBalanceValue.currencyValue?.getFormattedFull() ?: fallbackValue
                } else {
                    totalBalanceValue.coinValue?.getFormattedFull()
                        ?: secondaryValue.value.ifEmpty { fallbackValue }
                }
            }

            TotalService.State.Hidden -> fallbackValue
        }

        secondaryValue = oldBalanceViewItem.secondaryValue.copy(value = updatedValue)
    }

    private fun currentAccount() = accountManager.latestAccountOr(wallet.account)

    private fun isSwappable() =
        SharedAppConfig.isSwapEnabled &&
                currentAccount().let {
                    it.canSwap() || (it.requiresBackupForActions() && it.type !is AccountType.MnemonicMonero)
                }

    fun backupRequiredAccount(): Account? =
        currentAccount().takeIf { it.requiresBackupForActions() }

    fun showAllTransactions(show: Boolean) = transactionHiddenManager.showAllTransactions(show)

    fun onSearchClick() = searchController.onSearchClick()
    fun onSearchQueryChange(query: String) = searchController.onSearchQueryChange(query)
    fun onSearchClose() = searchController.onSearchClose()

    override fun onSearchStateChanged() = emitState()

    override suspend fun applySearchQuery(query: String) {
        if (appliedSearchQuery == query) return

        appliedSearchQuery = query
        openReloadWindow()
        transactionsService.setSearchQuery(appliedSearchQuery.ifBlank { null })
    }

    fun onCalendarClick() = calendarController.onCalendarClick()
    fun onCalendarDismiss() = calendarController.onSheetDismiss()
    fun onPeriodSelect(period: TransactionPeriod) = calendarController.apply(period)
    fun onBackToLatest() = calendarController.clear()

    override fun onCalendarStateChanged() = emitState()

    override suspend fun applyPeriod(period: TransactionPeriod?) {
        openReloadWindow()
        transactionsService.setPeriod(period)
    }

    override suspend fun oldestTimestamp(): Long? = transactionsService.oldestTimestamp()

    private fun openReloadWindow() {
        transactions = if (appliedSearchQuery.isEmpty()) null else emptyMap()
        searchScanState = SearchScanState.Scanning.forQuery(appliedSearchQuery)
        // Reopen the "please wait" window (see updateTransactions()) so the reload to the full list can't flash empty.
        if (appliedSearchQuery.isEmpty()) syncing = true
        emitState()
    }

    private suspend fun refreshTransactionsFromCache() {
        val currentItems = transactionsService.transactionItemsFlow.value
        if (currentItems.isNotEmpty()) {
            updateTransactions(currentItems, transactionsService.searchScanStateFlow.value)
        }
    }

    private suspend fun applyDisplaySettingsUpdate() {
        lastAddressPoisoningViewMode = transactionSettings.addressPoisoningViewMode
        lastSmartMiddleEnabled = transactionSettings.smartMiddleEnabled
        transactionViewItem2Factory.updateCache()
        refreshTransactionsFromCache()
    }

    fun refreshTransactionDisplaySettings() {
        if (
            transactionSettings.addressPoisoningViewMode != lastAddressPoisoningViewMode ||
            transactionSettings.smartMiddleEnabled != lastSmartMiddleEnabled
        ) {
            viewModelScope.launch {
                applyDisplaySettingsUpdate()
            }
        }
    }

    fun startStatusChecker() {
        statusCheckerJob?.cancel()
        statusCheckerJob = viewModelScope.launch {
            while (isActive) {
                updateSwapProviderTransactionsStatusUseCase(wallet.account.id)
                delay(30_000)
            }
        }
    }

    fun stopStatusChecker() {
        statusCheckerJob?.cancel()
    }

    private fun shouldShowAmlPromo(): Boolean {
        return amlPromoAlertEnabled && walletHasTransactions
    }

    private fun refreshStaking() {
        val address = stakingAddress ?: return
        val rawBalance = adapterManager.getBalanceAdapterForWallet(wallet)
            ?.balanceData?.available
        stackingManager.loadInvestmentData(wallet, address, rawBalance)
    }

    private fun checkStakingStatus(balanceItem: BalanceItem) {
        val type = stackingType ?: return
        val threshold = BigDecimal(type.minStackingAmount)
        val balance = balanceItem.balanceData.total

        stakingStatus = if (balance >= threshold) StakingStatus.ACTIVE else StakingStatus.INACTIVE
        emitState()
    }

    override fun createState() = TokenBalanceUiState(
        title = title,
        coinCode = wallet.token.coin.code,
        badge = wallet.token.badge,
        balanceViewItem = balanceViewItem,
        transactions = transactions,
        hasHiddenTransactions = hasHiddenTransactions,
        showAmlPromo = shouldShowAmlPromo(),
        amlCheckEnabled = amlStatusManager.isEnabled,
        isFavorite = isFavorite,
        stakingStatus = stakingStatus,
        stackingType = stackingType,
        stakingUnpaid = stakingUnpaid,
        hoursUntilNextAccrual = calculateHoursUntilNextAccrual(),
        isCustomToken = wallet.token.isCustom,
        displayDiffPricePeriod = displayDiffPricePeriod,
        displayDiffOptionType = displayDiffOptionType,
        isRoundingAmount = isRoundingAmount,
        isShowShieldFunds = isShowShieldFunds(),
        zcashMigrationRequiredAmount = zcashMigrationRequiredAmount(),
        networkFeeWarning = networkFeeWarning,
        syncing = syncing,
        transactionsLoadFailed = transactionsLoadFailed,
        transactionFiltersEnabled = transactionFiltersEnabled,
        transactionFilterTypes = if (transactionFiltersEnabled) {
            FilterTransactionType.entries.map { Filter(it, it == selectedTransactionType) }
        } else emptyList(),
        searchActive = searchController.searchActive,
        searchQuery = searchController.searchQuery,
        searchScanning = searchScanState == SearchScanState.Scanning,
        searchPausedCount = searchScanState.pausedCountText(numberFormatter),
        searchEmptyResult = isFinalSearchEmptyResult(),
        period = calendarController.uiState(historyExhausted),
        transactionsHidden = transactionHiddenManager.transactionHiddenFlow.value.transactionHidden,
        offlineSince = offlineSince,
        moneroHardwareWallet = moneroHardwareWallet,
        moneroLedgerWallet = wallet.account.type is AccountType.LedgerDevice,
        moneroSpendReadiness = moneroSpendReadiness,
        moneroAwaiting = moneroAwaiting,
        moneroKeyImageSyncInProgress = moneroKeyImageSyncInProgress,
        moneroKeyImageSyncError = moneroKeyImageSyncError,
        moneroFullWalletRecoveryAvailable = moneroFullWalletRecoveryAvailable,
        backupRequired = currentAccount().requiresBackupForActions(),
        historyRescan = historyRescan,
        excludedFromTotal = excludedFromTotal,
        isWalletActive = isWalletActive,
        saplingPauseWarning = saplingPauseWarning,
    )

    private fun observeHistoryRescan() {
        viewModelScope.launch {
            combine(
                historyRescanManager.states.map { it[networkKey] },
                historyRescanManager.readyFlow(networkKey),
                offlineModeManager.effectiveFlow.map { networkKey in it },
            ) { state, ready, offline ->
                HistoryRescanUiState.from(state, ready, offline)
            }.collect {
                historyRescan = it
                emitState()
            }
        }
    }

    fun startHistoryRescan() = historyRescanManager.start(networkKey)

    fun onRescanResultShown() = historyRescanManager.clearCompleted(networkKey)

    private fun observeMoneroAdapter() {
        val adapter = if (wallet.token.blockchainType == BlockchainType.Monero) {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(wallet)
        } else {
            null
        }
        if (observedMoneroAdapter === adapter) return

        observedMoneroAdapter = adapter
        moneroReadinessJob?.cancel()
        moneroHardwareWallet = adapter?.hardwareWallet == true
        moneroSpendReadiness = adapter?.spendReadiness?.value
        moneroReadinessJob = adapter?.let {
            viewModelScope.launch {
                // Child of this job: a block moves the unlock progress without changing the balance item.
                launch {
                    it.balanceUpdatedFlow.collect {
                        balanceService.balanceItem?.let { item -> updateMoneroAwaiting(item) }
                    }
                }
                it.spendReadiness.collect { readiness ->
                    moneroSpendReadiness = readiness
                    handleMoneroReadiness(readiness)
                    emitState()
                }
            }
        }
        emitState()
    }

    /**
     * The Shield flag changes without a balance change, so BalanceItem equality would swallow it;
     * the adapter is re-read on every balance item because a rescan replaces it.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observePostQuantumShieldable() {
        viewModelScope.launch {
            balanceService.balanceItemFlow
                .map { adapterManager.getAdapterForWallet<ZcashAdapter>(wallet) }
                .distinctUntilChanged { old, new -> old === new }
                .flatMapLatest { it?.postQuantumShieldableFlow ?: flowOf(false) }
                .collect { emitState() }
        }
    }

    private fun observeSaplingPauseWarning() {
        viewModelScope.launch {
            saplingPauseWarningProvider.warningFlow(balanceService.balanceItemFlow.map { listOf(wallet) }).collect {
                saplingPauseWarning = it
                emitState()
            }
        }
    }

    private suspend fun updateMoneroAwaiting(balanceItem: BalanceItem) {
        if (wallet.token.blockchainType != BlockchainType.Monero) return
        val adapter = observedMoneroAdapter
        val info = if (adapter != null) {
            adapter.awaitingInfo(balanceItem.balanceData, dispatcherProvider.io)
        } else {
            moneroAwaitingInfo(balanceItem.balanceData, progress = null)
        }
        // A newer balance arrived during the read; its own update writes the state.
        if (balanceService.balanceItem != balanceItem) return
        moneroAwaiting = info
        emitState()
    }

    fun syncMoneroKeyImages() {
        if (moneroKeyImageSyncJob?.isActive == true) return
        val adapter = observedMoneroAdapter ?: return
        if (moneroSpendReadiness == MoneroSpendReadiness.Ready) {
            _events.trySend(TokenBalanceModule.Event.OpenSend(wallet))
            return
        }
        if (
            !moneroHardwareWallet ||
            moneroSpendReadiness?.requiresTrezorPreparation() != true
        ) {
            return
        }

        moneroKeyImageSyncInProgress = true
        moneroKeyImageSyncError = null
        moneroFullWalletRecoveryAvailable = false
        pendingMoneroSendIntent = true
        emitState()
        moneroKeyImageSyncJob = viewModelScope.launch {
            executeMoneroPreparation(adapter, MoneroPreparationOperation.LiveRefresh)
        }
    }

    fun prepareMoneroSend() {
        if (!moneroHardwareWallet || moneroSpendReadiness == MoneroSpendReadiness.Ready) {
            _events.trySend(TokenBalanceModule.Event.OpenSend(wallet))
            return
        }
        pendingMoneroSendIntent = true
        syncMoneroKeyImages()
        emitState()
    }

    private suspend fun executeMoneroPreparation(
        adapter: ISendMoneroAdapter,
        operation: MoneroPreparationOperation,
    ) {
        try {
            when (operation) {
                MoneroPreparationOperation.LiveRefresh -> adapter.refreshHardwareKeyImages()
                MoneroPreparationOperation.FullWalletRecovery -> adapter.fullWalletRecovery()
            }
            handleMoneroReadiness(adapter.spendReadiness.value)
        } catch (error: CancellationException) {
            pendingMoneroSendIntent = false
            moneroKeyImageSyncInProgress = false
            throw error
        } catch (error: Exception) {
            moneroKeyImageSyncInProgress = false
            if (error.isHardwareWalletCancelled()) {
                pendingMoneroSendIntent = false
            } else {
                Logger.withTag("TokenBalanceViewModel").e(error) { "Monero preparation failed" }
                moneroKeyImageSyncError = error.hardwareWalletUserMessageRes()
                moneroFullWalletRecoveryAvailable =
                    operation == MoneroPreparationOperation.LiveRefresh &&
                        error.isEligibleForMoneroFullWalletRecovery()
            }
        } finally {
            emitState()
        }
    }

    fun cancelMoneroKeyImageSync() {
        pendingMoneroSendIntent = false
        moneroKeyImageSyncJob?.cancel()
        moneroKeyImageSyncInProgress = false
        emitState()
    }

    fun fullMoneroWalletRecovery() {
        if (!moneroFullWalletRecoveryAvailable || moneroKeyImageSyncJob?.isActive == true) return
        val adapter = observedMoneroAdapter ?: return
        moneroKeyImageSyncInProgress = true
        moneroKeyImageSyncError = null
        moneroFullWalletRecoveryAvailable = false
        emitState()
        moneroKeyImageSyncJob = viewModelScope.launch {
            executeMoneroPreparation(adapter, MoneroPreparationOperation.FullWalletRecovery)
        }
    }

    private enum class MoneroPreparationOperation {
        LiveRefresh,
        FullWalletRecovery,
    }

    private fun handleMoneroReadiness(readiness: MoneroSpendReadiness) {
        if (!pendingMoneroSendIntent) return

        when (readiness) {
            MoneroSpendReadiness.Ready -> {
                pendingMoneroSendIntent = false
                moneroKeyImageSyncInProgress = false
                moneroKeyImageSyncError = null
                moneroFullWalletRecoveryAvailable = false
                _events.trySend(TokenBalanceModule.Event.OpenSend(wallet))
            }

            MoneroSpendReadiness.NeedsKeyImageSync -> {
                pendingMoneroSendIntent = false
                moneroKeyImageSyncInProgress = false
            }

            MoneroSpendReadiness.ReconcilingSpentStatus -> {
                moneroKeyImageSyncInProgress = false
                moneroKeyImageSyncError = null
            }

            MoneroSpendReadiness.ReconciliationFailed -> {
                moneroKeyImageSyncInProgress = false
                moneroKeyImageSyncError = Res.string.hardware_connect_device_to_sync
            }

            else -> Unit
        }
    }

    private fun calculateHoursUntilNextAccrual(): Int? {
        if (stackingType == null || stakingStatus != StakingStatus.ACTIVE) return null
        return nextAccrualAt?.hoursUntil()
    }

    private val nativeBalanceProvider: INativeBalanceProvider?
        get() = adapterManager.getBalanceAdapterForWallet(wallet) as? INativeBalanceProvider

    private fun updateNetworkFeeWarning() {
        val topUpNotAdvised = networkFeeWarningDismissed ||
            wallet.account.isWatchAccount ||
            balanceService.balanceItem?.warning == BalanceWarning.TronControlledByOthersWarning
        if (wallet.token.type.isNative || topUpNotAdvised || !hasReachedSyncedState()) {
            networkFeeWarning = null
            return
        }
        val blockchainType = wallet.token.blockchainType
        val nativeToken = marketKit.token(wallet.token.nativeTokenQuery) ?: return
        val nativeBalance = nativeBalanceProvider?.nativeBalanceData?.total ?: BigDecimal.ZERO
        val threshold = getWarningThreshold(blockchainType)
        val hasEnoughBalance = if (threshold != null) {
            nativeBalance >= threshold
        } else {
            nativeBalance > BigDecimal.ZERO
        }
        if (hasEnoughBalance) {
            networkFeeWarning = null
            return
        }
        val blockchainName = blockchainName(blockchainType)
        val nativeCoinCode = nativeToken.coin.code
        val tokenName = wallet.token.coin.code
        val formattedBalance = numberFormatter.formatCoinShort(
            nativeBalance, nativeCoinCode, nativeToken.decimals
        )
        networkFeeWarning = TokenBalanceModule.NetworkFeeWarningBannerData(
            title = Translator.getString(
                Res.string.token_balance_need_native_coin_title,
                nativeCoinCode,
                tokenName,
                blockchainName
            ),
            body = Translator.getString(
                Res.string.token_balance_need_native_coin_body,
                nativeCoinCode,
                blockchainName,
                otherNetworkCoinHint(nativeToken.coin.uid, nativeCoinCode),
                formattedBalance
            ),
            formattedBalance = formattedBalance
        )
    }

    private fun blockchainName(type: BlockchainType): String =
        marketKit.blockchain(type.uid)?.name ?: type.uid

    // Native ETH of L2 networks is the same coin as Ethereum's ETH, which cannot pay the L2 fee.
    private fun otherNetworkCoinHint(nativeCoinUid: String, nativeCoinCode: String): String {
        if (nativeCoinUid != ETHEREUM_COIN_UID || wallet.token.blockchainType == BlockchainType.Ethereum) {
            return ""
        }
        return Translator.getString(
            Res.string.token_balance_need_native_coin_other_network_hint,
            nativeCoinCode,
            blockchainName(BlockchainType.Ethereum)
        )
    }

    fun dismissNetworkFeeWarning() {
        networkSettings.dismissNetworkFeeWarning(wallet.token.blockchainType.uid)
        networkFeeWarningDismissed = true
        networkFeeWarning = null
        emitState()
    }

    private fun hasReachedSyncedState(): Boolean {
        val item = balanceService.balanceItem ?: return hasReachedSynced
        if (item.state is AdapterState.Synced) {
            hasReachedSynced = true
        }
        return hasReachedSynced
    }

    private fun isShowShieldFunds(): Boolean {
        val item = balanceService.balanceItem ?: return hasReachedSynced
        if (!hasShieldableFunds(item.balanceData.available)) return false
        if (!canShield(item.wallet.account)) return false

        return hasReachedSyncedState()
    }

    // Post-quantum coins are worth shielding only after their per-coin fee, which only the SDK knows.
    private fun hasShieldableFunds(available: BigDecimal): Boolean {
        return when ((wallet.token.type as? TokenType.AddressSpecTyped)?.type) {
            TokenType.AddressSpecType.Transparent -> available > ZcashAdapter.MINERS_FEE
            TokenType.AddressSpecType.PostQuantum ->
                adapterManager.getAdapterForWallet<ZcashAdapter>(wallet)?.postQuantumShieldable == true
            else -> false
        }
    }

    /** Shielding spends into this account's own shielded receiver, so it needs both to exist. */
    private fun canShield(account: Account): Boolean = !account.isWatchAccount &&
            account.type.zcashAddressSpecs().any { it != TokenType.AddressSpecType.Transparent }

    private fun zcashMigrationRequiredAmount(): String? {
        // The typed lookup is an unchecked cast, so it must not be reached for other blockchains.
        if (wallet.token.blockchainType != BlockchainType.Zcash) return null
        // Same prerequisite as the offer on the balance screen: migrating costs a fee and moves
        // the whole pool, so it must not be reachable before the account can be recovered.
        if (!wallet.account.isBackedUpOrNotRequired()) return null

        return adapterManager.getAdapterForWallet<ZcashAdapter>(wallet)
            ?.ironwoodMigrationRequiredBalance
            ?.let { numberFormatter.formatCoinShort(it, wallet.coin.code, wallet.decimal) }
    }

    // Scanning or paused, an empty list is not the final "no results".
    private fun isFinalSearchEmptyResult(): Boolean = appliedSearchQuery.isNotEmpty() &&
        searchScanState != SearchScanState.Scanning &&
        searchScanState !is SearchScanState.Paused &&
        transactions?.values?.flatten().isNullOrEmpty()

    private suspend fun updateTransactions(items: List<TransactionItem>, scanState: SearchScanState) {
        if (scanState.showsOnlySpinner(appliedSearchQuery, transactions)) {
            transactions = emptyMap()
            searchScanState = SearchScanState.Scanning
            emitState()
            return
        }
        searchScanState = scanState.forQuery(appliedSearchQuery)

        // Skip the initial empty emission from transactionRecordRepository.set() while
        // still syncing. Once syncing finishes, allow empty items through so coins with
        // zero transactions show "no transactions" instead of "wait for sync" forever.
        if (items.isEmpty() && transactions == null && syncing) return

        // Filter swaps out before the privacy truncation, so the "last N" limit counts only
        // visible transfers - otherwise the newest swaps would consume the quota and hide real ones.
        val visibleViewItems = items
            .distinctBy { it.record.uid }
            .map { item ->
                val matchedSwap = swapStatusMap[item.record.uid]
                transactionViewItem2Factory.convertToViewItemCached(
                    transactionItem = item,
                    walletUid = wallet.tokenQueryId,
                    matchedSwap = matchedSwap
                )
            }
            .filter { it.isVisibleFor(selectedTransactionType) }
            .map { amlStatusManager.applyStatus(it) }

        val hiddenState = transactionHiddenManager.transactionHiddenFlow.value
        transactions = if (hiddenState.transactionHidden) {
            when (hiddenState.transactionDisplayLevel) {
                TransactionDisplayLevel.NOTHING -> emptyList()
                TransactionDisplayLevel.LAST_1_TRANSACTION -> visibleViewItems.take(1)
                TransactionDisplayLevel.LAST_2_TRANSACTIONS -> visibleViewItems.take(2)
                TransactionDisplayLevel.LAST_4_TRANSACTIONS -> visibleViewItems.take(4)
            }.also { hasHiddenTransactions = visibleViewItems.size != it.size }
        } else {
            visibleViewItems.also { hasHiddenTransactions = false }
        }.groupBy { it.formattedDate }

        // Only a non-search load reflects the real wallet history; a search filters the list and
        // must not flip the AML promo banner (see walletHasTransactions).
        if (appliedSearchQuery.isEmpty()) {
            walletHasTransactions = transactions?.values?.flatten()?.isNotEmpty() == true
            // A page whose transfers are all swaps filters to nothing; with no visible row the list
            // can't reach its bottom to page further, so request the next page until a visible row
            // appears or the source is exhausted (loadNext is a no-op once exhausted).
            requestNextPageIfAllFilteredOut(items.size, visibleViewItems.size, transactionsService::loadNext)
        }

        emitState()
    }

    private fun updateBalanceViewItem(balanceItem: BalanceItem, isSwappable: Boolean) {
        val balanceViewItem = balanceViewItemFactory.viewItem(
            item = balanceItem,
            currency = balanceService.baseCurrency,
            hideBalance = balanceHiddenManager.isWalletBalanceHidden(wallet.tokenQueryId),
            watchAccount = wallet.account.isWatchAccount,
            balanceViewType = BalanceViewType.CoinThenFiat,
            isSwappable = isSwappable,
            displayDiffOptionType = priceManager.displayDiffOptionType,
        )

        this.balanceViewItem = if (balanceViewItem.inSats) balanceViewItem else balanceViewItem.copy(
            primaryValue = balanceViewItem.primaryValue.copy(
                value = balanceViewItem.primaryValue.value + " " + balanceViewItem.wallet.coin.code
            )
        )

        totalBalance.setTotalServiceItems(
            listOf(
                TotalService.BalanceItem(
                    value = balanceItem.balanceData.total,
                    coinPrice = balanceItem.coinPrice,
                    isValuePending = false
                )
            )
        )

        updateSecondaryValue()
        emitState()
    }

    @Throws(BackupRequiredError::class, IllegalStateException::class)
    fun getWalletForReceive(): Wallet {
        val account =
            accountManager.activeAccount ?: throw IllegalStateException("Active account is not set")
        when {
            account.isBackedUpOrNotRequired() -> return wallet
            else -> throw BackupRequiredError(account, wallet.coin.name)
        }
    }

    fun onBottomReached() {
        transactionsService.loadNext()
    }

    fun searchFurther() = transactionsService.searchFurther()

    fun willShow(viewItem: TransactionViewItem) {
        transactionsService.fetchRateIfNeeded(viewItem.uid)
        fetchAmlStatusIfNeeded(viewItem.uid)
    }

    private fun fetchAmlStatusIfNeeded(uid: String) {
        val transactionItem = transactionsService.getTransactionItem(uid) ?: return
        amlStatusManager.fetchStatusIfNeeded(uid, transactionItem.record)
    }

    private fun updateTransactionAmlStatus(uid: String, status: AmlStatus?) {
        transactions?.let {
            transactions = it.withUpdatedAmlStatus(uid, status)
            emitState()
        }
    }

    fun getTransactionItem(viewItem: TransactionViewItem) =
        transactionsService.getTransactionItem(viewItem.uid)?.copy(
            transactionStatusUrl = viewItem.transactionStatusUrl,
            changeNowTransactionId = viewItem.changeNowTransactionId,
            walletUid = wallet.tokenQueryId
        )

    fun toggleBalanceVisibility() {
        balanceHiddenManager.toggleWalletBalanceHidden(wallet.tokenQueryId)
    }

    fun toggleTotalType() {
        val currentSecondaryToken = totalBalance.stateFlow.value as? TotalService.State.Visible
        if (showCurrencyAsSecondary) {
            showCurrencyAsSecondary = false
            if (currentSecondaryToken?.coinValue?.coin?.uid == wallet.coin.uid) {
                totalBalance.toggleTotalType()
            } else {
                updateSecondaryValue()
            }
            return
        } else if (currentSecondaryToken?.coinValue?.coin?.uid == BlockchainType.Bitcoin.uid) {
            showCurrencyAsSecondary = true
            updateSecondaryValue()
        }
        totalBalance.toggleTotalType()
    }

    fun toggleFavorite() {
        val coinUid = wallet.coin.uid
        viewModelScope.launch {
            if (isFavorite) {
                marketFavoritesManager.remove(coinUid)
            } else {
                marketFavoritesManager.add(coinUid)
            }
        }
    }

    fun getSyncErrorDetails(viewItem: BalanceViewItem): BalanceViewModel.SyncError = when {
        connectivityManager.isConnected.value -> BalanceViewModel.SyncError.Dialog(
            viewItem.wallet,
            viewItem.errorMessage,
            viewItem.syncErrorBlockedByProvider,
            viewItem.syncErrorFromDevice,
            viewItem.syncErrorPrivateLookup,
        )

        else -> BalanceViewModel.SyncError.NetworkNotAvailable()
    }

    /** A post-quantum wallet pays a fee per coin, so the user confirms the quote; Transparent shields in one tap. */
    fun onShieldClick() {
        if (!isPostQuantumWallet) {
            shield(quote = null)
            return
        }
        if (sendResult.isInFlightOrSent || shieldingQuote != null || shieldingQuoteJob?.isActive == true) return
        shieldingQuoteJob = viewModelScope.launch {
            try {
                val zcashAdapter = requireZcashAdapter()
                shieldingQuote = zcashAdapter.shieldingQuote(zcashAdapter.shieldingTarget())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.getScopedUnique().warningSanitized("quote failed", e)
                showShieldingOutcome(SendResult.Failed(zcashSendCaution(e)))
            }
        }
    }

    fun confirmShielding() {
        val quote = shieldingQuote ?: return
        shieldingQuote = null
        shield(quote)
    }

    fun dismissShielding() {
        shieldingQuote = null
    }

    /** Broadcasts the confirmed [quote], or without one resolves the target and shields it at once. */
    private fun shield(quote: ZcashAdapter.ShieldingQuote?) {
        if (sendResult.isInFlightOrSent) return
        val logger = logger.getScopedUnique()
        sendResult = SendResult.Sending
        viewModelScope.launch {
            val outcome = try {
                val zcashAdapter = requireZcashAdapter()
                val target = quote?.target ?: zcashAdapter.shieldingTarget()
                val draft = adapterManager.zcashPendingDraft(
                    wallet = wallet,
                    amount = target.amount.convertZatoshiToZec(),
                    // The recipient pays out of the shielded amount, so nothing is charged on top.
                    fee = null,
                    toAddress = target.address,
                )
                val txHash = pendingRegistrar.broadcasting(draft) {
                    if (quote != null) zcashAdapter.shield(quote) else zcashAdapter.proposeShielding(target)
                }
                SendResult.Sent(txHash)
            } catch (e: Throwable) {
                logger.warningSanitized("failed", e)
                SendResult.Failed(zcashSendCaution(e))
            }
            showShieldingOutcome(outcome)
        }
    }

    private suspend fun showShieldingOutcome(outcome: SendResult) {
        sendResult = outcome
        delay(1000)
        // A retry started after a failure owns sendResult now; do not reopen it.
        if (sendResult === outcome) sendResult = null
    }

    private fun requireZcashAdapter(): ZcashAdapter =
        adapterManager.getAdapterForWallet<ZcashAdapter>(wallet) ?: error("Zcash adapter is unavailable")

    private fun ZcashAdapter.ShieldingQuote.toConfirmation(): ShieldingConfirmation {
        fun format(zatoshi: Long) =
            numberFormatter.formatCoinNotRounded(zatoshi.convertZatoshiToZec(), wallet.coin.code, wallet.decimal)
        return ShieldingConfirmation(
            amount = format(target.amount),
            coins = coins,
            fee = format(fee),
            receives = format(target.amount - fee),
        )
    }

    /** A failed read releases the spinner: the screen shows the retry banner, not an endless wait. */
    private fun isSyncing(syncing: Boolean, recordsLoaded: Boolean, recordsLoadFailed: Boolean) =
        syncing || (!recordsLoaded && !recordsLoadFailed)

    fun refresh() = viewModelScope.launch {
        refreshing = true
        balanceService.refreshRates()

        if (transactionsLoadFailed) {
            transactionsService.reload()
        }
        adapterManager.refreshByWallet(wallet)
        delay(1000) // to show refresh indicator because `refreshByWallet` works asynchronously
        refreshing = false
    }

    fun onResume() {
        if (!isStakingCoin) return
        viewModelScope.launch {
            val address = stakingAddress
                ?: adapterManager.getReceiveAdapterForWallet(wallet)?.receiveAddress
                ?: return@launch
            stakingAddress = address
            val balance = adapterManager.getBalanceAdapterForWallet(wallet)
                ?.balanceData?.available
            stackingManager.loadInvestmentData(wallet, address, balance)
        }
    }

    override fun onCleared() {
        super.onCleared()
        balanceService.clear()
        transactionsService.clear()
        totalBalance.stop()
    }

    fun onAddressSearchMoreChange(text: String) {
        addressSearchMore = text.filter(Char::isDigit).take(ADDRESS_SEARCH_MORE_DIGITS)
        publishAddressSearch()
    }

    fun startAddressSearch() {
        val more = addressSearchMoreOrNull() ?: return
        viewModelScope.launch {
            addressSearch().start(wallet.account.id, more)
            wakeSyncScheduler()
        }
    }

    fun checkAllAddressesAgain() {
        viewModelScope.launch {
            addressSearch().checkAllAgain(wallet.account.id)
            wakeSyncScheduler()
        }
    }

    fun stopAddressSearch() {
        viewModelScope.launch { addressSearch().stop(wallet.account.id) }
    }

    private fun addressSearch(): ZcashAddressSearch = getKoinInstance()

    // Otherwise the first chunk waits out the scheduler's idle poll.
    private fun wakeSyncScheduler() = getKoinInstance<ZcashSyncScheduler>().wakeUp()

    private fun observeAddressSearch() {
        viewModelScope.launch {
            addressSearch().state(wallet.account.id).collect {
                addressSearchState = it
                publishAddressSearch()
            }
        }
    }

    private fun addressSearchMoreOrNull(): Int? =
        addressSearchMore.toIntOrNull()?.takeIf { it in 1..ZcashAddressSearch.MAX_MORE }

    private fun publishAddressSearch() {
        addressSearchUiState = addressSearchState?.let { state ->
            val more = addressSearchMoreOrNull()
            val total = more?.let { state.checkedThrough + it }
            val target = state.target ?: state.checkedThrough
            ZcashAddressSearchUiState(
                running = state.running,
                checked = state.checkedThrough,
                checkedText = formatCount(state.checkedThrough),
                checkedDate = state.checkedAt?.let { DateHelper.formatDate(Date(it), "dd.MM") },
                targetText = formatCount(target),
                percent = if (target > 0) (state.checkedThrough * 100.0 / target).roundToInt() else 0,
                foundText = formatCount(state.found),
                moreText = addressSearchMore,
                total = total,
                totalText = total?.let(::formatCount),
                longSearchMinutes = more?.let(ZcashAddressSearch::longSearchMinutes),
            )
        }
    }

    private fun formatCount(value: Int): String = numberFormatter.format(value.toBigDecimal(), 0, 0)

    fun setAmlCheckEnabled(enabled: Boolean) {
        amlStatusManager.setEnabled(enabled)
    }

    fun setDisplayPricePeriod(period: DisplayPricePeriod) {
        balanceSettings.displayDiffPricePeriod = period
    }

    fun setDisplayDiffOptionType(type: DisplayDiffOptionType) {
        balanceSettings.displayDiffOptionType = type
    }

    fun setRoundingAmount(enabled: Boolean) {
        balanceSettings.isRoundingAmountMainPage = enabled
        isRoundingAmount = enabled
        emitState()
    }

    fun setTransactionFiltersEnabled(enabled: Boolean) {
        transactionSettings.transactionFiltersEnabled = enabled
        transactionFiltersEnabled = enabled
        // Reset to All when turning off so the user isn't stuck on a filtered list with no tabs.
        if (!enabled && selectedTransactionType != FilterTransactionType.All) {
            setTransactionType(FilterTransactionType.All)
        } else {
            emitState()
        }
    }

    fun setTransactionType(type: FilterTransactionType) {
        if (type == selectedTransactionType) return
        selectedTransactionType = type
        // Open a loading window for the switch: keep transactions null and syncing true so the
        // screen shows "please wait" instead of flashing "no transactions". The updateTransactions
        // guard relies on syncing, and the syncing-finished hook relies on transactions == null,
        // until the new filter's first batch arrives.
        transactions = null
        syncing = true
        // A non-search filter switch hides the promo during its loading window, exactly as before;
        // updateTransactions recomputes walletHasTransactions once the new filter's list arrives.
        if (appliedSearchQuery.isEmpty()) {
            walletHasTransactions = false
        }
        transactionsService.setTransactionType(type)
        calendarController.onSelectionChanged()
        emitState()
    }

    fun dismissAmlPromo() {
        premiumSettings.setAmlCheckShowAlert(false)
        amlPromoAlertEnabled = false
        emitState()
    }

    private fun isCurrentWalletActive(wallets: List<Wallet>): Boolean =
        wallets.any { it.account.id == wallet.account.id && it.tokenQueryId == wallet.tokenQueryId }

    fun setIncludedInTotalBalance(included: Boolean) {
        val requestId = ++excludeUpdateRequestId
        if (!isCurrentWalletActive(walletManager.activeWallets)) {
            completedExcludeRequestId = requestId
            restorePersistedExclusionIfCurrent(requestId)
            return
        }

        val targetExcluded = !included
        excludedFromTotal = targetExcluded
        emitState()
        excludeWriteRequests.trySend(ExcludeWriteRequest(requestId, targetExcluded))
    }

    private suspend fun persistExclusion(request: ExcludeWriteRequest) {
        var failed = false
        try {
            val persisted = excludedFromTotalWalletStorage.setExcluded(
                wallet.account.id,
                wallet.tokenQueryId,
                excluded = request.targetExcluded,
            )
            failed = !persisted
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.withTag("TokenBalanceViewModel").w(e) { "Failed to update excluded-from-total flag" }
            failed = true
        } finally {
            completedExcludeRequestId = maxOf(completedExcludeRequestId, request.requestId)
        }
        if (failed) restorePersistedExclusionIfCurrent(request.requestId)
    }

    private fun restorePersistedExclusionIfCurrent(requestId: Long) {
        if (requestId != excludeUpdateRequestId) return
        excludedFromTotal = persistedExcludedFromTotal
        emitState()
    }

    private data class ExcludeWriteRequest(
        val requestId: Long,
        val targetExcluded: Boolean,
    )
}

/** Enough for [ZcashAddressSearch.MAX_MORE]. */
private const val ADDRESS_SEARCH_MORE_DIGITS = 6
private const val ETHEREUM_COIN_UID = "ethereum"

data class ShieldingConfirmation(val amount: String, val coins: Int, val fee: String, val receives: String)
