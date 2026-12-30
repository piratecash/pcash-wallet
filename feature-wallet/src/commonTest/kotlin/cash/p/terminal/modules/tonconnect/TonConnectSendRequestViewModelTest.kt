package cash.p.terminal.modules.tonconnect

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.TonConnectManager
import cash.p.terminal.core.managers.TonKitManager
import cash.p.terminal.core.managers.TonKitWrapper
import cash.p.terminal.core.managers.toTonWalletFullAccess
import cash.p.terminal.core.storage.NftItemStorage
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TonWalletVersion
import com.tonapps.blockchain.ton.TonNetwork
import com.tonapps.wallet.data.core.entity.RawMessageEntity
import com.tonapps.wallet.data.core.entity.SendRequestEntity
import com.tonapps.wallet.data.tonconnect.entities.DAppEntity
import io.horizontalsystems.core.Translator
import io.horizontalsystems.sqlcipher.room.DatabaseKeyMismatchException
import io.horizontalsystems.sqlcipher.room.InsufficientDatabaseMigrationSpaceException
import io.horizontalsystems.tonkit.core.TonKit
import io.horizontalsystems.tonkit.core.TonWallet
import io.horizontalsystems.tonkit.core.TransactionSigner
import io.horizontalsystems.tonkit.models.SignTransaction
import io.horizontalsystems.tonkit.models.TransactionDetails
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import cash.p.terminal.wallet.MnemonicScheme

@OptIn(ExperimentalCoroutinesApi::class)
class TonConnectSendRequestViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val testScope = TestScope(dispatcher)
    private val account = Account(
        id = ACCOUNT_ID,
        name = "Ton",
        type = AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
    )
    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { account(ACCOUNT_ID) } returns account
        every { activeAccount } returns account
    }
    private val transactionSigner = mockk<TransactionSigner>()
    private val openScopes = MutableStateFlow(setOf(ACCOUNT_ID))
    private val tonConnectManager = mockk<TonConnectManager>(relaxed = true) {
        every { transactionSigner } returns this@TonConnectSendRequestViewModelTest.transactionSigner
        every { this@mockk.openScopes } returns this@TonConnectSendRequestViewModelTest.openScopes
        every { isOpen(any()) } answers { ACCOUNT_ID in this@TonConnectSendRequestViewModelTest.openScopes.value }
        coEvery { networkTimeSeconds() } returns null
        coEvery { badRequest(any()) } returns true
        coEvery { reject(any()) } returns true
        coEvery { approve(any(), any()) } returns true
    }
    private val offlineOperationGate = mockk<OfflineOperationGate> { every { isBlocked(any<Account>(), any()) } returns false }
    private val tonKit = mockk<TonKit>(relaxed = true) { every { account } returns null }
    private val tonKitManager = mockk<TonKitManager>()
    private val coinManager = mockk<ICoinManager>()
    private var requestValidUntil = deviceNowSeconds() + VALID_FOR_SECONDS
    private var validUntilReads = 0
    private val dApp = mockk<DAppEntity>(relaxed = true) { every { accountId } returns "" }
    private val unconfirmed = TonKit.WalletError.BroadcastUnconfirmed(MESSAGE_HASH, IOException("lost"))

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkStatic("cash.p.terminal.core.managers.TonKitManagerKt")
        every { any<Account>().toTonWalletFullAccess(any(), any(), any()) } returns mockk(relaxed = true)
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns "translated"
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun prepareEnv_migrationLacksSpace_showsKitUnavailableWithoutConfirm() = testScope.runTest {
        coEvery { tonKitManager.getNonActiveTonKitWrapper(account, TonWalletVersion.V4R2, any()) } throws
            InsufficientDatabaseMigrationSpaceException(requiredBytes = 2, availableBytes = 1)

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertIs<TonConnectSendRequestError.KitUnavailable>(viewModel.uiState.error)
        assertFalse(viewModel.uiState.confirmEnabled)
    }

    @Test
    fun prepareEnv_databaseKeyMismatch_showsKitUnavailableWithoutConfirm() = testScope.runTest {
        coEvery { tonKitManager.getNonActiveTonKitWrapper(account, TonWalletVersion.V4R2, any()) } throws
            DatabaseKeyMismatchException("account-id-MainNet", IllegalStateException("wrong key"))

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertIs<TonConnectSendRequestError.KitUnavailable>(viewModel.uiState.error)
        assertFalse(viewModel.uiState.confirmEnabled)
    }

    @Test
    fun reject_managerReportsClosedScope_doesNotCrashAndAnswersOnce() = testScope.runTest {
        coEvery { tonKitManager.getNonActiveTonKitWrapper(account, TonWalletVersion.V4R2, any()) } throws
            InsufficientDatabaseMigrationSpaceException(requiredBytes = 2, availableBytes = 1)
        val viewModel = createViewModel()
        advanceUntilIdle()
        coEvery { tonConnectManager.reject(any()) } returns false

        viewModel.reject()
        advanceUntilIdle()

        coVerify(exactly = 1) { tonConnectManager.reject(any()) }
    }

    @Test
    fun confirm_approveThrows_keepsSuccess() = testScope.runTest {
        coEvery { tonKitManager.getNonActiveTonKitWrapper(account, TonWalletVersion.V4R2, any()) } returns
            TonKitWrapper(tonKit, mockk(relaxed = true), TonWalletVersion.V4R2)
        // Stops prepareEnv before the coin lookup; confirm stays available.
        coEvery { transactionSigner.getDetails(any(), any<TonWallet.FullAccess>()) } throws
            IllegalStateException("no details")
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } returns "boc"
        val viewModel = createViewModel()
        advanceUntilIdle()
        coEvery { tonConnectManager.approve(any(), any()) } throws IllegalStateException("TON Connect unavailable")

        viewModel.confirm()
        advanceUntilIdle()

        coVerify(exactly = 1) { tonKit.send("boc") }
        assertTrue(viewModel.uiState.success)
    }

    @Test
    fun confirm_approveReturnsFalseAfterBroadcast_stillReportsSuccess() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } returns "boc"
        coEvery { tonConnectManager.approve(any(), any()) } returns false
        val viewModel = createViewModel()
        runCurrent()

        viewModel.confirm()
        runCurrent()

        coVerify(exactly = 1) { tonKit.send("boc") }
        assertTrue(viewModel.uiState.success)
    }

    @Test
    fun confirm_scopeClosedBeforeSigning_showsKitUnavailableAndNeverSigns() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        val viewModel = createViewModel()
        runCurrent()
        openScopes.value = emptySet()

        viewModel.confirm()
        runCurrent()

        assertIs<TonConnectSendRequestError.KitUnavailable>(viewModel.uiState.error)
        coVerify(exactly = 0) { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) }
        coVerify(exactly = 0) { tonConnectManager.approve(any(), any()) }
    }

    @Test
    fun uiState_scopeLeavesOpenScopes_disablesConfirmAndReject() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        val viewModel = createViewModel()
        runCurrent()
        assertTrue(viewModel.uiState.confirmEnabled)
        assertTrue(viewModel.uiState.rejectEnabled)

        openScopes.value = emptySet()
        runCurrent()

        assertFalse(viewModel.uiState.confirmEnabled)
        assertFalse(viewModel.uiState.rejectEnabled)
    }

    @Test
    fun uiState_openScopesChangeWhileDetailsLoad_keepsConfirmDisabled() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        val details = CompletableDeferred<TransactionDetails>()
        coEvery { transactionSigner.getDetails(any(), any<TonWallet.FullAccess>()) } coAnswers { details.await() }
        val viewModel = createViewModel()
        runCurrent()

        openScopes.value = setOf(ACCOUNT_ID, OTHER_SCOPE)
        runCurrent()

        assertFalse(viewModel.uiState.confirmEnabled)
        details.complete(mockk(relaxed = true))
        runCurrent()
        assertTrue(viewModel.uiState.confirmEnabled)
    }

    @Test
    fun prepareEnv_badRequestAnswerThrows_isCaughtAndErrorStays() = testScope.runTest {
        coEvery { tonConnectManager.badRequest(any()) } throws IllegalStateException("network down")

        val viewModel = createViewModel(recipient = RAW_RECIPIENT)
        runCurrent()

        assertIs<TonConnectSendRequestError.InvalidData>(viewModel.uiState.error)
    }

    @Test
    fun prepareEnv_badRequestReturnsFalse_keepsInvalidDataError() = testScope.runTest {
        coEvery { tonConnectManager.badRequest(any()) } returns false

        val viewModel = createViewModel(recipient = RAW_RECIPIENT)
        runCurrent()

        assertIs<TonConnectSendRequestError.InvalidData>(viewModel.uiState.error)
        coVerify(exactly = 1) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun confirm_w5Session_signsAndSendsWithW5WalletAndKit() = testScope.runTest {
        val w5Wallet = mockk<TonWallet.FullAccess>(relaxed = true)
        every { account.toTonWalletFullAccess(TonWalletVersion.W5, any(), any()) } returns w5Wallet
        coEvery { tonKitManager.getNonActiveTonKitWrapper(account, TonWalletVersion.W5, any()) } returns
            TonKitWrapper(tonKit, w5Wallet, TonWalletVersion.W5)
        // Stops prepareEnv before the coin lookup; confirm stays available.
        coEvery { transactionSigner.getDetails(any(), any<TonWallet.FullAccess>()) } throws
            IllegalStateException("no details")
        coEvery { transactionSigner.sign(any(), w5Wallet) } returns "boc"
        val viewModel = createViewModel(walletId = "$ACCOUNT_ID-w5")
        advanceUntilIdle()

        viewModel.confirm()
        advanceUntilIdle()

        coVerify(exactly = 1) { transactionSigner.sign(any(), w5Wallet) }
        coVerify(exactly = 1) { tonKit.send("boc") }
    }

    @Test
    fun prepareEnv_networkTimePastDeadlineDeviceClockNot_expiresAndRespondsBadRequest() = testScope.runTest {
        coEvery { tonConnectManager.networkTimeSeconds() } returns requestValidUntil + 1

        val viewModel = createViewModel()
        runCurrent()

        assertIs<TonConnectSendRequestError.Expired>(viewModel.uiState.error)
        assertFalse(viewModel.uiState.confirmEnabled)
        coVerify(exactly = 1) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun prepareEnv_deviceClockPastDeadlineNetworkTimeNot_staysConfirmable() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = deviceNowSeconds() - VALID_FOR_SECONDS
        coEvery { tonConnectManager.networkTimeSeconds() } returns requestValidUntil - 1

        val viewModel = createViewModel()
        runCurrent()

        assertNull(viewModel.uiState.error)
        assertTrue(viewModel.uiState.confirmEnabled)
        coVerify(exactly = 0) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun prepareEnv_networkTimeUnavailable_usesDeviceClock() = testScope.runTest {
        requestValidUntil = deviceNowSeconds() - VALID_FOR_SECONDS

        val viewModel = createViewModel()
        runCurrent()

        assertIs<TonConnectSendRequestError.Expired>(viewModel.uiState.error)
        coVerify(exactly = 1) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun prepareEnv_nftLookupFails_staysConfirmable() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        coEvery { nftItemStorage.items(any(), any()) } throws IllegalStateException("db closed")

        val viewModel = createViewModel()
        runCurrent()

        assertNull(viewModel.uiState.error)
        assertTrue(viewModel.uiState.confirmEnabled)
    }

    @Test
    fun prepareEnv_noDeadline_staysConfirmable() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE

        val viewModel = createViewModel()
        runCurrent()
        val readsAfterPreparation = validUntilReads
        advanceTimeBy(TICKS_AFTER_PREPARATION)
        runCurrent()

        assertEquals(readsAfterPreparation, validUntilReads, "no timer may poll a request without a deadline")
        assertNull(viewModel.uiState.error)
        assertTrue(viewModel.uiState.confirmEnabled)
        coVerify(exactly = 0) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun watchExpiry_deadlinePassesOnOpenScreen_disablesConfirmAndRespondsOnce() = testScope.runTest {
        stubPreparableRequest()
        val viewModel = createViewModel()
        runCurrent()
        assertTrue(viewModel.uiState.confirmEnabled)

        passDeadline()

        assertIs<TonConnectSendRequestError.Expired>(viewModel.uiState.error)
        assertFalse(viewModel.uiState.confirmEnabled)
        coVerify(exactly = 1) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun confirm_deadlinePassedBetweenChecks_throwsExpiredWithoutSigningAndRespondsOnce() = testScope.runTest {
        stubPreparableRequest()
        val viewModel = createViewModel()
        runCurrent()
        requestValidUntil = deviceNowSeconds() - VALID_FOR_SECONDS

        assertFailsWith<TonConnectSendRequestError.Expired> { viewModel.confirm() }
        passDeadline()

        assertIs<TonConnectSendRequestError.Expired>(viewModel.uiState.error)
        coVerify(exactly = 0) { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) }
        coVerify(exactly = 1) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun confirm_beforeDeadline_laterDeadlineDoesNotReportBadRequest() = testScope.runTest {
        stubPreparableRequest()
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } returns "boc"
        val viewModel = createViewModel()
        runCurrent()

        viewModel.confirm()
        runCurrent()
        passDeadline()

        coVerify(exactly = 1) { tonKit.send("boc") }
        assertFalse(viewModel.uiState.confirmEnabled)
        coVerify(exactly = 0) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun confirm_signingFailedThenDeadlinePasses_expiresAndRespondsBadRequest() = testScope.runTest {
        stubPreparableRequest()
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } throws
            IllegalStateException("signing cancelled")
        val viewModel = createViewModel()
        runCurrent()

        viewModel.confirm()
        runCurrent()
        assertTrue(viewModel.uiState.confirmEnabled)
        passDeadline()

        assertFalse(viewModel.uiState.confirmEnabled)
        assertIs<TonConnectSendRequestError.Expired>(viewModel.uiState.error)
        coVerify(exactly = 1) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun confirm_signingFailsAfterDeadline_expiresAndRespondsBadRequest() = testScope.runTest {
        stubPreparableRequest()
        val signing = CompletableDeferred<String>()
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } coAnswers { signing.await() }
        val viewModel = createViewModel()
        runCurrent()
        viewModel.confirm()
        runCurrent()
        passDeadline()
        coVerify(exactly = 0) { tonConnectManager.badRequest(any()) }

        signing.completeExceptionally(IllegalStateException("signing cancelled"))
        runCurrent()

        assertIs<TonConnectSendRequestError.Expired>(viewModel.uiState.error)
        coVerify(exactly = 1) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun confirm_sendFailsAfterSigning_deadlineDoesNotReportBadRequest() = testScope.runTest {
        stubPreparableRequest()
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } returns "boc"
        coEvery { tonKit.send("boc") } throws unconfirmed
        val viewModel = createViewModel()
        runCurrent()

        viewModel.confirm()
        runCurrent()
        passDeadline()

        assertFalse(viewModel.uiState.confirmEnabled)
        coVerify(exactly = 0) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun confirm_secondCallDuringSend_signsAndSendsOnce() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        val broadcast = CompletableDeferred<Unit>()
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } returns "boc"
        coEvery { tonKit.send("boc") } coAnswers { broadcast.await() }
        val viewModel = createViewModel()
        runCurrent()
        viewModel.confirm()
        runCurrent()

        viewModel.confirm()
        viewModel.reject()
        runCurrent()

        assertFalse(viewModel.uiState.confirmEnabled)
        assertFalse(viewModel.uiState.rejectEnabled)
        broadcast.complete(Unit)
        runCurrent()
        assertTrue(viewModel.uiState.success)
        coVerify(exactly = 1) { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) }
        coVerify(exactly = 1) { tonKit.send("boc") }
        coVerify(exactly = 0) { tonConnectManager.reject(any()) }
    }

    @Test
    fun confirm_afterSuccess_signsNothing() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } returns "boc"
        val viewModel = createViewModel()
        runCurrent()
        viewModel.confirm()
        runCurrent()

        viewModel.confirm()
        runCurrent()

        coVerify(exactly = 1) { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) }
    }

    @Test
    fun confirm_signingFails_offersBothButtonsAgainWithoutMessage() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        // Not an Exception, as every TonKit.WalletError.
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } throws Error("signing cancelled")
        val viewModel = createViewModel()
        runCurrent()

        viewModel.confirm()
        runCurrent()

        assertNull(viewModel.uiState.sendResult)
        assertTrue(viewModel.uiState.confirmEnabled)
        assertTrue(viewModel.uiState.rejectEnabled)
        coVerify(exactly = 0) { tonKit.send(any<String>()) }
    }

    @Test
    fun confirm_sendRefused_showsErrorReleasesRequestAndDeadlineRespondsBadRequestOnce() = testScope.runTest {
        stubPreparableRequest()
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } returns "boc"
        coEvery { tonKit.send("boc") } throws IllegalStateException("not accepted")
        val viewModel = createViewModel()
        runCurrent()

        viewModel.confirm()
        runCurrent()

        val failed = assertIs<SendResult.Failed>(viewModel.uiState.sendResult)
        assertEquals("not accepted", failed.caution.s.toString())
        assertNull(viewModel.uiState.error)
        assertTrue(viewModel.uiState.confirmEnabled)
        assertTrue(viewModel.uiState.rejectEnabled)
        coVerify(exactly = 0) { tonConnectManager.approve(any(), any()) }
        passDeadline()
        assertIs<TonConnectSendRequestError.Expired>(viewModel.uiState.error)
        coVerify(exactly = 1) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun confirm_unknownOutcome_warnsBlocksRepeatAndAnswersDApp() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } returns "boc"
        coEvery { tonKit.send("boc") } throws unconfirmed
        val viewModel = createViewModel()
        runCurrent()

        viewModel.confirm()
        runCurrent()
        viewModel.confirm()
        viewModel.reject()
        runCurrent()

        assertEquals(SendResult.MaybeSent(MESSAGE_HASH), viewModel.uiState.sendResult)
        assertEquals(HSCaution.Type.Warning, viewModel.uiState.caution?.type)
        assertFalse(viewModel.uiState.confirmEnabled)
        assertFalse(viewModel.uiState.rejectEnabled)
        coVerify(exactly = 1) { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) }
        coVerify(exactly = 1) { tonConnectManager.approve(match { it.dApp === dApp }, "boc") }
        coVerify(exactly = 0) { tonConnectManager.reject(any()) }
    }

    @Test
    fun confirm_screenClosedWhileBridgeIsSlow_showsSuccessFirstAndFinishesTheAnswer() = testScope.runTest {
        stubPreparableRequest()
        requestValidUntil = NO_DEADLINE
        val bridge = CompletableDeferred<Unit>()
        var answered = false
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } returns "boc"
        coEvery { tonConnectManager.approve(any(), any()) } coAnswers {
            bridge.await()
            answered = true
            true
        }
        val viewModel = createViewModel()
        runCurrent()
        viewModel.confirm()
        runCurrent()
        assertTrue(viewModel.uiState.success)

        viewModel.viewModelScope.cancel()
        bridge.complete(Unit)
        runCurrent()

        assertTrue(answered)
    }

    @Test
    fun confirm_secondCallAfterDeadlineWhileFirstStarted_doesNotReportBadRequest() = testScope.runTest {
        stubPreparableRequest()
        val signing = CompletableDeferred<String>()
        coEvery { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) } coAnswers { signing.await() }
        val viewModel = createViewModel()
        runCurrent()
        viewModel.confirm()
        runCurrent()
        passDeadline()

        viewModel.confirm()
        runCurrent()

        coVerify(exactly = 1) { transactionSigner.sign(any(), any<TonWallet.FullAccess>()) }
        coVerify(exactly = 0) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun reject_beforeDeadline_laterDeadlineDoesNotReportBadRequest() = testScope.runTest {
        stubPreparableRequest()
        val viewModel = createViewModel()
        runCurrent()

        assertTrue(viewModel.uiState.confirmEnabled)

        viewModel.reject()
        runCurrent()
        assertFalse(viewModel.uiState.confirmEnabled)
        assertFalse(viewModel.uiState.rejectEnabled)
        passDeadline()

        coVerify(exactly = 1) { tonConnectManager.reject(any()) }
        coVerify(exactly = 0) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun reject_whileFetchingNetworkTime_expiredOnArrivalDoesNotReportBadRequest() = testScope.runTest {
        val networkTime = CompletableDeferred<Long?>()
        coEvery { tonConnectManager.networkTimeSeconds() } coAnswers { networkTime.await() }
        createViewModel().also { runCurrent() }.reject()
        runCurrent()

        networkTime.complete(requestValidUntil + 1)
        runCurrent()

        coVerify(exactly = 1) { tonConnectManager.reject(any()) }
        coVerify(exactly = 0) { tonConnectManager.badRequest(any()) }
    }

    @Test
    fun reject_duringPreparation_deadlineDoesNotReportBadRequest() = testScope.runTest {
        stubPreparableRequest()
        val details = CompletableDeferred<TransactionDetails>()
        coEvery { transactionSigner.getDetails(any(), any<TonWallet.FullAccess>()) } coAnswers { details.await() }
        val viewModel = createViewModel()
        runCurrent()

        viewModel.reject()
        runCurrent()
        details.complete(mockk(relaxed = true))
        runCurrent()
        passDeadline()

        assertFalse(viewModel.uiState.confirmEnabled)
        coVerify(exactly = 1) { tonConnectManager.reject(any()) }
        coVerify(exactly = 0) { tonConnectManager.badRequest(any()) }
    }

    private val nftItemStorage = mockk<NftItemStorage>(relaxed = true)

    /** Lets prepareEnv finish without an error, so Confirm is offered and the timer runs. */
    private fun stubPreparableRequest() {
        coEvery { tonKitManager.getNonActiveTonKitWrapper(account, TonWalletVersion.V4R2, any()) } returns
            TonKitWrapper(tonKit, mockk(relaxed = true), TonWalletVersion.V4R2)
        coEvery { transactionSigner.getDetails(any(), any<TonWallet.FullAccess>()) } returns mockk(relaxed = true)
        val tonToken = mockk<Token>(relaxed = true) { every { type } returns TokenType.Native }
        every { coinManager.getToken(any()) } returns tonToken
    }

    private fun TestScope.passDeadline() {
        requestValidUntil = deviceNowSeconds() - VALID_FOR_SECONDS
        advanceTimeBy(TICKS_AFTER_PREPARATION)
        runCurrent()
    }

    private fun deviceNowSeconds() = System.currentTimeMillis() / 1000

    private fun createViewModel(walletId: String = ACCOUNT_ID, recipient: String = RECIPIENT) = TonConnectSendRequestViewModel(
        signTransaction = SignTransaction(
            sendRequest(walletId, recipient),
            dApp,
        ),
        accountManager = accountManager,
        tonConnectManager = tonConnectManager,
        tonKitManager = tonKitManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, testScope),
        hardwarePublicKeyStorage = mockk<IHardwarePublicKeyStorage>(relaxed = true),
        offlineOperationGate = offlineOperationGate,
        coinManager = coinManager,
        nftItemStorage = nftItemStorage,
    )

    private fun sendRequest(walletId: String, recipient: String) = mockk<SendRequestEntity> {
        every { network } returns TonNetwork.MAINNET
        every { fromAccountId } returns null
        every { validUntil } answers {
            validUntilReads++
            requestValidUntil
        }
        every { messages } returns listOf(RawMessageEntity(recipient, 1, null, ""))
        every { dAppId } returns "$walletId:https://dapp.example"
    }

    private companion object {
        const val ACCOUNT_ID = "account-id"
        const val OTHER_SCOPE = "other-account"
        const val RECIPIENT = "UQD5mxRgCuRNLxKxeOjG6r14iSroLF5FtomPnet-sgP5xNJb"
        const val RAW_RECIPIENT = "0:5f6a"
        const val MESSAGE_HASH = "message-hash"
        const val VALID_FOR_SECONDS = 600
        // An open deadline keeps the expiry ticks alive, and runTest drains them forever on cleanup.
        const val NO_DEADLINE = 0L
        val TICKS_AFTER_PREPARATION = 3.seconds
    }
}
