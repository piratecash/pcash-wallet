package cash.p.terminal.modules.send.evm

import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.modules.premium.PremiumLossOperation
import cash.p.terminal.modules.premium.PremiumLossSheetState
import cash.p.terminal.modules.premium.PremiumReserve
import cash.p.terminal.modules.premium.PremiumSpendGuard
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.reserve.PremiumReserveCheck
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.core.ISendEthereumAdapter
import cash.p.terminal.core.OfflineEvmSignRequest
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.ServiceStateFlow
import cash.p.terminal.core.SignedOfflineEvmTransaction
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.OfflineSignedTransactionDraft
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.modules.amount.AmountValidator
import cash.p.terminal.modules.amount.SendAmountService
import cash.p.terminal.modules.send.SendErrorInsufficientBalance
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.services.SendTransactionServiceEvm
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.modules.send.mockConnectivityManager
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.ethereumkit.models.Address as EvmAddress
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.math.BigDecimal
import java.math.BigInteger
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import cash.p.terminal.wallet.MnemonicScheme

@OptIn(ExperimentalCoroutinesApi::class)
abstract class SendEvmViewModelTestBase : KoinTest {

    internal interface TestSendEvmAdapter : ISendEthereumAdapter, OfflineTransactionAdapter<SignedOfflineEvmTransaction>

    protected val dispatcher = UnconfinedTestDispatcher()

    internal val adapter = mockk<TestSendEvmAdapter>(relaxed = true)
    protected val sendTransactionService = mockk<SendTransactionServiceEvm>(relaxed = true)
    private val xRateService = mockk<XRateService>(relaxed = true)
    private val amountService = mockk<SendAmountService>(relaxed = true)
    private val addressService = mockk<SendEvmAddressService>(relaxed = true)
    private val evmBlockchainManager = mockk<EvmBlockchainManager>()
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    protected val payloadEncoder = mockk<OfflineTransactionPayloadEncoder>()
    protected val offlineSignedTransactionRepository = mockk<OfflineSignedTransactionRepository>(relaxed = true)
    protected val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true)
    protected val locallyCreatedTransactionRepository =
        mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    protected val poisonAddressManager = mockk<PoisonAddressManager>(relaxed = true)
    protected val premiumSpendGuard = mockk<PremiumSpendGuard>()
    protected val walletFactory = WalletFactory(object : HardwareWalletTokenPolicy {
        override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType) = true
    })

    private lateinit var amountStateFlow: MutableStateFlow<SendAmountService.State>
    private lateinit var addressStateFlow: MutableStateFlow<SendEvmAddressService.State>
    protected lateinit var transactionSharedFlow: MutableSharedFlow<SendTransactionServiceState>
    private lateinit var transactionStateFlow: ServiceStateFlow<SendTransactionServiceState>

    protected val testAddress = Address("0xafcc12e4040615e7afe9fb4330eb3d9120acac05")
    protected val testAmount = BigDecimal("0.001")
    protected val testAccount = Account(
        id = "account-id",
        name = "Account",
        type = AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
    private val bnbCoin = Coin(uid = "binance-coin", name = "BNB", code = "BNB")
    protected val bnbToken = Token(
        coin = bnbCoin,
        blockchain = Blockchain(
            type = BlockchainType.BinanceSmartChain,
            name = "BNB Smart Chain",
            eip3091url = null
        ),
        type = TokenType.Native,
        decimals = 18
    )
    protected val bnbWallet = checkNotNull(walletFactory.create(bnbToken, testAccount, null))
    protected val testWallet = bnbWallet
    protected val testToken = bnbToken
    protected val testTransactionData = TransactionData(
        to = EvmAddress(testAddress.hex),
        value = BigDecimal.ZERO.toBigInteger(),
        input = ByteArray(0)
    )

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single<IConnectivityManager> { mockConnectivityManager() }
                single<UptimeProvider> { mockk(relaxed = true) }
                single { evmBlockchainManager }
                single { payloadEncoder }
                single { offlineSignedTransactionRepository }
                single { mockk<ContactsRepository>(relaxed = true) }
                single<IBalanceHiddenManager> { balanceHiddenManager }
                single<MarketKitWrapper> { marketKit }
                single { poisonAddressManager }
                single { locallyCreatedTransactionRepository }
                single { premiumSpendGuard }
            }
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)

        amountStateFlow = MutableStateFlow(createAmountState())
        addressStateFlow = MutableStateFlow(createAddressState())

        transactionSharedFlow = MutableSharedFlow(
            replay = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
        transactionSharedFlow.tryEmit(createTransactionServiceState())
        transactionStateFlow = ServiceStateFlow(transactionSharedFlow)

        every { amountService.stateFlow } returns amountStateFlow
        every { addressService.stateFlow } returns addressStateFlow
        every { sendTransactionService.stateFlow } returns transactionStateFlow
        every { xRateService.getRate(any()) } returns null
        every { xRateService.getRateFlow(any()) } returns flowOf<CurrencyValue>()
        every { evmBlockchainManager.getBaseToken(BlockchainType.BinanceSmartChain) } returns bnbToken
        every { balanceHiddenManager.balanceHiddenFlow } returns MutableStateFlow(false)
        every { adapter.getTransactionData(any(), any()) } returns testTransactionData
        coEvery { adapter.signOffline(any()) } returns SignedOfflineEvmTransaction(
            rawHex = "raw",
            txHash = "hash",
        )
        every { payloadEncoder.encode(any()) } returns "payload"
        coEvery { offlineSignedTransactionRepository.save(any(), any()) } returns Unit

        every { amountService.setAmount(any()) } answers {
            val amount = firstArg<BigDecimal?>()
            amountStateFlow.value = createAmountState(
                amount = amount,
                canBeSend = amount != null && amount > BigDecimal.ZERO
            )
        }
        every { addressService.setAddress(any()) } answers {
            val address = firstArg<Address?>()
            addressStateFlow.value = createAddressState(
                address = address,
                canBeSend = address != null
            )
        }
        coEvery { sendTransactionService.setSendTransactionData(any()) } answers {
            transactionSharedFlow.tryEmit(createTransactionServiceState(sendable = true))
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
        unmockkAll()
    }

    protected fun pirateWallet(): Wallet {
        val token = Token(
            coin = Coin(uid = "piratecash", name = "PirateCash", code = "PIRATE"),
            blockchain = bnbToken.blockchain,
            type = TokenType.Eip20(PremiumCoin.PIRATE.contract),
            decimals = 8,
        )
        every { premiumSpendGuard.reserve(testAccount, token) } returns
            flowOf(PremiumReserve(free = BigDecimal(2_000), reserve = BigDecimal(10_000)))
        return checkNotNull(walletFactory.create(token, testAccount, null))
    }

    internal fun createMaxViewModel(
        realAmountService: SendAmountService,
        wallet: Wallet = testWallet,
    ): SendEvmViewModel {
        emitEstimate(INITIAL_LIMIT, loading = true)
        coEvery { sendTransactionService.setSendTransactionData(any()) } returns Unit
        return createViewModel(wallet = wallet, amountService = realAmountService).also {
            it.onEnterAddress(testAddress)
        }
    }

    protected fun emitEstimate(limit: BigDecimal, loading: Boolean = false, retryAvailable: Boolean = false) {
        transactionSharedFlow.tryEmit(
            createTransactionServiceState(sendable = true).copy(
                availableBalance = limit,
                loading = loading,
                retryAvailable = retryAvailable,
            )
        )
    }

    internal fun createViewModel(
        wallet: Wallet = testWallet,
        sendToken: Token = wallet.token,
        amountService: SendAmountService = this.amountService,
    ) = SendEvmViewModel(
        wallet = wallet,
        sendToken = sendToken,
        adapter = adapter,
        sendTransactionService = sendTransactionService,
        xRateService = xRateService,
        amountService = amountService,
        addressService = addressService,
        coinMaxAllowedDecimals = sendToken.decimals,
        showAddressInput = true,
        address = null,
        adapterManager = adapterManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
    )

    private fun createAmountState(
        amount: BigDecimal? = null,
        canBeSend: Boolean = false
    ) = SendAmountService.State(
        amount = amount,
        amountCaution = null,
        availableBalance = BigDecimal.TEN,
        canBeSend = canBeSend
    )

    private fun createAddressState(
        address: Address? = null,
        canBeSend: Boolean = false
    ) = SendEvmAddressService.State(
        address = address,
        evmAddress = address?.let {
            EvmAddress(it.hex)
        },
        addressError = null,
        canBeSend = canBeSend
    )

    protected fun createTransactionServiceState(
        sendable: Boolean = false
    ) = SendTransactionServiceState(
        availableBalance = BigDecimal.TEN,
        networkFee = null,
        cautions = emptyList(),
        sendable = sendable,
        loading = false,
        fields = emptyList()
    )

    protected fun offlineSignRequest(transactionData: TransactionData) = OfflineEvmSignRequest(
        transactionData = transactionData,
        gasPrice = GasPrice.Legacy(1),
        gasLimit = 21_000,
        nonce = 1,
    )

    protected companion object {
        val INITIAL_LIMIT = BigDecimal("0.042749379115907840")
        val LOWER_LIMIT = BigDecimal("0.042740000000000000")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SendEvmViewModelTest : SendEvmViewModelTestBase() {

    @Test
    fun onClickSend_tappedTwiceWhileSending_sendsOnce() = runTest(dispatcher) {
        val broadcast = CompletableDeferred<Unit>()
        coEvery { sendTransactionService.send(any()) } coAnswers {
            broadcast.await()
            mockk(relaxed = true)
        }
        val viewModel = createViewModel()

        viewModel.onClickSend()
        viewModel.onClickSend()
        broadcast.complete(Unit)
        advanceUntilIdle()

        coVerify(exactly = 1) { sendTransactionService.send(any()) }
    }

    @Test
    fun onClickSend_unknownOutcome_warnsAndBlocksResend() = runTest(dispatcher) {
        coEvery { sendTransactionService.send(any()) } throws
            TransactionMaybeSentException("0xhash", nodeAnswer = null, cause = null)
        val viewModel = createViewModel()

        repeat(2) {
            viewModel.onClickSend()
            advanceUntilIdle()
        }

        assertEquals(SendResult.MaybeSent("0xhash"), viewModel.sendResult)
        assertEquals(true, viewModel.sendCaution?.isWarning())
        coVerify(exactly = 1) { sendTransactionService.send(any()) }
    }

    @Test
    fun onClickSend_screenLeftWhileSending_finishesTheSend() = runTest(dispatcher) {
        val broadcast = CompletableDeferred<Unit>()
        coEvery { sendTransactionService.send(any()) } coAnswers {
            broadcast.await()
            mockk { every { getRecordUid() } returns "0xhash" }
        }
        val viewModel = createViewModel()

        viewModel.onClickSend()
        viewModel.viewModelScope.cancel()
        broadcast.complete(Unit)
        advanceUntilIdle()

        assertEquals(SendResult.Sent("0xhash"), viewModel.sendResult)
    }

    @Test
    fun onClickSend_recipientChangedWhileSending_remembersThePaidOne() = runTest(dispatcher) {
        val broadcast = CompletableDeferred<Unit>()
        coEvery { sendTransactionService.send(any()) } coAnswers {
            broadcast.await()
            mockk(relaxed = true)
        }
        val viewModel = createViewModel()
        viewModel.onEnterAddress(testAddress)

        viewModel.onClickSend()
        viewModel.onEnterAddress(Address("0x0000000000000000000000000000000000000001"))
        broadcast.complete(Unit)
        advanceUntilIdle()

        verify(exactly = 1) { poisonAddressManager.saveKnownAddress(any(), any(), any()) }
        verify(exactly = 1) { poisonAddressManager.saveKnownAddress(testAddress.hex, any(), any()) }
    }

    @Test
    fun canBeSend_amountFirstThenAddress_becomesTrue() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onEnterAmount(testAmount)
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.canBeSend)

        viewModel.onEnterAddress(testAddress)
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.canBeSend)
    }

    @Test
    fun canBeSend_addressFirstThenAmount_becomesTrue() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onEnterAddress(testAddress)
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.canBeSend)

        viewModel.onEnterAmount(testAmount)
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.canBeSend)
    }

    @Test
    fun canBeSend_onlyAmount_staysFalse() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onEnterAmount(testAmount)
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.canBeSend)
    }

    @Test
    fun canBeSend_onlyAddress_staysFalse() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onEnterAddress(testAddress)
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.canBeSend)
    }

    @Test
    fun updateSendTransactionData_amountChanges_recalculatesWithNewAmount() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onEnterAddress(testAddress)
            viewModel.onEnterAmount(testAmount)
            advanceUntilIdle()

            val newAmount = BigDecimal("0.005")
            viewModel.onEnterAmount(newAmount)
            advanceUntilIdle()

            verify(atLeast = 1) {
                adapter.getTransactionData(eq(newAmount), any())
            }
        }

    @Test
    fun updateSendTransactionData_addressChanges_recalculatesWithNewAddress() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onEnterAmount(testAmount)
            viewModel.onEnterAddress(testAddress)
            advanceUntilIdle()

            val newAddress = Address("0x1234567890abcdef1234567890abcdef12345678")
            viewModel.onEnterAddress(newAddress)
            advanceUntilIdle()

            verify(atLeast = 1) {
                adapter.getTransactionData(
                    any(),
                    eq(EvmAddress(newAddress.hex))
                )
            }
        }

    @Test
    fun canBeSend_transactionServiceNotSendable_staysFalse() = runTest(dispatcher) {
        coEvery { sendTransactionService.setSendTransactionData(any()) } answers {
            transactionSharedFlow.tryEmit(createTransactionServiceState(sendable = false))
        }

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onEnterAmount(testAmount)
        viewModel.onEnterAddress(testAddress)
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.canBeSend)
    }

    @Test
    fun onClickSignOffline_validTransaction_savesCurrentWallet() =
        runTest(dispatcher) {
            val draftSlot = slot<OfflineSignedTransactionDraft>()
            every { payloadEncoder.encode(capture(draftSlot)) } returns "payload"
            every { sendTransactionService.offlineSignRequest() } returns offlineSignRequest(testTransactionData)

            val viewModel = createViewModel()
            viewModel.onEnterAddress(testAddress)
            viewModel.onEnterAmount(testAmount)
            advanceUntilIdle()

            viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
            advanceUntilIdle()

            val draft = draftSlot.captured
            assertEquals(testToken, draft.wallet.token)
            assertEquals(bnbToken, draft.feeToken)
            assertEquals("raw", draft.rawHex)
            assertEquals("hash", draft.txHash)
            assertEquals(testAmount, draft.amount)
            assertEquals(testAddress.hex, draft.toAddress)
            assertTrue(draft.inputOutpoints.isEmpty())
            coVerify { offlineSignedTransactionRepository.save(draft, "payload") }
        }

    @Test
    fun onClickSignOffline_validTransaction_marksTransactionLocallyCreated() =
        runTest(dispatcher) {
            // The adapter yields the hash without the "0x" prefix, while transaction records
            // carry it — the mark must be written in the prefixed form or it never matches.
            val canonicalHash = "5d3f9c0f1e2d3a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3"
            coEvery { adapter.signOffline(any()) } returns SignedOfflineEvmTransaction(
                rawHex = "raw",
                txHash = canonicalHash,
            )
            every { sendTransactionService.offlineSignRequest() } returns offlineSignRequest(testTransactionData)

            val viewModel = createViewModel()
            viewModel.onEnterAddress(testAddress)
            viewModel.onEnterAmount(testAmount)
            advanceUntilIdle()

            viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
            advanceUntilIdle()

            coVerify {
                locallyCreatedTransactionRepository.markCreated(testWallet, "0x$canonicalHash")
            }
        }

    @Test
    fun followEstimatedLimit_maxAmountAndLowerEstimate_movesAmountOnce() = runTest(dispatcher) {
        val realAmountService = SendAmountService(AmountValidator(), "BNB", INITIAL_LIMIT)
        val viewModel = createMaxViewModel(realAmountService)
        viewModel.onEnterAmount(BigDecimal("0.04274937911590784"))

        emitEstimate(LOWER_LIMIT)

        assertEquals(0, LOWER_LIMIT.compareTo(realAmountService.stateFlow.value.availableBalance))
        assertEquals(0, LOWER_LIMIT.compareTo(realAmountService.stateFlow.value.amount))
        assertEquals(0, LOWER_LIMIT.compareTo(viewModel.maxAmountUnique?.amount))
        verify(exactly = 2) { adapter.getTransactionData(any(), any()) }

        viewModel.onEnterAmount(LOWER_LIMIT.stripTrailingZeros())
        emitEstimate(LOWER_LIMIT)

        verify(exactly = 2) { adapter.getTransactionData(any(), any()) }
    }

    @Test
    fun followEstimatedLimit_maxAmountAndHigherEstimate_followsUp() = runTest(dispatcher) {
        val realAmountService = SendAmountService(AmountValidator(), "BNB", INITIAL_LIMIT)
        val viewModel = createMaxViewModel(realAmountService)
        viewModel.onEnterAmount(INITIAL_LIMIT)
        val higher = BigDecimal("0.042749500000000000")

        emitEstimate(higher)

        assertEquals(0, higher.compareTo(realAmountService.stateFlow.value.amount))
        assertEquals(0, higher.compareTo(viewModel.maxAmountUnique?.amount))
    }

    @Test
    fun followEstimatedLimit_loadingOrError_keepsLimitAndAmount() = runTest(dispatcher) {
        val realAmountService = SendAmountService(AmountValidator(), "BNB", INITIAL_LIMIT)
        val viewModel = createMaxViewModel(realAmountService)
        viewModel.onEnterAmount(INITIAL_LIMIT)

        emitEstimate(LOWER_LIMIT, loading = true)
        emitEstimate(LOWER_LIMIT, retryAvailable = true)

        assertEquals(0, INITIAL_LIMIT.compareTo(realAmountService.stateFlow.value.availableBalance))
        assertEquals(0, INITIAL_LIMIT.compareTo(realAmountService.stateFlow.value.amount))
        assertNull(viewModel.maxAmountUnique)
        verify(exactly = 1) { adapter.getTransactionData(any(), any()) }
    }

    @Test
    fun followEstimatedLimit_manualAmountNoLongerFits_keepsAmountShowsCautionNoRequest() = runTest(dispatcher) {
        val realAmountService = SendAmountService(AmountValidator(), "BNB", INITIAL_LIMIT)
        val viewModel = createMaxViewModel(realAmountService)
        val manual = BigDecimal("0.0427494")
        viewModel.onEnterAmount(manual)

        emitEstimate(LOWER_LIMIT)

        assertEquals(manual, realAmountService.stateFlow.value.amount)
        assertTrue(viewModel.uiState.amountCaution is SendErrorInsufficientBalance)
        assertNull(viewModel.maxAmountUnique)
        verify(exactly = 1) { adapter.getTransactionData(any(), any()) }
    }

    @Test
    fun followEstimatedLimit_zeroLimit_keepsAmountShowsCaution() = runTest(dispatcher) {
        val realAmountService = SendAmountService(AmountValidator(), "BNB", INITIAL_LIMIT)
        val viewModel = createMaxViewModel(realAmountService)
        viewModel.onEnterAmount(INITIAL_LIMIT)

        emitEstimate(BigDecimal.ZERO)

        assertEquals(0, INITIAL_LIMIT.compareTo(realAmountService.stateFlow.value.amount))
        assertTrue(viewModel.uiState.amountCaution is SendErrorInsufficientBalance)
        assertNull(viewModel.maxAmountUnique)
    }

    @Test
    fun followEstimatedLimit_afterConfirmationSnapshot_waitsForResume() = runTest(dispatcher) {
        val realAmountService = SendAmountService(AmountValidator(), "BNB", INITIAL_LIMIT)
        val viewModel = createMaxViewModel(realAmountService)
        viewModel.onEnterAmount(INITIAL_LIMIT)

        viewModel.getConfirmationData()
        emitEstimate(LOWER_LIMIT)

        assertEquals(0, INITIAL_LIMIT.compareTo(realAmountService.stateFlow.value.availableBalance))
        assertEquals(0, INITIAL_LIMIT.compareTo(realAmountService.stateFlow.value.amount))
        assertNull(viewModel.maxAmountUnique)
        verify(exactly = 1) { adapter.getTransactionData(any(), any()) }

        viewModel.onAmountScreenResumed()

        assertEquals(0, LOWER_LIMIT.compareTo(realAmountService.stateFlow.value.amount))
        assertEquals(0, LOWER_LIMIT.compareTo(viewModel.maxAmountUnique?.amount))
    }

    @Test
    fun onEnterAmount_correctionEcho_consumesCorrectionWithoutRequest() = runTest(dispatcher) {
        val realAmountService = SendAmountService(AmountValidator(), "BNB", INITIAL_LIMIT)
        val viewModel = createMaxViewModel(realAmountService)
        viewModel.onEnterAmount(INITIAL_LIMIT)
        emitEstimate(LOWER_LIMIT)

        viewModel.onEnterAmount(checkNotNull(viewModel.maxAmountUnique).amount)

        assertNull(viewModel.maxAmountUnique)
        verify(exactly = 2) { adapter.getTransactionData(any(), any()) }
    }

    @Test
    fun onEnterAmount_correctionNotYetShown_dropsCorrectionKeepsManualAmount() = runTest(dispatcher) {
        val realAmountService = SendAmountService(AmountValidator(), "BNB", INITIAL_LIMIT)
        val viewModel = createMaxViewModel(realAmountService)
        viewModel.onEnterAmount(INITIAL_LIMIT)
        emitEstimate(LOWER_LIMIT)
        val manual = BigDecimal("0.01")

        viewModel.onEnterAmount(manual)

        assertNull(viewModel.maxAmountUnique)
        assertEquals(manual, realAmountService.stateFlow.value.amount)
    }

    @Test
    fun handleUpdatedAmountState_clearThenSameAmount_requestsAgain() = runTest(dispatcher) {
        val realAmountService = SendAmountService(AmountValidator(), "BNB", INITIAL_LIMIT)
        createMaxViewModel(realAmountService).apply {
            onEnterAmount(testAmount)
            onEnterAmount(null)
            onEnterAmount(testAmount)
        }

        verify(exactly = 2) { adapter.getTransactionData(eq(testAmount), any()) }
        verify(exactly = 1) { adapter.getTransactionData(eq(BigDecimal.ZERO), any()) }
    }

    @Test
    fun followEstimatedLimit_erc20Token_keepsLimit() = runTest(dispatcher) {
        val usdtToken = bnbToken.copy(
            coin = Coin(uid = "tether", name = "Tether", code = "USDT"),
            type = TokenType.Eip20("0x55d398326f99059ff775485246999027b3197955"),
        )
        val usdtWallet = checkNotNull(walletFactory.create(usdtToken, testAccount, null))
        val realAmountService = SendAmountService(AmountValidator(), "USDT", INITIAL_LIMIT)
        val viewModel = createMaxViewModel(realAmountService, usdtWallet)
        viewModel.onEnterAmount(INITIAL_LIMIT)

        emitEstimate(LOWER_LIMIT)

        assertEquals(0, INITIAL_LIMIT.compareTo(realAmountService.stateFlow.value.availableBalance))
        assertNull(viewModel.maxAmountUnique)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SendEvmViewModelPremiumTest : SendEvmViewModelTestBase() {

    @Test
    fun spendableForMax_forwardsAvailableBalanceToGuard() = runTest(dispatcher) {
        every { premiumSpendGuard.maxSpend(any(), any()) } answers {
            val reserve = firstArg<PremiumReserve>()
            val available = secondArg<BigDecimal>()
            reserve.free.min(available)
        }
        val viewModel = createViewModel(wallet = pirateWallet())

        assertEquals(BigDecimal(2_000), viewModel.spendableForMax(BigDecimal(12_000)))
        assertEquals(BigDecimal(1_500), viewModel.spendableForMax(BigDecimal(1_500)))
        assertEquals(true, viewModel.premiumHint()?.let { it.reserve == BigDecimal(10_000) })
    }

    @Test
    fun premiumHint_amountChangesWithEmptyRecipient_invalidatesComposeSnapshot() = runTest(dispatcher) {
        val cosaWallet = cosaWalletWithSafeFree(safeFreeCoins = 20, heldCoins = 120)
        val viewModel = createViewModel(wallet = cosaWallet)

        viewModel.onEnterAmount(BigDecimal(20))
        assertFalse(checkNotNull(viewModel.premiumHint()).amountExceedsFree)
        assertFalse(viewModel.uiState.canBeSend)

        val readObjects = mutableSetOf<Any>()
        val readSnapshot = Snapshot.takeSnapshot(readObserver = { readObjects.add(it) })
        try {
            readSnapshot.enter {
                assertFalse(checkNotNull(viewModel.premiumHint()).amountExceedsFree)
            }
        } finally {
            readSnapshot.dispose()
        }

        val invalidated = mutableSetOf<Any>()
        val applyObserver = Snapshot.registerApplyObserver { changed, _ ->
            invalidated.addAll(changed.intersect(readObjects))
        }
        try {
            viewModel.onEnterAmount(BigDecimal(22))
            Snapshot.sendApplyNotifications()
        } finally {
            applyObserver.dispose()
        }

        assertTrue(invalidated.isNotEmpty())
        assertTrue(checkNotNull(viewModel.premiumHint()).amountExceedsFree)
    }

    @Test
    fun premiumHint_selfTransferMixedCase_doesNotExceedFree() = runTest(dispatcher) {
        val sender = "0x00000000000000000000000000000000000000aa"
        val wallet = cosaWalletWithSafeFree(safeFreeCoins = 20, heldCoins = 120, senderAddress = sender)
        val viewModel = createViewModel(wallet = wallet)

        viewModel.onEnterAddress(Address(sender.uppercase()))
        viewModel.onEnterAmount(BigDecimal(50))

        assertFalse(checkNotNull(viewModel.premiumHint()).amountExceedsFree)
    }

    @Test
    fun premiumHint_externalRecipientAboveSafeFree_exceedsFree() = runTest(dispatcher) {
        val sender = "0x00000000000000000000000000000000000000aa"
        val wallet = cosaWalletWithSafeFree(safeFreeCoins = 20, heldCoins = 120, senderAddress = sender)
        val viewModel = createViewModel(wallet = wallet)

        viewModel.onEnterAddress(testAddress)
        viewModel.onEnterAmount(BigDecimal(22))

        assertTrue(checkNotNull(viewModel.premiumHint()).amountExceedsFree)
    }

    @Test
    fun canProceed_canBeSendFalseWithUnchangedDraft_returnsFalse() = runTest(dispatcher) {
        val viewModel = createViewModel(wallet = pirateWallet())
        viewModel.onEnterAddress(testAddress)
        viewModel.onEnterAmount(BigDecimal(2_000))
        val draft = viewModel.premiumDraft()
        assertTrue(viewModel.canProceed(draft))

        transactionSharedFlow.tryEmit(createTransactionServiceState(sendable = false))
        advanceUntilIdle()

        assertTrue(viewModel.isCurrent(draft))
        assertFalse(viewModel.canProceed(draft))
    }

    @Test
    fun premiumReserve_nullReserve_premiumHintIsNull() = runTest(dispatcher) {
        val token = pirateWallet().token
        every { premiumSpendGuard.reserve(testAccount, token) } returns flowOf(null)
        val viewModel = createViewModel(wallet = checkNotNull(walletFactory.create(token, testAccount, null)))
        viewModel.onEnterAmount(BigDecimal(50))

        assertNull(viewModel.premiumHint())
    }

    @Test
    fun otherPremiumBalanceHidden_readsOppositeCoinVisibility() = runTest(dispatcher) {
        every { balanceHiddenManager.isWalletBalanceHidden(TokenQuery.CosantaBnb.id) } returns true
        every { balanceHiddenManager.isWalletBalanceHidden(TokenQuery.PirateCashBnb.id) } returns false
        val viewModel = createViewModel(wallet = pirateWallet())

        assertTrue(viewModel.otherPremiumBalanceHidden)
    }

    @Test
    fun premiumLossSheet_enteredAmountAndAddress_checksThem() = runTest(dispatcher) {
        val wallet = pirateWallet()
        val sheet = PremiumLossSheetState(
            kind = PremiumLossKind.UNVERIFIED,
            operation = PremiumLossOperation.SEND,
            coin = PremiumCoin.PIRATE,
            amount = BigDecimal(3_000),
            free = null,
        )
        coEvery {
            premiumSpendGuard.sendLossSheet(testAccount, wallet.token, BigDecimal(3_000), testAddress.hex)
        } returns sheet
        val viewModel = createViewModel(wallet = wallet)
        viewModel.onEnterAddress(testAddress)
        viewModel.onEnterAmount(BigDecimal(3_000))

        assertEquals(sheet, viewModel.premiumLossSheet(viewModel.premiumDraft()))
    }

    @Test
    fun premiumLossSheet_amountEditedDuringCheck_noSheet() = runTest(dispatcher) {
        val wallet = pirateWallet()
        val viewModel = createViewModel(wallet = wallet)
        coEvery {
            premiumSpendGuard.sendLossSheet(testAccount, wallet.token, BigDecimal(2_000), testAddress.hex)
        } coAnswers {
            viewModel.onEnterAmount(BigDecimal.ONE)
            PremiumLossSheetState(
                kind = PremiumLossKind.PREMIUM_OFF,
                operation = PremiumLossOperation.SEND,
                coin = PremiumCoin.PIRATE,
                amount = BigDecimal(2_000),
                free = BigDecimal(1_000),
            )
        }
        viewModel.onEnterAddress(testAddress)
        viewModel.onEnterAmount(BigDecimal(2_000))

        assertNull(viewModel.premiumLossSheet(viewModel.premiumDraft()))
    }

    @Test
    fun isCurrent_amountEditedAfterTap_false() = runTest(dispatcher) {
        val viewModel = createViewModel(wallet = pirateWallet())
        viewModel.onEnterAddress(testAddress)
        viewModel.onEnterAmount(BigDecimal.ONE)
        val draft = viewModel.premiumDraft()

        viewModel.onEnterAmount(BigDecimal(2_000))

        assertFalse(viewModel.isCurrent(draft))
    }

    @Test
    fun isCurrent_recipientEditedAfterTap_false() = runTest(dispatcher) {
        val viewModel = createViewModel(wallet = pirateWallet())
        viewModel.onEnterAddress(testAddress)
        viewModel.onEnterAmount(BigDecimal.ONE)
        val draft = viewModel.premiumDraft()

        viewModel.onEnterAddress(Address("0x1234567890abcdef1234567890abcdef12345678"))

        assertFalse(viewModel.isCurrent(draft))
    }

    @Test
    fun isCurrent_formUnchanged_true() = runTest(dispatcher) {
        val viewModel = createViewModel(wallet = pirateWallet())
        viewModel.onEnterAddress(testAddress)
        viewModel.onEnterAmount(BigDecimal.ONE)

        assertTrue(viewModel.isCurrent(viewModel.premiumDraft()))
    }

    @Test
    fun premiumReserve_balanceChangesWhileOpen_reloadsFreeAmount() = runTest(dispatcher) {
        val balanceUpdates = MutableSharedFlow<Unit>()
        var balance = BigDecimal(12_000)
        every { adapter.balanceUpdatedFlow } returns balanceUpdates
        every { adapter.maxSpendableBalance } answers { balance }
        val wallet = pirateWallet()
        val viewModel = createViewModel(wallet = wallet)
        every { premiumSpendGuard.reserve(testAccount, wallet.token) } returns
            flowOf(PremiumReserve(free = BigDecimal(500), reserve = BigDecimal(10_000)))

        balance = BigDecimal(10_500)
        balanceUpdates.emit(Unit)
        assertEquals(BigDecimal(500), viewModel.premiumReserve?.free)

        every { premiumSpendGuard.reserve(testAccount, wallet.token) } returns flowOf(null)
        balance = BigDecimal(11_500)
        balanceUpdates.emit(Unit)
        assertNull(viewModel.premiumReserve)
    }

    private fun cosaWalletWithSafeFree(
        safeFreeCoins: Long,
        heldCoins: Long,
        senderAddress: String = "0x00000000000000000000000000000000000000aa",
    ): Wallet {
        val token = Token(
            coin = Coin(uid = "cosanta", name = "Cosanta", code = "COSA"),
            blockchain = bnbToken.blockchain,
            type = TokenType.Eip20(PremiumCoin.COSA.contract),
            decimals = 8,
        )
        val freeUnits = safeFreeCoins.toBigInteger() * UNITS_PER_COIN
        val heldUnits = heldCoins.toBigInteger() * UNITS_PER_COIN
        val check = PremiumReserveCheck(
            loss = null,
            free = mapOf(PremiumCoin.COSA to freeUnits),
            live = Holdings(BigInteger.ZERO, heldUnits),
            safeFree = mapOf(PremiumCoin.COSA to freeUnits),
            senderAddress = senderAddress,
            status = PremiumRuleStatus.LEGACY,
        )
        every { premiumSpendGuard.reserve(testAccount, token) } returns flowOf(
            PremiumReserve(
                free = BigDecimal(safeFreeCoins),
                reserve = BigDecimal(heldCoins - safeFreeCoins),
                safeFree = BigDecimal(safeFreeCoins),
                coin = PremiumCoin.COSA,
                check = check,
            )
        )
        return checkNotNull(walletFactory.create(token, testAccount, null))
    }
}
