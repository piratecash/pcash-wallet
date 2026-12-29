package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.cache.accountScoped
import cash.p.terminal.core.isEvm
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.multiswap.ISwapFinalQuote
import cash.p.terminal.modules.multiswap.ISwapQuote
import cash.p.terminal.modules.multiswap.SwapAmountOutOfRange
import cash.p.terminal.modules.multiswap.SwapDepositTooSmall
import cash.p.terminal.modules.multiswap.SwapExecutionMode
import cash.p.terminal.modules.multiswap.SwapFixedRateUnavailable
import cash.p.terminal.modules.multiswap.SwapQuoteOffChain
import cash.p.terminal.modules.multiswap.action.ActionCreate
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.network.baltex.data.entity.BackendBaltexResponseError
import cash.p.terminal.network.baltex.data.entity.request.CreateExchangeBaltexRequest
import cash.p.terminal.network.baltex.data.repository.BaltexRepository
import cash.p.terminal.network.baltex.domain.entity.BaltexCurrency
import cash.p.terminal.network.baltex.domain.entity.BaltexExchange
import cash.p.terminal.network.baltex.domain.entity.BaltexRate
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrder
import cash.p.terminal.network.changenow.domain.entity.FixedRateQuote
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_baltex
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.tonFriendlyAddressOrNull
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

class BaltexProvider(
    override val walletUseCase: WalletUseCase,
    private val baltexRepository: BaltexRepository,
    accountManager: IAccountManager,
    private val dispatcherProvider: DispatcherProvider,
    private val providerSupport: OffChainSwapProviderSupport,
) : IFixedRateSwapProvider {
    override val id = "baltex"
    override val title = "Baltex"
    override val icon = Res.drawable.ic_baltex
    override val riskType = ProviderRiskType.Controlled
    override val isCex = true
    override val fixedRateExactOut = false

    override val mevProtectionAvailable: Boolean = false

    // The full catalog is ~1.4 MB, so it is not downloaded again on every start().
    private val catalogCache = ExpiringCache<Unit, List<BaltexCurrency>>(CACHE_CATALOG_DURATION)

    @Volatile
    private var catalog: List<BaltexCurrency> = emptyList()

    private val minAmount = LruCache<String, CachedMinAmount>(10)

    // SwapConfirmViewModel calls final quote too many times, so cache results
    private var finalQuote: CachedFinalQuote? by accountManager.accountScoped()
    private val mutex = Mutex()
    internal val fixedRateOrders = FixedRateOrderCache<CreateExchangeBaltexRequest>(accountManager)

    private class CachedMinAmount(val value: BigDecimal, val timestamp: Long)

    private data class CachedFinalQuote(
        val request: CreateExchangeBaltexRequest,
        val exchange: BaltexExchange,
        val timestamp: Long,
    )

    private companion object {
        const val CACHE_CATALOG_DURATION = 1000L * 60 * 60
        const val CACHE_MIN_AMOUNT_DURATION = 1000L * 60
        const val CACHE_FINAL_QUOTE_DURATION = 1000L * 60 * 5
        const val FIXED_RATE_FLOW = "fixed-rate"
        const val NOT_FOUND = 404
        val networkByBlockchainUid = mapOf(
            BlockchainType.Bitcoin.uid to "btc",
            BlockchainType.BitcoinCash.uid to "bch",
            BlockchainType.ECash.uid to "xec",
            BlockchainType.Litecoin.uid to "ltc",
            BlockchainType.Dogecoin.uid to "doge",
            BlockchainType.Dash.uid to "dash",
            BlockchainType.Beam.uid to "beam",
            BlockchainType.Zcash.uid to "zec",
            BlockchainType.Stellar.uid to "xlm",
            BlockchainType.Thorchain.uid to "rune",
            BlockchainType.Ethereum.uid to "eth",
            BlockchainType.BinanceSmartChain.uid to "bsc",
            BlockchainType.Polygon.uid to "matic",
            BlockchainType.Avalanche.uid to "avaxc",
            BlockchainType.Optimism.uid to "op",
            BlockchainType.ArbitrumOne.uid to "arbitrum",
            BlockchainType.Solana.uid to "sol",
            BlockchainType.Tron.uid to "trx",
            BlockchainType.Ton.uid to "ton",
            BlockchainType.Base.uid to "base",
            BlockchainType.ZkSync.uid to "zksync",
            BlockchainType.RobinhoodChain.uid to "robinhood",
            BlockchainType.Monero.uid to "xmr",
        )
        val supportedNetworks = networkByBlockchainUid.values.toSet()
    }

    // A failed load throws and keeps the previous catalog; the next start() retries.
    override suspend fun start() {
        catalog = catalogCache.getOrLoad(Unit) {
            baltexRepository.getEnabledCurrencies().filter { it.network in supportedNetworks }
        }
    }

    override suspend fun supports(tokenFrom: Token, tokenTo: Token): Boolean =
        !tokenTo.isZcashNonTransparent && supports(tokenFrom) && supports(tokenTo)

    override suspend fun supports(token: Token): Boolean = resolveAsset(token) != null

    override suspend fun fetchQuote(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        settings: Map<String, Any?>
    ): ISwapQuote = withContext(dispatcherProvider.io) {
        SwapQuoteOffChain(
            amountOut = getAmountOut(requireAsset(tokenIn), requireAsset(tokenOut), amountIn),
            priceImpact = null,
            fields = emptyList(),
            settings = emptyList(),
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = amountIn,
            actionRequired = getCreateTokenActionRequired(listOf(tokenIn, tokenOut)),
        )
    }

    private suspend fun getAmountOut(
        assetIn: BaltexCurrency,
        assetOut: BaltexCurrency,
        amountIn: BigDecimal,
    ): BigDecimal {
        val key = "${assetIn.ticker}-${assetIn.network}-${assetOut.ticker}-${assetOut.network}"
        minAmount[key]
            ?.takeIf { now() - it.timestamp < CACHE_MIN_AMOUNT_DURATION && it.value > amountIn }
            ?.let { throw SwapDepositTooSmall(it.value) }

        val rate = requestRate(assetIn, assetOut, amountIn)
        val min = rate.min
        if (min != null) minAmount.put(key, CachedMinAmount(min, now()))
        return rate.toAmount ?: throw if (min != null && min > amountIn) {
            SwapDepositTooSmall(min)
        } else {
            IllegalStateException("BaltexProvider: amount $amountIn is out of range")
        }
    }

    private suspend fun requestRate(
        assetIn: BaltexCurrency,
        assetOut: BaltexCurrency,
        amountIn: BigDecimal,
        flow: String? = null,
    ): BaltexRate = baltexRepository.getRate(
        fromCurrency = assetIn.ticker,
        fromNetwork = assetIn.network,
        toCurrency = assetOut.ticker,
        toNetwork = assetOut.network,
        amount = amountIn,
        flow = flow,
    )

    override fun getCreateTokenActionRequired(tokens: List<Token>): ActionCreate? =
        providerSupport.getCreateTokenActionRequired(tokens)

    override suspend fun temporaryRefundAddress(tokenIn: Token, tokenOut: Token): String? =
        withContext(dispatcherProvider.io) {
            providerSupport.temporaryRefundAddress(tokenIn)
        }

    override suspend fun fetchFinalQuote(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        swapSettings: Map<String, Any?>,
        sendTransactionSettings: SendTransactionSettings?,
        swapQuote: ISwapQuote
    ): ISwapFinalQuote = withContext(dispatcherProvider.io) {
        mutex.withLock {
            val exchange = try {
                getOrCreateExchange(buildExchangeRequest(tokenIn, tokenOut, amountIn))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw IllegalStateException("BaltexProvider: error fetchFinalQuote", e)
            }
            if (!tokenIn.carriesMemo(exchange.depositMemo)) {
                finalQuote = null
                throw SwapDepositMemoUnsupported()
            }

            providerSupport.buildFinalQuote(
                provider = SwapProvider.BALTEX,
                tokenIn = tokenIn,
                tokenOut = tokenOut,
                amountIn = amountIn,
                order = SwapDepositOrder(
                    id = exchange.id,
                    depositAddress = exchange.depositAddress,
                    memo = exchange.depositMemo,
                    amountOut = exchange.amountTo,
                ),
            )
        }
    }

    override suspend fun fetchFixedRateQuote(
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        mode: SwapExecutionMode,
    ): ISwapQuote = withContext(dispatcherProvider.io) {
        requireExactIn(mode)
        val orderAmount = amount.toFixedRateOrderAmount()
        SwapQuoteOffChain(
            amountOut = getFixedRate(requireAsset(tokenIn), requireAsset(tokenOut), orderAmount).amount,
            priceImpact = null,
            fields = emptyList(),
            settings = emptyList(),
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = orderAmount,
            actionRequired = getCreateTokenActionRequired(listOf(tokenIn, tokenOut)),
            fixedRate = true,
        )
    }

    override suspend fun fetchFixedRateFinalQuote(
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        mode: SwapExecutionMode,
    ): ISwapFinalQuote = withContext(dispatcherProvider.io) {
        requireExactIn(mode)
        val orderAmount = amount.toFixedRateOrderAmount()
        val request = buildExchangeRequest(tokenIn, tokenOut, orderAmount).copy(flow = FIXED_RATE_FLOW)
        val order = fixedRateOrders.getOrCreate(
            request = request,
            fetchRate = { getFixedRate(requireAsset(tokenIn), requireAsset(tokenOut), orderAmount) },
            createOrder = { rate -> createFixedRateOrder(request.copy(rateId = rate.rateId), tokenIn, orderAmount) },
        )
        providerSupport.buildFixedRateFinalQuote(SwapProvider.BALTEX, tokenIn, tokenOut, orderAmount, order)
    }

    private fun requireExactIn(mode: SwapExecutionMode) =
        require(mode == SwapExecutionMode.ExactIn) { "BaltexProvider: no fixed rate for a requested output" }

    private suspend fun getFixedRate(
        assetIn: BaltexCurrency,
        assetOut: BaltexCurrency,
        amountIn: BigDecimal,
    ): FixedRateQuote {
        val rate = requestFixedRate(assetIn, assetOut, amountIn)
        rate.limitCrossedBy(amountIn)?.let { throw it }
        val amountOut = rate.toAmount
        val rateId = rate.rateId
        if (amountOut == null || rateId == null) throw SwapFixedRateUnavailable()
        return FixedRateQuote(amountOut, rateId)
    }

    private suspend fun requestFixedRate(
        assetIn: BaltexCurrency,
        assetOut: BaltexCurrency,
        amountIn: BigDecimal,
    ): BaltexRate = try {
        requestRate(assetIn, assetOut, amountIn, FIXED_RATE_FLOW)
    } catch (e: BackendBaltexResponseError) {
        throw if (e.statusCode == NOT_FOUND) SwapFixedRateUnavailable() else e
    }

    private fun BaltexRate.limitCrossedBy(amountIn: BigDecimal): Throwable? {
        val min = min
        val max = max
        return when {
            min != null && amountIn < min -> SwapDepositTooSmall(min)
            max != null && amountIn > max -> SwapAmountOutOfRange(max)
            else -> null
        }
    }

    private suspend fun createFixedRateOrder(
        request: CreateExchangeBaltexRequest,
        tokenIn: Token,
        amountIn: BigDecimal,
    ): FixedRateOrder {
        val exchange = try {
            baltexRepository.createExchange(request)
        } catch (e: BackendBaltexResponseError) {
            throw if (e.statusCode == NOT_FOUND) FixedRateExpired(e) else e
        }
        check(exchange.flow == FIXED_RATE_FLOW && exchange.amountFrom?.compareTo(amountIn) == 0) {
            "BaltexProvider: the fixed-rate order differs from its request"
        }
        if (!tokenIn.carriesMemo(exchange.depositMemo)) throw SwapDepositMemoUnsupported()
        return FixedRateOrder(
            id = exchange.id,
            payinAddress = exchange.depositAddress,
            memo = exchange.depositMemo,
            amountIn = amountIn,
            amountOut = exchange.amountTo,
            validUntilMillis = null,
        )
    }

    override fun onDepositStarted(transaction: SwapProviderTransaction) {
        if (!transaction.fixedRate) finalQuote = null
        fixedRateOrders.drop(transaction.transactionId)
    }

    override fun onTransactionCompleted(
        transaction: SwapProviderTransaction,
        result: SendTransactionResult,
    ) = providerSupport.onTransactionCompleted(transaction, result)

    private suspend fun getOrCreateExchange(request: CreateExchangeBaltexRequest): BaltexExchange =
        finalQuote
            ?.takeIf { it.request == request && now() - it.timestamp < CACHE_FINAL_QUOTE_DURATION }
            ?.exchange
            ?: baltexRepository.createExchange(request).also {
                finalQuote = CachedFinalQuote(request, it, now())
            }

    private suspend fun buildExchangeRequest(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
    ): CreateExchangeBaltexRequest {
        val assetIn = requireAsset(tokenIn)
        val assetOut = requireAsset(tokenOut)
        return CreateExchangeBaltexRequest(
            fromCurrency = assetIn.ticker,
            fromNetwork = assetIn.network,
            toCurrency = assetOut.ticker,
            toNetwork = assetOut.network,
            fromAmount = amountIn.toPlainString(),
            address = tokenOut.normalizeSwapAddress(walletUseCase.getReceiveAddress(tokenOut)),
            refundAddress = tokenIn.normalizeSwapAddress(providerSupport.getRefundAddress(tokenIn)),
        )
    }

    private fun now() = Clock.System.now().toEpochMilliseconds()

    private fun requireAsset(token: Token): BaltexCurrency =
        requireNotNull(resolveAsset(token)) { "BaltexProvider: asset for $token is not found" }

    private fun resolveAsset(token: Token): BaltexCurrency? {
        val network = networkByBlockchainUid[token.blockchainType.uid] ?: return null
        return when (token.swapAssetKind) {
            SwapAssetKind.NATIVE -> catalog.firstOrNull { it.network == network && it.isNative }
            SwapAssetKind.CONTRACT -> catalog.firstOrNull { it.network == network && it.hasContractOf(token) }
            null -> null
        }
    }

    private fun BaltexCurrency.hasContractOf(token: Token): Boolean {
        val contract = contractAddress ?: return false
        val tokenContract = token.contractAddress()
        return when {
            token.blockchainType == BlockchainType.Ton ->
                tonFriendlyAddressOrNull(contract)?.let { it == tonFriendlyAddressOrNull(tokenContract) } == true

            token.blockchainType.isEvm -> contract.equals(tokenContract, ignoreCase = true)
            else -> contract == tokenContract
        }
    }
}
