package cash.p.terminal.modules.send.tron

import cash.p.terminal.core.ISendTronAdapter
import io.horizontalsystems.tronkit.TronKit.TransactionError
import io.horizontalsystems.tronkit.network.NodeResponseError
import org.jetbrains.compose.resources.StringResource
import io.mockk.mockkObject
import io.horizontalsystems.core.Translator
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.OfflineTronSignRequest
import cash.p.terminal.core.SignedOfflineTronTransaction
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.managers.RecentAddressManager
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.OfflineSignedTransactionDraft
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.modules.amount.SendAmountService
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.modules.send.mockConnectivityManager
import cash.p.terminal.modules.send.offline.OfflineSignState
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.xrate.XRateService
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
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.tronkit.models.AccountResources
import io.horizontalsystems.tronkit.models.Address as TronAddress
import io.horizontalsystems.tronkit.network.NowBlock
import io.horizontalsystems.tronkit.transaction.Fee
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.math.BigDecimal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import cash.p.terminal.wallet.MnemonicScheme

@OptIn(ExperimentalCoroutinesApi::class)
class SendTronViewModelTest : KoinTest {

    private interface TestSendTronAdapter : ISendTronAdapter, OfflineTransactionAdapter<SignedOfflineTronTransaction>

    private val dispatcher = UnconfinedTestDispatcher()
    private val adapter = mockk<TestSendTronAdapter>(relaxed = true)
    private val nowBlock = NowBlock(number = 100L, blockId = "00".repeat(32), timestamp = 1_700_000_000_000L)
    private val xRateService = mockk<XRateService>(relaxed = true)
    private val amountService = mockk<SendAmountService>(relaxed = true)
    private val addressService = mockk<SendTronAddressService>(relaxed = true)
    private val contactsRepository = mockk<ContactsRepository>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val payloadEncoder = mockk<OfflineTransactionPayloadEncoder>()
    private val offlineSignedTransactionRepository = mockk<OfflineSignedTransactionRepository>(relaxed = true)
    private val recentAddressManager = mockk<RecentAddressManager>(relaxed = true)
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val poisonAddressManager = mockk<PoisonAddressManager>(relaxed = true)
    private val locallyCreatedTransactionRepository = mockk<LocallyCreatedTransactionRepository>(relaxed = true)

    private lateinit var amountStateFlow: MutableStateFlow<SendAmountService.State>
    private lateinit var addressStateFlow: MutableStateFlow<SendTronAddressService.State>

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
    private val tron = Blockchain(BlockchainType.Tron, "TRON", null)
    private val trxToken = Token(
        coin = Coin(uid = "tron", name = "TRON", code = "TRX"),
        blockchain = tron,
        type = TokenType.Native,
        decimals = 6,
    )
    private val wallet = createWallet(trxToken)
    private val amount = BigDecimal("1.2")
    private val address = Address(TRON_ADDRESS)
    private val isConnected = MutableStateFlow(true)
    private val resourcesFlow = MutableStateFlow<AccountResources?>(null)

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single<IConnectivityManager> { mockConnectivityManager(isConnected) }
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

        every { amountService.stateFlow } returns amountStateFlow
        every { addressService.stateFlow } returns addressStateFlow
        every { contactsRepository.getContactsFiltered(any(), any()) } returns emptyList()
        every { xRateService.getRate(any()) } returns null
        every { xRateService.getRateFlow(any()) } returns flowOf<CurrencyValue>()
        every { balanceHiddenManager.balanceHiddenFlow } returns MutableStateFlow(false)
        every { poisonAddressManager.isAddressSuspicious(any(), any(), any()) } returns false
        every { payloadEncoder.encode(any()) } returns "payload"
        coEvery { offlineSignedTransactionRepository.save(any(), any()) } returns Unit
        every { adapter.trxBalanceData } returns BalanceData(available = BigDecimal.TEN)
        every { adapter.balanceData } returns BalanceData(available = BigDecimal.TEN)
        every { adapter.accountResourcesFlow } returns resourcesFlow
        every { adapter.accountActivationFees() } returns listOf(
            Fee.Bandwidth(points = 100, price = 1_000),
            Fee.AccountActivation(amount = 1_000_000),
        )
        every { adapterManager.getAdjustedBalanceData(any()) } returns null
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(Fee.Energy(required = 10, price = 2))
        coEvery { adapter.getNowBlock() } returns nowBlock
        coEvery { adapter.signOffline(any()) } returns SignedOfflineTronTransaction(
            rawHex = "deadbeef",
            txHash = TRON_TX_HASH,
            expiration = EXPIRATION,
        )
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
    fun onClickSignOffline_nativeTransaction_savesTronRetryMetadata() = runTest(dispatcher) {
        val draftSlot = slot<OfflineSignedTransactionDraft>()
        every { payloadEncoder.encode(capture(draftSlot)) } returns "payload"
        val viewModel = createViewModel()
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()
        viewModel.onNavigateToConfirmation()
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        assertSigned(viewModel)
        val draft = draftSlot.captured
        assertEquals(trxToken, draft.wallet.token)
        assertEquals(trxToken, draft.feeToken)
        assertEquals("deadbeef", draft.rawHex)
        assertEquals(TRON_TX_HASH, draft.txHash)
        assertEquals(amount, draft.amount)
        assertEquals(address.hex, draft.toAddress)
        assertEquals(EXPIRATION, draft.tronRetryMetadata?.expiration)
        coVerify { adapter.signOffline(match { it is OfflineTronSignRequest }) }
        verify {
            adapter.buildOfflineTransaction(
                amount = amount,
                to = match { it.base58 == TRON_ADDRESS },
                feeLimit = null,
                block = nowBlock,
                timestamp = any(),
                expiration = any(),
            )
        }
        coVerify { offlineSignedTransactionRepository.save(draft, "payload") }
    }

    @Test
    fun onClickSignOffline_trc20Transaction_passesFeeLimitAndSavesTrc20Wallet() = runTest(dispatcher) {
        val draftSlot = slot<OfflineSignedTransactionDraft>()
        every { payloadEncoder.encode(capture(draftSlot)) } returns "payload"
        val usdtToken = trc20Token()
        val viewModel = createViewModel(wallet = createWallet(usdtToken))
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()
        viewModel.onNavigateToConfirmation()
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        assertSigned(viewModel)
        val draft = draftSlot.captured
        assertEquals(usdtToken, draft.wallet.token)
        assertEquals(trxToken, draft.feeToken)
        assertEquals(EXPIRATION, draft.tronRetryMetadata?.expiration)
        verify {
            adapter.buildOfflineTransaction(
                amount = amount,
                to = match { it.base58 == TRON_ADDRESS },
                feeLimit = 20L,
                block = nowBlock,
                timestamp = any(),
                expiration = any(),
            )
        }
    }

    @Test
    fun onClickSignOffline_trc20AmountChangedWithoutReestimate_failsClosed() = runTest(dispatcher) {
        val viewModel = createViewModel(wallet = createWallet(trc20Token()))
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()

        // Going offline: the recipient/amount changes but the fee estimate can no longer be refreshed,
        // so the previously captured fee limit no longer matches the inputs being signed.
        coEvery { adapter.estimateFee(any(), any()) } throws RuntimeException("offline")
        viewModel.onEnterAmount(BigDecimal("2.5"))
        advanceUntilIdle()
        viewModel.onNavigateToConfirmation()
        advanceUntilIdle()

        viewModel.onClickSignOffline(OfflineTransactionFormat.Pcash)
        advanceUntilIdle()

        assertTrue(viewModel.offlineSignState is OfflineSignState.Failed)
        verify(exactly = 0) {
            adapter.buildOfflineTransaction(any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun onNavigateToConfirmation_accountActivationFee_includesActivationAndTotalFees() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(
            Fee.AccountActivation(amount = 1_000_000),
            Fee.Bandwidth(points = 10, price = 2),
        )
        val viewModel = createViewModel()

        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()
        viewModel.onNavigateToConfirmation()
        advanceUntilIdle()

        val confirmationData = checkNotNull(viewModel.confirmationData)
        assertEquals(BigDecimal("1.000000"), confirmationData.feeBreakdown?.activationFee)
        assertEquals(BigDecimal("1.000020"), confirmationData.fee)
    }

    @Test
    fun onEnterAddress_activatedRecipient_raisesLimitToBalanceMinusRecipientFee() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(Fee.Bandwidth(points = 269, price = 1_000))
        val viewModel = createViewModel()

        viewModel.onEnterAddress(address)
        advanceUntilIdle()

        assertEquals(BigDecimal("9.731000"), availableBalanceUpdates().last())
    }

    @Test
    fun onEnterAddress_estimateFailsAfterActivatedRecipient_resetsToDefaultLimit() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(Fee.Bandwidth(points = 269, price = 1_000))
        coEvery { adapter.estimateFee(any(), match { it.base58 == TRC20_CONTRACT }) } throws RuntimeException("offline")
        val viewModel = createViewModel()

        viewModel.onEnterAddress(address)
        advanceUntilIdle()
        viewModel.onEnterAddress(Address(TRC20_CONTRACT))
        runCurrent()

        assertEquals(DEFAULT_LIMIT, availableBalanceUpdates().last())
        isConnected.value = false
    }

    @Test
    fun onEnterAddress_estimateFailsOnce_retriesAndRaisesLimit() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any()) } throws RuntimeException("timeout") andThen
            listOf(Fee.Bandwidth(points = 269, price = 1_000))
        val viewModel = createViewModel()

        viewModel.onEnterAddress(address)
        advanceUntilIdle()

        assertEquals(BigDecimal("9.731000"), availableBalanceUpdates().last())
    }

    @Test
    fun onEnterAddress_offline_estimatesAfterReconnect() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(Fee.Bandwidth(points = 269, price = 1_000))
        isConnected.value = false
        val viewModel = createViewModel()

        viewModel.onEnterAddress(address)
        advanceUntilIdle()
        assertEquals(DEFAULT_LIMIT, availableBalanceUpdates().last())

        isConnected.value = true
        advanceUntilIdle()
        assertEquals(BigDecimal("9.731000"), availableBalanceUpdates().last())
    }

    @Test
    fun onEnterAddress_cleared_restoresDefaultLimit() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(Fee.Bandwidth(points = 269, price = 1_000))
        val viewModel = createViewModel()

        viewModel.onEnterAddress(address)
        advanceUntilIdle()
        viewModel.onEnterAddress(null)
        advanceUntilIdle()

        assertEquals(DEFAULT_LIMIT, availableBalanceUpdates().last())
    }

    @Test
    fun onEnterAddress_recipientChangedDuringEstimate_appliesOnlyLatestRecipient() = runTest(dispatcher) {
        val firstEstimate = CompletableDeferred<List<Fee>>()
        coEvery { adapter.estimateFee(any(), match { it.base58 == TRON_ADDRESS }) } coAnswers { firstEstimate.await() }
        coEvery { adapter.estimateFee(any(), match { it.base58 == TRC20_CONTRACT }) } returns
            listOf(Fee.AccountActivation(amount = 1_000_000), Fee.Bandwidth(points = 100, price = 1_000))
        val viewModel = createViewModel()

        viewModel.onEnterAddress(address)
        advanceUntilIdle()
        viewModel.onEnterAddress(Address(TRC20_CONTRACT))
        advanceUntilIdle()
        firstEstimate.complete(listOf(Fee.Bandwidth(points = 269, price = 1_000)))
        advanceUntilIdle()

        assertEquals(BigDecimal("8.900000"), availableBalanceUpdates().last())
        assertFalse(BigDecimal("9.731000") in availableBalanceUpdates())
    }

    @Test
    fun onEnterAddress_freeBandwidthCoversTransfer_raisesLimitToFullBalance() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any()) } returns
            listOf(Fee.Bandwidth(points = 269, price = 1_000, source = Fee.Bandwidth.Source.Free))
        val viewModel = createViewModel()

        viewModel.onEnterAddress(address)
        advanceUntilIdle()

        assertEquals(BigDecimal("10.000000"), availableBalanceUpdates().last())
    }

    @Test
    fun onEnterAddress_unactivatedRecipientWithStakedBandwidth_reservesOnlyActivation() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(
            Fee.Bandwidth(points = 269, price = 1_000, source = Fee.Bandwidth.Source.Staked, burnInSuns = 100_000),
            Fee.AccountActivation(amount = 1_000_000),
        )
        val viewModel = createViewModel()

        viewModel.onEnterAddress(address)
        advanceUntilIdle()

        assertEquals(BigDecimal("9.000000"), availableBalanceUpdates().last())
    }

    @Test
    fun accountResourcesFlow_emits_updatesUiState() = runTest(dispatcher) {
        val resources = AccountResources(energy = AccountResources.Resource(limit = 65_000, used = 1_000))
        val viewModel = createViewModel()

        resourcesFlow.value = resources
        advanceUntilIdle()

        assertEquals(resources, viewModel.uiState.resources)
        coVerify { adapter.refreshAccountResources() }
    }

    @Test
    fun onClickSend_trc20OwnEnergyCoversCall_signsFullEnergyCostAsFeeLimit() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(
            Fee.Energy(required = 64_895, price = 100, fromAccount = 64_895),
            Fee.Bandwidth(points = 345, price = 1_000, source = Fee.Bandwidth.Source.Free),
        )
        val viewModel = createViewModel(wallet = createWallet(trc20Token()))
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()
        viewModel.onNavigateToConfirmation()
        advanceUntilIdle()

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        assertEquals(BigDecimal.ZERO.setScale(6), viewModel.confirmationData?.fee)
        coVerify { adapter.send(amount, match { it.base58 == TRON_ADDRESS }, 6_489_500L) }
    }

    @Test
    fun onClickSendWithWarningCheck_tappedTwiceWhileSending_sendsOnce() = runTest(dispatcher) {
        val broadcast = CompletableDeferred<String>()
        coEvery { adapter.send(any(), any(), any()) } coAnswers { broadcast.await() }
        val viewModel = confirmedViewModel(wallet)

        viewModel.onClickSendWithWarningCheck()
        viewModel.onClickSendWithWarningCheck()
        broadcast.complete(TRON_TX_HASH)
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.send(any(), any(), any()) }
    }

    @Test
    fun onFeeWarningConfirmed_confirmedTwiceWhileSending_sendsOnce() = runTest(dispatcher) {
        every { adapterManager.getAdapterForToken<IBalanceAdapter>(trxToken) } returns null
        every { adapterManager.getAdjustedBalanceDataForToken(trxToken) } returns BalanceData(BigDecimal.TEN)
        // An unconfined Main runs the base fee-balance collector before the subclass sets feeToken.
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val broadcast = CompletableDeferred<String>()
        coEvery { adapter.send(any(), any(), any()) } coAnswers { broadcast.await() }
        val viewModel = confirmedViewModel(createWallet(trc20Token()))
        viewModel.onClickSendWithWarningCheck()
        assertNotNull(viewModel.feeWarningData)

        viewModel.onFeeWarningConfirmed()
        viewModel.onFeeWarningConfirmed()
        broadcast.complete(TRON_TX_HASH)
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.send(any(), any(), any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_maybeSent_warnsAndBlocksResend() = runTest(dispatcher) {
        stubTranslatorWithKeys()
        coEvery { adapter.send(any(), any(), any()) } throws
            TransactionMaybeSentException(TRON_TX_HASH, nodeAnswer = "SERVER_BUSY", cause = null)
        val viewModel = confirmedViewModel(wallet)

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        assertEquals(SendResult.MaybeSent(TRON_TX_HASH), viewModel.sendResult)
        val caution = viewModel.uiState.cautions.single()
        assertTrue(caution.isWarning())
        val description = caution.description.toString()
        assertTrue(description.contains("send_maybe_sent_description"))
        assertTrue(description.contains("send_maybe_sent_node_answer SERVER_BUSY"))
        assertFalse(viewModel.uiState.sendEnabled)
        coVerify { locallyCreatedTransactionRepository.markCreated(wallet, TRON_TX_HASH) }
        coVerify(exactly = 1) { adapter.send(any(), any(), any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_failedThenRetried_sendsAgain() = runTest(dispatcher) {
        coEvery { adapter.send(any(), any(), any()) } throws RuntimeException("refused") andThen TRON_TX_HASH
        val viewModel = confirmedViewModel(wallet)

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()
        assertTrue(viewModel.sendResult is SendResult.Failed)
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        assertEquals(SendResult.Sent(TRON_TX_HASH), viewModel.sendResult)
        coVerify(exactly = 2) { adapter.send(any(), any(), any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_rejectedByNetwork_showsReasonAndAllowsRetry() = runTest(dispatcher) {
        stubTranslatorWithKeys()
        coEvery { adapter.send(any(), any(), any()) } throws
            TransactionError.BroadcastFailed("CONTRACT_VALIDATE_ERROR", "no balance", TRON_TX_HASH) andThen TRON_TX_HASH
        val viewModel = confirmedViewModel(wallet)

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()
        val refused = viewModel.sendResult as SendResult.Failed
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        assertEquals("send_rejected_by_network no balance", refused.caution.s.toString())
        assertEquals(SendResult.Sent(TRON_TX_HASH), viewModel.sendResult)
    }

    @Test
    fun onClickSendWithWarningCheck_recipientNotSavedAfterSend_staysSent() = runTest(dispatcher) {
        coEvery { adapter.send(any(), any(), any()) } returns TRON_TX_HASH
        every { recentAddressManager.setRecentAddress(any(), any()) } throws IllegalStateException("database")
        val viewModel = confirmedViewModel(wallet)

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        assertEquals(SendResult.Sent(TRON_TX_HASH), viewModel.sendResult)
        coVerify(exactly = 1) { adapter.send(any(), any(), any()) }
    }

    @Test
    fun onNavigateToConfirmation_estimateFails_explainsAndBlocksSend() = runTest(dispatcher) {
        stubTranslatorWithKeys()
        mapOf(
            "CONTRACT_EXE_ERROR" to "tron_transaction_would_fail",
            "SERVER_BUSY" to "emergency_transfer_reason_busy",
        ).forEach { (code, text) ->
            coEvery { adapter.estimateFee(any(), any()) } throws NodeResponseError("node text", code)

            val viewModel = confirmedViewModel(createWallet(trc20Token()))

            assertEquals(text, viewModel.uiState.cautions.single().s.toString())
            assertFalse(viewModel.uiState.sendEnabled)
        }
    }

    @Test
    fun onEnterAddress_trc20_doesNotUpdateLimit() = runTest(dispatcher) {
        val viewModel = createViewModel(wallet = createWallet(trc20Token()))

        viewModel.onEnterAddress(address)
        advanceUntilIdle()

        verify(exactly = 0) { amountService.updateAvailableBalance(any()) }
    }

    @Test
    fun offlineSignSupported_watchAccount_returnsFalse() {
        val watchWallet = createWallet(trxToken, account(AccountType.TronAddress(TRON_ADDRESS)))

        val viewModel = createViewModel(wallet = watchWallet)

        assertFalse(viewModel.offlineSignSupported)
    }

    private fun TestScope.confirmedViewModel(wallet: Wallet): SendTronViewModel {
        val viewModel = createViewModel(wallet = wallet)
        viewModel.onEnterAddress(address)
        viewModel.onEnterAmount(amount)
        advanceUntilIdle()
        viewModel.onNavigateToConfirmation()
        advanceUntilIdle()
        return viewModel
    }

    private fun createViewModel(
        wallet: Wallet = this.wallet,
        feeToken: Token = trxToken,
    ) = SendTronViewModel(
        wallet = wallet,
        sendToken = wallet.token,
        feeToken = feeToken,
        adapter = adapter,
        xRateService = xRateService,
        amountService = amountService,
        addressService = addressService,
        coinMaxAllowedDecimals = wallet.token.decimals,
        contactsRepo = contactsRepository,
        showAddressInput = true,
        address = null,
        adapterManager = adapterManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
        recentAddressManager = recentAddressManager,
        offlineTransactionPayloadEncoder = payloadEncoder,
        offlineSignedTransactionRepository = offlineSignedTransactionRepository,
    )

    private fun availableBalanceUpdates(): List<BigDecimal> {
        val updates = mutableListOf<BigDecimal>()
        verify(atLeast = 0) { amountService.updateAvailableBalance(capture(updates)) }
        return updates
    }

    private fun assertSigned(viewModel: SendTronViewModel) {
        when (val state = viewModel.offlineSignState) {
            is OfflineSignState.Signed -> Unit
            is OfflineSignState.Failed -> fail(state.caution.s.toString())
            else -> fail(state.toString())
        }
    }

    private fun createAmountState(
        amount: BigDecimal? = null,
        canBeSend: Boolean = false,
    ) = SendAmountService.State(
        amount = amount,
        amountCaution = null,
        availableBalance = BigDecimal.TEN,
        canBeSend = canBeSend,
    )

    private fun createAddressState(
        address: Address? = null,
        canBeSend: Boolean = false,
    ) = SendTronAddressService.State(
        address = address,
        tronAddress = address?.let { TronAddress.fromBase58(it.hex) },
        addressError = null,
        canBeSend = canBeSend,
    )

    private fun trc20Token() = Token(
        coin = Coin(uid = "tether", name = "Tether", code = "USDT"),
        blockchain = tron,
        type = TokenType.Eip20(TRC20_CONTRACT),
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

    private companion object {
        const val TRON_ADDRESS = "TLa2f6VPqDgRE67v1736s7bJ8Ray5wYjU7"
        const val TRC20_CONTRACT = "TXLAQ63Xg1NAzckPwKHvzw7CSEmLMEqcdj"
        const val TRON_TX_HASH = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789"
        const val EXPIRATION = 1_700_000_060_000L
        val DEFAULT_LIMIT = BigDecimal("8.900000")
    }
}

/** Every string reads as its key followed by the format arguments. */
internal fun stubTranslatorWithKeys() {
    mockkObject(Translator)
    every { Translator.getString(any(), *anyVararg()) } answers {
        (listOf(firstArg<StringResource>().key) + secondArg<Array<out Any>>()).joinToString(" ")
    }
}
