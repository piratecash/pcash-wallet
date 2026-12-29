package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.cache.accountScoped
import cash.p.terminal.core.extractBigDecimal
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
import cash.p.terminal.network.changenow.data.entity.BackendChangeNowResponseError
import cash.p.terminal.network.changenow.data.entity.request.NewTransactionRequest
import cash.p.terminal.network.changenow.domain.entity.ChangeNowCurrency
import cash.p.terminal.network.changenow.domain.entity.ExchangeAmount
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrder
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrderRequest
import cash.p.terminal.network.changenow.domain.entity.FixedRateQuote
import cash.p.terminal.network.changenow.domain.entity.NewTransactionResponse
import cash.p.terminal.network.changenow.domain.repository.ChangeNowRepository
import cash.p.terminal.network.pirate.domain.useCase.GetChangeNowAssociatedCoinTickerUseCase
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_change_now
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.useCases.WalletUseCase
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import java.lang.System
import java.math.BigDecimal
import java.math.RoundingMode

class ChangeNowProvider(
    override val walletUseCase: WalletUseCase,
    private val changeNowRepository: ChangeNowRepository,
    private val getChangeNowAssociatedCoinTickerUseCase: GetChangeNowAssociatedCoinTickerUseCase,
    accountManager: IAccountManager,
    private val providerSupport: OffChainSwapProviderSupport,
) : IFixedRateSwapProvider {
    override val id = "changenow"
    override val title = "ChangeNow"
    override val icon = Res.drawable.ic_change_now
    override val riskType = ProviderRiskType.PreCheck
    override val isCex = true
    override val fixedRateExactOut = true

    override val mevProtectionAvailable: Boolean = false
    @Volatile
    private var currencies: List<ChangeNowCurrency> = emptyList()
    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        throwable.printStackTrace()
    }
    private val coroutineScope = CoroutineScope(Dispatchers.IO + coroutineExceptionHandler)

    private val minAmount: LruCache<String, BigDecimal> = LruCache(10)
    private var minAmountTimestamp = LruCache<String, Long>(10)

    // SwapConfirmViewModel calls final quote too many times, so cache results
    private var finalQuote: CachedFinalQuote? by accountManager.accountScoped()
    private val mutex = Mutex()
    internal val fixedRateOrders = FixedRateOrderCache<FixedRateOrderRequest>(accountManager)

    private data class CachedFinalQuote(
        val request: NewTransactionRequest,
        val response: NewTransactionResponse,
        val timestamp: Long,
    )

    private companion object {
        const val CACHE_MIN_AMOUNT_DURATION = 1000L * 60
        const val CACHE_FINAL_QUOTE_DURATION = 1000L * 60 * 5
    }

    override suspend fun start() {
        currencies = changeNowRepository.getAvailableCurrencies().sortedBy { it.ticker }
    }

    override suspend fun supports(tokenFrom: Token, tokenTo: Token): Boolean {
        if (tokenTo.isZcashNonTransparent) return false
        return supports(tokenFrom) && supports(tokenTo)
    }

    override suspend fun supports(token: Token): Boolean {
        if (token.isZcashShielded) return false

        return withContext(coroutineScope.coroutineContext) {
            try {
                getChangeNowTicker(token)?.let {
                    isChangeNowTickerActive(it)
                } ?: false
            } catch (e: Exception) {
                e.printStackTrace()
                false
            }
        }
    }

    private suspend fun getChangeNowTicker(token: Token): String? =
        getChangeNowAssociatedCoinTickerUseCase(
            token.coin.uid,
            token.blockchainType.uid
        )

    private fun isChangeNowTickerActive(ticker: String): Boolean = currencies.find {
        it.ticker == ticker
    } != null

    private suspend fun requireTickers(tokenIn: Token, tokenOut: Token): List<String> = coroutineScope {
        listOf(tokenIn, tokenOut).map { token ->
            async {
                requireNotNull(getChangeNowTicker(token)) { "ChangeNowProvider: ticker for $token is not found" }
            }
        }.awaitAll()
    }

    private suspend fun getExchangeAmountOrThrow(
        tickerFrom: String,
        tickerTo: String,
        amountIn: BigDecimal
    ): ExchangeAmount {
        return try {
            changeNowRepository.getExchangeAmount(
                tickerFrom = tickerFrom,
                tickerTo = tickerTo,
                amount = amountIn
            )
        } catch (e: BackendChangeNowResponseError) {
            //extract decimal from message
            if (e.error == BackendChangeNowResponseError.DEPOSIT_TOO_SMALL) {
                val amount = e.message.extractBigDecimal() ?: throw e
                throw SwapDepositTooSmall(amount)
            } else {
                throw e
            }
        } catch (e: Exception) {
            throw IllegalStateException("ChangeNowProvider: error fetching amount", e)
        }
    }

    override suspend fun fetchQuote(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        settings: Map<String, Any?>
    ): ISwapQuote = withContext(coroutineScope.coroutineContext) {
        mutex.withLock {
            val (tickerFrom, tickerTo) = requireTickers(tokenIn, tokenOut)
            val key = "$tickerFrom $tickerTo"
            val cachedValue = minAmount[key]
            val cachedTimestamp = minAmountTimestamp[key] ?: 0L
            if (cachedValue != null && System.currentTimeMillis() - cachedTimestamp < CACHE_MIN_AMOUNT_DURATION) {
                cachedValue
            } else {
                changeNowRepository.getMinAmount(
                    tickerFrom = tickerFrom,
                    tickerTo = tickerTo
                ).also {
                    minAmount.put(key, it)
                    minAmountTimestamp.put(key, System.currentTimeMillis())
                }
            }.also {
                if (it > amountIn) {
                    throw SwapDepositTooSmall(it)
                }
            }

            val exchangeAmount = getExchangeAmountOrThrow(tickerFrom, tickerTo, amountIn)
            val amountOut = exchangeAmount.estimatedAmount
                ?: throw IllegalStateException("ChangeNowProvider: amount is not found")

            val actionRequired = getCreateTokenActionRequired(listOf(tokenIn, tokenOut))

            SwapQuoteOffChain(
                amountOut = amountOut,
                priceImpact = null,
                fields = emptyList(),
                settings = emptyList(),
                tokenIn = tokenIn,
                tokenOut = tokenOut,
                amountIn = amountIn,
                actionRequired = actionRequired,
                estimationTime = parseMinutesRangeToSeconds(exchangeAmount.transactionSpeedForecast),
            )
        }
    }

    override fun getCreateTokenActionRequired(tokens: List<Token>): ActionCreate? {
        return providerSupport.getCreateTokenActionRequired(tokens)
    }

    override suspend fun temporaryRefundAddress(tokenIn: Token, tokenOut: Token): String? =
        withContext(Dispatchers.IO) {
            providerSupport.temporaryRefundAddress(tokenIn)
        }

    override suspend fun fetchFinalQuote(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        swapSettings: Map<String, Any?>,
        sendTransactionSettings: SendTransactionSettings?,
        swapQuote: ISwapQuote
    ): ISwapFinalQuote = withContext(coroutineScope.coroutineContext) {
        mutex.withLock {
            val transaction: NewTransactionResponse = try {
                val (tickerFrom, tickerTo) = requireTickers(tokenIn, tokenOut)
                val request = NewTransactionRequest(
                    from = tickerFrom,
                    to = tickerTo,
                    amount = amountIn.toPlainString(),
                    address = walletUseCase.getReceiveAddress(tokenOut),
                    refundAddress = providerSupport.getRefundAddress(tokenIn)
                )
                val cached = finalQuote
                if (cached != null &&
                    cached.request == request &&
                    System.currentTimeMillis() - cached.timestamp < CACHE_FINAL_QUOTE_DURATION
                ) {
                    cached.response
                } else {
                    changeNowRepository.createTransaction(
                        newTransactionRequest = request
                    ).also {
                        finalQuote = CachedFinalQuote(request, it, System.currentTimeMillis())
                    }
                }
            } catch (e: BackendChangeNowResponseError) {
                //extract decimal from message
                if (e.error == BackendChangeNowResponseError.Companion.OUT_OF_RANGE) {
                    val amount = e.message.extractBigDecimal() ?: throw e
                    throw SwapDepositTooSmall(amount)
                } else {
                    throw e
                }
            } catch (e: Exception) {
                throw IllegalStateException("ChangeNowProvider: error fetchFinalQuote", e)
            }

            providerSupport.buildFinalQuote(
                provider = SwapProvider.CHANGENOW,
                tokenIn = tokenIn,
                tokenOut = tokenOut,
                amountIn = amountIn,
                order = SwapDepositOrder(
                    id = transaction.id,
                    depositAddress = transaction.payinAddress,
                    memo = transaction.mandatoryMemo,
                    amountOut = transaction.amount,
                ),
            )
        }
    }

    // Dispatchers.IO and not coroutineScope: its own job would keep a cancelled request running.
    override suspend fun fetchFixedRateQuote(
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        mode: SwapExecutionMode,
    ): ISwapQuote = withContext(Dispatchers.IO) {
        val (tickerFrom, tickerTo) = requireTickers(tokenIn, tokenOut)
        val reverse = mode == SwapExecutionMode.NativeExactOut
        val orderAmount = amount.toFixedRateOrderAmount()
        val rate = getFixedRate(tickerFrom, tickerTo, orderAmount, reverse)
        SwapQuoteOffChain(
            amountOut = if (reverse) orderAmount else rate.amount,
            priceImpact = null,
            fields = emptyList(),
            settings = emptyList(),
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = if (reverse) rate.amount.roundUpTo(tokenIn.decimals) else orderAmount,
            actionRequired = getCreateTokenActionRequired(listOf(tokenIn, tokenOut)),
            estimationTime = parseMinutesRangeToSeconds(rate.transactionSpeedForecast),
            fixedRate = true,
        )
    }

    override suspend fun fetchFixedRateFinalQuote(
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        mode: SwapExecutionMode,
    ): ISwapFinalQuote = withContext(Dispatchers.IO) {
        val (tickerFrom, tickerTo) = requireTickers(tokenIn, tokenOut)
        val orderAmount = amount.toFixedRateOrderAmount()
        val request = FixedRateOrderRequest(
            from = tickerFrom,
            to = tickerTo,
            amount = orderAmount,
            reverse = mode == SwapExecutionMode.NativeExactOut,
            address = walletUseCase.getReceiveAddress(tokenOut),
            refundAddress = providerSupport.getRefundAddress(tokenIn),
        )
        val order = fixedRateOrders.getOrCreate(
            request = request,
            fetchRate = { getFixedRate(tickerFrom, tickerTo, orderAmount, request.reverse) },
            createOrder = { rate -> createFixedRateOrder(request, rate, tokenIn) },
        )
        providerSupport.buildFixedRateFinalQuote(
            provider = SwapProvider.CHANGENOW,
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            // The response drops trailing zeros, and the next request with such a value would miss the cached order.
            amountIn = if (request.reverse) order.amountIn.roundUpTo(tokenIn.decimals) else orderAmount,
            order = order,
        )
    }

    private suspend fun getFixedRate(
        tickerFrom: String,
        tickerTo: String,
        amount: BigDecimal,
        reverse: Boolean,
    ): FixedRateQuote = withFixedRateErrors(tickerFrom, tickerTo, amount, reverse) {
        changeNowRepository.getFixedRateQuote(tickerFrom, tickerTo, amount, reverse)
    }

    private suspend fun createFixedRateOrder(
        request: FixedRateOrderRequest,
        rate: FixedRateQuote,
        tokenIn: Token,
    ): FixedRateOrder {
        val order = withFixedRateErrors(request.from, request.to, request.amount, request.reverse) {
            changeNowRepository.createFixedRateTransaction(request, rate.rateId)
        }
        val expectedIn = if (request.reverse) rate.amount else request.amount
        val expectedOut = if (request.reverse) request.amount else rate.amount
        check(order.amountIn.compareTo(expectedIn) == 0 && order.amountOut.compareTo(expectedOut) == 0) {
            "ChangeNowProvider: the fixed-rate order differs from its quote"
        }
        if (!tokenIn.carriesMemo(order.memo)) throw SwapDepositMemoUnsupported()
        return order
    }

    private suspend fun <T> withFixedRateErrors(
        tickerFrom: String,
        tickerTo: String,
        amount: BigDecimal,
        reverse: Boolean,
        request: suspend () -> T,
    ): T = try {
        request()
    } catch (e: BackendChangeNowResponseError) {
        throw when (e.error) {
            BackendChangeNowResponseError.NOT_VALID_FIXED_RATE_PAIR -> SwapFixedRateUnavailable()
            BackendChangeNowResponseError.RATE_ID_EXPIRED -> FixedRateExpired(e)
            BackendChangeNowResponseError.OUT_OF_RANGE ->
                // The range is in the input token, so it says nothing about a requested output.
                if (reverse) SwapAmountOutOfRange() else fixedRateLimit(tickerFrom, tickerTo, amount)
            else -> e
        }
    }

    private suspend fun fixedRateLimit(tickerFrom: String, tickerTo: String, amountIn: BigDecimal): Throwable {
        val range = changeNowRepository.getFixedRateRange(tickerFrom, tickerTo)
        val min = range.minAmount
        return if (min != null && amountIn < min) SwapDepositTooSmall(min) else SwapAmountOutOfRange(range.maxAmount)
    }

    override fun onDepositStarted(transaction: SwapProviderTransaction) {
        if (!transaction.fixedRate) finalQuote = null
        fixedRateOrders.drop(transaction.transactionId)
    }

    override fun onTransactionCompleted(
        transaction: SwapProviderTransaction,
        result: SendTransactionResult,
    ) = providerSupport.onTransactionCompleted(transaction, result)
}

private fun BigDecimal.roundUpTo(decimals: Int): BigDecimal =
    if (scale() > decimals) setScale(decimals, RoundingMode.UP) else this

/**
 * Converts ChangeNow's `transactionSpeedForecast` (a minutes value, e.g. "30" or a range "10-60")
 * into seconds. A single number yields that number; a range yields its upper bound (conservative).
 * Returns null when the input has no digits to parse.
 */
internal fun parseMinutesRangeToSeconds(text: String?): Long? {
    val maxMinutes = text?.let {
        Regex("""\d+""").findAll(it).maxOfOrNull { match -> match.value.toLong() }
    }
    return maxMinutes?.let { it * 60 }
}
