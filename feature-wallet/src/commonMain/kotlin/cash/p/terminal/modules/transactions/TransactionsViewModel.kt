package cash.p.terminal.modules.transactions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.core.storage.toRecordUidMap
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.core.usecase.SyncPendingMultiSwapUseCase
import cash.p.terminal.core.usecase.UpdateSwapProviderTransactionsStatusUseCase
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.entities.toStatusUrl
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.premium.domain.PremiumSettings
import cash.p.terminal.wallet.amount.BitcoinUnit
import io.horizontalsystems.core.Translator
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.core.helpers.DateHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import java.util.Date
import java.util.concurrent.atomic.AtomicLong
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Timestamp_Today
import cash.p.terminal.resources.Timestamp_Yesterday
import cash.p.terminal.resources.Transactions_All
import cash.p.terminal.resources.Transactions_Approvals
import cash.p.terminal.resources.Transactions_Incoming
import cash.p.terminal.resources.Transactions_Outgoing
import cash.p.terminal.resources.Transactions_Swaps
import cash.p.terminal.resources.aml_high_risk
import cash.p.terminal.resources.aml_low_risk
import cash.p.terminal.resources.aml_medium_risk
import cash.p.terminal.resources.aml_unknown
import cash.p.terminal.resources.logo_chain_arbitrum_one_trx_24
import cash.p.terminal.resources.logo_chain_avalanche_trx_24
import cash.p.terminal.resources.logo_chain_base_trx_24
import cash.p.terminal.resources.logo_chain_bsc_trx_24
import cash.p.terminal.resources.logo_chain_ethereum_trx_24
import cash.p.terminal.resources.logo_chain_fantom_trx_32
import cash.p.terminal.resources.logo_chain_gnosis_trx_32
import cash.p.terminal.resources.logo_chain_optimism_trx_24
import cash.p.terminal.resources.logo_chain_polygon_trx_24
import cash.p.terminal.resources.logo_chain_robinhood_trx_32
import cash.p.terminal.resources.logo_chain_stellar_trx_32
import cash.p.terminal.resources.logo_chain_ton_trx_32
import cash.p.terminal.resources.logo_chain_tron_trx_32
import cash.p.terminal.resources.logo_chain_zksync_trx_32

class TransactionsViewModel(
    private val service: TransactionsService,
    private val transactionViewItem2Factory: TransactionViewItemFactory,
    private val balanceHiddenManager: BalanceHiddenManager,
    private val transactionAdapterManager: TransactionAdapterManager,
    private val walletManager: IWalletManager,
    private val transactionFilterService: TransactionFilterService,
    private val transactionHiddenManager: TransactionHiddenManager,
    private val premiumSettings: PremiumSettings,
    private val amlStatusManager: AmlStatusManager,
    private val adapterManager: IAdapterManager,
    private val swapProviderTransactionsStorage: SwapProviderTransactionsStorage,
    private val contactsRepository: ContactsRepository,
    private val numberFormatter: IAppNumberFormatter,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModelUiState<TransactionsUiState>(), TransactionSearchController.Host, TransactionCalendarController.Host {

    private val poisonAddressManager: PoisonAddressManager = getKoinInstance()
    private val addressLabelManager: AddressLabelManager = getKoinInstance()
    private val accountManager: IAccountManager = getKoinInstance()

    var tmpItemToShow: TransactionItem? = null

    val filterResetEnabled = MutableStateFlow(false)
    val filterTokensFlow = MutableStateFlow<List<Filter<FilterToken?>>?>(null)
    val filterTypesFlow = MutableStateFlow<List<Filter<FilterTransactionType>>?>(null)
    val filterBlockchainsFlow = MutableStateFlow<List<Filter<Blockchain?>>?>(null)
    val filterContactFlow = MutableStateFlow<Contact?>(null)
    val filterHideSuspiciousTx = MutableStateFlow<Boolean?>(null)

    private var transactionListId: String? = null
    private var transactionListBaseId: String? = null
    private var transactions: Map<String, List<TransactionViewItem>>? = null
    private var viewState: ViewState = ViewState.Loading
    private var syncing = service.syncingFlow.value
    private var hasHiddenTransactions: Boolean = false
    private var historyExhausted = false

    @Volatile
    private var filterVersion = 0

    @Volatile
    private var accountVersion = 0

    @Volatile
    private var currentAccountId: String? = null

    @Volatile
    private var hasActiveAccountFromManager = false

    @Volatile
    private var cachedConvertedItems: List<TransactionViewItem> = emptyList()

    @Volatile
    private var awaitingAdaptersAfterSwitch = false
    private var currentFilterType: FilterTransactionType = FilterTransactionType.All
    private var currentTransactionWallets: List<TransactionWallet> = emptyList()
    private var currentTransactionWallet: TransactionWallet? = null
    private var currentBlockchain: Blockchain? = null
    private var currentContact: Contact? = null
    private var appliedSearchQuery = ""
    private var searchScanState: SearchScanState = SearchScanState.Idle
    private var amlPromoAlertEnabled = premiumSettings.getAmlCheckShowAlert()

    private val searchController = TransactionSearchController(viewModelScope, this)
    private val calendarController = TransactionCalendarController(viewModelScope, this)

    // Maps transaction record UID to SwapProviderTransaction for reactive updates
    private val swapStatusMap = MutableStateFlow(emptyMap<String, SwapProviderTransaction>())
    private val reprocessTrigger = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private var swapObservationJob: Job? = null
    private var statusCheckerJob: Job? = null
    private val syncPendingMultiSwapUseCase: SyncPendingMultiSwapUseCase = getKoinInstance()
    private val updateSwapProviderTransactionsStatusUseCase: UpdateSwapProviderTransactionsStatusUseCase =
        getKoinInstance()

    val balanceHidden: Boolean
        get() = balanceHiddenManager.balanceHidden

    fun toggleBalanceHidden() = balanceHiddenManager.toggleBalanceHidden()

    fun toggleTransactionInfoHidden(transactionId: String) =
        balanceHiddenManager.toggleTransactionInfoHidden(transactionId)

    fun refreshTransactionDisplaySettings() {
        if (transactionViewItem2Factory.hasStaleDisplaySettings()) {
            viewModelScope.launch {
                withContext(dispatcherProvider.default) {
                    transactionViewItem2Factory.updateCache()
                }
                reprocessTrigger.tryEmit(Unit)
            }
        }
    }

    private var refreshViewItemsJob: Job? = null

    val bitcoinUnitFlow: StateFlow<BitcoinUnit>
        get() = transactionViewItem2Factory.bitcoinUnitFlow

    init {
        viewModelScope.launch {
            service.start()
        }

        viewModelScope.launch {
            transactionAdapterManager.adaptersReadyFlow.collect {
                withContext(dispatcherProvider.io) {
                    handleUpdatedWallets(walletManager.activeWallets)
                }
                // Don't clear awaitingAdaptersAfterSwitch here — partial batches from
                // AdapterManager would trigger service.set() → clear items → unguarded
                // empty flash. The flag is cleared when first non-empty data arrives
                // (handleUpdatedItems) or when initializationFlow signals all adapters
                // are ready (fallback for genuinely empty accounts).
                reprocessTrigger.tryEmit(Unit)
            }
        }

        viewModelScope.launch {
            transactionAdapterManager.initializationFlow.collect { initialized ->
                if (initialized && awaitingAdaptersAfterSwitch) {
                    awaitingAdaptersAfterSwitch = false
                    reprocessTrigger.tryEmit(Unit)
                }
            }
        }

        viewModelScope.launch {
            accountManager.activeAccountStateFlow.collect { state ->
                if (state is ActiveAccountState.ActiveAccount) {
                    hasActiveAccountFromManager = true
                    handleAccountSwitch(state.account?.id)
                }
            }
        }

        viewModelScope.launch {
            walletManager.activeWalletsFlow.collect { wallets ->
                if (hasActiveAccountFromManager) return@collect
                val newAccountId = wallets.firstOrNull()?.account?.id
                if (newAccountId != null) {
                    handleAccountSwitch(newAccountId)
                }
            }
        }

        viewModelScope.launch {
            transactionFilterService.stateFlow.collect { state ->
                val transactionWallets = state.filterTokens.map { filterToken ->
                    filterToken?.let {
                        TransactionWallet(it.token, it.source, it.token.badge)
                    }
                }
                val selectedTransactionWallet = state.selectedToken?.let {
                    TransactionWallet(it.token, it.source, it.token.badge)
                }
                currentTransactionWallets = transactionWallets.filterNotNull()
                currentTransactionWallet = selectedTransactionWallet
                currentFilterType = state.selectedTransactionType
                currentBlockchain = state.selectedBlockchain
                currentContact = state.contact

                val accountId = walletManager.activeWallets.firstOrNull()?.account?.id.orEmpty()
                val newTransactionListBaseId = accountId +
                        (selectedTransactionWallet?.hashCode() ?: 0).toString() +
                        state.selectedTransactionType.name +
                        state.selectedBlockchain?.uid

                resetTransactionListIfNeeded(newTransactionListBaseId)

                setServiceSelection()
                calendarController.onSelectionChanged()

                filterResetEnabled.value = state.resetEnabled

                val types = state.transactionTypes
                val selectedType = state.selectedTransactionType
                val filterTypes = types.map { Filter(it, it == selectedType) }
                filterTypesFlow.value = filterTypes

                val blockchains = state.blockchains
                val selectedBlockchain = state.selectedBlockchain
                val filterBlockchains = blockchains.map { Filter(it, it == selectedBlockchain) }
                filterBlockchainsFlow.value = filterBlockchains

                val filterCoins = state.filterTokens.map {
                    Filter(it, it == state.selectedToken)
                }
                filterTokensFlow.value = filterCoins

                filterContactFlow.value = state.contact

                if (filterHideSuspiciousTx.value != state.hideSuspiciousTx) {
                    service.reload()
                }
                filterHideSuspiciousTx.value = state.hideSuspiciousTx

                // Observe swap transactions for selected token
                observeSwapsForToken(state.selectedToken)
            }
        }

        viewModelScope.launch {
            service.syncingFlow.collect {
                syncing = it
                emitState()
            }
        }

        viewModelScope.launch {
            service.historyExhaustedFlow.collect {
                historyExhausted = it
                emitState()
            }
        }

        viewModelScope.launch {
            combine(
                service.transactionItemsFlow,
                swapStatusMap,
                reprocessTrigger.onStart { emit(Unit) },
                service.searchScanStateFlow,
            ) { items, _, _, scanState -> items to scanState }
                .collect { (items, scanState) ->
                    val distinct = items.distinctBy { it.record.uid }
                    handleUpdatedItems(distinct, scanState)
                }
        }

        viewModelScope.launch {
            balanceHiddenManager.balanceHiddenFlow.collect {
                withContext(dispatcherProvider.default) {
                    transactionViewItem2Factory.updateBalanceHidden()
                }
                reprocessTrigger.tryEmit(Unit)
            }
        }

        viewModelScope.launch {
            transactionViewItem2Factory.smartMiddleEnabledFlow.drop(1).collect {
                withContext(dispatcherProvider.default) {
                    transactionViewItem2Factory.updateSmartMiddle()
                }
                reprocessTrigger.tryEmit(Unit)
            }
        }

        viewModelScope.launch {
            bitcoinUnitFlow.drop(1).collect {
                reprocessTrigger.tryEmit(Unit)
            }
        }

        viewModelScope.launch {
            balanceHiddenManager.anyTransactionVisibilityChangedFlow.collect {
                reprocessTrigger.tryEmit(Unit)
            }
        }

        viewModelScope.launch {
            addressMetadataChangesFlow(
                contactsFlow = contactsRepository.contactsFlow,
                poisonAddressesChangedFlow = poisonAddressManager.poisonDbChangedFlow,
                labelsChangedFlow = addressLabelManager.labelsChangedFlow,
            ).collect {
                transactionViewItem2Factory.clearCache()
                reprocessTrigger.tryEmit(Unit)
            }
        }

        viewModelScope.launch {
            transactionHiddenManager.transactionHiddenFlow.collectLatest {
                if (cachedConvertedItems.isNotEmpty()) {
                    applyHiddenFilter()
                }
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
    }

    private fun resetTransactionListIfNeeded(baseId: String?) {
        val newTransactionListId = transactionListId(baseId)
        if (transactionListBaseId == baseId && transactionListId == newTransactionListId) {
            return
        }

        transactionListBaseId = baseId
        transactionListId = newTransactionListId
        filterVersion++
        cachedConvertedItems = emptyList()
        searchScanState = SearchScanState.Scanning.forQuery(appliedSearchQuery)
        viewState = if (appliedSearchQuery.isEmpty()) ViewState.Loading else ViewState.Success
        transactions = if (appliedSearchQuery.isEmpty()) null else emptyMap()
        emitState()
    }

    private fun transactionListId(baseId: String?): String? {
        return baseId?.let { "$it|search=$appliedSearchQuery|period=${calendarController.period}" }
    }

    override fun onSearchStateChanged() = emitState()

    override suspend fun applySearchQuery(query: String) {
        if (appliedSearchQuery == query) return

        appliedSearchQuery = query
        resetTransactionListIfNeeded(transactionListBaseId)
        setServiceSelection()
    }

    override fun onCalendarStateChanged() = emitState()

    override suspend fun applyPeriod(period: TransactionPeriod?) {
        resetTransactionListIfNeeded(transactionListBaseId)
        setServiceSelection()
    }

    override suspend fun oldestTimestamp(): Long? = service.oldestTimestamp()

    // Reads the selection inside the IO block, so the last of concurrent calls applies the latest one.
    private suspend fun setServiceSelection() = withContext(dispatcherProvider.io) {
        service.set(
            transactionWallets = currentTransactionWallets,
            transactionWallet = currentTransactionWallet,
            filterTransactionType = currentFilterType,
            blockchain = currentBlockchain,
            contact = currentContact,
            searchQuery = appliedSearchQuery.ifBlank { null },
            period = calendarController.period,
        )
    }

    fun showAllTransactions(show: Boolean) = transactionHiddenManager.showAllTransactions(show)

    private fun handleAccountSwitch(newAccountId: String?) {
        val previousAccountId = currentAccountId
        if (newAccountId == previousAccountId) return
        currentAccountId = newAccountId
        if (previousAccountId == null) return

        refreshViewItemsJob?.cancel()
        accountVersion++
        filterVersion++
        cachedConvertedItems = emptyList()
        searchScanState = SearchScanState.Idle
        transactionListBaseId = null
        service.cancelPendingLoads()
        if (newAccountId == null ||
            (walletManager.activeWallets.isEmpty() && transactionAdapterManager.initializationFlow.value)
        ) {
            awaitingAdaptersAfterSwitch = false
            transactions = emptyMap()
            viewState = ViewState.Success
        } else {
            viewState = ViewState.Loading
            transactions = null
            awaitingAdaptersAfterSwitch = true
        }
        emitState()
    }

    private fun handleUpdatedItems(items: List<TransactionItem>, scanState: SearchScanState) {
        val activeId = currentAccountId
        val scopedItems = if (activeId == null) {
            items
        } else {
            items.filter { item ->
                val itemAccountId = item.record.source.account.id
                itemAccountId.isEmpty() || itemAccountId == activeId
            }
        }
        // During account switch, skip empty emissions to prevent Loading → Success(empty) flash.
        // Both cancelPendingLoads and service.set() (triggered by each adapter batch) clear
        // service items, producing empty emissions. The flag stays true until either:
        // - first non-empty data arrives (below), or
        // - initializationFlow signals all adapters ready (fallback for empty accounts)
        // This guard precedes the scan short-circuit: it handles non-search account switches
        // (empty emissions at scanState=Idle, where the short-circuit doesn't apply).
        if (scopedItems.isEmpty() && awaitingAdaptersAfterSwitch) {
            return
        }
        if (scopedItems.isNotEmpty() && awaitingAdaptersAfterSwitch) {
            awaitingAdaptersAfterSwitch = false
        }

        if (scanState.showsOnlySpinner(appliedSearchQuery, transactions)) {
            refreshViewItemsJob?.cancel()
            cachedConvertedItems = emptyList()
            transactions = emptyMap()
            searchScanState = SearchScanState.Scanning
            viewState = ViewState.Success
            emitState()
            return
        }

        refreshViewItemsJob?.cancel()
        refreshViewItemsJob = viewModelScope.launch(dispatcherProvider.default) {
            val capturedVersion = accountVersion
            val capturedFilterVersion = filterVersion

            val allViewItems = scopedItems.map { item ->
                ensureActive()
                val matchedSwap = swapStatusMap.value[item.record.uid]
                transactionViewItem2Factory.convertToViewItemCached(
                    transactionItem = item,
                    matchedSwap = matchedSwap
                ).let { viewItem -> amlStatusManager.applyStatus(viewItem) }
            }.filter { it.isVisibleFor(currentFilterType) }

            ensureActive()

            // Discard if account or filter changed during async conversion
            if (capturedVersion == accountVersion && capturedFilterVersion == filterVersion) {
                cachedConvertedItems = allViewItems
                applyHiddenFilter(scanState)
                // A page whose transfers are all swaps filters to nothing; with no visible row the
                // list can't reach its bottom to page further, so request the next page until a
                // visible row appears or the source is exhausted (loadNext is a no-op once exhausted).
                if (appliedSearchQuery.isEmpty()) {
                    requestNextPageIfAllFilteredOut(scopedItems.size, allViewItems.size, service::loadNext)
                }
            }
        }
    }

    private fun applyHiddenFilter(scanState: SearchScanState? = null) {
        val allViewItems = cachedConvertedItems
        val hiddenState = transactionHiddenManager.transactionHiddenFlow.value
        val filtered = if (hiddenState.transactionHidden) {
            when (hiddenState.transactionDisplayLevel) {
                TransactionDisplayLevel.NOTHING -> emptyList()
                TransactionDisplayLevel.LAST_1_TRANSACTION -> allViewItems.take(1)
                TransactionDisplayLevel.LAST_2_TRANSACTIONS -> allViewItems.take(2)
                TransactionDisplayLevel.LAST_4_TRANSACTIONS -> allViewItems.take(4)
            }.also { hasHiddenTransactions = allViewItems.size != it.size }
        } else {
            allViewItems.also { hasHiddenTransactions = false }
        }

        transactions = filtered.groupBy { it.formattedDate }
        if (scanState != null) {
            searchScanState = scanState.forQuery(appliedSearchQuery)
        }
        viewState = ViewState.Success
        emitState()
    }

    private fun observeSwapsForToken(filterToken: FilterToken?) {
        swapObservationJob?.cancel()
        if (filterToken == null) {
            // Observe all swaps when no token is filtered
            swapObservationJob = viewModelScope.launch {
                swapProviderTransactionsStorage.observeAll().collect { swaps ->
                    swapStatusMap.value = swaps.toRecordUidMap()
                }
            }
            return
        }

        val wallet = walletManager.activeWallets.find {
            it.token == filterToken.token
        } ?: return

        val adapter = adapterManager.getReceiveAdapterForWallet(wallet) ?: return

        swapObservationJob = viewModelScope.launch {
            swapProviderTransactionsStorage.observeByToken(
                token = filterToken.token,
                address = adapter.receiveAddress
            ).collect { swaps ->
                swapStatusMap.value = swaps.toRecordUidMap()
            }
        }
    }

    private fun shouldShowAmlPromo(): Boolean {
        val hasTransactions = transactions?.values?.flatten()?.isNotEmpty() == true
        val isValidFilter = currentFilterType == FilterTransactionType.All ||
                currentFilterType == FilterTransactionType.Incoming
        return amlPromoAlertEnabled && hasTransactions && isValidFilter
    }

    override fun createState() = TransactionsUiState(
        transactions = transactions,
        viewState = viewState,
        transactionListId = transactionListId,
        syncing = syncing,
        hasHiddenTransactions = hasHiddenTransactions,
        showAmlPromo = shouldShowAmlPromo(),
        amlCheckEnabled = amlStatusManager.isEnabled,
        balanceHidden = balanceHiddenManager.balanceHidden,
        searchActive = searchController.searchActive,
        searchQuery = searchController.searchQuery,
        searchScanning = searchScanState == SearchScanState.Scanning,
        searchPausedCount = searchScanState.pausedCountText(numberFormatter),
        period = calendarController.uiState(historyExhausted),
        transactionsHidden = transactionHiddenManager.transactionHiddenFlow.value.transactionHidden,
    )

    private suspend fun handleUpdatedWallets(wallets: List<Wallet>) {
        val activeId = currentAccountId
        val scopedWallets = if (activeId == null) wallets else wallets.filter { it.account.id == activeId }
        transactionFilterService.setWallets(scopedWallets)
    }

    fun setFilterTransactionType(filterType: FilterTransactionType) {
        transactionFilterService.setSelectedTransactionType(filterType)
    }

    fun setFilterToken(w: FilterToken?) {
        transactionFilterService.setSelectedToken(w)
    }

    fun onEnterFilterBlockchain(filterBlockchain: Filter<Blockchain?>) {
        transactionFilterService.setSelectedBlockchain(filterBlockchain.item)
    }

    fun onEnterContact(contact: Contact?) {
        transactionFilterService.setContact(contact)
    }

    fun resetFilters() {
        transactionFilterService.reset()
    }

    fun onSearchClick() = searchController.onSearchClick()

    fun onSearchQueryChange(query: String) = searchController.onSearchQueryChange(query)

    fun onSearchClose() = searchController.onSearchClose()

    fun onCalendarClick() = calendarController.onCalendarClick()

    fun onCalendarDismiss() = calendarController.onSheetDismiss()

    fun onPeriodSelect(period: TransactionPeriod) = calendarController.apply(period)

    fun onBackToLatest() = calendarController.clear()

    /** The Transactions tab was left: the period does not outlive it. */
    fun onLeave() = calendarController.onLeave()

    fun onBottomReached() {
        service.loadNext()
    }

    fun searchFurther() = service.searchFurther()

    fun willShow(viewItem: TransactionViewItem) {
        service.fetchRateIfNeeded(viewItem.uid)
        fetchAmlStatusIfNeeded(viewItem.uid)
    }

    private fun fetchAmlStatusIfNeeded(uid: String) {
        val transactionItem = service.getTransactionItem(uid) ?: return
        amlStatusManager.fetchStatusIfNeeded(uid, transactionItem.record)
    }

    private fun updateTransactionAmlStatus(uid: String, status: AmlStatus?) {
        transactions?.let {
            transactions = it.withUpdatedAmlStatus(uid, status)
            emitState()
        }
    }

    fun startStatusChecker() {
        statusCheckerJob?.cancel()
        statusCheckerJob = viewModelScope.launch {
            while (isActive) {
                updateAllUnfinishedSwapStatuses()
                delay(30_000)
            }
        }
    }

    fun stopStatusChecker() {
        statusCheckerJob?.cancel()
    }

    private suspend fun updateAllUnfinishedSwapStatuses() {
        walletManager.activeWallets.firstOrNull()?.account?.id?.let { accountId ->
            updateSwapProviderTransactionsStatusUseCase(accountId)
        }
        syncPendingMultiSwapUseCase()
    }

    override fun onCleared() {
        service.clear()
    }

    fun getTransactionItem(viewItem: TransactionViewItem) =
        service.getTransactionItem(viewItem.uid)?.copy(
            transactionStatusUrl = viewItem.transactionStatusUrl,
            changeNowTransactionId = viewItem.changeNowTransactionId
        )

    suspend fun convertToViewItem(transactionItem: TransactionItem): TransactionViewItem =
        transactionViewItem2Factory.convertToViewItemCached(
            transactionItem = transactionItem,
            walletUid = transactionItem.walletUid,
        )

    suspend fun awaitTransactionItem(recordUid: String, timeoutMs: Long = 5_000): TransactionItem? {
        getTransactionItem(recordUid)?.let { return it }

        return withTimeoutOrNull(timeoutMs) {
            merge(
                service.transactionItemsFlow.map { },
                transactionAdapterManager.adaptersReadyFlow.map { },
            ).first { getTransactionItem(recordUid) != null }
            getTransactionItem(recordUid)
        }
    }

    suspend fun getTransactionItem(recordUid: String): TransactionItem? {
        val item = service.getTransactionItem(recordUid)
            ?: findTransactionRecordInAdapters(recordUid)?.let {
                TransactionItem(
                    record = it,
                    currencyValue = null,
                    lastBlockInfo = null,
                )
            }
            ?: return null

        val swapTx = swapProviderTransactionsStorage.getByOutgoingRecordUid(recordUid)
            ?: swapProviderTransactionsStorage.getByIncomingRecordUid(recordUid)
        return if (swapTx != null) {
            item.copy(
                changeNowTransactionId = swapTx.transactionId,
                transactionStatusUrl = swapTx.toStatusUrl(),
            )
        } else {
            item
        }
    }

    private suspend fun findTransactionRecordInAdapters(recordUid: String): TransactionRecord? {
        for ((_, adapter) in transactionAdapterManager.adaptersReadyFlow.value) {
            val record = tryOrNull {
                adapter.getTransactions(null, null, 100, FilterTransactionType.All, null)
            }?.firstOrNull { it.uid == recordUid }
            if (record != null) return record
        }
        return null
    }

    fun updateFilterHideSuspiciousTx(checked: Boolean) {
        transactionFilterService.updateFilterHideSuspiciousTx(checked)
    }

    fun setAmlCheckEnabled(enabled: Boolean) {
        amlStatusManager.setEnabled(enabled)
    }

    fun dismissAmlPromo() {
        premiumSettings.setAmlCheckShowAlert(false)
        amlPromoAlertEnabled = false
        emitState()
    }

}

data class TransactionItem(
    val record: TransactionRecord,
    val currencyValue: CurrencyValue?,
    val lastBlockInfo: LastBlockInfo?,
    val changeNowTransactionId: String? = null,
    val transactionStatusUrl: Pair<String, String>? = null,
    val walletUid: String? = null,
    val offlineStatus: ColoredValue? = null,
    val cacheVersion: Long = nextVersion(),
) {
    fun withUpdatedListData(
        record: TransactionRecord = this.record,
        currencyValue: CurrencyValue? = this.currencyValue,
        lastBlockInfo: LastBlockInfo? = this.lastBlockInfo,
    ): TransactionItem = copy(
        record = record,
        currencyValue = currencyValue,
        lastBlockInfo = lastBlockInfo,
        cacheVersion = nextVersion(),
    )

    companion object {
        private val cacheVersionCounter = AtomicLong()

        private fun nextVersion(): Long = cacheVersionCounter.incrementAndGet()
    }
}

/** The shown currency value stays valid only while the coin, the amount and the date are the same. */
private fun TransactionRecord.hasSameValueAs(other: TransactionRecord): Boolean =
    mainValue == other.mainValue && timestamp == other.timestamp

internal fun TransactionItem.withRecord(
    record: TransactionRecord,
    rateRepository: TransactionsRateRepository,
): TransactionItem {
    return withUpdatedListData(
        record = record,
        currencyValue = if (record.hasSameValueAs(this.record)) currencyValue else record.currencyValue(rateRepository),
    )
}

/** A page that adds only hidden rows may still correct the shown ones, but never replaces them. */
internal fun List<TransactionItem>.recordsAfter(
    action: SearchPaging.Action,
    records: List<TransactionRecord>,
): List<TransactionRecord> {
    if (action == SearchPaging.Action.Publish) return records
    val newestRecords = records.associateBy { it.uid }
    return map { newestRecords[it.record.uid] ?: it.record }
}

/** Uids of [records] already shown here with another value: their rows never ask for a rate again. */
internal fun List<TransactionItem>.uidsWithChangedValue(records: List<TransactionRecord>): List<String> {
    val shownRecords = associate { it.record.uid to it.record }
    return records.filter { shownRecords[it.uid]?.hasSameValueAs(it) == false }.map { it.uid }
}

@Immutable
data class TransactionAddressSubtitle(
    val rawAddress: String,
    val prefix: String = "",
    val suffix: String = "",
)

@Immutable
data class TransactionViewItem(
    val uid: String,
    val progress: Float?,
    val title: String,
    val subtitle: String,
    val primaryValue: ColoredValue?,
    val secondaryValue: ColoredValue?,
    val date: Date,
    val formattedTime: String,
    val showAmount: Boolean = true,
    val sentToSelf: Boolean = false,
    val doubleSpend: Boolean = false,
    val spam: Boolean = false,
    val locked: Boolean? = null,
    val icon: Icon,
    val isSwap: Boolean = false,
    val changeNowTransactionId: String? = null,
    val transactionStatusUrl: Pair<String, String>? = null,
    val amlStatus: AmlStatus? = null,
    val poisonStatus: PoisonStatus = PoisonStatus.BLOCKCHAIN,
    val addressPoisoningViewMode: AddressPoisoningViewMode = AddressPoisoningViewMode.COMPACT,
    val statusValue: ColoredValue? = null,
    val subtitleAddress: TransactionAddressSubtitle? = null,
    val smartMiddleEnabled: Boolean = true,
    val subtitleHidden: Boolean = false,
    /** Set when the transaction can be sped up from this wallet. */
    val speedUpWallet: Wallet? = null,
) {

    sealed class Icon {
        data class ImageResource(val resourceId: DrawableResource) : Icon()
        data class Regular(
            val url: String?,
            val alternativeUrl: String?,
            val placeholder: DrawableResource?,
            val rectangle: Boolean = false
        ) : Icon()

        data class Double(val back: Regular, val front: Regular) : Icon()
        data object Failed : Icon()
        data class Platform(val iconRes: DrawableResource?) : Icon() {
            companion object {
                fun fromBlockchainType(blockchainType: BlockchainType) = Platform(
                    iconRes = when (blockchainType) {
                        BlockchainType.BinanceSmartChain -> Res.drawable.logo_chain_bsc_trx_24
                        BlockchainType.Ethereum -> Res.drawable.logo_chain_ethereum_trx_24
                        BlockchainType.Polygon -> Res.drawable.logo_chain_polygon_trx_24
                        BlockchainType.Avalanche -> Res.drawable.logo_chain_avalanche_trx_24
                        BlockchainType.Optimism -> Res.drawable.logo_chain_optimism_trx_24
                        BlockchainType.Base -> Res.drawable.logo_chain_base_trx_24
                        BlockchainType.ZkSync -> Res.drawable.logo_chain_zksync_trx_32
                        BlockchainType.RobinhoodChain -> Res.drawable.logo_chain_robinhood_trx_32
                        BlockchainType.ArbitrumOne -> Res.drawable.logo_chain_arbitrum_one_trx_24
                        BlockchainType.Gnosis -> Res.drawable.logo_chain_gnosis_trx_32
                        BlockchainType.Fantom -> Res.drawable.logo_chain_fantom_trx_32
                        BlockchainType.Tron -> Res.drawable.logo_chain_tron_trx_32
                        BlockchainType.Ton -> Res.drawable.logo_chain_ton_trx_32
                        BlockchainType.Stellar -> Res.drawable.logo_chain_stellar_trx_32
                        else -> null
                    }
                )
            }
        }
    }

    val formattedDate = formatDate(date).uppercase()

    private fun formatDate(date: Date): String {
        val calendar = Calendar.getInstance()
        calendar.time = date

        val today = Calendar.getInstance()
        val isToday = calendar[Calendar.YEAR] == today[Calendar.YEAR] &&
                calendar[Calendar.DAY_OF_YEAR] == today[Calendar.DAY_OF_YEAR]
        if (isToday) {
            return Translator.getString(Res.string.Timestamp_Today)
        }

        val yesterday = Calendar.getInstance()
        yesterday.add(Calendar.DAY_OF_MONTH, -1)
        if (calendar[Calendar.YEAR] == yesterday[Calendar.YEAR] && calendar[Calendar.DAY_OF_YEAR] ==
            yesterday[Calendar.DAY_OF_YEAR]) {
            return Translator.getString(Res.string.Timestamp_Yesterday)
        }

        return DateHelper.shortDate(date, "MMMM d", "MMMM d, yyyy")
    }
}

fun TransactionViewItem.isVisibleFor(type: FilterTransactionType) = when (type) {
    FilterTransactionType.Incoming,
    FilterTransactionType.Outgoing -> !isSwap

    else -> true
}

/**
 * A page whose transfers are all hidden by [isVisibleFor] (e.g. only swaps on the Incoming/Outgoing
 * filter) yields no visible row. The list requests paging from a rendered row, so an all-filtered
 * page would stall pagination and older matching transfers would never load. Mirror the
 * all-spam-page behavior and request the next page; [loadNext] is a no-op once the source is
 * exhausted, so a genuinely empty result terminates instead of looping.
 */
inline fun requestNextPageIfAllFilteredOut(
    rawItemCount: Int,
    visibleItemCount: Int,
    loadNext: () -> Unit,
) {
    if (rawItemCount > 0 && visibleItemCount == 0) {
        loadNext()
    }
}

val FilterTransactionType.title: StringResource
    get() = when (this) {
        FilterTransactionType.All -> Res.string.Transactions_All
        FilterTransactionType.Incoming -> Res.string.Transactions_Incoming
        FilterTransactionType.Outgoing -> Res.string.Transactions_Outgoing
        FilterTransactionType.Swap -> Res.string.Transactions_Swaps
        FilterTransactionType.Approve -> Res.string.Transactions_Approvals
    }

enum class AmlStatus {
    Loading,
    Unknown,
    Low,
    Medium,
    High;

    companion object {
        fun from(result: IncomingAddressCheckResult): AmlStatus = when (result) {
            IncomingAddressCheckResult.Unknown -> Unknown
            IncomingAddressCheckResult.Low -> Low
            IncomingAddressCheckResult.Medium -> Medium
            IncomingAddressCheckResult.High -> High
        }
    }
}

val AmlStatus.riskTextRes: StringResource
    get() = when (this) {
        AmlStatus.Low -> Res.string.aml_low_risk
        AmlStatus.Medium -> Res.string.aml_medium_risk
        AmlStatus.High -> Res.string.aml_high_risk
        AmlStatus.Loading,
        AmlStatus.Unknown -> Res.string.aml_unknown
    }

@Composable
fun AmlStatus.riskColor(): Color = when (this) {
    AmlStatus.Low -> ComposeAppTheme.colors.statusSuccess
    AmlStatus.Medium -> ComposeAppTheme.colors.statusWarning
    AmlStatus.High -> ComposeAppTheme.colors.statusError
    AmlStatus.Loading,
    AmlStatus.Unknown -> ComposeAppTheme.colors.textDisabled
}
