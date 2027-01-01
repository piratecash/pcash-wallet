package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.operations.backup.BackupService
import com.tangem.operations.backup.PrimaryCard
import com.tangem.sdk.extensions.init
import io.horizontalsystems.core.BackgroundManager
import kotlinx.coroutines.CompletableDeferred

internal class BackupHardwareWalletUseCase(
    private val backgroundManager: BackgroundManager,
    private val tangemSdkManager: TangemSdkManager
) {
    val addedBackupCardsCount: Int
        get() = backupService.addedBackupCardsCount

    private val backupService: BackupService by lazy {
        BackupService.init(tangemSdkManager.tangemSdk, backgroundManager.currentActivity!!)
    }

    suspend fun addBackup(primaryCard: PrimaryCard): CompletionResult<Card> {
        if (backupService.backupCardIds.isEmpty() && backupService.primaryCardId != null) {
            backupService.discardSavedBackup()
        }
        backupService.setPrimaryCard(primaryCard)
        // The SDK can report twice: a card error, then the dialog dismissed by the user. Only the first one counts.
        val result = CompletableDeferred<CompletionResult<Card>>()
        backupService.addBackupCard { result.complete(it) }
        return result.await()
    }

    fun setAccessCode(accessCode: String) {
        backupService.setAccessCode(accessCode)
    }

    suspend fun proceedBackup(): CompletionResult<Card> {
        val result = CompletableDeferred<CompletionResult<Card>>()
        backupService.proceedBackup { result.complete(it) }
        return result.await()
    }

    fun isBackupFinished() = backupService.currentState == BackupService.State.Finished
}
