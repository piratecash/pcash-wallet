package cash.p.terminal.modules.send.ton

import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.OfflineTonSignRequest
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.SignedOfflineTonTransaction
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TonOfflineAnchor
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.entities.Address
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.modules.send.mockConnectivityManager
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.tonkit.models.RecipientCommentKey
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.io.bytestring.ByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.ton.block.AddrStd
import org.ton.kotlin.crypto.PublicKeyEd25519
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class SendTonViewModelEncryptCommentTest {

    private interface TestSendTonAdapter : ISendTonAdapter, OfflineTransactionAdapter<SignedOfflineTonTransaction>

    private val dispatcher = UnconfinedTestDispatcher()
    private val adapter = mockk<TestSendTonAdapter>(relaxed = true) {
        every { canEncryptComments } returns true
    }
    private val amountService = mockk<SendTonAmountService>(relaxed = true)
    private val addressService = mockk<SendTonAddressService>(relaxed = true)
    private val feeService = mockk<SendTonFeeService>(relaxed = true)
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true)
    private val payloadEncoder = mockk<OfflineTransactionPayloadEncoder>(relaxed = true)
    private val uptimeProvider = mockk<UptimeProvider>(relaxed = true)

    private val amountStateFlow = MutableStateFlow(amountState(null))
    private val addressStateFlow = MutableStateFlow(addressState(null))
    private val feeStateFlow = MutableStateFlow(SendTonFeeService.State(feeStatus = null, inProgress = false))

    private val account = Account(
        id = "account-id",
        name = "Account",
        type = AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
    private val tonToken = Token(
        coin = Coin(uid = "toncoin", name = "Toncoin", code = "TON"),
        blockchain = Blockchain(BlockchainType.Ton, "TON", null),
        type = TokenType.Native,
        decimals = 9,
    )
    private val wallet = checkNotNull(
        WalletFactory(object : HardwareWalletTokenPolicy {
            override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType) = true
        }).create(tonToken, account, null)
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true) {
            every { balanceHiddenFlow } returns MutableStateFlow(false)
        }
        startKoin {
            modules(module {
                single<IConnectivityManager> { mockConnectivityManager() }
                single<UptimeProvider> { uptimeProvider }
                single<IBalanceHiddenManager> { balanceHiddenManager }
                single<MarketKitWrapper> { mockk(relaxed = true) }
                single { mockk<PoisonAddressManager>(relaxed = true) }
                single { mockk<LocallyCreatedTransactionRepository>(relaxed = true) }
                single { mockk<OfflineOperationGate>(relaxed = true) { every { isBlocked(any()) } returns false } }
            })
        }
        every { amountService.stateFlow } returns amountStateFlow
        every { addressService.stateFlow } returns addressStateFlow
        every { feeService.stateFlow } returns feeStateFlow
        every { amountService.setAmount(any()) } answers { amountStateFlow.value = amountState(firstArg()) }
        every { addressService.setAddress(any()) } answers { addressStateFlow.value = addressState(firstArg()) }
        every { uptimeProvider.uptime } returns 100_000L
        coEvery { adapter.fetchOfflineAnchor() } returns TonOfflineAnchor(seqno = 7, unixTimeSeconds = 1_700_000_000L)
        coEvery { adapter.signOffline(any()) } returns SignedOfflineTonTransaction(
            rawHex = "deadbeef",
            txHash = "hash",
            fee = FEE,
            validUntil = 1L,
            senderAddress = "sender",
            seqno = 7,
        )
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun canBeSend_restoredSwitchOnLookupFails_neverAcceptsPlainQuote() = runTest(dispatcher) {
        val lookup = CompletableDeferred<RecipientCommentKey>()
        coEvery { adapter.recipientCommentKey(any()) } coAnswers { lookup.await() }
        val viewModel = createViewModel()
        viewModel.onEncryptCommentChange(true)
        enterInputs(viewModel, ADDRESS_A)
        publishQuote(ADDRESS_A, encryptFor = null)

        assertFalse(viewModel.uiState.canBeSend)

        lookup.completeExceptionally(IllegalStateException("network"))
        advanceUntilIdle()
        publishQuote(ADDRESS_A, encryptFor = null)

        assertEquals(
            EncryptCommentUiState(checked = true, unavailableReason = null, checkFailed = true),
            viewModel.uiState.encryptComment,
        )
        assertFalse(viewModel.uiState.canBeSend)
        verify(exactly = 0) { feeService.setTonAddress(match { it != null }) }
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()
        coVerify(exactly = 0) { adapter.send(any(), any(), any(), any()) }
    }

    @Test
    fun canBeSend_lookupFailedThenSwitchOff_acceptsPlainQuote() = runTest(dispatcher) {
        val viewModel = failedLookupViewModel()

        viewModel.onEncryptCommentChange(false)
        advanceUntilIdle()
        publishQuote(ADDRESS_A, encryptFor = null)

        assertTrue(viewModel.uiState.canBeSend)
        verify { feeService.setTonAddress(match { it?.addrStd == ADDRESS_A.addrStd }) }
    }

    @Test
    fun canBeSend_lookupFailedThenCommentCleared_sendsWithoutComment() = runTest(dispatcher) {
        val viewModel = failedLookupViewModel()

        viewModel.onEnterMemo("")
        advanceUntilIdle()
        publishQuote(ADDRESS_A, encryptFor = null, memo = null)

        assertTrue(viewModel.uiState.canBeSend)
        verify { feeService.setTonAddress(match { it?.addrStd == ADDRESS_A.addrStd }) }
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()
        coVerify { adapter.send(AMOUNT, any(), null, null) }
    }

    @Test
    fun onRetryEncryptCommentCheck_keyArrives_sendsEncrypted() = runTest(dispatcher) {
        val viewModel = failedLookupViewModel()
        coEvery { adapter.recipientCommentKey(any()) } returns RecipientCommentKey.Available(KEY_A)

        viewModel.onRetryEncryptCommentCheck()
        advanceUntilIdle()
        publishQuote(ADDRESS_A, encryptFor = KEY_A)

        assertTrue(viewModel.uiState.canBeSend)
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()
        coVerify { adapter.send(AMOUNT, any(), MEMO, KEY_A) }
    }

    @Test
    fun onClickSend_encryptedComment_sendsWithKeyAndDraftWithoutMemo() = runTest(dispatcher) {
        coEvery { adapter.recipientCommentKey(any()) } returns RecipientCommentKey.Available(KEY_A)
        val viewModel = createViewModel()
        enterInputs(viewModel, ADDRESS_A)
        viewModel.onEncryptCommentChange(true)
        publishQuote(ADDRESS_A, encryptFor = KEY_A)

        assertTrue(viewModel.memoEncrypted)
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        verify { feeService.setEncryptFor(KEY_A) }
        coVerify { pendingRegistrar.register(match { it.memo == null }) }
        coVerify { adapter.send(AMOUNT, any(), MEMO, KEY_A) }
    }

    @Test
    fun onClickSend_lateKeyForPreviousAddress_sendsWithCurrentRecipientKey() = runTest(dispatcher) {
        val slowA = CompletableDeferred<Unit>()
        coEvery { adapter.recipientCommentKey(match { it.addrStd == ADDRESS_A.addrStd }) } coAnswers {
            withContext(NonCancellable) { slowA.await() }
            RecipientCommentKey.Available(KEY_A)
        }
        coEvery { adapter.recipientCommentKey(match { it.addrStd == ADDRESS_B.addrStd }) } returns
            RecipientCommentKey.Available(KEY_B)
        val viewModel = createViewModel()
        viewModel.onEncryptCommentChange(true)
        enterInputs(viewModel, ADDRESS_A)
        viewModel.onEnterAddress(address(ADDRESS_B))
        advanceUntilIdle()
        slowA.complete(Unit)
        advanceUntilIdle()
        publishQuote(ADDRESS_B, encryptFor = KEY_B)

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        coVerify(exactly = 0) { adapter.send(any(), any(), any(), KEY_A) }
        coVerify { adapter.send(AMOUNT, match { it.addrStd == ADDRESS_B.addrStd }, MEMO, KEY_B) }
    }

    @Test
    fun canBeSend_switchToggledOn_falseUntilEncryptedQuoteArrives() = runTest(dispatcher) {
        coEvery { adapter.recipientCommentKey(any()) } returns RecipientCommentKey.Available(KEY_A)
        val viewModel = createViewModel()
        enterInputs(viewModel, ADDRESS_A)
        publishQuote(ADDRESS_A, encryptFor = null)
        assertTrue(viewModel.uiState.canBeSend)

        viewModel.onEncryptCommentChange(true)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.canBeSend)

        publishQuote(ADDRESS_A, encryptFor = KEY_A)
        assertTrue(viewModel.uiState.canBeSend)
    }

    @Test
    fun onClickSignOffline_encryptedComment_requestCarriesRecipientKey() = runTest(dispatcher) {
        coEvery { adapter.recipientCommentKey(any()) } returns RecipientCommentKey.Available(KEY_A)
        val viewModel = createViewModel()
        enterInputs(viewModel, ADDRESS_A)
        viewModel.onEncryptCommentChange(true)
        publishQuote(ADDRESS_A, encryptFor = KEY_A)

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        coVerify {
            adapter.signOffline(match { it is OfflineTonSignRequest && it.memo == MEMO && it.encryptFor == KEY_A })
        }
    }

    private fun TestScope.failedLookupViewModel(): SendTonViewModel {
        coEvery { adapter.recipientCommentKey(any()) } throws IllegalStateException("network")
        val viewModel = createViewModel()
        viewModel.onEncryptCommentChange(true)
        enterInputs(viewModel, ADDRESS_A)
        advanceUntilIdle()
        check(viewModel.uiState.encryptComment?.checkFailed == true)
        return viewModel
    }

    private fun enterInputs(viewModel: SendTonViewModel, recipient: FriendlyAddress) {
        viewModel.onEnterMemo(MEMO)
        viewModel.onEnterAddress(address(recipient))
        viewModel.onEnterAmount(AMOUNT)
    }

    private fun publishQuote(recipient: FriendlyAddress, encryptFor: PublicKeyEd25519?, memo: String? = MEMO) {
        feeStateFlow.value = SendTonFeeService.State(
            feeStatus = FeeStatus.Success(FEE, FEE),
            inProgress = false,
            quote = TonFeeQuote(FEE, AMOUNT, recipient, memo, encryptFor = encryptFor),
        )
    }

    private fun createViewModel() = SendTonViewModel(
        wallet = wallet,
        sendToken = tonToken,
        feeToken = tonToken,
        adapter = adapter,
        xRateService = mockk<XRateService>(relaxed = true) {
            every { getRate(any()) } returns null
            every { getRateFlow(any()) } returns emptyFlow()
        },
        amountService = amountService,
        addressService = addressService,
        feeService = feeService,
        coinMaxAllowedDecimals = 9,
        contactsRepo = mockk(relaxed = true) { every { getContactsFiltered(any(), any(), any()) } returns emptyList() },
        showAddressInput = true,
        address = null,
        pendingRegistrar = pendingRegistrar,
        adapterManager = mockk<IAdapterManager>(relaxed = true),
        dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
        recentAddressManager = mockk(relaxed = true),
        offlineTransactionPayloadEncoder = payloadEncoder,
        offlineSignedTransactionRepository = mockk<OfflineSignedTransactionRepository>(relaxed = true),
        anchorService = TonOfflineAnchorService(adapter, uptimeProvider),
    )

    private fun amountState(amount: BigDecimal?) = SendTonAmountService.State(
        amount = amount,
        memo = null,
        amountCaution = null,
        availableBalance = BigDecimal.TEN,
        canBeSend = amount != null,
    )

    private fun addressState(address: Address?) = SendTonAddressService.State(
        address = address,
        tonAddress = address?.let { FriendlyAddress.parse(it.hex) },
        addressError = null,
        canBeSend = address != null,
    )

    private fun address(friendly: FriendlyAddress) =
        Address(friendly.addrStd.toString(userFriendly = true, bounceable = false))

    private companion object {
        val ADDRESS_A = FriendlyAddress(AddrStd(0, ByteArray(32) { 1 }), isBounceable = false)
        val ADDRESS_B = FriendlyAddress(AddrStd(0, ByteArray(32) { 2 }), isBounceable = false)
        val KEY_A = PublicKeyEd25519(ByteString(ByteArray(32) { 1 }))
        val KEY_B = PublicKeyEd25519(ByteString(ByteArray(32) { 2 }))
        val AMOUNT = BigDecimal("1.2")
        val FEE = BigDecimal("0.01")
        const val MEMO = "hello"
    }
}
