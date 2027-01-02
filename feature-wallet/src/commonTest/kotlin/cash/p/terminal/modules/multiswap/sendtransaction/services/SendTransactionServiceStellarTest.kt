package cash.p.terminal.modules.multiswap.sendtransaction.services

import cash.p.terminal.core.ISendMemoAdapter
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.core.managers.StellarKitWrapper
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceFactory
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.stellarkit.TransactionError
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import org.stellar.sdk.responses.TransactionResponse
import java.io.IOException
import java.math.BigDecimal

class SendTransactionServiceStellarTest : KoinTest {

    private val account = mockk<Account>(relaxed = true)
    private val stellarKit = mockk<StellarKit>(relaxed = true)
    private val adapter = mockk<ISendMemoAdapter>(relaxed = true)
    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val currencyManager = mockk<CurrencyManager>(relaxed = true)
    private val stellarKitManager = mockk<StellarKitManager>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true)
    private val locallyCreatedTransactionRepository = mockk<LocallyCreatedTransactionRepository>(relaxed = true)

    private val recipient = "GBRECIPIENT"
    private val amount = BigDecimal("12.5")
    private val issuer = "GA5ZSEJYB37JRC5AVCIA5MOP4RHTM335X2KGX3IHOJAPP5RE34K4KZVN"

    private val nativeToken = stellarToken(TokenType.Native)
    private val assetToken = stellarToken(TokenType.Asset("USDC", issuer))

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single<StellarKitManager> { stellarKitManager }
                single<IAccountManager> { accountManager }
                single<WalletUseCase> { walletUseCase }
                single<IAdapterManager> { adapterManager }
                single<MarketKitWrapper> { marketKit }
                single<CurrencyManager> { currencyManager }
                single<IAppNumberFormatter> { mockk(relaxed = true) }
                single { pendingRegistrar }
                single { locallyCreatedTransactionRepository }
                single<OfflineOperationGate> { mockk(relaxed = true) }
            }
        )
    }

    @Before
    fun setUp() {
        val response = mockk<TransactionResponse> { every { hash } returns "tx-hash" }
        coEvery { stellarKit.sendNative(any(), any(), any()) } returns response
        coEvery { stellarKit.sendAsset(any(), any(), any(), any()) } returns response
        every { stellarKit.sendFee } returns BigDecimal("0.00001")
        coEvery { stellarKitManager.getStellarKitWrapper(any()) } returns StellarKitWrapper(stellarKit)
        every { accountManager.activeAccount } returns account

        coEvery { walletUseCase.createWalletIfNotExists(any()) } returns mockk<Wallet>(relaxed = true)
        coEvery { adapterManager.awaitAdapterForWallet<ISendMemoAdapter>(any(), any()) } returns adapter
        every { adapterManager.getAdjustedBalanceData(any()) } returns null
        every { adapter.maxSpendableBalance } returns BigDecimal("100")
        every { adapter.balanceData } returns BalanceData(BigDecimal("101"))
        coEvery { pendingRegistrar.register(any()) } returns "row"
        every { currencyManager.baseCurrency } returns Currency("USD", "$", 2)
        every { marketKit.token(any()) } returns nativeToken
        every { marketKit.coinPrice(any(), any()) } returns null

    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    @Test
    fun sendTransaction_assetTokenRegular_sendsAssetWithAssetId() = runTest {
        send(assetToken, memo = "123456")

        coVerify { stellarKit.sendAsset("USDC:$issuer", recipient, amount, "123456") }
        coVerify(exactly = 0) { stellarKit.sendNative(any(), any(), any()) }
    }

    @Test
    fun sendTransaction_nativeTokenRegular_sendsNative() = runTest {
        send(nativeToken, memo = "123456")

        coVerify { stellarKit.sendNative(recipient, amount, "123456") }
        coVerify(exactly = 0) { stellarKit.sendAsset(any(), any(), any(), any()) }
    }

    @Test
    fun sendTransaction_blankMemo_sendsNullMemo() = runTest {
        send(nativeToken, memo = "")

        coVerify { stellarKit.sendNative(recipient, amount, null) }
    }

    @Test
    fun send_payment_registersDraftBeforeBroadcastAndStoresHash() = runTest {
        send(nativeToken, memo = "123456")

        coVerifyOrder {
            pendingRegistrar.register(
                match {
                    it.amount == amount && it.toAddress == recipient && it.memo == "123456" &&
                        it.sdkBalanceAtCreation == BigDecimal("101")
                }
            )
            stellarKit.sendNative(any(), any(), any())
            pendingRegistrar.updateTxId("row", "tx-hash")
        }
    }

    @Test
    fun send_refused_deletesTheRow() = runTest {
        coEvery { stellarKit.sendNative(any(), any(), any()) } throws IllegalStateException("rejected")

        assertFailsWith<IllegalStateException> { send(nativeToken, memo = "") }

        coVerify { pendingRegistrar.deleteFailed("row") }
    }

    @Test
    fun send_unknownOutcome_keepsTheRowWithItsHash() = runTest {
        coEvery { stellarKit.sendNative(any(), any(), any()) } throws
            TransactionMaybeSentException("tx-hash", nodeAnswer = null, cause = null)

        assertFailsWith<TransactionMaybeSentException> { send(nativeToken, memo = "") }

        coVerify { pendingRegistrar.updateTxId("row", "tx-hash") }
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
        coVerify { locallyCreatedTransactionRepository.markCreated(any<Wallet>(), "tx-hash") }
    }

    @Test
    fun send_kitCannotConfirmEnvelope_throwsMaybeSentWithHashAndCause() = runTest {
        val unconfirmed = TransactionError.BroadcastUnconfirmed("tx-hash", IOException("lost"))

        val error = assertFailsWith<TransactionMaybeSentException> {
            sendEnvelope(
                SendTransactionData.Stellar.WithTransactionEnvelope("envelope", amount, recipient),
                failure = unconfirmed,
            )
        }

        assertEquals("tx-hash", error.transactionHash)
        assertSame(unconfirmed, error.cause)
        coVerify { pendingRegistrar.updateTxId("row", "tx-hash") }
    }

    @Test
    fun send_kitCannotConfirmPayment_throwsMaybeSent() = runTest {
        coEvery { stellarKit.sendAsset(any(), any(), any(), any()) } throws
            TransactionError.BroadcastUnconfirmed("tx-hash", IOException("lost"))

        assertFailsWith<TransactionMaybeSentException> { send(assetToken, memo = "") }
    }

    @Test
    fun send_envelopeWithPayment_registersDraft() = runTest {
        sendEnvelope(SendTransactionData.Stellar.WithTransactionEnvelope("envelope", amount, recipient))

        coVerify { pendingRegistrar.register(match { it.amount == amount && it.toAddress == recipient }) }
        coVerify { pendingRegistrar.updateTxId("row", "tx-hash") }
    }

    @Test
    fun send_envelopeOfUnknownContent_keepsNoRow() = runTest {
        sendEnvelope(SendTransactionData.Stellar.WithTransactionEnvelope("envelope"))

        coVerify { stellarKit.sendTransaction("envelope", any()) }
        coVerify(exactly = 0) { pendingRegistrar.register(any()) }
    }

    @Test
    fun send_guardStopsSignedEnvelope_throwsItsReasonAndFailsTheRow() = runTest {
        val expired = IllegalStateException("expired")

        val error = assertFailsWith<IllegalStateException> {
            sendEnvelope(
                SendTransactionData.Stellar.WithTransactionEnvelope("envelope", amount, recipient),
                broadcastGuard = { throw expired },
            )
        }

        assertSame(expired, error)
        coVerify { pendingRegistrar.deleteFailed("row") }
    }

    @Test
    fun create_stellarAssetToken_returnsStellarService() {
        val service = SendTransactionServiceFactory.create(assetToken)

        assertTrue(service is SendTransactionServiceStellar)
    }

    private suspend fun send(token: Token, memo: String) {
        val service = SendTransactionServiceStellar(account, token)
        service.setSendTransactionData(SendTransactionData.Stellar.Regular(recipient, memo, amount))
        service.send()
    }

    private suspend fun sendEnvelope(
        data: SendTransactionData.Stellar.WithTransactionEnvelope,
        failure: Throwable? = null,
        broadcastGuard: StellarBroadcastGuard? = null,
    ) {
        mockkObject(StellarKit.Companion)
        every { StellarKit.estimateFee(any()) } returns BigDecimal("0.00001")
        coEvery { stellarKit.sendTransaction(any(), any()) } answers {
            secondArg<() -> Unit>().invoke()
            failure?.let { throw it }
            mockk { every { hash } returns "tx-hash" }
        }
        val service = SendTransactionServiceStellar(account, nativeToken, broadcastGuard)
        service.setSendTransactionData(data)
        service.send()
    }

    private fun stellarToken(type: TokenType) = Token(
        coin = Coin(uid = "stellar-token", name = "Stellar token", code = "TKN"),
        blockchain = Blockchain(type = BlockchainType.Stellar, name = "Stellar", eip3091url = null),
        type = type,
        decimals = 7
    )
}
