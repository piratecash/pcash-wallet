package cash.p.terminal.tangem.ui.importwallet

import cash.p.terminal.navigation.HSPage
import cash.p.terminal.tangem.domain.usecase.TangemImportStage
import cash.p.terminal.tangem.domain.usecase.UnsupportedAssetItem
import com.tangem.operations.backup.BackupService

internal enum class TangemImportStep(val progressSegments: Int) {
    INTRO(0),
    RISKS(0),
    PRIMARY_CARD(1),
    RESUME_PRIMARY_SCAN(1),
    ADD_BACKUP(2),
    MORE_BACKUP(2),
    CREATE_ACCESS_CODE(3),
    FINALIZE_CARDS(3),
    VERIFY_AND_CHOOSE(4),
}

internal enum class ResumeScanMode {
    VERIFY_FOR_STEP4,
    VERIFY_FOR_FINALIZE,
    VERIFY_FOR_STEP2_OR_ACCESS_CODE,
    SCAN_FOR_ADD_BACKUP,
}

internal enum class PendingRetryAction {
    SCAN_PRIMARY,
    ADD_BACKUP,
    PROCEED_BACKUP,
}

internal sealed class TangemImportSheet {
    data object NfcOff : TangemImportSheet()
    data class IncompatibleCard(val isWallet1: Boolean) : TangemImportSheet()
    data class CardNotEmpty(val cardId: String) : TangemImportSheet()
    data class BackupCardNotEmpty(val cardId: String) : TangemImportSheet()
    data object BackupCardAlreadyHasBackup : TangemImportSheet()
    data class NoInternet(
        val isStep1: Boolean,
        val retryAction: PendingRetryAction,
        val instanceId: Long = 0L,
    ) : TangemImportSheet()

    data class IncompleteTransfer(
        val accountName: String,
        val stage: TangemImportStage,
    ) : TangemImportSheet()

    data object AddressMismatch : TangemImportSheet()
    data class ExternalBackupChanged(val cardId: String) : TangemImportSheet()
    data object BackupCardPublicKeyMismatch : TangemImportSheet()
}

internal enum class TangemImportErrorReason {
    GENERIC,
    ATTESTATION_FAILED,
    INCOMPLETE_DERIVATION,
}

internal enum class TangemImportInfoReason {
    PRIMARY_CARD_EMPTY_RESTARTED,
    INCOMPLETE_DERIVATION,
    UNSUPPORTED_ASSETS_CHANGED,
    SUPPORTED_CHAINS_CHANGED,
}

internal sealed class TangemImportEvent {
    data object Close : TangemImportEvent()
    data class NavigateToPage(val page: HSPage) : TangemImportEvent()
    data class NavigateToHardwareOnboarding(val accountName: String) : TangemImportEvent()
    data class FinishToBalance(val sourceDeletionWarning: Boolean) : TangemImportEvent()
    data class ShowError(
        val reason: TangemImportErrorReason,
        val detailMessage: String? = null,
    ) : TangemImportEvent()

    data class ShowInfo(val reason: TangemImportInfoReason) : TangemImportEvent()
}

internal sealed class TangemImportAction {
    data object BackPressed : TangemImportAction()
    data object IntroContinue : TangemImportAction()
    data class ToggleRisk(val index: Int) : TangemImportAction()
    data object ConfirmRisks : TangemImportAction()
    data object ScanPrimaryCard : TangemImportAction()
    data object AddBackup : TangemImportAction()
    data object FinishBackupAdding : TangemImportAction()
    data class ConfirmAccessCode(val code: String) : TangemImportAction()
    data object BackFromAccessCode : TangemImportAction()
    data object WriteFinalData : TangemImportAction()
    data class SelectDeleteSourceWallet(val delete: Boolean) : TangemImportAction()
    data class SetSeedBackedUpConfirmed(val confirmed: Boolean) : TangemImportAction()
    data object Finish : TangemImportAction()
    data object DismissSheet : TangemImportAction()
    data object CreateNewWalletFromSheet : TangemImportAction()
    data class ResetPrimaryCard(val cardId: String) : TangemImportAction()
    data class ResetBackupCard(val cardId: String) : TangemImportAction()
    data class RetryNoInternet(val retryAction: PendingRetryAction) : TangemImportAction()
    data object ContinueIncompleteTransfer : TangemImportAction()
    data object CancelIncompleteTransfer : TangemImportAction()
}

internal data class TangemImportUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val isInvalidated: Boolean = false,
    val step: TangemImportStep = TangemImportStep.INTRO,
    val accountName: String = "",
    val hasPassphrase: Boolean = false,
    val riskAcknowledgements: List<Boolean> = List(RISK_ITEMS_COUNT) { false },
    val primaryCardLast4: String = "",
    val backupCardIds: List<String> = emptyList(),
    val finalizeState: BackupService.State = BackupService.State.FinalizingPrimaryCard,
    val verifiedNetworksCount: Int = 0,
    val verifiedBackupCardsCount: Int = 1,
    val unsupportedAssets: List<UnsupportedAssetItem> = emptyList(),
    val deleteSourceWallet: Boolean = false,
    val seedBackedUpConfirmed: Boolean = false,
    val activeSheet: TangemImportSheet? = null,
) {
    val allRisksAccepted: Boolean
        get() = riskAcknowledgements.all { it }

    val finishEnabled: Boolean
        get() = !isBusy && (!deleteSourceWallet || seedBackedUpConfirmed)

    companion object {
        const val RISK_ITEMS_COUNT = 6
    }
}
