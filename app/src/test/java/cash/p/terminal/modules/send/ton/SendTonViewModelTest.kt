package cash.p.terminal.modules.send.ton

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.OfflineTonSignRequest
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.SignedOfflineTonTransaction
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TonOfflineAnchor
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.managers.RecentAddressManager
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.OfflineSignedTransactionDraft
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.offline.OfflineSignState
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.offline_transaction_anchor_required
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import com.tangem.common.core.TangemSdkError
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.tonkit.models.SignedTonMessage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import java.math.BigDecimal
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.modules.send.mockConnectivityManager
import cash.p.terminal.wallet.MnemonicScheme

@OptIn(ExperimentalCoroutinesApi::class)
class SendTonViewModelTest : KoinTest {

    private interface TestSendTonAdapter : ISendTonAdapter, OfflineTransactionAdapter<SignedOfflineTonTransaction>

    private val dispatcher = UnconfinedTestDispatcher()
    private val adapter = mockk<TestSendTonAdapter>(relaxed = true)
    private val xRateService = mockk<XRateService>(relaxed = true)
    private val amountService = mockk<SendTonAmountService>(relaxed = true)
    private val addressService = mockk<SendTonAddressService>(relaxed = true)
    private val feeService = mockk<SendTonFeeService>(relaxed = true)
    private val contactsRepository = mockk<ContactsRepository>(relaxed = true)
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val payloadEncoder = mockk<OfflineTransactionPayloadEncoder>()
    private val offlineSignedTransactionRepository = mockk<OfflineSignedTransactionRepository>(relaxed = true)
    private val recentAddressManager = mockk<RecentAddressManager>(relaxed = true)
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val poisonAddressManager = mockk<PoisonAddressManager>(relaxed = true)
    private val locallyCreatedTransactionRepository = mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private val uptimeProvider = mockk<UptimeProvider>()

    private lateinit var amountStateFlow: MutableStateFlow<SendTonAmountService.State>
    private lateinit var addressStateFlow: MutableStateFlow<SendTonAddressService.State>
    private lateinit var feeStateFlow: MutableStateFlow<SendTonFeeService.State>

    private val walletFactory = WalletFactory(object : HardwareWalletTokenPolicy {
        override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType) = true
    })
    private val account = Account(
        id = "account-id",
        name = "Account",
        type = AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
    private val ton = Blockchain(BlockchainType.Ton, "TON", null)
    private val tonToken = Token(
        coin = Coin(uid = "toncoin", name = "Toncoin", code = "TON"),
        blockchain = ton,
        type = TokenType.Native,
        decimals = 9,
    )
    private val wallet = checkNotNull(walletFactory.create(tonToken, account, null))
    private val amount = BigDecimal("1.2")
    private val address = Address(VALID_TON_ADDRESS)
    private val friendlyAddress = FriendlyAddress.parse(VALID_TON_ADDRESS)
    private val signedMessage = SignedTonMessage(boc = "boc", messageHash = "message-hash")
    private val signedTransaction = SignedOfflineTonTransaction(
        rawHex = "deadbeef",
        txHash = TON_MESSAGE_HASH,
        fee = BigDecimal("0.01"),
        validUntil = 1_700_000_300L,
        senderAddress = "EQSender",
        seqno = 7,
    )

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single<IConnectivityManager> { mockConnectivityManager() }
                single<UptimeProvider> { mockk(relaxed = true) }
                single<IBalanceHiddenManager> { balanceHiddenManager }
                single<MarketKitWrapper> { marketKit }
                single { poisonAddressManager }
                single { locallyCreatedTransactionRepository }
                single<IAppNumberFormatter> { mockk(relaxed = true) }
            }
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)

        amountStateFlow = MutableStateFlow(createAmountState())
        addressStateFlow = MutableStateFlow(createAddressState())
        feeStateFlow = MutableStateFlow(createFeeState())

        every { amountService.stateFlow } returns amountStateFlow
        every { addressService.stateFlow } returns addressStateFlow
        every { feeService.stateFlow } returns feeStateFlow
        every { contactsRepository.getContactsFiltered(any(), any()) } returns emptyList()
        every { xRateService.getRate(any()) } returns null
        every { xRateService.getRateFlow(any()) } returns flowOf<CurrencyValue>()
        every { balanceHiddenManager.balanceHiddenFlow } returns MutableStateFlow(false)
        every { poisonAddressManager.isAddressSuspicious(any(), any(), any()) } returns false
        every { payloadEncoder.encode(any()) } returns "payload"
        coEvery { offlineSignedTransactionRepository.save(any(), any()) } returns Unit
        coEvery { adapter.signOffline(any()) } returns signedTransaction
        coEvery { adapter.sign(any(), any(), any()) } returns signedMessage
        coEvery { adapter.fetchOfflineAnchor() } returns TonOfflineAnchor(
            seqno = 7,
            unixTimeSeconds = ANCHOR_UNIX_TIME,
        )
        every { uptimeProvider.uptime } returns 100_000L
        every { amountService.setAmount(any()) } answers {
            val value = firstArg<BigDecimal?>()
            amountStateFlow.value = createAmountState(
                amount = value,
                canBeSend = value != null && value > BigDecimal.ZERO,
            )
        }
        every { addressService.setAddress(any()) } answers {
            val value = firstArg<Address?>()
            addressStateFlow.value = createAddressState(
                address = value,
                canBeSend = value != null,
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun onClickSignOffline_tonTransaction_savesTonRetryMetadata() = runTest(dispatcher) {
        val draftSlot = slot<OfflineSignedTransactionDraft>()
        every { payloadEncoder.encode(capture(draftSlot)) } returns "payload"
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        val draft = draftSlot.captured
        assertEquals(tonToken, draft.wallet.token)
        assertEquals(tonToken, draft.feeToken)
        assertEquals("deadbeef", draft.rawHex)
        assertEquals(TON_MESSAGE_HASH, draft.txHash)
        assertEquals(amount, draft.amount)
        assertEquals(address.hex, draft.toAddress)
        assertEquals(BigDecimal("0.01"), draft.fee)
        assertEquals(1_700_000_300L, draft.tonRetryMetadata?.validUntil)
        assertEquals("EQSender", draft.tonRetryMetadata?.senderAddress)
        assertEquals(7, draft.tonRetryMetadata?.seqno)
        coVerify { offlineSignedTransactionRepository.save(draft, "payload") }
        coVerify {
            adapter.signOffline(
                match {
                    it is OfflineTonSignRequest &&
                            it.amount == amount &&
                            it.address.addrStd.toString(userFriendly = false) ==
                            friendlyAddress.addrStd.toString(userFriendly = false) &&
                            it.address.isBounceable == friendlyAddress.isBounceable &&
                            it.memo == null &&
                            it.seqno == 7 &&
                            it.validUntil == ANCHOR_UNIX_TIME + OFFLINE_TX_TTL_SECONDS &&
                            it.fee == BigDecimal("0.01")
                }
            )
        }
    }

    @Test
    fun onClickSignOffline_secondSignatureWithConsumedSeqno_failsWithAnchorRequired() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()
        assertTrue(viewModel.offlineSignState is OfflineSignState.Signed)

        // The refresh after signing re-fetches the same seqno, which a consumed
        // anchor must never accept — the second signature has to fail closed.
        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        val failed = viewModel.offlineSignState as OfflineSignState.Failed
        assertEquals(
            Res.string.offline_transaction_anchor_required,
            (failed.caution.s as TranslatableString.ResString).id,
        )
        coVerify(exactly = 1) { adapter.signOffline(any()) }
    }

    @Test
    fun onClickSignOffline_cancelledMidSigning_doesNotBurnAnchorForReplacementAttempt() = runTest(dispatcher) {
        val firstSignGate = gateFirstSignOffline()
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        viewModel.resetOfflineSignState()
        firstSignGate.complete(Unit) // cancelled attempt finishes signing only now
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        // The replacement attempt still owns seqno 7 — the cancelled one must not consume it.
        assertTrue(viewModel.offlineSignState is OfflineSignState.Signed)
        coVerify(exactly = 2) {
            adapter.signOffline(match { it is OfflineTonSignRequest && it.seqno == 7 })
        }
    }

    @Test
    fun onClickSignOffline_replacementStartsBeforeCancelledSignerFinishes_keepsSeqnoOwnership() = runTest(dispatcher) {
        val firstSignGate = gateFirstSignOffline()
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        viewModel.resetOfflineSignState()

        // The replacement starts while the abandoned attempt is still inside the signer.
        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()
        assertTrue(viewModel.offlineSignState is OfflineSignState.Signed)

        // The abandoned attempt finishes only now — it must not burn the replacement's anchor.
        firstSignGate.complete(Unit)
        advanceUntilIdle()

        assertTrue(viewModel.offlineSignState is OfflineSignState.Signed)
        coVerify(exactly = 2) {
            adapter.signOffline(match { it is OfflineTonSignRequest && it.seqno == 7 })
        }
    }

    @Test
    fun onClickSignOffline_resetWhileSavingSignedTransaction_persistsButDoesNotResurrectSignedState() =
        runTest(dispatcher) {
            // A queued io dispatcher distinct from Main materializes the io->main resume as a
            // real cancellation checkpoint — a single unconfined dispatcher would skip that
            // dispatch and let an incomplete fix (persisting outside the io block) pass.
            var saveCompleted = false
            coEvery { offlineSignedTransactionRepository.save(any(), any()) } coAnswers { saveCompleted = true }
            val viewModel = createViewModel(ioDispatcher = StandardTestDispatcher(testScheduler))
            every { payloadEncoder.encode(any()) } answers {
                // Runs after signing burned seqno 7 but before the transaction is saved.
                // The user taps Cancel here — the UI still shows "signing…" until the save
                // lands, so the tap is indistinguishable from cancelling an in-flight signature.
                viewModel.resetOfflineSignState()
                "payload"
            }
            viewModel.onEnterAddress(address)
            viewModel.onEnterAmount(amount)
            advanceUntilIdle()

            viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
            advanceUntilIdle()

            // A consumed seqno must imply a persisted transaction — otherwise the signature
            // is lost while the anchor stays burned, leaving no retry path on this screen.
            assertTrue(saveCompleted)
            // ...but the cancelled attempt must not resurrect Signed over the user's Idle:
            // a resurrected Signed auto-navigates to the abandoned transfer on the next entry.
            assertTrue(viewModel.offlineSignState is OfflineSignState.Idle)
            assertNull(viewModel.offlineSignedTransaction)
        }

    /**
     * Makes the FIRST signOffline call block non-cancellably (like hardware signing) until the returned gate
     * completes.
     */
    private fun gateFirstSignOffline(): CompletableDeferred<Unit> {
        val firstSignGate = CompletableDeferred<Unit>()
        var signCalls = 0
        coEvery { adapter.signOffline(any()) } coAnswers {
            // Hardware signing ignores outer cancellation; emulate with a non-cancellable wait.
            if (++signCalls == 1) withContext(NonCancellable) { firstSignGate.await() }
            signedTransaction
        }
        return firstSignGate
    }

    @Test
    fun onClickSignOffline_newSeqnoAfterConsume_signsAgain() = runTest(dispatcher) {
        coEvery { adapter.fetchOfflineAnchor() } returnsMany listOf(
            TonOfflineAnchor(seqno = 7, unixTimeSeconds = ANCHOR_UNIX_TIME),
            TonOfflineAnchor(seqno = 8, unixTimeSeconds = ANCHOR_UNIX_TIME + 60),
        )
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()
        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        assertTrue(viewModel.offlineSignState is OfflineSignState.Signed)
        coVerify { adapter.signOffline(match { it is OfflineTonSignRequest && it.seqno == 8 }) }
    }

    @Test
    fun onClickSendWithWarningCheck_onlinePath_sendsWithoutAnchorInvolvement() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        coVerifyOrder {
            adapter.sign(amount, any(), null)
            pendingRegistrar.register(match { it.txHash == signedMessage.messageHash })
            adapter.send(signedMessage)
        }
        coVerify(exactly = 0) { adapter.signOffline(any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_signingCancelledOnDevice_registersNothing() = runTest(dispatcher) {
        coEvery { adapter.sign(any(), any(), any()) } throws TangemSdkError.UserCancelled()
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        assertNull(viewModel.sendResult)
        coVerify(exactly = 0) { pendingRegistrar.register(any()) }
        coVerify(exactly = 0) { adapter.send(any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_sendFails_dropsTheRow() = runTest(dispatcher) {
        coEvery { pendingRegistrar.register(any()) } returns "row"
        coEvery { adapter.send(any()) } throws IllegalStateException("rejected")
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        coVerify { pendingRegistrar.deleteFailed("row") }
    }

    @Test
    fun onClickSendWithWarningCheck_unknownOutcome_warnsKeepsTheRowAndBlocksResend() = runTest(dispatcher) {
        coEvery { pendingRegistrar.register(any()) } returns "row"
        coEvery { adapter.send(any()) } throws
            TransactionMaybeSentException(signedMessage.messageHash, nodeAnswer = null, cause = null)
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        repeat(2) {
            viewModel.onClickSendWithWarningCheck()
            advanceUntilIdle()
        }

        assertEquals(SendResult.MaybeSent(signedMessage.messageHash), viewModel.sendResult)
        assertTrue(viewModel.sendCaution?.isWarning() == true)
        coVerify { pendingRegistrar.updateTxId("row", signedMessage.messageHash) }
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
        coVerify(exactly = 1) { adapter.send(any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_screenLeftWhileSending_finishesAndKeepsTheRow() = runTest(dispatcher) {
        coEvery { pendingRegistrar.register(any()) } returns "row"
        val broadcast = gateSend()
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSendWithWarningCheck()
        viewModel.viewModelScope.cancel()
        broadcast.complete(Unit)
        advanceUntilIdle()

        assertEquals(SendResult.Sent(), viewModel.sendResult)
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_recipientClearedWhileSending_staysSentToThePaidOne() = runTest(dispatcher) {
        coEvery { pendingRegistrar.register(any()) } returns "row"
        val broadcast = gateSend()
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSendWithWarningCheck()
        viewModel.onEnterAddress(null)
        broadcast.complete(Unit)
        advanceUntilIdle()

        assertEquals(SendResult.Sent(), viewModel.sendResult)
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
        verify(exactly = 1) { poisonAddressManager.saveKnownAddress(address.hex, any(), any()) }
    }

    @Test
    fun onClickSignOffline_jettonTransaction_savesJettonWalletAndNativeFeeToken() = runTest(dispatcher) {
        val draftSlot = slot<OfflineSignedTransactionDraft>()
        every { payloadEncoder.encode(capture(draftSlot)) } returns "payload"
        val jettonToken = jettonToken()
        val jettonWallet = createWallet(jettonToken)
        val viewModel = createViewModel(
            wallet = jettonWallet,
            feeToken = tonToken,
        )
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        val draft = draftSlot.captured
        assertEquals(jettonToken, draft.wallet.token)
        assertEquals(tonToken, draft.feeToken)
        assertEquals(BigDecimal("0.01"), draft.fee)
        assertEquals(amount, draft.amount)
        assertEquals(address.hex, draft.toAddress)
    }

    @Test
    fun onClickSignOffline_userCancelled_resetsStateSilently() = runTest(dispatcher) {
        coEvery { adapter.signOffline(any()) } throws TangemSdkError.UserCancelled()
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        assertEquals(OfflineSignState.Idle, viewModel.offlineSignState)
        coVerify(exactly = 0) { offlineSignedTransactionRepository.save(any(), any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_tappedTwiceWhileSending_sendsOnce() = runTest(dispatcher) {
        val broadcast = gateSend()
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        viewModel.onClickSendWithWarningCheck()
        viewModel.onClickSendWithWarningCheck()
        broadcast.complete(Unit)
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.send(any()) }
    }

    @Test
    fun onFeeWarningConfirmed_confirmedTwiceWhileSending_sendsOnce() = runTest(dispatcher) {
        val broadcast = gateSend()
        val viewModel = createJettonViewModelWithTonBalance(BigDecimal("0.1"))
        viewModel.onClickSendWithWarningCheck()
        assertNotNull(viewModel.feeWarningData)

        viewModel.onFeeWarningConfirmed()
        viewModel.onFeeWarningConfirmed()
        broadcast.complete(Unit)
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.send(any()) }
    }

    private fun gateSend(): CompletableDeferred<Unit> {
        val broadcast = CompletableDeferred<Unit>()
        coEvery { adapter.send(any()) } coAnswers { broadcast.await() }
        return broadcast
    }

    @Test
    fun offlineSignSupported_watchAccount_returnsFalse() {
        val watchAccount = account(AccountType.TonAddress(VALID_TON_ADDRESS))
        val watchWallet = createWallet(tonToken, watchAccount)

        val viewModel = createViewModel(wallet = watchWallet)

        assertFalse(viewModel.offlineSignSupported)
    }

    @Test
    fun createState_jettonRequiredTonAboveBalance_exposesRequiredTonAndKeepsCanBeSend() = runTest(dispatcher) {
        val viewModel = createJettonViewModelWithTonBalance(BigDecimal("0.05"))

        assertEquals(JETTON_REQUIRED_TON, viewModel.uiState.requiredTon)
        assertEquals(BigDecimal("0.01"), viewModel.uiState.fee)
        assertTrue(viewModel.uiState.canBeSend)
    }

    @Test
    fun isInsufficientFeeBalance_jettonTonBalanceBetweenFeeAndRequiredTon_returnsTrue() = runTest(dispatcher) {
        val viewModel = createJettonViewModelWithTonBalance(BigDecimal("0.05"))

        assertTrue(viewModel.isInsufficientFeeBalance(viewModel.uiState.requiredTon))
    }

    @Test
    fun isInsufficientFeeBalance_jettonTonBalanceAboveRequiredTon_returnsFalse() = runTest(dispatcher) {
        val viewModel = createJettonViewModelWithTonBalance(BigDecimal("0.1"))

        assertFalse(viewModel.isInsufficientFeeBalance(viewModel.uiState.requiredTon))
    }

    @Test
    fun isInsufficientFeeBalance_nativeTonWithoutBalance_returnsFalse() = runTest(dispatcher) {
        every { adapterManager.getAdjustedBalanceDataForToken(tonToken) } returns BalanceData(BigDecimal.ZERO)
        feeStateFlow.value = createFeeState(requiredTon = JETTON_REQUIRED_TON)
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        assertFalse(viewModel.isInsufficientFeeBalance(viewModel.uiState.requiredTon))
    }

    private fun TestScope.createJettonViewModelWithTonBalance(tonBalance: BigDecimal): SendTonViewModel {
        // BaseSendViewModel yields before reading feeToken; an unconfined Main would not suspend there.
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { adapterManager.getAdjustedBalanceDataForToken(tonToken) } returns BalanceData(tonBalance)
        every { adapterManager.getAdapterForToken<IBalanceAdapter>(tonToken) } returns null
        feeStateFlow.value = createFeeState(requiredTon = JETTON_REQUIRED_TON)
        val viewModel = createViewModel(wallet = createWallet(jettonToken()), feeToken = tonToken)
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()
        return viewModel
    }

    private fun createViewModel(
        wallet: Wallet = this.wallet,
        feeToken: Token = tonToken,
        ioDispatcher: CoroutineDispatcher = dispatcher,
    ) = SendTonViewModel(
        wallet = wallet,
        sendToken = wallet.token,
        feeToken = feeToken,
        adapter = adapter,
        xRateService = xRateService,
        amountService = amountService,
        addressService = addressService,
        feeService = feeService,
        coinMaxAllowedDecimals = wallet.token.decimals,
        contactsRepo = contactsRepository,
        showAddressInput = true,
        address = null,
        pendingRegistrar = pendingRegistrar,
        adapterManager = adapterManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher), io = ioDispatcher),
        recentAddressManager = recentAddressManager,
        offlineTransactionPayloadEncoder = payloadEncoder,
        offlineSignedTransactionRepository = offlineSignedTransactionRepository,
        anchorService = TonOfflineAnchorService(adapter, uptimeProvider),
    )

    private fun createAmountState(
        amount: BigDecimal? = null,
        canBeSend: Boolean = false,
    ) = SendTonAmountService.State(
        amount = amount,
        memo = null,
        amountCaution = null,
        availableBalance = BigDecimal.TEN,
        canBeSend = canBeSend,
    )

    private fun createAddressState(
        address: Address? = null,
        canBeSend: Boolean = false,
    ) = SendTonAddressService.State(
        address = address,
        tonAddress = address?.let { FriendlyAddress.parse(it.hex) },
        addressError = null,
        canBeSend = canBeSend,
    )

    private fun createFeeState(
        fee: BigDecimal = BigDecimal("0.01"),
        requiredTon: BigDecimal = fee,
    ) = SendTonFeeService.State(
        feeStatus = FeeStatus.Success(fee, requiredTon),
        inProgress = false,
        quote = TonFeeQuote(
            fee = fee,
            amount = amount,
            address = friendlyAddress,
            memo = null,
        ),
    )

    private fun jettonToken() = Token(
        coin = Coin(uid = "jetton", name = "Jetton", code = "JET"),
        blockchain = ton,
        type = TokenType.Jetton("EQJetton"),
        decimals = 6,
    )

    private fun createWallet(token: Token, account: Account = this.account) =
        checkNotNull(walletFactory.create(token, account, null))

    private fun account(type: AccountType) = Account(
        id = "account-${type::class.simpleName}",
        name = "Account",
        type = type,
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )

    companion object {
        const val VALID_TON_ADDRESS = "UQCYTBH7n8OnQ6BgOfdkNRWF7socLJb9U-JMRcoz3UpL_0V6"
        const val TON_MESSAGE_HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        const val ANCHOR_UNIX_TIME = 1_700_000_000L
        const val OFFLINE_TX_TTL_SECONDS = 6 * 60 * 60L
        val JETTON_REQUIRED_TON = BigDecimal("0.075")
    }
}
