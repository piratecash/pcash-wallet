package cash.p.terminal.modules.multiswap.sendtransaction.services

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.OfflineEvmSignRequest
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.adapters.BaseEvmAdapter
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.EvmKitManager
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.modules.evmfee.FeeSettingsError
import cash.p.terminal.modules.evmfee.GasData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.send.evm.settings.SendEvmNonceService
import cash.p.terminal.modules.send.evm.settings.SendEvmSettingsService
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.wallet.useCases.WalletUseCase
import cash.p.terminal.resources.EthereumTransaction_Error_InsufficientBalanceWithFee
import cash.p.terminal.resources.Res
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.api.models.AccountState
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.core.signer.Signer
import io.horizontalsystems.ethereumkit.decorations.TransactionDecoration
import io.horizontalsystems.ethereumkit.models.Address as EvmAddress
import io.horizontalsystems.ethereumkit.models.Chain
import io.horizontalsystems.ethereumkit.models.FullTransaction
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.RawTransaction
import io.horizontalsystems.ethereumkit.models.Signature
import io.horizontalsystems.ethereumkit.models.SignedRawTransaction
import io.horizontalsystems.ethereumkit.models.Transaction
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import io.reactivex.Single
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.fail
import org.jetbrains.compose.resources.StringResource
import retrofit2.HttpException
import retrofit2.Response
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import java.io.IOException
import java.net.ConnectException
import java.lang.reflect.Field
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertFailsWith
import cash.p.terminal.wallet.MnemonicScheme

/** The signature, not the broadcast result, identifies the transaction being sent. */
@OptIn(ExperimentalCoroutinesApi::class)
class SendTransactionServiceEvmTest : KoinTest {

    private val dispatcher = StandardTestDispatcher()

    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true)
    private val locallyCreatedTransactionRepository =
        mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val numberFormatter = mockk<IAppNumberFormatter>(relaxed = true)
    private val currencyManager = mockk<CurrencyManager>(relaxed = true)

    private val evmKit = mockk<EthereumKit>(relaxed = true)
    private val signer = mockk<Signer>(relaxed = true)

    private val walletFactory = WalletFactory(object : HardwareWalletTokenPolicy {
        override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType) = true
    })
    private val testAccount = Account(
        id = "account-id",
        name = "Account",
        type = AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
    private val bnbToken = Token(
        coin = Coin(uid = "binance-coin", name = "BNB", code = "BNB"),
        blockchain = Blockchain(
            type = BlockchainType.BinanceSmartChain,
            name = "BNB Smart Chain",
            eip3091url = null,
        ),
        type = TokenType.Native,
        decimals = 18,
    )
    private val usdtToken = bnbToken.copy(
        coin = Coin(uid = "tether", name = "Tether", code = "USDT"),
        type = TokenType.Eip20("0x55d398326f99059ff775485246999027b3197955"),
    )
    private lateinit var testWallet: Wallet

    private val toAddress = EvmAddress("0xafcc12e4040615e7afe9fb4330eb3d9120acac05")
    private val ownAddress = EvmAddress("0x1111111111111111111111111111111111111111")
    private val signedHash = ByteArray(32) { 0x5d }
    private val signedHashString = "0x" + signedHash.joinToString("") { "%02x".format(it) }

    private val transactionData = TransactionData(to = toAddress, value = BigInteger.ONE, input = ByteArray(0))
    private val replacementData = TransactionData(to = ownAddress, value = BigInteger.TWO, input = ByteArray(0))
    private val rawTransaction = RawTransaction(
        gasPrice = GasPrice.Legacy(1_000_000_000),
        gasLimit = 21_000,
        to = toAddress,
        value = BigInteger.ONE,
        nonce = 7,
    )
    private val signature = Signature(v = 27, r = ByteArray(32) { 1 }, s = ByteArray(32) { 2 })

    private val evmBlockchainManager = mockk<EvmBlockchainManager>(relaxed = true)

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single<PendingTransactionRegistrar> { pendingRegistrar }
                single { locallyCreatedTransactionRepository }
                single<WalletUseCase> { walletUseCase }
                single<IAdapterManager> { adapterManager }
                single<MarketKitWrapper> { marketKit }
                single<IAppNumberFormatter> { numberFormatter }
                single<CurrencyManager> { currencyManager }
                single<OfflineOperationGate> { mockk(relaxed = true) }
                single { evmBlockchainManager }
                single<ICoinManager> { mockk(relaxed = true) }
            }
        )
    }

    @Before
    fun setUp() {
        EthereumKit.init()
        Dispatchers.setMain(dispatcher)
        testWallet = checkNotNull(walletFactory.create(bnbToken, testAccount, null))

        every { marketKit.token(any()) } returns bnbToken
        coEvery { walletUseCase.createWalletIfNotExists(bnbToken) } returns testWallet

        every { evmKit.receiveAddress } returns ownAddress
        every { evmKit.accountState } returns AccountState(BALANCE_WEI, 0)
        every { evmKit.rawTransaction(transactionData, any(), any(), any()) } returns
            Single.just(rawTransaction)
        coEvery { signer.signature(rawTransaction) } returns signature
        every { evmKit.signedRawTransaction(rawTransaction, signature) } returns
            SignedRawTransaction(raw = ByteArray(4) { 9 }, hash = signedHash)

        coEvery { pendingRegistrar.register(any()) } returns PENDING_TX_ID

        val evmKitWrapper = EvmKitWrapper(
            evmKit = evmKit,
            blockchainType = BlockchainType.BinanceSmartChain,
            signer = signer,
            merkleTransactionAdapter = null,
            databaseKey = ByteArray(32),
            hardwareSigners = mockk { coEvery { signReconciled(any(), any()) } returns null },
        )
        val evmKitManager = mockk<EvmKitManager>(relaxed = true) {
            every { this@mockk.evmKitWrapper } returns evmKitWrapper
        }
        every { evmBlockchainManager.getEvmKitManager(BlockchainType.BinanceSmartChain) } returns evmKitManager
        every { evmBlockchainManager.getBaseToken(BlockchainType.BinanceSmartChain) } returns bnbToken
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
        stopKoin()
    }

    @Test
    fun send_broadcastResponseLost_marksTransactionLocallyCreated() = runTest(dispatcher) {
        every { evmKit.send(rawTransaction, signature) } returns
            Single.error(IOException("connection reset"))

        val service = createService()

        var thrown: Throwable? = null
        try {
            service.send()
            advanceUntilIdle()
        } catch (e: Throwable) {
            thrown = e
        }

        assertTrue(thrown is IOException)
        coVerifyOrder {
            locallyCreatedTransactionRepository.markCreated(testWallet, signedHashString)
            evmKit.send(rawTransaction, signature)
        }
        coVerify { pendingRegistrar.deleteFailed(PENDING_TX_ID) }
    }

    @Test
    fun send_unknownOutcome_keepsTheRowWithItsHashWithoutAnError() = runTest(dispatcher) {
        val maybeSent = TransactionMaybeSentException(signedHashString, nodeAnswer = null, cause = null)
        every { evmKit.send(rawTransaction, signature) } returns Single.error(maybeSent)
        val service = createService()

        val thrown = assertFailsWith<TransactionMaybeSentException> { service.send() }

        assertEquals(signedHashString, thrown.transactionHash)
        coVerify { pendingRegistrar.updateTxId(PENDING_TX_ID, signedHashString) }
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
        coVerify { locallyCreatedTransactionRepository.markCreated(testWallet, signedHashString) }
        assertTrue(service.stateFlow.value.cautions.isEmpty())
    }

    @Test
    fun send_guardRefusesAfterSigning_broadcastsNothing() = runTest(dispatcher) {
        val service = createService(
            SendTransactionServiceEvm(bnbToken, broadcastGuard = { throw IllegalStateException("expired") })
        )

        assertFailsWith<IllegalStateException> { service.send() }

        coVerify(exactly = 1) { signer.signature(rawTransaction) }
        verify(exactly = 0) { evmKit.send(rawTransaction, signature) }
        coVerify(exactly = 0) { locallyCreatedTransactionRepository.markCreated(testWallet, signedHashString) }
        coVerify { pendingRegistrar.deleteFailed(PENDING_TX_ID) }
    }

    @Test
    fun send_guardPasses_seesTheSignedTransactionBeforeBroadcast() = runTest(dispatcher) {
        val guard = mockk<BroadcastGuard>(relaxed = true)
        every { evmKit.send(rawTransaction, signature) } returns Single.just(mockk(relaxed = true))

        createService(SendTransactionServiceEvm(bnbToken, broadcastGuard = guard)).send()

        verifyOrder {
            guard.beforeBroadcast(match { it.hash == signedHashString && it.rawTransaction === rawTransaction })
            evmKit.send(rawTransaction, signature)
        }
    }

    @Test
    fun resend_recordedRequest_signsItsExactParamsWithoutAnEstimateOrPendingDraft() = runTest(dispatcher) {
        val gasPrice = GasPrice.Legacy(5)
        every { evmKit.chain } returns Chain.BinanceSmartChain
        every { evmKit.send(rawTransaction, signature) } returns Single.just(mockk(relaxed = true))

        SendTransactionServiceEvm(bnbToken)
            .resend(OfflineEvmSignRequest(transactionData, gasPrice, gasLimit = 30_000, nonce = 7))

        verify(exactly = 1) { evmKit.rawTransaction(transactionData, gasPrice, 30_000, 7) }
        verify(exactly = 1) { evmKit.send(rawTransaction, signature) }
        coVerify(exactly = 0) { pendingRegistrar.register(any()) }
    }

    @Test
    fun sendTransaction_broadcastFails_pinsSignedNonce() = runTest(dispatcher) {
        assertEquals(rawTransaction.nonce, nonceAfterFailedSendAndReset())
    }

    @Test
    fun sendTransaction_unknownOutcome_pinsSignedNonce() = runTest(dispatcher) {
        val maybeSent = TransactionMaybeSentException(signedHashString, nodeAnswer = null, cause = null)

        assertEquals(rawTransaction.nonce, nonceAfterFailedSendAndReset(maybeSent))
    }

    @Test
    fun sendTransaction_broadcastAndCleanupFail_pinsSignedNonce() = runTest(dispatcher) {
        coEvery { pendingRegistrar.deleteFailed(any()) } throws IOException("database busy")

        assertEquals(rawTransaction.nonce, nonceAfterFailedSendAndReset())
    }

    private suspend fun nonceAfterFailedSendAndReset(error: Exception = IOException("timeout")): Long? {
        every { evmKit.send(rawTransaction, signature) } returns Single.error(error)
        every { evmKit.getNonce(any()) } returns Single.just(rawTransaction.nonce + 1)
        val service = createService()

        try {
            service.send()
            fail("Broadcast must fail")
        } catch (expected: Exception) {
            assertEquals(error.javaClass, expected.javaClass)
        }
        val nonceService = (service.getPrivateField("nonceService\$delegate") as Lazy<*>).value
            as SendEvmNonceService
        nonceService.reset()

        return nonceService.state.dataOrNull?.nonce
    }

    @Test
    fun sendFailureCaution_nodeReportsInsufficientFunds_showsFeeBalanceText() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
        val error = httpError("insufficient funds for transfer")

        val caution = createRequestingService().sendFailureCaution(error)

        assertEquals(Res.string.EthereumTransaction_Error_InsufficientBalanceWithFee.key, caution.title)
    }

    @Test
    fun sendFailureCaution_otherNodeReply_showsItsOwnMessage() {
        val error = httpError("bad request")

        val caution = createRequestingService().sendFailureCaution(error)

        assertEquals(checkNotNull(error.message), caution.title)
        assertEquals("", caution.text)
    }

    @Test
    fun sendFailureCaution_wrappedConnectionError_showsIoMessage() {
        val caution = createRequestingService().sendFailureCaution(RuntimeException(ConnectException("refused")))

        assertEquals("refused", caution.title)
    }

    @Test
    fun sendFailureCaution_providerRefuses_showsHttpMessage() {
        val error = httpError("forbidden", code = 403)

        val caution = createRequestingService().sendFailureCaution(error)

        assertEquals(checkNotNull(error.message), caution.title)
    }

    private fun httpError(body: String, code: Int = 400) =
        HttpException(Response.error<Any>(code, body.toResponseBody("text/plain".toMediaType())))

    @Test
    fun handleTransactionState_error_retryAvailable() = runTest(dispatcher) {
        mockTranslators()
        val service = createRequestingService()
        service.setSendTransactionData(SendTransactionData.Evm(transactionData, null))

        service.handleTransactionState(DataState.Error(IOException("timeout")))

        assertTrue(service.stateFlow.value.retryAvailable)
    }

    @Test
    fun handleTransactionState_successWithInsufficientBalance_retryNotAvailable() = runTest(dispatcher) {
        mockTranslators()
        val service = createRequestingService()
        service.setSendTransactionData(SendTransactionData.Evm(transactionData, null))
        service.handleTransactionState(DataState.Error(IOException("timeout")))

        service.handleTransactionState(
            DataState.Success(
                settingsTransaction(estimatedFor = transactionData)
                    .copy(errors = listOf(FeeSettingsError.InsufficientBalance(BigInteger.ONE)))
            )
        )

        assertFalse(service.stateFlow.value.sendable)
        assertFalse(service.stateFlow.value.retryAvailable)
    }

    @Test
    fun send_broadcastReturnsDifferentTransaction_marksSignedHash() = runTest(dispatcher) {
        // The SDK resolves the broadcast result through an unordered `hash IN (...)` query and takes
        // the first row, so it can hand back a different transaction than the one just submitted.
        val foreignHash = ByteArray(32) { 0x7a }
        every { evmKit.send(rawTransaction, signature) } returns Single.just(
            FullTransaction(
                transaction = Transaction(
                    hash = foreignHash,
                    timestamp = 1_700_000_000L,
                    isFailed = false,
                ),
                decoration = mockk<TransactionDecoration>(relaxed = true),
                extra = emptyMap(),
            )
        )

        val service = createService()
        service.send()
        advanceUntilIdle()

        val foreignHashString = "0x" + foreignHash.joinToString("") { "%02x".format(it) }
        coVerify { locallyCreatedTransactionRepository.markCreated(testWallet, signedHashString) }
        coVerify { pendingRegistrar.updateTxId(PENDING_TX_ID, signedHashString) }
        coVerify(exactly = 0) {
            locallyCreatedTransactionRepository.markCreated(testWallet, foreignHashString)
        }
        coVerify(exactly = 0) { pendingRegistrar.updateTxId(PENDING_TX_ID, foreignHashString) }
    }

    @Test
    fun requireValidTransaction_cachedTransactionForReplacedData_cannotBeSigned() = runTest(dispatcher) {
        val service = createRequestingService()
        service.setSendTransactionData(SendTransactionData.Evm(transactionData, null))
        service.setSendTransactionData(SendTransactionData.Evm(replacementData, null))

        // A collector on another thread can store A just after the switch to B cleared the state.
        service.setPrivateField("transaction", settingsTransaction(estimatedFor = transactionData))

        assertThrows(IllegalStateException::class.java) { service.offlineSignRequest() }
        assertThrows(IllegalStateException::class.java) { runBlocking { service.send() } }
        coVerify(exactly = 0) { signer.signature(any()) }
    }

    @Test
    fun setSendTransactionData_replacedAfterEstimate_stopsBeingSendableImmediately() = runTest(dispatcher) {
        val service = createRequestingService()
        service.setSendTransactionData(SendTransactionData.Evm(transactionData, null))
        service.handleTransactionState(DataState.Success(settingsTransaction(estimatedFor = transactionData)))
        assertTrue(service.stateFlow.value.sendable)

        service.setSendTransactionData(SendTransactionData.Evm(replacementData, null))

        assertFalse(service.stateFlow.value.sendable)
        assertTrue(service.stateFlow.value.loading)
    }

    @Test
    fun handleTransactionState_lateEstimateForReplacedData_isNotSendable() = runTest(dispatcher) {
        val service = createRequestingService()
        service.setSendTransactionData(SendTransactionData.Evm(transactionData, null))
        service.setSendTransactionData(SendTransactionData.Evm(replacementData, null))

        service.handleTransactionState(DataState.Success(settingsTransaction(estimatedFor = transactionData)))

        assertFalse(service.stateFlow.value.sendable)
        assertThrows(IllegalStateException::class.java) { service.offlineSignRequest() }
    }

    @Test
    fun handleTransactionState_lateEstimateAfterCurrentAccepted_keepsCurrentSendable() = runTest(dispatcher) {
        val service = createRequestingService()
        service.setSendTransactionData(SendTransactionData.Evm(transactionData, null))
        service.setSendTransactionData(SendTransactionData.Evm(replacementData, null))
        service.handleTransactionState(DataState.Success(settingsTransaction(estimatedFor = replacementData)))

        service.handleTransactionState(DataState.Success(settingsTransaction(estimatedFor = transactionData)))

        assertTrue(service.stateFlow.value.sendable)
        assertSame(replacementData, service.offlineSignRequest().transactionData)
    }

    @Test
    fun handleTransactionState_estimateForRequestedData_isSendable() = runTest(dispatcher) {
        val service = createRequestingService()
        service.setSendTransactionData(SendTransactionData.Evm(transactionData, null))
        service.setSendTransactionData(SendTransactionData.Evm(replacementData, null))

        service.handleTransactionState(DataState.Success(settingsTransaction(estimatedFor = replacementData)))

        assertTrue(service.stateFlow.value.sendable)
        assertSame(replacementData, service.offlineSignRequest().transactionData)
    }

    @Test
    fun createState_nativeEstimate_availableBalanceIsBalanceMinusFee() = runTest(dispatcher) {
        val service = createEstimatedService(transactionDataWithValue(AMOUNT_WEI), amount = AMOUNT)

        assertEquals(coins(BALANCE_WEI - FEE_WEI), service.stateFlow.value.availableBalance)
    }

    @Test
    fun createState_nativeValueBeyondAmount_subtractsExtraValue() = runTest(dispatcher) {
        val bridgeFee = BigInteger.valueOf(5_000_000_000_000L)
        val data = transactionDataWithValue(AMOUNT_WEI + bridgeFee)

        val service = createEstimatedService(data, amount = AMOUNT)

        assertEquals(coins(BALANCE_WEI - FEE_WEI - bridgeFee), service.stateFlow.value.availableBalance)
    }

    @Test
    fun createState_fullBalanceMaxSend_limitExcludesFee() = runTest(dispatcher) {
        val requested = transactionDataWithValue(BALANCE_WEI)
        val adjusted = transactionDataWithValue(BALANCE_WEI - FEE_WEI)

        val service = createEstimatedService(requested, amount = coins(BALANCE_WEI), estimatedData = adjusted)

        assertEquals(coins(BALANCE_WEI - FEE_WEI), service.stateFlow.value.availableBalance)
    }

    @Test
    fun createState_feeAboveBalance_isZero() = runTest(dispatcher) {
        every { evmKit.accountState } returns AccountState(FEE_WEI - BigInteger.ONE, 0)

        val service = createEstimatedService(transactionDataWithValue(AMOUNT_WEI), amount = AMOUNT)

        assertEquals(coins(BigInteger.ZERO), service.stateFlow.value.availableBalance)
    }

    @Test
    fun createState_erc20Token_keepsAdapterMaxSpendable() = runTest(dispatcher) {
        val usdtWallet = checkNotNull(walletFactory.create(usdtToken, testAccount, null))
        coEvery { walletUseCase.createWalletIfNotExists(usdtToken) } returns usdtWallet

        val service = createEstimatedService(transactionData, amount = AMOUNT, token = usdtToken)

        assertEquals(ADAPTER_MAX_SPENDABLE, service.stateFlow.value.availableBalance)
    }

    @Test
    fun createState_newDataLoading_keepsAdapterMaxSpendable() = runTest(dispatcher) {
        val service = createEstimatedService(transactionDataWithValue(AMOUNT_WEI), amount = AMOUNT)

        service.setSendTransactionData(SendTransactionData.Evm(replacementData, null, amount = AMOUNT))

        assertEquals(ADAPTER_MAX_SPENDABLE, service.stateFlow.value.availableBalance)
    }

    @Test
    fun createState_noSendAmount_keepsAdapterMaxSpendable() = runTest(dispatcher) {
        val service = createEstimatedService(transactionDataWithValue(AMOUNT_WEI), amount = null)

        assertEquals(ADAPTER_MAX_SPENDABLE, service.stateFlow.value.availableBalance)
    }

    private suspend fun createEstimatedService(
        data: TransactionData,
        amount: BigDecimal?,
        estimatedData: TransactionData = data,
        token: Token = bnbToken,
    ): SendTransactionServiceEvm {
        every { evmKit.chain } returns Chain.BinanceSmartChain
        every { adapterManager.getAdjustedBalanceData(any()) } returns null
        coEvery { adapterManager.awaitAdapterForWallet<BaseEvmAdapter>(any(), any()) } returns
            mockk(relaxed = true) { every { maxSpendableBalance } returns ADAPTER_MAX_SPENDABLE }
        val service = SendTransactionServiceEvm(token)
        service.setSendTransactionData(SendTransactionData.Evm(data, null, amount = amount))
        service.handleTransactionState(
            DataState.Success(settingsTransaction(estimatedFor = data, transactionData = estimatedData))
        )
        return service
    }

    private fun transactionDataWithValue(value: BigInteger) = TransactionData(toAddress, value, ByteArray(0))

    private fun coins(wei: BigInteger) = BigDecimal(wei, bnbToken.decimals)

    private fun mockTranslators() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns "text"
    }

    private fun createRequestingService(): SendTransactionServiceEvm {
        every { evmKit.chain } returns Chain.BinanceSmartChain
        return SendTransactionServiceEvm(bnbToken)
    }

    // The settings pipeline needs a live EvmKit; feed its output directly instead.
    private fun SendTransactionServiceEvm.handleTransactionState(
        state: DataState<SendEvmSettingsService.Transaction>
    ) {
        SendTransactionServiceEvm::class.java
            .getDeclaredMethod("handleTransactionState", DataState::class.java)
            .apply { isAccessible = true }
            .invoke(this, state)
    }

    private fun settingsTransaction(
        estimatedFor: TransactionData,
        transactionData: TransactionData = estimatedFor,
    ) = SendEvmSettingsService.Transaction(
        transactionData = transactionData,
        gasData = GasData(gasLimit = 21_000, gasPrice = GasPrice.Legacy(1_000_000_000)),
        nonce = 7,
        default = true,
        estimatedFor = estimatedFor,
    )

    private fun createService(
        original: SendTransactionServiceEvm = SendTransactionServiceEvm(bnbToken),
    ): SendTransactionServiceEvm {
        val service = spyk(original, recordPrivateCalls = true)
        every { service["requireValidTransaction"]() } returns SendEvmSettingsService.Transaction(
            transactionData = transactionData,
            gasData = GasData(gasLimit = 21_000, gasPrice = GasPrice.Legacy(1_000_000_000)),
            nonce = 7,
            default = true,
            estimatedFor = transactionData,
        )
        // Only reachable through the fee pipeline, which needs a live EvmKit; without it the
        // service would skip pending-draft registration and leave updateTxId untested.
        service.setPrivateField("sendAmount", BigDecimal.ONE)
        return service
    }

    private fun Any.setPrivateField(name: String, value: Any?) = privateField(name).set(this, value)

    private fun Any.getPrivateField(name: String): Any? = privateField(name).get(this)

    private fun Any.privateField(name: String): Field {
        var type: Class<*>? = javaClass
        while (type != null) {
            val field = type.declaredFields.firstOrNull { it.name == name }
            if (field != null) {
                field.isAccessible = true
                return field
            }
            type = type.superclass
        }
        error("Field $name not found on $javaClass")
    }

    private companion object {
        const val PENDING_TX_ID = "pending-tx-id"
        val BALANCE_WEI: BigInteger = BigInteger.TEN.pow(18)
        val AMOUNT_WEI: BigInteger = BigInteger.TEN.pow(17)
        val AMOUNT: BigDecimal = BigDecimal("0.1")
        // 21 000 gas at 1 gwei, as in settingsTransaction.
        val FEE_WEI: BigInteger = BigInteger.valueOf(21_000L * 1_000_000_000L)
        val ADAPTER_MAX_SPENDABLE = BigDecimal("0.99")
    }
}
