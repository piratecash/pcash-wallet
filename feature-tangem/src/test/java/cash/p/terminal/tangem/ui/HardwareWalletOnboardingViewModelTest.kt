package cash.p.terminal.tangem.ui

import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.tangem.domain.model.ProductType
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.usecase.BackupHardwareWalletUseCase
import cash.p.terminal.tangem.domain.usecase.ICreateHardwareWalletUseCase
import cash.p.terminal.tangem.domain.usecase.TangemCreateWalletsUseCase
import cash.p.terminal.tangem.domain.usecase.ValidateBackUseCase
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HardwareWalletOnboardingViewModelTest {

    private val scannedBeforeBackup = ScanResponse(
        card = card(Card.BackupStatus.NoBackup),
        productType = ProductType.Wallet2,
        walletData = null,
    )
    private val createHardwareWallet = mockk<ICreateHardwareWalletUseCase>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun onWriteFinalDataClicked_backupFinished_createsWalletWithStatusAfterBackup() {
        val viewModel = HardwareWalletOnboardingViewModel(
            tangemCreateWalletUseCase = mockk<TangemCreateWalletsUseCase>(relaxed = true) {
                every { tangemSdkManager.lastScanResponse } returns scannedBeforeBackup
            },
            backupHardwareWalletUseCase = mockk<BackupHardwareWalletUseCase> {
                coEvery { proceedBackup() } returns
                    CompletionResult.Success(card(Card.BackupStatus.Active(cardsCount = 2)))
                every { isBackupFinished() } returns true
            },
            createHardwareWalletUseCase = createHardwareWallet,
            resetToFactorySettingsUseCase = mockk(),
            validateBackUseCase = ValidateBackUseCase(),
            connectivityManager = mockk<IConnectivityManager> {
                every { isConnected } returns MutableStateFlow(true)
            },
        ).apply { accountName = "Tangem" }

        viewModel.onWriteFinalDataClicked()

        coVerify(exactly = 1) {
            createHardwareWallet("Tangem", scannedBeforeBackup, Card.BackupStatus.Active(cardsCount = 2))
        }
        assertTrue(viewModel.uiState.value.success)
    }

    private fun card(backupStatus: Card.BackupStatus): Card = mockk(relaxed = true) {
        every { this@mockk.backupStatus } returns backupStatus
    }
}
