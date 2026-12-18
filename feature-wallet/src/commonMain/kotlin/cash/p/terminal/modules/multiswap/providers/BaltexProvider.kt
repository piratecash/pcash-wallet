package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.cache.accountScoped
import cash.p.terminal.core.isEvm
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.multiswap.ISwapFinalQuote
import cash.p.terminal.modules.multiswap.ISwapQuote
import cash.p.terminal.modules.multiswap.SwapDepositTooSmall
import cash.p.terminal.modules.multiswap.SwapFinalQuoteEvm
import cash.p.terminal.modules.multiswap.SwapQuoteOffChain
import cash.p.terminal.modules.multiswap.action.ActionCreate
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.multiswap.ui.DataFieldRecipientExtended
import cash.p.terminal.network.baltex.data.entity.request.CreateExchangeBaltexRequest
import cash.p.terminal.network.baltex.data.repository.BaltexRepository
import cash.p.terminal.network.baltex.domain.entity.BaltexCurrency
import cash.p.terminal.network.baltex.domain.entity.BaltexExchange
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
) : OffChainSwapProvider {
    override val id = "baltex"
    override val title = "Baltex"
    override val icon = Res.drawable.ic_baltex
    override val riskType = ProviderRiskType.Controlled
    override val isCex = true

    override val mevProtectionAvailable: Boolean = false

    // The full catalog is ~1.4 MB, so it is not downloaded again on every start().
    private val catalogCache = ExpiringCache<Unit, List<BaltexCurrency>>(CACHE_CATALOG_DURATION)

    @Volatile
    private var catalog: List<BaltexCurrency> = emptyList()

    private val minAmount = LruCache<String, CachedMinAmount>(10)

    // SwapConfirmViewModel calls final quote too many times, so cache results
    private var finalQuote: CachedFinalQuote? by accountManager.accountScoped()
    private val mutex = Mutex()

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

        val rate = baltexRepository.getRate(
            fromCurrency = assetIn.ticker,
            fromNetwork = assetIn.network,
            toCurrency = assetOut.ticker,
            toNetwork = assetOut.network,
            amount = amountIn,
        )
        val min = rate.min
        if (min != null) minAmount.put(key, CachedMinAmount(min, now()))
        return rate.toAmount ?: throw if (min != null && min > amountIn) {
            SwapDepositTooSmall(min)
        } else {
            IllegalStateException("BaltexProvider: amount $amountIn is out of range")
        }
    }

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
            // Without the memo the deposit cannot be credited, so never send it.
            if (!exchange.depositMemo.isNullOrBlank() && tokenIn.blockchainType !in MEMO_CHAINS) {
                finalQuote = null
                throw SwapDepositMemoUnsupported()
            }

            SwapFinalQuoteEvm(
                tokenIn = tokenIn,
                tokenOut = tokenOut,
                amountIn = amountIn,
                amountOut = exchange.amountTo,
                amountOutMin = null, // floating rate
                sendTransactionData = providerSupport.buildTransactionData(
                    tokenIn = tokenIn,
                    amountIn = amountIn,
                    depositAddress = exchange.depositAddress,
                    memo = exchange.depositMemo,
                ),
                priceImpact = null,
                fields = listOf(DataFieldRecipientExtended(Address(exchange.depositAddress), tokenIn.blockchainType)),
                swapProviderTransaction = providerSupport.buildSwapProviderTransaction(
                    provider = SwapProvider.BALTEX,
                    transactionId = exchange.id,
                    tokenIn = tokenIn,
                    tokenOut = tokenOut,
                    amountIn = amountIn,
                    amountOut = exchange.amountTo,
                ),
            )
        }
    }

    override fun onTransactionCompleted(
        transaction: SwapProviderTransaction,
        result: SendTransactionResult,
    ) {
        // The deposit is funded now; a repeat swap must get a new order.
        finalQuote = null
        providerSupport.onTransactionCompleted(transaction, result)
    }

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
