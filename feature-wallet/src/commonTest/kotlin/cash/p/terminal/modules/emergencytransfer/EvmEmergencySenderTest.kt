package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.ISendEthereumAdapter
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.PreparedEvmTransaction
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.api.core.RpcResponse
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.core.LegacyGasPriceProvider
import io.horizontalsystems.ethereumkit.core.eip1559.Eip1559GasPriceProvider
import io.horizontalsystems.ethereumkit.core.eip1559.FeeHistory
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.Chain
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import io.reactivex.Single
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

class EvmEmergencySenderTest {

    private val account = testAccount("source")
    private val eth = testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18)
    private val usdt = testToken(BlockchainType.Ethereum, TokenType.Eip20(CONTRACT), "USDT", decimals = 6)
    private val ethWallet = testWallet(eth, account)
    private val usdtWallet = testWallet(usdt, account)
    private val evmKit = mockk<EthereumKit>(relaxed = true)
    private val prepared = mockk<PreparedEvmTransaction> { every { hash } returns HASH }
    private val wrapper = mockk<EvmKitWrapper>(relaxed = true) {
        every { evmKit } returns this@EvmEmergencySenderTest.evmKit
        coEvery { prepare(any(), any(), any(), any(), any()) } returns prepared
    }
    private val adapter = mockk<ISendEthereumAdapter>(
        relaxed = true,
        moreInterfaces = arrayOf(INativeBalanceProvider::class),
    ) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal.ONE)
        every { evmTransactionRepository.evmKitWrapper } returns wrapper
        every { getTransactionData(any(), any()) } answers {
            TransactionData(secondArg(), firstArg<BigDecimal>().movePointRight(18).toBigInteger(), byteArrayOf())
        }
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<ISendEthereumAdapter>(any()) } returns adapter
        every { getBalanceAdapterForWallet(any()) } returns null
    }
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true) {
        coEvery { register(any()) } returns "draft"
    }
    private val locallyCreated = mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private val recorder = mockk<SignedTransactionRecorder>(relaxed = true)
    private val sender = EvmEmergencySender(
        adapterManager = adapterManager,
        pendingRegistrar = pendingRegistrar,
        locallyCreatedTransactionRepository = locallyCreated,
        coinManager = mockk<ICoinManager> { every { getToken(any()) } returns eth },
    )

    @Before
    fun setUp() {
        EthereumKit.init()
        mockkConstructor(Eip1559GasPriceProvider::class, LegacyGasPriceProvider::class)
        every { anyConstructed<LegacyGasPriceProvider>().gasPriceSingle() } returns Single.just(GAS_PRICE)
        every { anyConstructed<Eip1559GasPriceProvider>().feeHistorySingle(any(), any(), any()) } returns
            Single.just(FEE_HISTORY)
        every { evmKit.chain } returns Chain.ArbitrumOne
        every { evmKit.receiveAddress } returns Address(OWN)
        every { evmKit.estimateGas(any<TransactionData>(), any()) } returns Single.just(TRANSFER_GAS)
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun quote_native_amountIsBalanceMinusFee() = runTest {
        val quote = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready

        assertEquals(0, BigDecimal.ONE.compareTo(quote.amount + quote.fee))
        assertEquals(0, BigDecimal.valueOf(TRANSFER_GAS * GAS_PRICE, 18).compareTo(quote.fee))
    }

    @Test
    fun quote_legacyHigh_doublesGasPrice() = runTest {
        val quote = sender.quote(ethWallet, RECIPIENT, FeeLevel.High) as Quote.Ready

        assertEquals(GAS_PRICE * 2, (gasPrice(quote) as GasPrice.Legacy).legacyGasPrice)
    }

    @Test
    fun quote_eip1559High_doublesMaxFeeAndPriority() = runTest {
        val (normal, high) = eip1559NormalAndHigh(Chain.Ethereum)

        assertEquals(normal.maxFeePerGas * 2, high.maxFeePerGas)
        assertEquals(normal.maxPriorityFeePerGas * 2, high.maxPriorityFeePerGas)
    }

    @Test
    fun quote_robinhoodHigh_doublesMaxFeeWithoutPriority() = runTest {
        val (normal, high) = eip1559NormalAndHigh(Chain.RobinhoodChain)

        assertEquals(normal.maxFeePerGas * 2, high.maxFeePerGas)
        assertEquals(0L, high.maxPriorityFeePerGas)
    }

    @Test
    fun quote_confirmedEip1559Price_keptWhenFeeHistoryRose() = runTest {
        every { evmKit.chain } returns Chain.Ethereum
        val confirmed = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready
        every { anyConstructed<Eip1559GasPriceProvider>().feeHistorySingle(any(), any(), any()) } returns
            Single.just(FEE_HISTORY.copy(baseFeePerGas = FEE_HISTORY.baseFeePerGas.map { it * 3 }))

        val requoted = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal, confirmed.params) as Quote.Ready

        assertEquals(gasPrice(confirmed), gasPrice(requoted))
    }

    @Test
    fun quote_confirmedLegacyPrice_keptWhenRecommendationRose() = runTest {
        val confirmed = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready
        every { anyConstructed<LegacyGasPriceProvider>().gasPriceSingle() } returns Single.just(GAS_PRICE * 3)

        val requoted = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal, confirmed.params) as Quote.Ready

        assertEquals(gasPrice(confirmed), gasPrice(requoted))
    }

    @Test
    fun quote_nativeBalanceBelowFee_skipsBelowFee() = runTest {
        every { adapter.balanceData } returns BalanceData(BigDecimal("0.000001"))

        assertEquals(AssetState.Skipped(SkipReason.BelowFee), sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal))
    }

    @Test
    fun quote_token_fullBalanceFeeInNative() = runTest {
        every { adapter.balanceData } returns BalanceData(BigDecimal("250"))
        every { (adapter as INativeBalanceProvider).nativeBalanceData } returns BalanceData(BigDecimal.ONE)

        val quote = sender.quote(usdtWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready

        assertEquals(BigDecimal("250"), quote.amount)
        assertEquals(eth, quote.feeToken)
    }

    @Test
    fun quote_tokenWithoutNativeForFee_skipsNotEnoughForFee() = runTest {
        every { adapter.balanceData } returns BalanceData(BigDecimal("250"))
        every { (adapter as INativeBalanceProvider).nativeBalanceData } returns BalanceData(BigDecimal.ZERO)

        assertEquals(
            AssetState.Skipped(SkipReason.NotEnoughForFee, "ETH"),
            sender.quote(usdtWallet, RECIPIENT, FeeLevel.Normal),
        )
    }

    @Test
    fun send_nodeAccepts_hashRecordedBeforeBroadcastAndSent() = runTest {
        val quote = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready

        assertEquals(AssetState.Sent(listOf(HASH)), sender.send(quote, recorder))
        coVerifyOrder {
            recorder.recordSigned(HASH)
            wrapper.broadcast(prepared)
        }
    }

    @Test
    fun send_broadcastThrows_unacknowledgedPendingRowKept() = runTest {
        coEvery { wrapper.broadcast(any()) } throws IllegalStateException("timeout")
        val quote = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready

        assertEquals(AssetState.Unacknowledged(listOf(HASH)), sender.send(quote, recorder))
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun send_nodeRefusesForFunds_notSentInsufficientFundsPendingRowDropped() = runTest {
        coEvery { wrapper.broadcast(any()) } throws
            JsonRpc.ResponseError.RpcError(RpcResponse.Error(-32000, "insufficient funds for gas * price + value"))
        val quote = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready

        assertEquals(AssetState.NotSent(SkipReason.InsufficientFunds), sender.send(quote, recorder))
        coVerify { pendingRegistrar.deleteFailed("draft") }
    }

    @Test
    fun send_unknownOutcomeWithInsufficientFundsAnswer_unacknowledged() = runTest {
        val refusal = JsonRpc.ResponseError.RpcError(RpcResponse.Error(-32000, "insufficient funds for gas"))
        coEvery { wrapper.broadcast(any()) } throws TransactionMaybeSentException(HASH, "insufficient funds", refusal)
        val quote = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready

        assertEquals(AssetState.Unacknowledged(listOf(HASH)), sender.send(quote, recorder))
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun send_nodeRefusesOtherwise_unacknowledged() = runTest {
        coEvery { wrapper.broadcast(any()) } throws
            JsonRpc.ResponseError.RpcError(RpcResponse.Error(-32000, "replacement transaction underpriced"))
        val quote = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready

        assertEquals(AssetState.Unacknowledged(listOf(HASH)), sender.send(quote, recorder))
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun send_signingFails_notSentPendingRowDropped() = runTest {
        coEvery { wrapper.prepare(any(), any(), any(), any(), any()) } throws
            IllegalStateException("nonce")
        val quote = sender.quote(ethWallet, RECIPIENT, FeeLevel.Normal) as Quote.Ready

        assertEquals(AssetState.NotSent(SkipReason.Error), sender.send(quote, recorder))
        coVerify { pendingRegistrar.deleteFailed("draft") }
    }

    private suspend fun eip1559NormalAndHigh(chain: Chain): List<GasPrice.Eip1559> {
        every { evmKit.chain } returns chain
        return listOf(FeeLevel.Normal, FeeLevel.High).map {
            gasPrice(sender.quote(ethWallet, RECIPIENT, it) as Quote.Ready) as GasPrice.Eip1559
        }
    }

    private fun gasPrice(quote: Quote.Ready) = (quote.params as EvmEmergencySender.Params).gasData.gasPrice

    private companion object {
        const val CONTRACT = "0xdac17f958d2ee523a2206206994597c13d831ec7"
        const val OWN = "0x1111111111111111111111111111111111111111"
        const val RECIPIENT = "0x2222222222222222222222222222222222222222"
        const val HASH = "0xhash"
        const val TRANSFER_GAS = 21_000L
        const val GAS_PRICE = 1_000_000_000L
        val FEE_HISTORY = FeeHistory(
            baseFeePerGas = listOf(90_000_000_000L, 120_000_000_000L, 100_000_000_000L),
            gasUsedRatio = listOf(0.5, 0.5),
            oldestBlock = 1L,
            reward = listOf(listOf(2_000_000_000L), listOf(4_000_000_000L)),
        )
    }
}
