package cash.p.terminal.modules.balance

import cash.p.terminal.modules.hardwarewallet.maskedWalletName
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationResult
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BalanceAccountsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val hardwareAccount = Account(
        id = "hw-1",
        name = "Tangem 1",
        type = AccountType.HardwareCard("card-1", 0, "key-1", 0),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
    private val activeAccountStateFlow =
        MutableStateFlow<ActiveAccountState>(ActiveAccountState.ActiveAccount(hardwareAccount))
    private val lockStateFlow = MutableStateFlow(HardwareCardLockState.LOCKED)
    private val nfcEnabledFlow = MutableStateFlow(true)
    private val balanceHiddenFlow = MutableStateFlow(false)
    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { activeAccountStateFlow } returns this@BalanceAccountsViewModelTest.activeAccountStateFlow
        every { activeAccount } returns hardwareAccount
    }
    private val verificationManager = mockk<HardwareCardVerificationManager>(relaxed = true) {
        every { activeAccountLockStateFlow } returns lockStateFlow
        every { nfcEnabledFlow } returns this@BalanceAccountsViewModelTest.nfcEnabledFlow
    }
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true) {
        every { balanceHiddenFlow } returns this@BalanceAccountsViewModelTest.balanceHiddenFlow
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun cardLockState_followsManagerFlow() = runTest(dispatcher) {
        val viewModel = BalanceAccountsViewModel(accountManager, verificationManager, balanceHiddenManager)
        assertEquals(HardwareCardLockState.LOCKED, viewModel.cardLockState)

        lockStateFlow.value = HardwareCardLockState.WRONG_CARD
        assertEquals(HardwareCardLockState.WRONG_CARD, viewModel.cardLockState)

        lockStateFlow.value = HardwareCardLockState.UNLOCKED
        assertEquals(HardwareCardLockState.UNLOCKED, viewModel.cardLockState)
    }

    @Test
    fun verifyActiveCard_success_emitsVerifiedAndResetsScanning() = runTest(dispatcher) {
        coEvery { verificationManager.verifyCard(hardwareAccount) } returns HardwareCardVerificationResult.SUCCESS
        val viewModel = BalanceAccountsViewModel(accountManager, verificationManager, balanceHiddenManager)
        val events = mutableListOf<BalanceAccountsViewModel.CardVerificationEvent>()
        val job = launch { viewModel.cardVerificationEvents.collect { events += it } }

        viewModel.verifyActiveCard()
        advanceUntilIdle()

        assertFalse(viewModel.isScanningCard)
        assertEquals(listOf(BalanceAccountsViewModel.CardVerificationEvent.Verified), events)
        job.cancel()
    }

    @Test
    fun verifyActiveCard_cancelledOrFailed_emitsNotScanned() = runTest(dispatcher) {
        coEvery { verificationManager.verifyCard(hardwareAccount) } returns
            HardwareCardVerificationResult.CANCELLED_OR_FAILED
        val viewModel = BalanceAccountsViewModel(accountManager, verificationManager, balanceHiddenManager)
        val events = mutableListOf<BalanceAccountsViewModel.CardVerificationEvent>()
        val job = launch { viewModel.cardVerificationEvents.collect { events += it } }

        viewModel.verifyActiveCard()
        advanceUntilIdle()

        assertFalse(viewModel.isScanningCard)
        assertEquals(listOf(BalanceAccountsViewModel.CardVerificationEvent.NotScanned), events)
        job.cancel()
    }

    @Test
    fun verifyActiveCard_wrongCardNfcDisabledOrAlreadyInProgress_emitsNoEvent() = runTest(dispatcher) {
        val viewModel = BalanceAccountsViewModel(accountManager, verificationManager, balanceHiddenManager)
        val events = mutableListOf<BalanceAccountsViewModel.CardVerificationEvent>()
        val job = launch { viewModel.cardVerificationEvents.collect { events += it } }

        listOf(
            HardwareCardVerificationResult.WRONG_CARD,
            HardwareCardVerificationResult.NFC_DISABLED,
            HardwareCardVerificationResult.ALREADY_IN_PROGRESS,
        ).forEach { result ->
            coEvery { verificationManager.verifyCard(hardwareAccount) } returns result
            viewModel.verifyActiveCard()
            advanceUntilIdle()
            assertFalse(viewModel.isScanningCard)
        }

        assertTrue(events.isEmpty())
        coVerify(exactly = 3) { verificationManager.verifyCard(hardwareAccount) }
        job.cancel()
    }

    @Test
    fun verifyActiveCard_noActiveAccount_doesNothing() = runTest(dispatcher) {
        every { accountManager.activeAccount } returns null
        val viewModel = BalanceAccountsViewModel(accountManager, verificationManager, balanceHiddenManager)

        viewModel.verifyActiveCard()
        advanceUntilIdle()

        assertFalse(viewModel.isScanningCard)
        coVerify(exactly = 0) { verificationManager.verifyCard(any()) }
    }

    @Test
    fun balanceHiddenFlow_masksWalletNameWhenHidden() {
        val viewModel = BalanceAccountsViewModel(accountManager, verificationManager, balanceHiddenManager)
        assertFalse(viewModel.balanceHiddenFlow.value)
        assertEquals("Tangem 1", maskedWalletName("Tangem 1", viewModel.balanceHiddenFlow.value))

        balanceHiddenFlow.value = true
        assertTrue(viewModel.balanceHiddenFlow.value)
        assertEquals("*****", maskedWalletName("Tangem 1", viewModel.balanceHiddenFlow.value))
    }
}
