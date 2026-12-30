package cash.p.terminal.modules.balance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.AppearanceSettingsStore
import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.adapters.zcash.isValidZcashAddress
import cash.p.terminal.core.factories.uriScheme
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.SaplingPauseWarning
import cash.p.terminal.core.managers.SaplingPauseWarningProvider
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PriceManager
import cash.p.terminal.core.managers.SeedPhraseQrCrypto
import cash.p.terminal.modules.restoreaccount.restoreshamir.ShamirPrefill
import cash.p.terminal.modules.restoreaccount.restoreshamir.toShamirPrefillOrNull
import cash.p.terminal.core.managers.toSeedQrErrorMessage
import cash.p.terminal.core.walletVersionQueries
import cash.p.terminal.core.storage.ExcludedFromTotalWalletStorage
import cash.p.terminal.core.storage.PendingMultiSwapStorage
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.core.supported
import cash.p.terminal.core.supports
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.wallet.stackingType
import cash.p.terminal.core.utils.AddressUriParser
import cash.p.terminal.core.utils.AddressUriResult
import cash.p.terminal.entities.AddressUri
import cash.p.terminal.modules.address.AddressHandlerFactory
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferBanner
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferBannerProvider
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.modules.sendtokenselect.PrefilledData
import cash.p.terminal.modules.walletconnect.ConnectionLinkResult
import cash.p.terminal.modules.walletconnect.SupportState
import cash.p.terminal.resources.Balance_Error_InvalidQrCode
import cash.p.terminal.resources.Res
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.balance.BalanceViewType
import cash.p.terminal.wallet.canSwap
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.isBackedUpOrNotRequired
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.requiresBackupForActions
import cash.p.terminal.wallet.tokenQueryId
import cash.p.terminal.wallet.useCases.WalletUseCase
import cash.p.zcash.PrivateLookupFailure
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.Translator
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Language
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import kotlin.concurrent.Volatile

class BalanceViewModel(
    private val service: DefaultBalanceService,
    private val balanceViewItemFactory: BalanceViewItemFactory,
    private val balanceViewTypeManager: BalanceViewTypeManager,
    private val totalBalance: TotalBalance,
    private val localStorage: BalanceSettingsStorage,
    private val platformActions: BalancePlatformActions,
    private val addressHandlerFactory: AddressHandlerFactory,
    private val priceManager: PriceManager,
    private val balanceHiddenManager: IBalanceHiddenManager,
) : ViewModelUiState<BalanceUiState>(), ITotalBalance by totalBalance {

    private var balanceViewType = balanceViewTypeManager.balanceViewTypeFlow.value
    private var viewState: ViewState? = null
    private var balanceViewItems = listOf<BalanceViewItem2>()
    private var isRefreshing = false
    private var watchStakingType: StackingType? = null
    private var openSendTokenSelect: OpenSendTokenSelect? = null
    private var openRestoreFromQr: OpenRestoreFromQr? = null
    private var openShamirRestore: ShamirPrefill? = null
    private var openOfflineBroadcast: String? = null
    private var errorMessage: String? = null
    private var showExcludedInfoSheet = false
    private val appearanceSettings: AppearanceSettingsStore by inject(AppearanceSettingsStore::class.java)
    private var balanceTabButtonsEnabled = appearanceSettings.balanceTabButtonsEnabled
    private var zcashMigrationAlertWallet: Wallet? = null
    private val zcashMigrationAlertDismissedAccountIds = mutableSetOf<String>()

    private val accountManager: IAccountManager by inject(IAccountManager::class.java)
    private val adapterManager: IAdapterManager by inject(IAdapterManager::class.java)
    private val coinManager: ICoinManager by inject(ICoinManager::class.java)
    private val walletUseCase: WalletUseCase by inject(WalletUseCase::class.java)
    private val seedPhraseQrCrypto: SeedPhraseQrCrypto by inject(SeedPhraseQrCrypto::class.java)
    private val pendingMultiSwapStorage: PendingMultiSwapStorage by inject(PendingMultiSwapStorage::class.java)
    private val excludedFromTotalWalletStorage: ExcludedFromTotalWalletStorage = getKoinInstance()
    private val hardwareCardVerificationManager: HardwareCardVerificationManager by lazy { getKoinInstance() }
    private val offlineModeManager: OfflineModeManager by inject(OfflineModeManager::class.java)
    private val dispatcherProvider: DispatcherProvider by inject(DispatcherProvider::class.java)
    private val emergencyTransferBannerProvider: EmergencyTransferBannerProvider
        by inject(EmergencyTransferBannerProvider::class.java)
    private val saplingPauseWarningProvider: SaplingPauseWarningProvider = getKoinInstance()

    private var pendingSwapCount = 0
    private var singlePendingSwapId: String? = null
    private var emergencyTransferBanner: EmergencyTransferBanner? = null
    private var saplingPauseWarning: SaplingPauseWarning? = null

    private val sortTypes = listOf(
        BalanceSortType.Value,
        BalanceSortType.Name,
        BalanceSortType.PercentGrowth,
        BalanceSortType.Manual,
    )

    /** The order the user is arranging; it stays on screen until saved or dropped. */
    @Volatile
    private var reorderDraft: ReorderDraft? = null

    private var displayDiffPricePeriod = localStorage.displayDiffPricePeriod

    var isSwapEnabled by mutableStateOf(true)
        private set
    var isStackingEnabled by mutableStateOf(true)
        private set
    var isBackupRequired by mutableStateOf(false)
        private set

    var walletConnectPairingFailed by mutableStateOf(false)
        private set
    var walletConnectNotSupported by mutableStateOf<SupportState?>(null)
        private set

    private var displayDiffOptionType = localStorage.displayDiffOptionType

    private var refreshViewItemsJob: Job? = null
    // A rebuild is never cancelled by newer data: under a burst of updates that would starve the list.
    private val viewItemsRequests = Channel<BalanceItemsSnapshot>(Channel.CONFLATED)
    @Volatile
    private var latestMatchedExclusions: Pair<String?, Set<String>> = null to emptySet()
    private var addressScanJob: Job? = null

    init {
        addCloseable(service)

        viewModelScope.launch {
            for (snapshot in viewItemsRequests) {
                refreshViewItemsJob = launch { rebuildViewItems(snapshot) }
                refreshViewItemsJob?.join()
            }
        }

        viewModelScope.launch(dispatcherProvider.default) {
            accountManager.activeAccountStateFlow.collect {
                setupUI()
                // Renaming the active account re-emits it: the draft survives that, not a switch.
                if (reorderDraft?.accountId != accountManager.activeAccount?.id) reorderDraft = null
                // Retracts a migration offer belonging to the previous account right away instead
                // of leaving it on screen until some later emission happens to refresh the state.
                refreshPremium()
            }
        }

        viewModelScope.launch(dispatcherProvider.default) {
            service.cachedPremiumTypeFlow.collect {
                service.applyCachedPremium(it)
                emitState()
            }
        }

        viewModelScope.launch(dispatcherProvider.default) {
            combine(
                service.balanceItemsFlow,
                excludedFromTotalWalletStorage.observeForActiveAccount(accountManager.activeAccountStateFlow),
            ) { items, excludedState -> items to excludedState }
                .collect { (items, excludedState) ->
                    val itemsAccountId = items?.firstOrNull()?.wallet?.account?.id
                    val excludedIds = resolveExcludedIds(itemsAccountId, excludedState) ?: return@collect
                    latestMatchedExclusions = excludedState
                    val includedItems = items.orEmpty().filterNot { it.wallet.tokenQueryId in excludedIds }
                    totalBalance.setTotalServiceItems(includedItems.map(BalanceItem::toTotalServiceItem))
                    detectStakingCoin(items)
                    checkZcashMigrationRequired(items)
                    refreshViewItems(items, excludedIds)
                }
        }

        viewModelScope.launch {
            balanceViewTypeManager.balanceViewTypeFlow.collect {
                handleUpdatedBalanceViewType(it)
            }
        }

        viewModelScope.launch {
            appearanceSettings.balanceTabButtonsEnabledFlow.collect {
                balanceTabButtonsEnabled = it
                emitState()
            }
        }

        viewModelScope.launch(dispatcherProvider.default) {
            merge(
                priceManager.priceChangeIntervalFlow.map {},
                priceManager.displayPricePeriodFlow.map {},
                priceManager.displayDiffOptionTypeFlow.map {},
                localStorage.bitcoinUnitFlow.map {},
                localStorage.isRoundingAmountMainPageFlow.map {},
            ).collect {
                displayDiffPricePeriod = priceManager.displayPricePeriodFlow.value
                displayDiffOptionType = priceManager.displayDiffOptionTypeFlow.value
                refreshViewItemsWithLatestExclusions(service.balanceItemsFlow.value)
            }
        }

        // Visibility changes must not wait for cancelable sync-driven row rebuilds.
        viewModelScope.launch {
            balanceHiddenManager.anyWalletVisibilityChangedFlow
                .drop(1)
                .collect { refreshBalanceVisibility() }
        }

        // A paused chain stops emitting balance items, so nothing else would redraw its offline badge.
        viewModelScope.launch {
            offlineModeManager.effectiveFlow.collect {
                refreshViewItemsWithLatestExclusions(service.balanceItemsFlow.value)
            }
        }

        viewModelScope.launch {
            pendingMultiSwapStorage.observeForActiveAccount(accountManager.activeAccountStateFlow)
                .collect { swaps ->
                    pendingSwapCount = swaps.size
                    singlePendingSwapId = swaps.singleOrNull()?.id
                    emitState()
                }
        }

        viewModelScope.launch {
            emergencyTransferBannerProvider.observe().collect {
                emergencyTransferBanner = it
                emitState()
            }
        }

        viewModelScope.launch(dispatcherProvider.default) {
            saplingPauseWarningProvider
                .warningFlow(service.balanceItemsFlow.map { items -> items.orEmpty().map(BalanceItem::wallet) })
                .collect {
                    saplingPauseWarning = it
                    emitState()
                }
        }

        viewModelScope.launch {
            hardwareCardVerificationManager.activeAccountLockStateFlow.collect { lockState ->
                if (lockState != HardwareCardLockState.UNLOCKED) {
                    cancelReorder()
                }
            }
        }

        service.start()

        totalBalance.start(viewModelScope)
    }

    private fun setupUI() {
        val activeAccount = accountManager.activeAccount
        val isMoneroAccount = activeAccount?.type is AccountType.MnemonicMonero
        isStackingEnabled = activeAccount?.let { BlockchainType.BinanceSmartChain.supports(it.type) } ?: false
        isBackupRequired = activeAccount?.requiresBackupForActions() == true
        isSwapEnabled = !isMoneroAccount && SharedAppConfig.isSwapEnabled &&
                (activeAccount?.canSwap() == true || isBackupRequired)
    }

    override fun createState() = BalanceUiState(
        balanceViewItems = shownRows(),
        viewState = viewState.takeIf { activeAccountRows() != null },
        isRefreshing = isRefreshing,
        headerNote = headerNote(),
        errorMessage = errorMessage,
        openSend = openSendTokenSelect,
        openRestoreFromQr = openRestoreFromQr,
        openShamirRestore = openShamirRestore,
        openOfflineBroadcast = openOfflineBroadcast,
        balanceTabButtonsEnabled = balanceTabButtonsEnabled,
        sortType = service.effectiveSortType,
        sortTypes = sortTypes,
        manualSortAvailable = service.isPremium,
        reordering = reorderDraft != null,
        watchStakingType = watchStakingType,
        displayDiffOptionType = displayDiffOptionType,
        displayPricePeriod = displayDiffPricePeriod,
        pendingSwapCount = pendingSwapCount,
        singlePendingSwapId = singlePendingSwapId,
        emergencyTransferBanner = emergencyTransferBanner,
        // The alert signs and pays a fee from its own account, so it must never be shown for
        // another one - the account can change while the balance collector is selecting a wallet.
        zcashMigrationAlertWallet = zcashMigrationAlertWallet
            ?.takeIf { it.account.id == accountManager.activeAccount?.id },
        showExcludedInfoSheet = showExcludedInfoSheet,
        saplingPauseWarning = saplingPauseWarning?.takeIf { it.accountId == accountManager.activeAccount?.id },
    )

    private fun shownRows(): List<BalanceViewItem2> {
        val rows = activeAccountRows().orEmpty()
        val draft = reorderDraft ?: return rows
        // Wallets enabled during the edit go to the end; disabled ones drop out.
        return rows.arrangedBy(draft.tokenQueryIds, { it.wallet.tokenQueryId }) { it }
    }

    /** Null while the rows still belong to the previous account: they stay until the new account's list is built. */
    private fun activeAccountRows(): List<BalanceViewItem2>? = balanceViewItems.takeIf { rows ->
        val rowsAccountId = rows.firstOrNull()?.wallet?.account?.id
        rowsAccountId == null || rowsAccountId == accountManager.activeAccount?.id
    }

    private fun handleUpdatedBalanceViewType(balanceViewType: BalanceViewType) {
        this.balanceViewType = balanceViewType

        service.balanceItemsFlow.value?.let {
            refreshViewItemsWithLatestExclusions(it)
        }
    }

    private fun headerNote(): HeaderNote {
        val account = service.account ?: return HeaderNote.None
        val nonRecommendedDismissed =
            localStorage.nonRecommendedAccountAlertDismissedAccounts.contains(account.id)

        return account.headerNote(nonRecommendedDismissed)
    }

    fun onBalanceClick(item: BalanceViewItem2) {
        balanceHiddenManager.toggleWalletBalanceHidden(item.wallet.tokenQueryId)
    }

    override fun toggleBalanceVisibility() {
        totalBalance.toggleBalanceVisibility()
    }

    fun onExcludedBadgeClick() {
        showExcludedInfoSheet = true
        emitState()
    }

    fun onExcludedInfoDismissed() {
        showExcludedInfoSheet = false
        emitState()
    }

    private fun resolveExcludedIds(
        itemsAccountId: String?,
        excludedState: Pair<String?, Set<String>>,
    ): Set<String>? {
        if (itemsAccountId != null && excludedState.first != itemsAccountId) return null
        return if (excludedState.first != null) excludedState.second else emptySet()
    }

    private fun refreshViewItemsWithLatestExclusions(balanceItems: List<BalanceItem>?) {
        val itemsAccountId = balanceItems?.firstOrNull()?.wallet?.account?.id
        val excludedIds = resolveExcludedIds(itemsAccountId, latestMatchedExclusions) ?: return
        refreshViewItems(balanceItems, excludedIds)
    }

    private fun refreshViewItems(balanceItems: List<BalanceItem>?, excludedIds: Set<String>) {
        viewItemsRequests.trySend(BalanceItemsSnapshot(balanceItems, excludedIds))
    }

    private suspend fun rebuildViewItems(snapshot: BalanceItemsSnapshot) {
        val balanceItems = snapshot.items
        val refreshedItems = withContext(dispatcherProvider.default) {
            balanceItems?.map { balanceItem ->
                ensureActive()
                createViewItem(balanceItem, snapshot.excludedIds)
            }.orEmpty()
        }
        // The account may have switched while this list was being built.
        val listAccountId = balanceItems?.firstOrNull()?.wallet?.account?.id
        if (listAccountId != null && listAccountId != accountManager.activeAccount?.id) return

        viewState = if (balanceItems == null) null else ViewState.Success
        balanceViewItems = refreshedItems
        // The service re-reads Premium on wallet updates too, so the draft may have lost its ground.
        reorderDraft = reorderDraft
            ?.takeIf { manualSortEffective }
            ?.copy(tokenQueryIds = shownRows().map { it.wallet.tokenQueryId })
        emitState()
    }

    private fun createViewItem(
        balanceItem: BalanceItem,
        excludedIds: Set<String>,
    ): BalanceViewItem2 {
        return balanceViewItemFactory.viewItem2(
            item = balanceItem,
            currency = service.baseCurrency,
            roundingAmount = localStorage.isRoundingAmountMainPage,
            hideBalance = balanceHiddenManager.isWalletBalanceHidden(balanceItem.wallet.tokenQueryId),
            watchAccount = service.isWatchAccount,
            isSwipeToDeleteEnabled = !isSingleWalletAccount(),
            balanceViewType = balanceViewType,
            networkAvailable = service.networkAvailable,
            showStackingUnpaid = true,
            displayDiffOptionType = displayDiffOptionType
        ).copy(
            excludedFromTotal = balanceItem.wallet.tokenQueryId in excludedIds,
        )
    }

    private data class ReorderDraft(val accountId: String, val tokenQueryIds: List<String>)

    private data class BalanceItemsSnapshot(
        val items: List<BalanceItem>?,
        val excludedIds: Set<String>,
    )

    private suspend fun refreshBalanceVisibility() {
        refreshViewItemsJob?.cancelAndJoin()
        val (excludedAccountId, excludedIds) = latestMatchedExclusions
        balanceViewItems = balanceViewItems.map { viewItem ->
            val updated = viewItem.withBalanceVisibility(
                visible = !balanceHiddenManager.isWalletBalanceHidden(viewItem.wallet.tokenQueryId)
            )
            if (excludedAccountId != null && viewItem.wallet.account.id == excludedAccountId) {
                updated.copy(excludedFromTotal = viewItem.wallet.tokenQueryId in excludedIds)
            } else {
                updated
            }
        }
        emitState()
    }

    private fun BalanceViewItem2.withBalanceVisibility(visible: Boolean): BalanceViewItem2 {
        return copy(
            primaryValue = primaryValue.copy(visible = visible),
            secondaryValue = secondaryValue.copy(visible = visible),
            stackingUnpaid = stackingUnpaid?.copy(visible = visible),
            awaitingConfirmations = awaitingConfirmations?.copy(visible = visible),
        )
    }

    private fun detectStakingCoin(balanceItems: List<BalanceItem>?) {
        watchStakingType = balanceItems?.firstNotNullOfOrNull { it.wallet.stackingType() }
    }

    /** Offers the Orchard -> Ironwood migration once per session, and only after a backup. */
    private fun checkZcashMigrationRequired(balanceItems: List<BalanceItem>?) {
        val activeAccountId = accountManager.activeAccount?.id ?: return
        if (activeAccountId in zcashMigrationAlertDismissedAccountIds) return
        if (zcashMigrationAlertWallet?.account?.id == activeAccountId) return

        zcashMigrationAlertWallet = balanceItems.orEmpty()
            .map { it.wallet }
            .filter {
                it.account.id == activeAccountId && it.token.blockchainType == BlockchainType.Zcash
            }
            .firstOrNull {
                it.account.isBackedUpOrNotRequired() &&
                        adapterManager.getAdapterForWallet<ZcashAdapter>(it)
                            ?.ironwoodMigrationRequiredBalance != null
            } ?: return

        emitState()
    }

    /**
     * Takes the wallet whose offer was on screen instead of reading the pending one: the active
     * account can change between the emission that raised the offer and the tap that closes it,
     * and dismissing must consume the offer that was shown, never the one that replaced it.
     */
    fun zcashMigrationAlertHandled(wallet: Wallet) {
        zcashMigrationAlertDismissedAccountIds += wallet.account.id
        if (zcashMigrationAlertWallet?.account?.id == wallet.account.id) {
            zcashMigrationAlertWallet = null
        }
        emitState()
    }

    fun onHandleRoute() {
        walletConnectPairingFailed = false
        walletConnectNotSupported = null
    }

    override fun onCleared() {
        totalBalance.stop()
    }

    fun onRefresh() {
        if (isRefreshing) {
            return
        }

        viewModelScope.launch(dispatcherProvider.io + CoroutineExceptionHandler { _, throwable ->
            logger.e(throwable) { "Error refreshing balance" }
            isRefreshing = false
            emitState()
        }) {
            isRefreshing = true
            emitState()

            service.refresh()
            // A fake 2 seconds 'refresh'
            delay(2300)

            isRefreshing = false
            emitState()
        }
    }

    fun setSortType(sortType: BalanceSortType) {
        viewModelScope.launch(dispatcherProvider.default) {
            service.sortType = sortType
            emitState()
        }
    }

    fun startReorder() {
        refreshPremium()
        if (!manualSortEffective) return
        val accountId = accountManager.activeAccount?.id ?: return
        reorderDraft = ReorderDraft(accountId, shownRows().map { it.wallet.tokenQueryId })
        emitState()
    }

    fun moveReorderItem(fromId: String, toId: String) {
        val draft = reorderDraft ?: return
        val ids = draft.tokenQueryIds.toMutableList()
        val from = ids.indexOf(fromId)
        val to = ids.indexOf(toId)
        if (from < 0 || to < 0) return
        ids.add(to, ids.removeAt(from))
        reorderDraft = draft.copy(tokenQueryIds = ids)
        emitState()
    }

    fun cancelReorder() {
        reorderDraft = null
        emitState()
    }

    fun finishReorder() {
        refreshPremium()
        val draft = reorderDraft ?: return
        // Keeps the arranged order on screen until the re-sorted list arrives.
        balanceViewItems = shownRows()
        reorderDraft = null
        service.saveManualOrder(draft.accountId, draft.tokenQueryIds)
        emitState()
    }

    fun onPageResume() = refreshPremium()

    /** Emits even when the re-sorted list is unchanged: the chip must follow a Premium change. */
    private fun refreshPremium() {
        service.refreshPremium()
        if (!manualSortEffective) reorderDraft = null
        emitState()
    }

    private val manualSortEffective get() = service.effectiveSortType == BalanceSortType.Manual

    fun setDisplayPricePeriod(displayPricePeriod: DisplayPricePeriod) {
        localStorage.displayDiffPricePeriod = displayPricePeriod
    }

    fun onCloseHeaderNote(headerNote: HeaderNote) {
        when (headerNote) {
            HeaderNote.NonRecommendedAccount -> {
                service.account?.let { account ->
                    localStorage.nonRecommendedAccountAlertDismissedAccounts += account.id
                    emitState()
                }
            }

            else -> Unit
        }
    }

    fun disable(viewItem: BalanceViewItem2) {
        viewModelScope.launch {
            service.disable(viewItem.wallet)
        }
    }

    fun getSyncErrorDetails(viewItem: BalanceViewItem2): SyncError = when {
        service.networkAvailable -> SyncError.Dialog(
            viewItem.wallet,
            viewItem.errorMessage,
            viewItem.syncErrorBlockedByProvider,
            viewItem.syncErrorFromDevice,
            viewItem.syncErrorPrivateLookup,
        )
        else -> SyncError.NetworkNotAvailable()
    }

    fun getBackupRequirementState(): BackupRequirementState? {
        val tmpAccount = service.account ?: return null
        return when {
            tmpAccount.isBackedUpOrNotRequired() -> BackupRequirementState.Allowed
            else -> BackupRequirementState.BackupRequired(tmpAccount)
        }
    }

    private fun isSingleWalletAccount(): Boolean {
        val account = accountManager.activeAccount ?: return false
        return account.type is AccountType.MnemonicMonero
    }

    /***
     * Return wallet if single wallet account (like Monero)
     */
    fun getSingleWalletForReceive(): Wallet? {
        val account = accountManager.activeAccount ?: return null
        return if (account.type is AccountType.MnemonicMonero) {
            coinManager.getToken(TokenQuery(BlockchainType.Monero, TokenType.Native))?.let {
                walletUseCase.getWallet(it)
            }
        } else {
            null
        }
    }

    fun handleScannedData(scannedText: String) {
        if (hardwareCardVerificationManager.isActiveAccountLocked) return
        addressScanJob?.cancel()
        viewModelScope.launch {
            when (val result = platformActions.openConnectionLink(scannedText, viewModelScope)) {
                null -> handleScannedWalletData(scannedText)
                ConnectionLinkResult.Paired -> Unit
                ConnectionLinkResult.InvalidLink -> walletConnectPairingFailed = true
                is ConnectionLinkResult.WalletConnectNotSupported -> walletConnectNotSupported = result.supportState
            }
        }
    }

    private fun handleScannedWalletData(scannedText: String) {
        val shamirShare = scannedText.toShamirPrefillOrNull()
        if (scannedText.startsWith(SeedPhraseQrCrypto.QR_PREFIX)) {
            handleEncryptedSeedQr(scannedText)
        } else if (shamirShare != null) {
            openShamirRestore = shamirShare
            emitState()
        } else if (OfflineTransactionPayloadEncoder.isOfflineTransaction(scannedText)) {
            openOfflineBroadcast = scannedText.trim()
            emitState()
        } else {
            handleAddressData(scannedText)
        }
    }

    fun onOfflineBroadcastOpened() {
        openOfflineBroadcast = null
        emitState()
    }

    private fun handleEncryptedSeedQr(content: String) {
        seedPhraseQrCrypto.decrypt(content)
            .onSuccess { decrypted ->
                openShamirRestore = decrypted.toShamirPrefillOrNull()
                if (openShamirRestore == null) {
                    openRestoreFromQr = OpenRestoreFromQr(
                        words = decrypted.words,
                        passphrase = decrypted.passphrase,
                        moneroHeight = decrypted.height,
                        language = decrypted.language,
                        scheme = decrypted.scheme
                    )
                }
                emitState()
            }
            .onFailure { error ->
                errorMessage = error.toSeedQrErrorMessage()
                emitState()
            }
    }

    fun onRestoreFromQrOpened() {
        openRestoreFromQr = null
        openShamirRestore = null
        emitState()
    }

    private fun uri(text: String): Pair<AddressUri, List<BlockchainType>?>? {
        val address = if (!AddressUriParser.hasUriPrefix(text) && isZCashAddress(text)) {
            // parse as zcash
            "zcash:$text"
        } else {
            text
        }

        return AddressUriParser.addressUri(address)?.let { it to it.selectionBlockchainTypes }
            ?: prefixlessAddressUri(text)
    }

    private fun prefixlessAddressUri(text: String): Pair<AddressUri, List<BlockchainType>>? {
        val address = text.substringBefore('?').substringBefore('&')
        if (address == text) return null

        val blockchainTypes = addressHandlerFactory.parserChain(null).supportedAddressHandlers(address)
            .map { it.blockchainType }.distinct()
        return parsePrefixlessAddressUri(text, blockchainTypes)
    }

    private fun isZCashAddress(text: String): Boolean {
        if (!text.startsWith("t")) return false

        val address = when (val pos = text.indexOf('?')) {
            -1 -> text
            else -> text.substring(0, pos)
        }
        return isValidZcashAddress(address)
    }

    private fun handleAddressData(text: String) {
        addressScanJob = viewModelScope.launch {
            val target = withContext(dispatcherProvider.io) { resolveSendTarget(text) }
            if (target == null) {
                errorMessage = Translator.getString(Res.string.Balance_Error_InvalidQrCode)
            } else {
                openSendTokenSelect = target
            }
            emitState()
        }
    }

    // Blocking: the Zcash check loads its native library on first use.
    private fun resolveSendTarget(text: String): OpenSendTokenSelect? {
        uri(text)?.let { (uri, allowedBlockchainTypes) ->
            return uri.openSendTokenSelect(allowedBlockchainTypes, AddressUriParser.hasUriPrefix(text))
        }

        val types = addressHandlerFactory.parserChain(null).supportedAddressHandlers(text)
        if (types.isEmpty()) return null

        return OpenSendTokenSelect(
            blockchainTypes = types.map { it.blockchainType },
            tokenTypes = null,
            prefilledData = PrefilledData(text)
        )
    }

    fun onSendOpened() {
        openSendTokenSelect = null
        emitState()
    }

    fun errorShown() {
        errorMessage = null
        emitState()
    }

    sealed class SyncError {
        class NetworkNotAvailable : SyncError()
        class Dialog(
            val wallet: Wallet,
            val errorMessage: String?,
            val isBlockedByProvider: Boolean,
            val isDeviceError: Boolean,
            val privateLookup: PrivateLookupFailure?,
        ) : SyncError()
    }

    fun onResume() {
        service.resyncBalanceItems()
    }
}

private val logger = Logger.withTag("BalanceViewModel")

sealed class BackupRequirementState {
    object Allowed : BackupRequirementState()
    data class BackupRequired(val account: Account) : BackupRequirementState()
}

class BackupRequiredError(val account: Account, val coinTitle: String) : Error("Backup Required")

fun parsePrefixlessAddressUri(
    text: String,
    blockchainTypes: List<BlockchainType>
): Pair<AddressUri, List<BlockchainType>>? {
    val parsed = blockchainTypes.mapNotNull { blockchainType ->
        val uri = (AddressUriParser(blockchainType, null).parse(text) as? AddressUriResult.Uri)?.addressUri
        uri?.let { it to (it.allowedBlockchainTypes ?: listOf(blockchainType)) }
    }
    val allowedTypes = parsed.flatMap { it.second }.filter { it in blockchainTypes }.distinct()
    return parsed.firstOrNull()?.first?.let { it to allowedTypes }
}

fun AddressUri.openSendTokenSelect(
    blockchainTypes: List<BlockchainType>? = selectionBlockchainTypes,
    hasExplicitScheme: Boolean = true,
) = OpenSendTokenSelect(
    blockchainTypes,
    requestedTokenType(blockchainTypes, hasExplicitScheme)?.paymentUriTokenTypes(blockchainTypes),
    PrefilledData.from(this),
)

private fun AddressUri.requestedTokenType(
    blockchainTypes: List<BlockchainType>?,
    hasExplicitScheme: Boolean,
): TokenType? = value<String>(AddressUri.Field.TokenUid)
    ?.let { TokenType.fromId(it) }
    // Older QRs name the recipient's ZEC address type, which any ZEC wallet can pay.
    ?.takeUnless { it is TokenType.AddressSpecTyped && blockchainTypes == listOf(BlockchainType.Zcash) }
    ?.normalizedFor(blockchainTypes)
    ?: TokenType.Native.takeIf { hasExplicitScheme && scheme in NATIVE_TOKEN_URI_SCHEMES }

private fun TokenType.paymentUriTokenTypes(blockchainTypes: List<BlockchainType>?): List<TokenType> =
    blockchainTypes
        ?.flatMap { TokenQuery(it, this).walletVersionQueries }
        ?.map { it.tokenType }
        ?.distinct()
        ?: listOf(this)

private fun TokenType.normalizedFor(blockchainTypes: List<BlockchainType>?) = if (this is TokenType.Eip20) {
    blockchainTypes?.firstOrNull()?.let { TokenQuery.eip20(it, address).tokenType } ?: this
} else this

private val AddressUri.selectionBlockchainTypes: List<BlockchainType>?
    get() = allowedBlockchainTypes ?: BlockchainType.supported.filter { it.uid == scheme }.takeIf { it.isNotEmpty() }

private val NATIVE_TOKEN_URI_SCHEMES = setOf(
    BlockchainType.Solana.uid,
    BlockchainType.Monero.uid,
    BlockchainType.Ton.uriScheme,
    BlockchainType.Ethereum.uriScheme
)

data class BalanceUiState(
    val balanceViewItems: List<BalanceViewItem2>,
    val viewState: ViewState?,
    val isRefreshing: Boolean,
    val headerNote: HeaderNote,
    val errorMessage: String?,
    val watchStakingType: StackingType?,
    val openSend: OpenSendTokenSelect? = null,
    val openRestoreFromQr: OpenRestoreFromQr? = null,
    val openShamirRestore: ShamirPrefill? = null,
    val openOfflineBroadcast: String? = null,
    val balanceTabButtonsEnabled: Boolean,
    val sortType: BalanceSortType,
    val sortTypes: List<BalanceSortType>,
    val displayDiffOptionType: DisplayDiffOptionType,
    val displayPricePeriod: DisplayPricePeriod,
    val pendingSwapCount: Int = 0,
    val singlePendingSwapId: String? = null,
    val emergencyTransferBanner: EmergencyTransferBanner? = null,
    val zcashMigrationAlertWallet: Wallet? = null,
    val showExcludedInfoSheet: Boolean = false,
    val manualSortAvailable: Boolean = false,
    val reordering: Boolean = false,
    val saplingPauseWarning: SaplingPauseWarning? = null,
)

data class OpenSendTokenSelect(
    val blockchainTypes: List<BlockchainType>?,
    val tokenTypes: List<TokenType>?,
    val prefilledData: PrefilledData,
)

data class OpenRestoreFromQr(
    val words: List<String>,
    val passphrase: String,
    val moneroHeight: Long?, // Non-null for 25-word Monero seeds
    val language: Language?,
    val scheme: MnemonicScheme?
)

sealed class TotalUIState {
    data class Visible(
        val primaryAmountStr: String,
        val secondaryAmountStr: String,
        val dimmed: Boolean
    ) : TotalUIState()

    object Hidden : TotalUIState()

}

/** An unsupported wallet is already left out of the sum, so it must not keep the total pending. */
internal fun BalanceItem.toTotalServiceItem() = TotalService.BalanceItem(
    balanceData.total,
    state !is AdapterState.Synced && !notSupportedOnPlatform,
    coinPrice
)
