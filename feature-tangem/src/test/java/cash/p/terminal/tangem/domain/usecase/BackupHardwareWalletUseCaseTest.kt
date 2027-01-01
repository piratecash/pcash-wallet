package cash.p.terminal.tangem.domain.usecase

import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.core.CompletionCallback
import com.tangem.common.core.TangemSdkError
import com.tangem.operations.backup.BackupService
import com.tangem.sdk.extensions.init
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class BackupHardwareWalletUseCaseTest {

    private val backupService = mockk<BackupService>(relaxed = true)
    private val cardError = CompletionResult.Failure<Card>(TangemSdkError.CardVerificationFailed())
    private val dialogDismissed = CompletionResult.Failure<Card>(TangemSdkError.UserCancelled())

    private lateinit var useCase: BackupHardwareWalletUseCase

    @Before
    fun setUp() {
        mockkStatic("com.tangem.sdk.extensions.BackupServiceKt")
        every { BackupService.init(any(), any()) } returns backupService
        useCase = BackupHardwareWalletUseCase(mockk(relaxed = true), mockk(relaxed = true))
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun addBackup_dialogDismissedAfterCardError_returnsCardError() = runTest {
        every { backupService.addBackupCard(any()) } answers {
            firstArg<CompletionCallback<Card>>().reportErrorThenDismissal()
        }

        assertSame(cardError, useCase.addBackup(mockk()))
    }

    @Test
    fun proceedBackup_dialogDismissedAfterCardError_returnsCardError() = runTest {
        every { backupService.proceedBackup(any(), any()) } answers {
            secondArg<CompletionCallback<Card>>().reportErrorThenDismissal()
        }

        assertSame(cardError, useCase.proceedBackup())
    }

    private fun CompletionCallback<Card>.reportErrorThenDismissal() {
        invoke(cardError)
        invoke(dialogDismissed)
    }
}
