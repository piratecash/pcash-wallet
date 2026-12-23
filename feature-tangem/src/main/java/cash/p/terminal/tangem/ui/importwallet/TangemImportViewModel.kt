package cash.p.terminal.tangem.ui.importwallet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.sdk.withMaskedCardIdDisplay
import cash.p.terminal.tangem.domain.task.ImportPrimaryCardResult
import cash.p.terminal.tangem.domain.task.VerifyPrimaryCardResult
import cash.p.terminal.tangem.domain.usecase.AddressVerificationResult
import cash.p.terminal.tangem.domain.usecase.BackupProceedResult
import cash.p.terminal.tangem.domain.usecase.PendingTangemImport
import cash.p.terminal.tangem.domain.usecase.PendingTangemImportLookup
import cash.p.terminal.tangem.domain.usecase.SourceWalletData
import cash.p.terminal.tangem.domain.usecase.SourceWalletLoadResult
import cash.p.terminal.tangem.domain.usecase.Step4WalletSnapshot
import cash.p.terminal.tangem.domain.usecase.TangemImportFinalizeResult
import cash.p.terminal.tangem.domain.usecase.TangemImportHardwareServices
import cash.p.terminal.tangem.domain.usecase.TangemImportStage
import cash.p.terminal.tangem.domain.usecase.TangemImportWalletServices
import cash.p.terminal.tangem.domain.usecase.walletPublicKeyHexSet
import cash.p.terminal.wallet.entities.TokenQuery
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.core.TangemSdkError
import com.tangem.operations.backup.BackupService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
internal class TangemImportViewModel(
    private val accountId: String,
    private val resumePending: Boolean,
    private val walletServices: TangemImportWalletServices,
    private val hardwareServices: TangemImportHardwareServices,
) : ViewModel(), TangemImportInvalidator {

    private val _uiState = MutableStateFlow(TangemImportUiState())
    val uiState: StateFlow<TangemImportUiState> = _uiState.asStateFlow()

    private val _events = Channel<TangemImportEvent>(capacity = Channel.BUFFERED)
    val events: Flow<TangemImportEvent> = _events.receiveAsFlow()

    private val observeAvailabilityEnabled = MutableStateFlow(false)
    private val sessionState = TangemImportSessionState()
    private val executor = TangemImportStepExecutor(
        accountId = accountId,
        walletServices = walletServices,
        hardwareServices = hardwareServices,
        uiState = _uiState,
        events = _events,
        session = sessionState,
        invalidator = this,
    )

    init {
        viewModelScope.launch { initialize() }
        viewModelScope.launch { observeSourceAvailability() }
    }

    override fun onCleared() {
        observeAvailabilityEnabled.value = false
        wipeSensitiveState()
        super.onCleared()
    }

    fun onAction(action: TangemImportAction) {
        when (action) {
            TangemImportAction.BackPressed,
            TangemImportAction.IntroContinue,
            is TangemImportAction.ToggleRisk,
            TangemImportAction.ConfirmRisks,
            is TangemImportAction.SelectDeleteSourceWallet,
            is TangemImportAction.SetSeedBackedUpConfirmed,
            TangemImportAction.Finish,
            -> dispatchFormAction(action)
            TangemImportAction.ScanPrimaryCard,
            TangemImportAction.AddBackup,
            TangemImportAction.FinishBackupAdding,
            is TangemImportAction.ConfirmAccessCode,
            TangemImportAction.BackFromAccessCode,
            TangemImportAction.WriteFinalData,
            -> dispatchCardAction(action)
            else -> dispatchSheetAction(action)
        }
    }

    private fun dispatchFormAction(action: TangemImportAction) {
        when (action) {
            TangemImportAction.BackPressed -> handleBackPressed()
            TangemImportAction.IntroContinue -> _uiState.update { it.copy(step = TangemImportStep.RISKS) }
            is TangemImportAction.ToggleRisk -> toggleRisk(action.index)
            TangemImportAction.ConfirmRisks -> if (_uiState.value.allRisksAccepted) {
                _uiState.update { it.copy(step = TangemImportStep.PRIMARY_CARD) }
            }
            is TangemImportAction.SelectDeleteSourceWallet -> if (!_uiState.value.isBusy) {
                selectDeleteSourceWallet(action.delete)
            }
            is TangemImportAction.SetSeedBackedUpConfirmed -> if (!_uiState.value.isBusy) {
                _uiState.update { it.copy(seedBackedUpConfirmed = action.confirmed) }
            }
            TangemImportAction.Finish -> finishImport()
            else -> Unit
        }
    }

    private fun dispatchCardAction(action: TangemImportAction) {
        when (action) {
            TangemImportAction.ScanPrimaryCard -> launchIfIdle { executor.scanPrimaryOrResume() }
            TangemImportAction.AddBackup -> launchIfIdle { executor.performAddBackup() }
            TangemImportAction.FinishBackupAdding -> finishBackupAdding()
            is TangemImportAction.ConfirmAccessCode -> confirmAccessCode(action.code)
            TangemImportAction.BackFromAccessCode -> backFromAccessCode()
            TangemImportAction.WriteFinalData -> launchIfIdle { executor.performProceedBackup() }
            else -> Unit
        }
    }

    private fun dispatchSheetAction(action: TangemImportAction) {
        when (action) {
            TangemImportAction.DismissSheet -> dismissSheet()
            TangemImportAction.CreateNewWalletFromSheet -> createNewWalletFromSheet()
            is TangemImportAction.ResetPrimaryCard -> resetPrimaryCard(action.cardId)
            is TangemImportAction.ResetBackupCard -> resetBackupCard(action.cardId)
            is TangemImportAction.RetryNoInternet -> retryNoInternet(action.retryAction)
            TangemImportAction.ContinueIncompleteTransfer -> continueIncompleteTransfer()
            TangemImportAction.CancelIncompleteTransfer -> cancelIncompleteTransfer()
            else -> Unit
        }
    }

    private fun launchIfIdle(block: suspend () -> Unit) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch { block() }
    }

    private fun toggleRisk(index: Int) {
        _uiState.update { state ->
            if (index !in state.riskAcknowledgements.indices) return@update state
            val updated = state.riskAcknowledgements.toMutableList().apply { this[index] = !this[index] }
            state.copy(riskAcknowledgements = updated)
        }
    }

    private fun handleBackPressed() {
        if (_uiState.value.isBusy) return
        when (_uiState.value.step) {
            TangemImportStep.INTRO -> _events.trySend(TangemImportEvent.Close)
            TangemImportStep.RISKS -> _uiState.update { it.copy(step = TangemImportStep.INTRO) }
            TangemImportStep.PRIMARY_CARD -> _uiState.update { it.copy(step = TangemImportStep.RISKS) }
            TangemImportStep.CREATE_ACCESS_CODE -> backFromAccessCode()
            else -> _events.trySend(TangemImportEvent.Close)
        }
    }

    private fun backFromAccessCode() {
        hardwareServices.backupSession.markAccessCodeStepEntered(accountId, false)
        val canReturn = hardwareServices.backupSession.canAddBackupCards(accountId) &&
            hardwareServices.backupSession.addedBackupCardsCount(accountId) > 0
        if (canReturn) {
            _uiState.update { it.copy(step = TangemImportStep.MORE_BACKUP) }
        } else {
            _events.trySend(TangemImportEvent.Close)
        }
    }

    private fun finishBackupAdding() {
        if (_uiState.value.isBusy) return
        hardwareServices.backupSession.markAccessCodeStepEntered(accountId, true)
        _uiState.update { it.copy(step = TangemImportStep.CREATE_ACCESS_CODE) }
    }

    private fun confirmAccessCode(code: String) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            executor.runBusy {
                when (hardwareServices.backupSession.setAccessCode(accountId, code)) {
                    is CompletionResult.Success -> {
                        // Best-effort checkpoint: BackupService already committed the code in BackupRepo.
                        walletServices.pendingStore.getPending(accountId)?.let { pending ->
                            walletServices.pendingStore.save(pending.copy(stage = TangemImportStage.FINALIZING_BACKUP))
                        }
                        _uiState.update {
                            it.copy(
                                step = TangemImportStep.FINALIZE_CARDS,
                                finalizeState = hardwareServices.backupSession.currentState(accountId),
                            )
                        }
                    }
                    is CompletionResult.Failure -> _events.trySend(
                        TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC),
                    )
                }
            }
        }
    }

    private fun selectDeleteSourceWallet(delete: Boolean) {
        _uiState.update {
            it.copy(
                deleteSourceWallet = delete,
                seedBackedUpConfirmed = if (delete) it.seedBackedUpConfirmed else false,
            )
        }
    }

    private fun finishImport() {
        val state = _uiState.value
        val scanResponse = sessionState.primaryScanResponse ?: return
        val snapshot = sessionState.step4Snapshot ?: return
        if (!state.finishEnabled) return
        viewModelScope.launch {
            performFinalize(scanResponse, state.verifiedBackupCardsCount, snapshot, state.deleteSourceWallet)
        }
    }

    private fun dismissSheet() {
        val sheet = _uiState.value.activeSheet
        _uiState.update { it.copy(activeSheet = null) }
        when (sheet) {
            is TangemImportSheet.IncompleteTransfer,
            TangemImportSheet.BackupCardPublicKeyMismatch,
            -> _events.trySend(TangemImportEvent.Close)
            TangemImportSheet.AddressMismatch,
            is TangemImportSheet.ExternalBackupChanged,
            -> _uiState.update { it.copy(step = TangemImportStep.INTRO) }
            else -> Unit
        }
    }

    private fun continueIncompleteTransfer() {
        _uiState.update { it.copy(activeSheet = null) }
        viewModelScope.launch {
            val pending = walletServices.pendingStore.getPending(accountId) ?: return@launch
            executor.resumePendingTransfer(pending)
        }
    }

    private fun cancelIncompleteTransfer() {
        _uiState.update { it.copy(activeSheet = null) }
        viewModelScope.launch { walletServices.clearPendingTangemImportUseCase.clear(accountId) }
    }

    private fun createNewWalletFromSheet() {
        _uiState.update { it.copy(activeSheet = null) }
        val event = if (sessionState.incompatibleWallet1IsEmpty) {
            TangemImportEvent.NavigateToHardwareOnboarding(hardwareServices.navigationFactory.nextHardwareAccountName())
        } else {
            TangemImportEvent.NavigateToPage(hardwareServices.navigationFactory.hardwareWalletPage())
        }
        _events.trySend(event)
    }

    private fun resetPrimaryCard(cardId: String) {
        _uiState.update { it.copy(activeSheet = null) }
        viewModelScope.launch { executor.resetCardById(cardId) }
    }

    private fun resetBackupCard(cardId: String) {
        _uiState.update { it.copy(activeSheet = null) }
        viewModelScope.launch {
            val primaryId = walletServices.pendingStore.getPending(accountId)?.primaryCardId
                ?: sessionState.primaryScanResponse?.card?.cardId
            if (cardId == primaryId) {
                _events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC))
                return@launch
            }
            executor.resetCardById(cardId)
        }
    }

    private fun retryNoInternet(retryAction: PendingRetryAction) {
        _uiState.update { it.copy(activeSheet = null) }
        when (retryAction) {
            PendingRetryAction.SCAN_PRIMARY -> onAction(TangemImportAction.ScanPrimaryCard)
            PendingRetryAction.ADD_BACKUP -> onAction(TangemImportAction.AddBackup)
            PendingRetryAction.PROCEED_BACKUP -> onAction(TangemImportAction.WriteFinalData)
        }
    }

    private suspend fun initialize() {
        val result = try {
            walletServices.accountProvider.loadSourceWallet(accountId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update { it.copy(isLoading = false) }
            _events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC, e.message))
            invalidateAndClose()
            return
        }
        when (result) {
            SourceWalletLoadResult.NotVisible,
            SourceWalletLoadResult.Ineligible,
            -> invalidateAndClose()
            is SourceWalletLoadResult.Loaded -> onSourceWalletLoaded(result.data)
        }
    }

    private suspend fun onSourceWalletLoaded(data: SourceWalletData) {
        sessionState.sourceWallet = data
        sessionState.derivationQueries = data.derivationQueries
        sessionState.verificationTargets = data.verificationTargets
        _uiState.update {
            it.copy(
                isLoading = false,
                accountName = data.accountName,
                hasPassphrase = data.passphrase.isNotEmpty(),
                unsupportedAssets = data.unsupportedAssets,
            )
        }
        observeAvailabilityEnabled.value = true
        val pending = when (val lookup = walletServices.pendingStore.lookupPending(accountId)) {
            is PendingTangemImportLookup.Found -> lookup.pending
            PendingTangemImportLookup.Missing -> return
            PendingTangemImportLookup.Unreadable -> {
                _events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC))
                invalidateAndClose()
                return
            }
        }
        if (resumePending) {
            executor.resumePendingTransfer(pending)
        } else {
            _uiState.update {
                it.copy(activeSheet = TangemImportSheet.IncompleteTransfer(data.accountName, pending.stage))
            }
        }
    }

    private suspend fun observeSourceAvailability() {
        observeAvailabilityEnabled
            .flatMapLatest { enabled ->
                if (enabled) walletServices.accountProvider.observeSourceAccountAvailability(accountId) else emptyFlow()
            }
            .collect { isAvailable ->
                if (!isAvailable) invalidateAndClose()
            }
    }

    override fun invalidateAndClose() {
        wipeSensitiveState()
        _uiState.update { it.copy(isInvalidated = true) }
        _events.trySend(TangemImportEvent.Close)
    }

    private suspend fun performFinalize(
        scanResponse: ScanResponse,
        verifiedBackupCardsCount: Int,
        snapshot: Step4WalletSnapshot,
        deleteSourceWallet: Boolean,
    ) {
        observeAvailabilityEnabled.value = false
        var terminalSuccess = false
        try {
            terminalSuccess = executor.runBusy {
                val result = walletServices.finalizeTangemImportUseCase.finalize(
                    sourceAccountId = accountId,
                    scanResponse = scanResponse,
                    verifiedBackupCardsCount = verifiedBackupCardsCount,
                    snapshot = snapshot,
                    deleteSourceWallet = deleteSourceWallet,
                )
                handleFinalizeResult(result, scanResponse)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC, e.message))
        } finally {
            if (!terminalSuccess) observeAvailabilityEnabled.value = true
        }
    }

    private suspend fun handleFinalizeResult(
        result: TangemImportFinalizeResult,
        scanResponse: ScanResponse,
    ): Boolean = when (result) {
        TangemImportFinalizeResult.Success -> {
            wipeSensitiveState()
            _events.trySend(TangemImportEvent.FinishToBalance(sourceDeletionWarning = false))
            true
        }
        TangemImportFinalizeResult.SuccessSourceDeletionFailed -> {
            wipeSensitiveState()
            _events.trySend(TangemImportEvent.FinishToBalance(sourceDeletionWarning = true))
            true
        }
        TangemImportFinalizeResult.UnsupportedAssetsChanged -> {
            executor.refreshStep4AfterSnapshotChange()
            _events.trySend(TangemImportEvent.ShowInfo(TangemImportInfoReason.UNSUPPORTED_ASSETS_CHANGED))
            false
        }
        TangemImportFinalizeResult.SupportedChainsChanged -> {
            executor.refreshStep4AfterSnapshotChange()
            sessionState.primaryScanResponse = null
            _events.trySend(TangemImportEvent.ShowInfo(TangemImportInfoReason.SUPPORTED_CHAINS_CHANGED))
            val primaryId = walletServices.pendingStore.getPending(accountId)?.primaryCardId
                ?: scanResponse.card.cardId
            executor.enterResumePrimaryScan(ResumeScanMode.VERIFY_FOR_STEP4, primaryId)
            false
        }
        is TangemImportFinalizeResult.Failure -> {
            _events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC, result.message))
            false
        }
    }

    private fun wipeSensitiveState() {
        sessionState.wipeSensitive()
        _uiState.update {
            it.copy(
                accountName = "",
                hasPassphrase = false,
                unsupportedAssets = emptyList(),
                primaryCardLast4 = "",
                backupCardIds = emptyList(),
                activeSheet = null,
            )
        }
    }
}

private class TangemImportSessionState {
    var nextSheetId = 0L
    var sourceWallet: SourceWalletData? = null
    var derivationQueries: List<TokenQuery> = emptyList()
    var verificationTargets: List<TokenQuery> = emptyList()
    var step4Snapshot: Step4WalletSnapshot? = null
    var primaryScanResponse: ScanResponse? = null
    var resumeScanMode: ResumeScanMode = ResumeScanMode.VERIFY_FOR_STEP4
    var verifiedCompletedBackupCount: Int = 0
    var incompatibleWallet1IsEmpty: Boolean = false

    fun wipeSensitive() {
        sourceWallet = null
        primaryScanResponse = null
        step4Snapshot = null
    }
}

private interface TangemImportInvalidator {
    fun invalidateAndClose()
}

private class TangemImportStepExecutor(
    private val accountId: String,
    private val walletServices: TangemImportWalletServices,
    private val hardwareServices: TangemImportHardwareServices,
    private val uiState: MutableStateFlow<TangemImportUiState>,
    private val events: Channel<TangemImportEvent>,
    private val session: TangemImportSessionState,
    private val invalidator: TangemImportInvalidator,
) {
    suspend fun resumePendingTransfer(pending: PendingTangemImport) {
        val backupSession = hardwareServices.backupSession
        when {
            pending.stage == TangemImportStage.BACKUP_COMPLETED -> {
                val cached = session.primaryScanResponse
                if (cached != null) {
                    verifyAndEnterStep4(cached, pending.linkedBackupCount)
                } else {
                    enterResumePrimaryScan(ResumeScanMode.VERIFY_FOR_STEP4, pending.primaryCardId)
                }
            }
            backupSession.hasIncompletedBackup(accountId) &&
                backupSession.currentState(accountId) is BackupService.State.FinalizingBackupCard -> {
                uiState.update {
                    it.copy(
                        step = TangemImportStep.FINALIZE_CARDS,
                        primaryCardLast4 = pending.primaryCardId.takeLast(LAST_DIGITS_COUNT),
                        backupCardIds = backupSession.backupCardIds(accountId),
                        finalizeState = backupSession.currentState(accountId),
                    )
                }
            }
            backupSession.hasIncompletedBackup(accountId) &&
                backupSession.currentState(accountId) is BackupService.State.FinalizingPrimaryCard -> {
                enterResumePrimaryScan(ResumeScanMode.VERIFY_FOR_FINALIZE, pending.primaryCardId)
            }
            !backupSession.hasIncompletedBackup(accountId) &&
                backupSession.primaryCardId(accountId) == pending.primaryCardId &&
                backupSession.addedBackupCardsCount(accountId) > 0 -> {
                enterResumePrimaryScan(ResumeScanMode.VERIFY_FOR_STEP2_OR_ACCESS_CODE, pending.primaryCardId)
            }
            else -> {
                backupSession.discardSavedBackup(accountId)
                enterResumePrimaryScan(ResumeScanMode.SCAN_FOR_ADD_BACKUP, pending.primaryCardId)
            }
        }
    }

    fun enterResumePrimaryScan(mode: ResumeScanMode, primaryCardId: String) {
        session.resumeScanMode = mode
        uiState.update {
            it.copy(
                step = TangemImportStep.RESUME_PRIMARY_SCAN,
                primaryCardLast4 = primaryCardId.takeLast(LAST_DIGITS_COUNT),
            )
        }
    }

    suspend fun scanPrimaryOrResume() {
        if (uiState.value.step == TangemImportStep.RESUME_PRIMARY_SCAN) {
            handleResumePrimaryCardScan()
        } else {
            handleInitialPrimaryCardImport()
        }
    }

    suspend fun performAddBackup() {
        if (!requireNfcReady() || !requireOnline(isStep1 = false, PendingRetryAction.ADD_BACKUP)) return
        runBusy {
            val backupSession = hardwareServices.backupSession
            val primaryCard = if (backupSession.addedBackupCardsCount(accountId) == 0) {
                session.primaryScanResponse?.primaryCard ?: run {
                    walletServices.pendingStore.getPending(accountId)?.let {
                        enterResumePrimaryScan(ResumeScanMode.SCAN_FOR_ADD_BACKUP, it.primaryCardId)
                    }
                    return@runBusy
                }
            } else {
                null
            }
            when (val result = backupSession.addBackup(accountId, primaryCard)) {
                is CompletionResult.Success -> {
                    val backupIds = backupSession.backupCardIds(accountId)
                    walletServices.pendingStore.getPending(accountId)?.let {
                        walletServices.pendingStore.save(it.copy(backupCardIds = backupIds))
                    }
                    val nextStep = if (backupSession.canAddBackupCards(accountId)) {
                        TangemImportStep.MORE_BACKUP
                    } else {
                        backupSession.markAccessCodeStepEntered(accountId, true)
                        TangemImportStep.CREATE_ACCESS_CODE
                    }
                    uiState.update { it.copy(step = nextStep, backupCardIds = backupIds) }
                }
                is CompletionResult.Failure -> handleBackupFailure(result.error, PendingRetryAction.ADD_BACKUP)
            }
        }
    }

    suspend fun performProceedBackup() {
        if (!requireNfcReady() || !requireOnline(isStep1 = false, PendingRetryAction.PROCEED_BACKUP)) return
        runBusy {
            when (val result = hardwareServices.backupSession.proceedBackup(accountId)) {
                is CompletionResult.Success -> handleBackupResult(result.data)
                is CompletionResult.Failure -> handleBackupFailure(result.error, PendingRetryAction.PROCEED_BACKUP)
            }
        }
    }

    suspend fun resetCardById(cardId: String) {
        if (!requireNfcReady()) return
        runBusy {
            val result = hardwareServices.tangemSdkManager.tangemSdk.withMaskedCardIdDisplay {
                hardwareServices.resetToFactorySettingsUseCase.resetPrimaryCard(
                    cardId = cardId,
                    allowsRequestAccessCodeFromRepository = false,
                )
            }
            when (result) {
                is CompletionResult.Success -> if (result.data.second) {
                    walletServices.accountProvider.retireResetHardwareAccount(cardId)
                }

                is CompletionResult.Failure -> emitSdkErrorIfNotCancelled(result.error)
            }
        }
    }

    suspend fun refreshStep4AfterSnapshotChange() {
        val refreshed = loadSnapshotOrShowError() ?: return
        val verifiedTargets = session.step4Snapshot?.verificationTargets ?: refreshed.verificationTargets
        session.step4Snapshot = refreshed.copy(verificationTargets = verifiedTargets)
        session.derivationQueries = refreshed.derivationQueries
        session.verificationTargets = refreshed.verificationTargets
        uiState.update {
            it.copy(unsupportedAssets = refreshed.unsupportedAssets, seedBackedUpConfirmed = false)
        }
    }

    suspend fun <T> runBusy(block: suspend () -> T): T {
        uiState.update { it.copy(isBusy = true) }
        return try {
            block()
        } finally {
            uiState.update { it.copy(isBusy = false) }
        }
    }

    private suspend fun handleInitialPrimaryCardImport() {
        if (!requireNfcReady() || !requireOnline(isStep1 = true, PendingRetryAction.SCAN_PRIMARY)) return
        val wallet = session.sourceWallet ?: return
        runBusy {
            val mnemonic = when (val result = hardwareServices.mnemonicFactory.create(wallet.words)) {
                is CompletionResult.Success -> result.data
                is CompletionResult.Failure -> {
                    events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC))
                    return@runBusy
                }
            }
            val result = hardwareServices.tangemSdkManager.importProductWallet(
                mnemonic = mnemonic,
                passphrase = wallet.passphrase,
                blockchainsToDerive = session.derivationQueries,
            )
            when (result) {
                is CompletionResult.Success -> handleImportPrimaryResult(result.data)
                is CompletionResult.Failure -> emitSdkErrorIfNotCancelled(result.error)
            }
        }
    }

    private suspend fun handleImportPrimaryResult(result: ImportPrimaryCardResult) {
        when (result) {
            is ImportPrimaryCardResult.Success -> {
                val saved = saveAwaitingBackupPending(
                    result.response.card.cardId,
                    result.response.card.walletPublicKeyHexSet(),
                )
                if (!saved) {
                    events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC))
                    return
                }
                session.primaryScanResponse = result.response
                uiState.update {
                    it.copy(
                        step = TangemImportStep.ADD_BACKUP,
                        primaryCardLast4 = result.response.card.cardId.takeLast(LAST_DIGITS_COUNT),
                        backupCardIds = emptyList(),
                    )
                }
            }
            ImportPrimaryCardResult.ExcludedCard -> events.trySend(
                TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC),
            )
            ImportPrimaryCardResult.UnsupportedTwinsCard -> {
                session.incompatibleWallet1IsEmpty = false
                uiState.update { it.copy(activeSheet = TangemImportSheet.IncompatibleCard(isWallet1 = false)) }
            }
            is ImportPrimaryCardResult.UnsupportedWallet1Card -> {
                session.incompatibleWallet1IsEmpty = result.card.wallets.isEmpty()
                uiState.update { it.copy(activeSheet = TangemImportSheet.IncompatibleCard(isWallet1 = true)) }
            }
            is ImportPrimaryCardResult.CardNotEmpty -> uiState.update {
                it.copy(activeSheet = TangemImportSheet.CardNotEmpty(result.cardId))
            }
            ImportPrimaryCardResult.AttestationFailed -> events.trySend(
                TangemImportEvent.ShowError(TangemImportErrorReason.ATTESTATION_FAILED),
            )
            ImportPrimaryCardResult.AttestationOffline -> {
                showNoInternet(isStep1 = true, PendingRetryAction.SCAN_PRIMARY)
            }
            is ImportPrimaryCardResult.IncompleteDerivation -> handleIncompletePrimaryDerivation(result)
        }
    }

    private suspend fun handleIncompletePrimaryDerivation(result: ImportPrimaryCardResult.IncompleteDerivation) {
        if (result.partialResponse.primaryCard != null) {
            val saved = saveAwaitingBackupPending(
                result.cardId,
                result.partialResponse.card.walletPublicKeyHexSet(),
            )
            if (!saved) {
                events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC))
                return
            }
            session.primaryScanResponse = result.partialResponse
            events.trySend(TangemImportEvent.ShowInfo(TangemImportInfoReason.INCOMPLETE_DERIVATION))
            enterResumePrimaryScan(ResumeScanMode.SCAN_FOR_ADD_BACKUP, result.cardId)
        } else {
            uiState.update { it.copy(activeSheet = TangemImportSheet.CardNotEmpty(result.cardId)) }
        }
    }

    private suspend fun handleResumePrimaryCardScan() {
        if (!requireNfcReady()) return
        runBusy {
            val pending = walletServices.pendingStore.getPending(accountId) ?: return@runBusy
            when (session.resumeScanMode) {
                ResumeScanMode.VERIFY_FOR_STEP4 -> scanAndVerifyForStep4(pending)
                ResumeScanMode.SCAN_FOR_ADD_BACKUP -> scanForAddBackup(pending)
                ResumeScanMode.VERIFY_FOR_FINALIZE -> verifyPrimaryForSameProcess(pending, requireNoBackup = false)
                ResumeScanMode.VERIFY_FOR_STEP2_OR_ACCESS_CODE -> {
                    verifyPrimaryForSameProcess(pending, requireNoBackup = true)
                }
            }
        }
    }

    private suspend fun scanAndVerifyForStep4(pending: PendingTangemImport) {
        val result = hardwareServices.tangemSdkManager.scanProduct(
            cardId = pending.primaryCardId,
            blockchainsToDerive = session.derivationQueries,
            maskCardId = true,
        )
        when (result) {
            is CompletionResult.Failure -> emitSdkErrorIfNotCancelled(result.error)
            is CompletionResult.Success -> {
                val card = result.data.card
                if (!checkCardNotEmptyAndKeysMatch(card, pending)) return
                val expectedCount = pending.linkedBackupCount.takeIf { it > 0 }
                    ?: session.verifiedCompletedBackupCount
                val activeStatus = expectedActiveBackupStatus(card, expectedCount)
                if (activeStatus == null) {
                    clearAndShowExternalBackupChanged(pending.primaryCardId)
                    return
                }
                session.primaryScanResponse = result.data
                verifyAndEnterStep4(result.data, activeStatus.cardsCount)
            }
        }
    }

    private suspend fun scanForAddBackup(pending: PendingTangemImport) {
        val result = hardwareServices.tangemSdkManager.scanProduct(
            cardId = pending.primaryCardId,
            blockchainsToDerive = session.derivationQueries,
            maskCardId = true,
        )
        when (result) {
            is CompletionResult.Failure -> emitSdkErrorIfNotCancelled(result.error)
            is CompletionResult.Success -> {
                val card = result.data.card
                if (!checkCardNotEmptyAndKeysMatch(card, pending)) return
                if (card.backupStatus !is Card.BackupStatus.NoBackup) {
                    clearAndShowExternalBackupChanged(pending.primaryCardId)
                    return
                }
                if (result.data.primaryCard == null) {
                    events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC))
                    return
                }
                session.primaryScanResponse = result.data
                uiState.update {
                    it.copy(
                        step = TangemImportStep.ADD_BACKUP,
                        primaryCardLast4 = pending.primaryCardId.takeLast(LAST_DIGITS_COUNT),
                        backupCardIds = emptyList(),
                    )
                }
            }
        }
    }

    private suspend fun verifyPrimaryForSameProcess(pending: PendingTangemImport, requireNoBackup: Boolean) {
        val result = hardwareServices.tangemSdkManager.verifyPrimaryAndDerive(
            cardId = pending.primaryCardId,
            expectedWalletPublicKeys = pending.primaryWalletPublicKeys,
            requireNoBackup = requireNoBackup,
            blockchainsToDerive = session.derivationQueries,
        )
        when (result) {
            is CompletionResult.Failure -> emitSdkErrorIfNotCancelled(result.error)
            is CompletionResult.Success -> handleVerifyPrimaryResult(result.data, pending)
        }
    }

    private suspend fun handleVerifyPrimaryResult(result: VerifyPrimaryCardResult, pending: PendingTangemImport) {
        when (result) {
            VerifyPrimaryCardResult.EmptyCard -> handleEmptyPrimaryOnResume()
            VerifyPrimaryCardResult.PublicKeyMismatch -> {
                walletServices.clearPendingTangemImportUseCase.clear(accountId)
                session.primaryScanResponse = null
                uiState.update { it.copy(activeSheet = TangemImportSheet.AddressMismatch) }
            }
            VerifyPrimaryCardResult.InvalidBackupStatus -> clearAndShowExternalBackupChanged(pending.primaryCardId)
            VerifyPrimaryCardResult.IncompleteDerivation -> events.trySend(
                TangemImportEvent.ShowError(TangemImportErrorReason.INCOMPLETE_DERIVATION),
            )
            is VerifyPrimaryCardResult.Success -> applyVerifiedPrimary(result.scanResponse, pending)
        }
    }

    private suspend fun applyVerifiedPrimary(scanResponse: ScanResponse, pending: PendingTangemImport) {
        session.primaryScanResponse = scanResponse
        val backupSession = hardwareServices.backupSession
        val nextStep = when (session.resumeScanMode) {
            ResumeScanMode.VERIFY_FOR_FINALIZE -> TangemImportStep.FINALIZE_CARDS
            ResumeScanMode.VERIFY_FOR_STEP2_OR_ACCESS_CODE -> {
                if (backupSession.isAccessCodeStepEntered(accountId) || !backupSession.canAddBackupCards(accountId)) {
                    TangemImportStep.CREATE_ACCESS_CODE
                } else {
                    TangemImportStep.MORE_BACKUP
                }
            }
            else -> return
        }
        val liveBackupIds = backupSession.backupCardIds(accountId)
        if (liveBackupIds.size > pending.backupCardIds.size) {
            walletServices.pendingStore.save(pending.copy(backupCardIds = liveBackupIds))
        }
        uiState.update {
            it.copy(
                step = nextStep,
                primaryCardLast4 = pending.primaryCardId.takeLast(LAST_DIGITS_COUNT),
                backupCardIds = liveBackupIds,
                finalizeState = backupSession.currentState(accountId),
            )
        }
    }

    private suspend fun checkCardNotEmptyAndKeysMatch(card: Card, pending: PendingTangemImport): Boolean {
        if (card.wallets.isEmpty()) {
            handleEmptyPrimaryOnResume()
            return false
        }
        if (card.walletPublicKeyHexSet() != pending.primaryWalletPublicKeys) {
            walletServices.clearPendingTangemImportUseCase.clear(accountId)
            session.primaryScanResponse = null
            uiState.update { it.copy(activeSheet = TangemImportSheet.AddressMismatch) }
            return false
        }
        return true
    }

    private suspend fun handleEmptyPrimaryOnResume() {
        walletServices.clearPendingTangemImportUseCase.clear(accountId)
        session.primaryScanResponse = null
        events.trySend(TangemImportEvent.ShowInfo(TangemImportInfoReason.PRIMARY_CARD_EMPTY_RESTARTED))
        uiState.update {
            it.copy(step = TangemImportStep.PRIMARY_CARD, primaryCardLast4 = "", backupCardIds = emptyList())
        }
    }

    private suspend fun clearAndShowExternalBackupChanged(primaryCardId: String) {
        walletServices.clearPendingTangemImportUseCase.clear(accountId)
        session.primaryScanResponse = null
        uiState.update { it.copy(activeSheet = TangemImportSheet.ExternalBackupChanged(primaryCardId)) }
    }

    private fun handleBackupFailure(error: Throwable, retryAction: PendingRetryAction) {
        when (error) {
            is TangemSdkError.UserCancelled -> Unit
            is TangemSdkError.BackupFailedAlreadyCreated -> uiState.update {
                it.copy(activeSheet = TangemImportSheet.BackupCardAlreadyHasBackup)
            }
            is TangemSdkError.BackupFailedNotEmptyWallets -> uiState.update {
                it.copy(activeSheet = TangemImportSheet.BackupCardNotEmpty(error.cardId))
            }
            is TangemSdkError.IssuerSignatureLoadingFailed -> showNoInternet(isStep1 = false, retryAction)
            else -> emitSdkErrorIfNotCancelled(error)
        }
    }

    private suspend fun handleBackupResult(proceedResult: BackupProceedResult) {
        val pending = walletServices.pendingStore.getPending(accountId)
        if (pending == null) {
            events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC))
            return
        }
        if (proceedResult.card.walletPublicKeyHexSet() != pending.primaryWalletPublicKeys) {
            walletServices.clearPendingTangemImportUseCase.clear(accountId)
            session.primaryScanResponse = null
            uiState.update { it.copy(activeSheet = TangemImportSheet.BackupCardPublicKeyMismatch) }
            return
        }
        val sessionBackupIds = hardwareServices.backupSession.backupCardIds(accountId)
        val expectedBackupIds = when {
            sessionBackupIds.isNotEmpty() -> sessionBackupIds
            uiState.value.backupCardIds.isNotEmpty() -> uiState.value.backupCardIds
            else -> pending.backupCardIds
        }
        val expectedBackupCount = expectedBackupIds.size
        val activeStatus = expectedActiveBackupStatus(proceedResult.card, expectedBackupCount)
        val requiresActiveStatus = proceedResult.isFinished ||
            uiState.value.finalizeState is BackupService.State.FinalizingBackupCard
        if (requiresActiveStatus && activeStatus == null) {
            clearAndShowExternalBackupChanged(pending.primaryCardId)
            return
        }
        if (!proceedResult.isFinished) {
            uiState.update { it.copy(finalizeState = proceedResult.nextState) }
            return
        }
        session.verifiedCompletedBackupCount = expectedBackupCount
        // Best-effort checkpoint: BackupService already finalized all cards and reset BackupRepo,
        // so advancing to Step 4 with cachedResponse avoids stranding a completed transfer.
        walletServices.pendingStore.save(
            pending.copy(
                backupCardIds = expectedBackupIds,
                linkedBackupCount = expectedBackupCount,
                stage = TangemImportStage.BACKUP_COMPLETED,
            ),
        )
        val cachedResponse = session.primaryScanResponse
        if (cachedResponse != null) {
            verifyAndEnterStep4(cachedResponse, expectedBackupCount)
        } else {
            enterResumePrimaryScan(ResumeScanMode.VERIFY_FOR_STEP4, pending.primaryCardId)
        }
    }

    private fun expectedActiveBackupStatus(card: Card, expectedCount: Int): Card.BackupStatus.Active? =
        (card.backupStatus as? Card.BackupStatus.Active)?.takeIf { it.cardsCount == expectedCount }

    private suspend fun verifyAndEnterStep4(scanResponse: ScanResponse, verifiedBackupCardsCount: Int) {
        val snapshot = loadSnapshotOrShowError()
        if (snapshot == null) {
            if (!uiState.value.isInvalidated && uiState.value.step != TangemImportStep.RESUME_PRIMARY_SCAN) {
                val primaryId = walletServices.pendingStore.getPending(accountId)?.primaryCardId
                    ?: scanResponse.card.cardId
                enterResumePrimaryScan(ResumeScanMode.VERIFY_FOR_STEP4, primaryId)
            }
            return
        }
        session.step4Snapshot = snapshot
        session.derivationQueries = snapshot.derivationQueries
        session.verificationTargets = snapshot.verificationTargets
        val verification = walletServices.addressVerifier.verify(accountId, scanResponse, session.verificationTargets)
        when (verification) {
            is AddressVerificationResult.Matched -> uiState.update {
                it.copy(
                    step = TangemImportStep.VERIFY_AND_CHOOSE,
                    verifiedNetworksCount = verification.verifiedNetworksCount,
                    verifiedBackupCardsCount = verifiedBackupCardsCount,
                    unsupportedAssets = snapshot.unsupportedAssets,
                    seedBackedUpConfirmed = false,
                )
            }
            is AddressVerificationResult.IncompleteDerivation -> {
                events.trySend(TangemImportEvent.ShowInfo(TangemImportInfoReason.INCOMPLETE_DERIVATION))
                val primaryId = walletServices.pendingStore.getPending(accountId)?.primaryCardId
                    ?: scanResponse.card.cardId
                enterResumePrimaryScan(ResumeScanMode.VERIFY_FOR_STEP4, primaryId)
            }
            is AddressVerificationResult.Mismatch -> {
                walletServices.clearPendingTangemImportUseCase.clear(accountId)
                session.primaryScanResponse = null
                uiState.update { it.copy(activeSheet = TangemImportSheet.AddressMismatch) }
            }
        }
    }

    private suspend fun loadSnapshotOrShowError(): Step4WalletSnapshot? = try {
        val snapshot = walletServices.accountProvider.loadStep4Snapshot(accountId)
        if (snapshot == null) invalidator.invalidateAndClose()
        snapshot
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC, e.message))
        null
    }

    private suspend fun saveAwaitingBackupPending(
        primaryCardId: String,
        primaryWalletPublicKeys: Set<String>,
    ): Boolean = walletServices.pendingStore.save(
        PendingTangemImport(
            sourceAccountId = accountId,
            primaryCardId = primaryCardId,
            primaryWalletPublicKeys = primaryWalletPublicKeys,
            backupCardIds = emptyList(),
            linkedBackupCount = 0,
            stage = TangemImportStage.AWAITING_BACKUP,
        ),
    )

    private fun requireNfcReady(): Boolean = when {
        !hardwareServices.nfcStatusProvider.hasNfcHardware() -> {
            events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC))
            false
        }
        !hardwareServices.nfcStatusProvider.isNfcEnabled() -> {
            uiState.update { it.copy(activeSheet = TangemImportSheet.NfcOff) }
            false
        }
        else -> true
    }

    private fun requireOnline(isStep1: Boolean, retryAction: PendingRetryAction): Boolean {
        if (hardwareServices.connectivityManager.isConnected.value) return true
        showNoInternet(isStep1, retryAction)
        return false
    }

    private fun showNoInternet(isStep1: Boolean, retryAction: PendingRetryAction) {
        session.nextSheetId += 1
        uiState.update {
            it.copy(activeSheet = TangemImportSheet.NoInternet(isStep1, retryAction, instanceId = session.nextSheetId))
        }
    }

    private fun emitSdkErrorIfNotCancelled(error: Throwable) {
        if (error is TangemSdkError.UserCancelled) return
        val detail = (error as? TangemSdkError)?.let { sdkError ->
            sdkError.customMessage.takeIf { it.isNotBlank() && it != sdkError.code.toString() }
        }
        events.trySend(TangemImportEvent.ShowError(TangemImportErrorReason.GENERIC, detail))
    }

    private companion object {
        const val LAST_DIGITS_COUNT = 4
    }
}
