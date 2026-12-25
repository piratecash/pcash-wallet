package cash.p.terminal.feature.miniapp.ui.connect

import cash.p.terminal.feature.miniapp.domain.storage.IUniqueCodeStorage
import cash.p.terminal.feature.miniapp.domain.usecase.CheckRequiredTokensUseCase
import cash.p.terminal.feature.miniapp.domain.usecase.ConnectMiniAppWalletUseCase
import cash.p.terminal.feature.miniapp.domain.usecase.CreateRequiredTokensUseCase
import cash.p.terminal.feature.miniapp.domain.usecase.GetSpecialProposalDataUseCase
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.connect_mini_app_error_token_check
import cash.p.terminal.resources.hardware_wallet_not_detected_error
import cash.p.terminal.resources.tangem_card_not_scanned_snackbar
import cash.p.terminal.resources.tangem_wrong_card_title
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.balance.BalanceService
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationResult
import io.horizontalsystems.core.Translator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectMiniAppViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val accountsFlow = MutableSharedFlow<List<Account>>()
    private var accountsList: List<Account> = emptyList()
    private val checkPremiumUseCase = mockk<CheckPremiumUseCase> {
        coEvery { checkPremiumByBalanceForAccount(any(), any()) } returns PremiumType.NONE
    }
    private val checkRequiredTokensUseCase = mockk<CheckRequiredTokensUseCase> {
        coEvery { this@mockk.invoke(any()) } returns CheckRequiredTokensUseCase.Result(
            allTokens = emptyList(),
            missingTokens = emptyList(),
            missingTokenQueries = emptyList(),
        )
    }
    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { accountsFlow } returns this@ConnectMiniAppViewModelTest.accountsFlow
        every { accounts } answers { accountsList }
        every { account(any()) } answers { accountsList.find { it.id == firstArg<String>() } }
    }
    private val uniqueCodeStorage = mockk<IUniqueCodeStorage>(relaxed = true) {
        every { connectedAccountId } returns ""
    }
    private val verificationManager = mockk<HardwareCardVerificationManager>(relaxed = true) {
        every { isAccountLocked(any<Account>()) } returns false
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        startKoin {
            modules(module { single<HardwareCardVerificationManager> { verificationManager } })
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    fun shouldShowMiniAppWalletSelection_singletonAndChosenStates() {
        val item = WalletViewItem("hw-1", "Tangem", isPremium = false)
        assertTrue(
            shouldShowMiniAppWalletSelection(
                ConnectMiniAppUiState(walletItems = listOf(item), chosenAccountId = null)
            )
        )
        assertFalse(
            shouldShowMiniAppWalletSelection(
                ConnectMiniAppUiState(walletItems = listOf(item), chosenAccountId = "hw-1")
            )
        )
        assertFalse(
            shouldShowMiniAppWalletSelection(
                ConnectMiniAppUiState(walletItems = emptyList(), chosenAccountId = null)
            )
        )
    }

    @Test
    fun init_singleEligibleLockedTangemWithWatchWallet_showsPickerWithoutNeedsBackup() = runTest(dispatcher) {
        val tangem = hardwareAccount("hw-1")
        val watch = watchAccount("watch-1")
        accountsList = listOf(tangem, watch)
        every { verificationManager.isAccountLocked(tangem) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.needsBackup)
        assertNull(viewModel.uiState.chosenAccountId)
        assertEquals(listOf("hw-1"), viewModel.uiState.walletItems.map { it.accountId })
        assertEquals("hw-1", viewModel.uiState.preselectedAccountId)
        assertTrue(shouldShowMiniAppWalletSelection(viewModel.uiState))
        verify(exactly = 0) { accountManager.setActiveAccountId(any()) }
    }

    @Test
    fun init_multipleWalletsIncludingLockedTangem_keepsTangemVisible() = runTest(dispatcher) {
        val tangem = hardwareAccount("hw-1")
        val mnemonic = mnemonicAccount("mn-1")
        accountsList = listOf(tangem, mnemonic)
        every { verificationManager.isAccountLocked(tangem) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(listOf("hw-1", "mn-1"), viewModel.uiState.walletItems.map { it.accountId })
    }

    @Test
    fun onConfirmWalletSelectedClick_lockedTangemSuccess_verifiesBeforeTokenCheck() = runTest(dispatcher) {
        val tangem = hardwareAccount("hw-1")
        accountsList = listOf(tangem)
        every { verificationManager.isAccountLocked(tangem) } returns true
        coEvery { verificationManager.verifyAndActivateAccount(tangem) } returns HardwareCardVerificationResult.SUCCESS

        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onConfirmWalletSelectedClick()
        advanceUntilIdle()

        assertEquals("hw-1", viewModel.uiState.chosenAccountId)
        assertNull(viewModel.uiState.verificationErrorRes)
        assertEquals(ConnectMiniAppViewModel.STEP_SPECIAL_PROPOSAL, viewModel.uiState.currentStep)
        coVerifyOrder {
            verificationManager.verifyAndActivateAccount(tangem)
            checkRequiredTokensUseCase(tangem)
        }
    }

    @Test
    fun onConfirmWalletSelectedClick_lockedTangemFailures_stayOnPickerWithError() = runTest(dispatcher) {
        val tangem = hardwareAccount("hw-1")
        accountsList = listOf(tangem)
        every { verificationManager.isAccountLocked(tangem) } returns true
        val viewModel = createViewModel()
        advanceUntilIdle()

        listOf(
            HardwareCardVerificationResult.WRONG_CARD to Res.string.tangem_wrong_card_title,
            HardwareCardVerificationResult.NFC_DISABLED to Res.string.hardware_wallet_not_detected_error,
            HardwareCardVerificationResult.CANCELLED_OR_FAILED to Res.string.tangem_card_not_scanned_snackbar,
        ).forEach { (result, expectedRes) ->
            coEvery { verificationManager.verifyAndActivateAccount(tangem) } returns result
            viewModel.onConfirmWalletSelectedClick()
            advanceUntilIdle()

            assertNull(viewModel.uiState.chosenAccountId)
            assertEquals(expectedRes, viewModel.uiState.verificationErrorRes)
            assertTrue(shouldShowMiniAppWalletSelection(viewModel.uiState))
            viewModel.onVerificationErrorShown()
            assertNull(viewModel.uiState.verificationErrorRes)
        }

        coVerify(exactly = 0) { checkRequiredTokensUseCase(any()) }
    }

    @Test
    fun onConfirmWalletSelectedClick_alreadyInProgress_ignoredSilently() = runTest(dispatcher) {
        val tangem = hardwareAccount("hw-1")
        accountsList = listOf(tangem)
        every { verificationManager.isAccountLocked(tangem) } returns true
        coEvery { verificationManager.verifyAndActivateAccount(tangem) } returns
            HardwareCardVerificationResult.ALREADY_IN_PROGRESS

        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onConfirmWalletSelectedClick()
        advanceUntilIdle()

        assertNull(viewModel.uiState.chosenAccountId)
        assertNull(viewModel.uiState.verificationErrorRes)
        coVerify(exactly = 0) { checkRequiredTokensUseCase(any()) }
    }

    @Test
    fun onRetryTokenCheck_rechecksTokensAndClearsError() = runTest(dispatcher) {
        mockkObject(Translator)
        every { Translator.getString(Res.string.connect_mini_app_error_token_check) } returns "token check failed"
        val mnemonic = mnemonicAccount("mn-1")
        accountsList = listOf(mnemonic)
        coEvery { checkRequiredTokensUseCase(mnemonic) } throws IllegalStateException("boom") andThen
            CheckRequiredTokensUseCase.Result(emptyList(), emptyList(), emptyList())

        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals("token check failed", viewModel.uiState.tokenCheckError)

        viewModel.onRetryTokenCheck()
        advanceUntilIdle()

        assertNull(viewModel.uiState.tokenCheckError)
        assertEquals(ConnectMiniAppViewModel.STEP_SPECIAL_PROPOSAL, viewModel.uiState.currentStep)
        coVerify(exactly = 2) { checkRequiredTokensUseCase(mnemonic) }
    }

    @Test
    fun accountsFlowEmissionDuringSuspendedInitialCheck_updatesWalletList() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val tangemA = hardwareAccount("hw-1")
        val tangemB = hardwareAccount("hw-2")
        accountsList = listOf(tangemA)
        every { verificationManager.isAccountLocked(any<Account>()) } returns true
        coEvery { checkPremiumUseCase.checkPremiumByBalanceForAccount(tangemA) } coAnswers {
            gate.await()
            PremiumType.NONE
        }
        coEvery { checkPremiumUseCase.checkPremiumByBalanceForAccount(tangemB) } returns PremiumType.NONE

        val viewModel = createViewModel()
        accountsList = listOf(tangemA, tangemB)
        accountsFlow.emit(accountsList)
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("hw-1", "hw-2"), viewModel.uiState.walletItems.map { it.accountId })
    }

    @Test
    fun accountsFlowEmissionDuringSuspendedTokenCheck_doesNotSetTokenCheckError() = runTest(dispatcher) {
        val gate = CompletableDeferred<CheckRequiredTokensUseCase.Result>()
        val mnemonic = mnemonicAccount("mn-1")
        val tangem = hardwareAccount("hw-1")
        accountsList = listOf(mnemonic)
        every { verificationManager.isAccountLocked(tangem) } returns true
        coEvery { checkRequiredTokensUseCase(mnemonic) } coAnswers { gate.await() }

        val viewModel = createViewModel()
        advanceUntilIdle()

        accountsList = listOf(tangem)
        accountsFlow.emit(accountsList)
        advanceUntilIdle()

        assertNull(viewModel.uiState.tokenCheckError)
        assertFalse(viewModel.uiState.isCheckingTokens)
        assertNull(viewModel.uiState.chosenAccountId)
        assertEquals(listOf("hw-1"), viewModel.uiState.walletItems.map { it.accountId })
    }

    private fun createViewModel() = ConnectMiniAppViewModel(
        checkPremiumUseCase = checkPremiumUseCase,
        getSpecialProposalDataUseCase = mockk<GetSpecialProposalDataUseCase>(relaxed = true),
        checkRequiredTokensUseCase = checkRequiredTokensUseCase,
        createRequiredTokensUseCase = mockk<CreateRequiredTokensUseCase>(relaxed = true),
        connectMiniAppWalletUseCase = mockk<ConnectMiniAppWalletUseCase>(relaxed = true),
        accountManager = accountManager,
        marketKitWrapper = mockk<MarketKitWrapper>(relaxed = true),
        balanceService = mockk<BalanceService>(relaxed = true),
        uniqueCodeStorage = uniqueCodeStorage,
        input = null,
    )

    private fun hardwareAccount(id: String) = Account(
        id = id,
        name = "Tangem $id",
        type = AccountType.HardwareCard("card-$id", 0, "key-$id", 0),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = false,
    )

    private fun watchAccount(id: String) = Account(
        id = id,
        name = "Watch $id",
        type = AccountType.EvmAddress("0x0000000000000000000000000000000000000001"),
        origin = AccountOrigin.Restored,
        level = 0,
        isBackedUp = false,
    )

    private fun mnemonicAccount(id: String) = Account(
        id = id,
        name = "Wallet $id",
        type = AccountType.Mnemonic(List(11) { "abandon" } + "about", "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
}
