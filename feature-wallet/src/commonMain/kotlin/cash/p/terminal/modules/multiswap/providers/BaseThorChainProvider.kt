package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.AccountTokenSupport
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.derivation
import cash.p.terminal.core.managers.APIClient
import cash.p.terminal.core.managers.thorchainNetwork
import cash.p.terminal.core.nativeTokenQueries
import cash.p.terminal.core.retryWhen
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.multiswap.ISwapFinalQuote
import cash.p.terminal.modules.multiswap.ISwapQuote
import cash.p.terminal.modules.multiswap.SwapFinalQuoteThorChain
import cash.p.terminal.modules.multiswap.SwapQuoteThorChain
import cash.p.terminal.modules.multiswap.providers.ThornodeAPI.Response
import cash.p.terminal.modules.multiswap.sendtransaction.FeeType
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.multiswap.settings.SwapSettingRecipient
import cash.p.terminal.modules.multiswap.settings.SwapSettingSlippage
import cash.p.terminal.modules.multiswap.ui.DataFieldAllowance
import cash.p.terminal.modules.multiswap.ui.DataFieldRecipient
import cash.p.terminal.modules.multiswap.ui.DataFieldRecipientExtended
import cash.p.terminal.modules.multiswap.ui.DataFieldSlippage
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SwapWarning_SlippageNotApplicable_Description
import cash.p.terminal.resources.SwapWarning_SlippageNotApplicable_Title
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.isLitecoinMweb
import cash.p.terminal.wallet.useCases.WalletUseCase
import com.google.gson.annotations.SerializedName
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import io.horizontalsystems.bitcoincore.transactions.scripts.ScriptType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.contracts.ContractMethod
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.horizontalsystems.thorchainkit.models.Asset as ThorAsset
import io.horizontalsystems.thorchainkit.network.Network
import org.koin.java.KoinJavaComponent.inject
import retrofit2.HttpException
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException
import kotlin.getValue
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.wallet.MarketKitWrapper
import co.touchlab.kermit.Logger

private val logger = Logger.withTag("BaseThorChainProvider")

private const val QUOTE_RETRY_ATTEMPTS = 3
private const val HTTP_SERVER_ERROR = 500
private const val HTTP_BAD_REQUEST = 400
private const val PROTOCOL_DECIMALS = 8
private const val MAX_OP_RETURN_BYTES = 80

private val settlementNetworks = listOf(BlockchainType.Thorchain, BlockchainType.Mayachain).map { it.thorchainNetwork }

private val Network.settlementAsset: String
    get() = assetResolver.assetFor(nativeDenom).toString()

// Protocol amounts are 1e8 for every asset except a protocol's own settlement coin (CACAO is 1e10).
internal fun protocolDecimals(asset: String?): Int =
    settlementNetworks.firstOrNull { it.settlementAsset.equals(asset, ignoreCase = true) }?.decimals
        ?: PROTOCOL_DECIMALS

abstract class BaseThorChainProvider(
    baseUrl: String,
    private val affiliate: String,
    private val affiliateBps: Int,
) : IMultiSwapProvider {

    val thornodeAPI =
        APIClient.retrofit(baseUrl, 60).create(ThornodeAPI::class.java)

    private val blockchainTypes = mapOf(
        "ARB" to BlockchainType.ArbitrumOne,
        "AVAX" to BlockchainType.Avalanche,
        "BCH" to BlockchainType.BitcoinCash,
        "BSC" to BlockchainType.BinanceSmartChain,
        "BTC" to BlockchainType.Bitcoin,
        "ETH" to BlockchainType.Ethereum,
        "LTC" to BlockchainType.Litecoin,
        "BASE" to BlockchainType.Base,
        "DASH" to BlockchainType.Dash,
        "ZEC" to BlockchainType.Zcash,
        "THOR" to BlockchainType.Thorchain,
        "MAYA" to BlockchainType.Mayachain,
    )

    protected open val settlementBlockchainType: BlockchainType = BlockchainType.Thorchain

    private var assets = listOf<Asset>()
    override val mevProtectionAvailable: Boolean = false
    override val walletUseCase: WalletUseCase
        get() = getKoinInstance()
    private val swapProviderTransactionFactory: SwapProviderTransactionFactory by inject(
        SwapProviderTransactionFactory::class.java
    )

    private val swapProvider: SwapProvider
        get() = if (id == "mayachain") SwapProvider.MAYA else SwapProvider.THORCHAIN

    override suspend fun start() {
        val assets = mutableListOf<Asset>()

        val pools = thornodeAPI.pools().filter { it.status.lowercase() == "available" }
        for (pool in pools) {
            val (assetBlockchainId, assetId) = pool.asset.split(".")
            val blockchainType = blockchainTypes[assetBlockchainId] ?: continue

            when (blockchainType) {
                BlockchainType.ArbitrumOne,
                BlockchainType.Avalanche,
                BlockchainType.BinanceSmartChain,
                BlockchainType.Ethereum,
                BlockchainType.Base,
                    -> {
                    val components = assetId.split("-")

                    val tokenType = if (components.size == 2) {
                        TokenType.Eip20(components[1].lowercase())
                    } else {
                        TokenType.Native
                    }

                    getKoinInstance<MarketKitWrapper>().token(TokenQuery(blockchainType, tokenType))?.let { token ->
                        assets.add(Asset(pool.asset, token))
                    }
                }

                BlockchainType.BitcoinCash,
                BlockchainType.Bitcoin,
                BlockchainType.Litecoin,
                BlockchainType.Dash,
                BlockchainType.Zcash,
                    -> {
                    var nativeTokenQueries = blockchainType.nativeTokenQueries

                    // filter out taproot for ltc; MWEB can't carry the swap memo
                    if (blockchainType == BlockchainType.Litecoin) {
                        nativeTokenQueries = nativeTokenQueries.filterNot {
                            it.tokenType.derivation == TokenType.Derivation.Bip86 || it.isLitecoinMweb
                        }
                    }

                    val tokens = getKoinInstance<MarketKitWrapper>().tokens(nativeTokenQueries)
                        .filterNot { it.isZcashNonTransparent }
                    assets.addAll(tokens.map { Asset(pool.asset, it) })
                }

                BlockchainType.Thorchain,
                BlockchainType.Mayachain -> protocolAsset(pool.asset, blockchainType)?.let(assets::add)

                else -> Unit
            }
        }

        // The settlement coin is the other side of every pool, so /pools never lists it.
        protocolAsset(settlementBlockchainType.thorchainNetwork.settlementAsset, settlementBlockchainType)
            ?.let(assets::add)
        if (settlementBlockchainType == BlockchainType.Thorchain) {
            assets.addAll(securedAssets())
        }

        this.assets = assets
    }

    private fun protocolAsset(asset: String, blockchainType: BlockchainType): Asset? {
        val network = blockchainType.thorchainNetwork
        val denom = network.assetResolver.denomFor(ThorAsset.fromString(asset))
        val tokenType = if (denom == network.nativeDenom) TokenType.Native else TokenType.ThorchainAsset(denom)
        return getKoinInstance<MarketKitWrapper>().token(TokenQuery(blockchainType, tokenType))
            ?.let { Asset(asset, it) }
    }

    // Secured assets live in THORChain's bank module, not in /pools; an outage keeps the pool-based map.
    private suspend fun securedAssets(): List<Asset> = try {
        thornodeAPI.securedAssets().mapNotNull { protocolAsset(it.asset, BlockchainType.Thorchain) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.w(e) { "THORChain secured assets unavailable" }
        emptyList()
    }

    private fun asset(token: Token) = assets.first { it.token == token }.asset

    override suspend fun supports(token: Token): Boolean {
        // overriding fun supports(tokenFrom: Token, tokenTo: Token) makes this method redundant
        return true
    }

    override suspend fun supports(tokenFrom: Token, tokenTo: Token): Boolean {
        // The signing devices cannot sign a ZEC payment that carries the swap memo.
        if (tokenFrom.blockchainType == BlockchainType.Zcash && isHardwareWalletActive) return false
        return assets.any { it.token == tokenFrom } && assets.any { it.token == tokenTo }
    }

    override suspend fun fetchQuote(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        settings: Map<String, Any?>,
    ): ISwapQuote {
        val settingRecipient = SwapSettingRecipient(settings, tokenOut)
        val settingSlippage = SwapSettingSlippage(settings, BigDecimal("1"))
        if (settingRecipient.value == null) {
            val account = getKoinInstance<IAccountManager>().activeAccount
            if (account != null && !getKoinInstance<AccountTokenSupport>().supportsAccount(tokenOut, account)) {
                throw SwapError.NoDestinationAddress()
            }
        }

        val quoteSwap = quoteSwap(
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = amountIn,
            slippage = null,
            destination = settingRecipient.value?.hex,
        )

        val cautions = mutableListOf<HSCaution>()
        val slippageThreshold = getSlippageThreshold(quoteSwap)
        val slippage = settingSlippage.valueOrDefault()
        if (slippage < slippageThreshold) {
            cautions.add(SlippageNotApplicable(slippageThreshold))
        }

        val routerAddress = quoteSwap.router?.let { router ->
            try {
                Address(router)
            } catch (_: Throwable) {
                null
            }
        }

        val allowance = routerAddress?.let { EvmSwapHelper.getAllowance(tokenIn, it) }
        val actionRequired = getCreateTokenActionRequired(listOf(tokenIn, tokenOut)) ?: routerAddress?.let {
            EvmSwapHelper.actionApprove(allowance, amountIn, it, tokenIn)
        }

        val fields = buildList {
            settingRecipient.value?.let {
                add(DataFieldRecipient(it))
            }
            settingSlippage.value?.let {
                add(DataFieldSlippage(it))
            }
            if (allowance != null && allowance < amountIn) {
                add(DataFieldAllowance(allowance, tokenIn))
            }
        }

        return SwapQuoteThorChain(
            amountOut = quoteSwap.expected_amount_out.movePointLeft(protocolDecimals(asset(tokenOut))),
            priceImpact = null,
            fields = fields,
            settings = listOfNotNull(settingRecipient.takeIf { tokenOut.acceptsCustomRecipient }, settingSlippage),
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = amountIn,
            actionRequired = actionRequired,
            cautions = cautions,
            slippageThreshold = slippageThreshold,
            estimationTime = quoteSwap.total_swap_seconds,
        )
    }

    private val isHardwareWalletActive: Boolean
        get() = getKoinInstance<IAccountManager>().activeAccount?.isHardwareWalletAccount == true

    // A two-step swap pays its second step to the own wallet, so a custom ZEC recipient would be lost there.
    private val Token.acceptsCustomRecipient: Boolean
        get() = blockchainType != BlockchainType.Zcash

    private fun getSlippageThreshold(quoteSwap: Response.QuoteSwap): BigDecimal {
        return quoteSwap.fees.total
            .multiply(BigDecimal(100))
            .divide(quoteSwap.expected_amount_out + quoteSwap.fees.total, 0, RoundingMode.CEILING)
    }

    private suspend fun quoteSwap(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        slippage: BigDecimal?,
        destination: String?,
    ): Response.QuoteSwap {
        val assetIn = asset(tokenIn)
        val assetOut = asset(tokenOut)

        // Thornode is load-balanced across a pool of nodes. A node caught mid-block-switch answers
        // 5xx ("invalid height: context did not contain latest block height") to an otherwise valid
        // request, so a retry lands on a healthy node instead of failing the whole quote.
        return retryWhen(
            times = QUOTE_RETRY_ATTEMPTS,
            predicate = { it is HttpException && it.code() >= HTTP_SERVER_ERROR }
        ) {
            thornodeAPI.quoteSwap(
                fromAsset = assetIn,
                toAsset = assetOut,
                amount = amountIn.movePointRight(protocolDecimals(assetIn)).toLong(),
                streamingInterval = 1,
                streamingQuantity = 0,
                destination = destination,
                affiliate = affiliate,
                affiliateBps = affiliateBps,
                toleranceBps = slippage?.movePointRight(2)?.toLong(),
            )
        }
    }

    override suspend fun fetchFinalQuote(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        swapSettings: Map<String, Any?>,
        sendTransactionSettings: SendTransactionSettings?,
        swapQuote: ISwapQuote,
    ): ISwapFinalQuote {
        check(swapQuote is SwapQuoteThorChain)

        val slippageThreshold = swapQuote.slippageThreshold

        val settingRecipient = SwapSettingRecipient(swapSettings, tokenOut)
        val settingSlippage = SwapSettingSlippage(swapSettings, BigDecimal("1"))
        val slippage = settingSlippage.valueOrDefault()

        val cautions = mutableListOf<HSCaution>()
        val finalSlippage: BigDecimal?

        if (slippage >= slippageThreshold) {
            finalSlippage = slippage
        } else {
            cautions.add(SlippageNotApplicable(slippageThreshold))

            finalSlippage = null
        }

        val destination = settingRecipient.value?.hex ?: SwapHelper.getReceiveAddressForToken(tokenOut)
        val quoteSwap = try {
            quoteSwap(tokenIn, tokenOut, amountIn, finalSlippage, destination)
        } catch (e: HttpException) {
            throw if (e.isMemoTooLong()) SwapDepositMemoUnsupported() else e
        }

        val amountOut = quoteSwap.expected_amount_out.movePointLeft(protocolDecimals(asset(tokenOut)))

        val amountOutMin = finalSlippage?.let {
            amountOut.subtract(amountOut.multiply(it.movePointLeft(2)))
        }

        val fields = buildList {
            settingRecipient.value?.let {
                add(DataFieldRecipientExtended(it, tokenOut.blockchainType))
            }
            finalSlippage?.let {
                add(DataFieldSlippage(it))
            }
        }

        // Canonical tx hash is only known after send; finalized in SwapConfirmViewModel.onTransactionCompleted.
        // A custom recipient must be stored as addressOut so status polling matches the real outbound.
        val swapProviderTransaction = swapProviderTransactionFactory.build(
            provider = swapProvider,
            transactionId = "",
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = amountIn,
            amountOut = amountOut,
            recipientAddressOut = settingRecipient.value?.hex,
        )

        return SwapFinalQuoteThorChain(
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = amountIn,
            amountOut = amountOut,
            amountOutMin = amountOutMin,
            sendTransactionData = getSendTransactionData(
                tokenIn,
                amountIn,
                quoteSwap,
                tokenOut
            ),
            priceImpact = null,
            fields = fields,
            cautions = cautions,
            swapProviderTransaction = swapProviderTransaction,
        )
    }

    private fun HttpException.isMemoTooLong(): Boolean =
        code() == HTTP_BAD_REQUEST && response()?.errorBody()?.string()?.contains("memo too long") == true

    private fun getSendTransactionData(
        tokenIn: Token,
        amountIn: BigDecimal,
        quoteSwap: Response.QuoteSwap,
        tokenOut: Token,
    ): SendTransactionData {
        if (tokenIn.blockchainType == BlockchainType.Thorchain || tokenIn.blockchainType == BlockchainType.Mayachain) {
            return protocolSendTransactionData(tokenIn, amountIn, quoteSwap)
        }

        val inboundAddress = checkNotNull(quoteSwap.inbound_address)
        val memo = checkNotNull(quoteSwap.memo)

        val router = quoteSwap.router
        val recommendedGasRate = checkNotNull(quoteSwap.recommended_gas_rate).toInt()
        val dustThreshold = quoteSwap.dust_threshold?.toInt()

        val feeDecimals = protocolDecimals(asset(tokenOut))
        val outboundFee = CoinValue(tokenOut, quoteSwap.fees.outbound.movePointLeft(feeDecimals))
        val liquidityFee = CoinValue(tokenOut, quoteSwap.fees.liquidity.movePointLeft(feeDecimals))

        val feesMap = mapOf(
            FeeType.Liquidity to liquidityFee,
            FeeType.Outbound to outboundFee,
        )

        return when (tokenIn.blockchainType) {
            BlockchainType.ArbitrumOne,
            BlockchainType.Avalanche,
            BlockchainType.BinanceSmartChain,
            BlockchainType.Ethereum,
            BlockchainType.Base,
                -> {
                val transactionData = when (val tokenType = tokenIn.type) {
                    TokenType.Native -> {
                        TransactionData(
                            Address(inboundAddress),
                            amountIn.movePointRight(tokenIn.decimals).toBigInteger(),
                            memo.toByteArray()
                        )
                    }

                    is TokenType.Eip20 -> {
                        val method = DepositWithExpiryMethod(
                            Address(inboundAddress),
                            Address(tokenType.address),
                            amountIn.movePointRight(tokenIn.decimals).toBigInteger(),
                            memo,
                            BigInteger.valueOf(Date().time / 1000 + 1 * 60 * 60)
                        )

                        checkNotNull(router)

                        TransactionData(
                            Address(router),
                            BigInteger.ZERO,
                            method.encodedABI()
                        )
                    }

                    else -> throw IllegalArgumentException()
                }

                SendTransactionData.Evm(
                    transactionData = transactionData,
                    gasLimit = null,
                    feesMap = feesMap,
                    amount = amountIn
                )
            }

            BlockchainType.BitcoinCash,
            BlockchainType.Bitcoin,
            BlockchainType.Litecoin,
            BlockchainType.Dash,
                -> {
                SendTransactionData.Btc(
                    address = inboundAddress,
                    memo = memo,
                    amount = amountIn,
                    recommendedGasRate = recommendedGasRate,
                    minimumSendAmount = dustThreshold?.plus(1),
                    changeToFirstInput = true,
                    utxoFilters = UtxoFilters(
                        scriptTypes = listOf(
                            ScriptType.P2PKH,
                            ScriptType.P2WPKHSH,
                            ScriptType.P2WPKH
                        ),
                        maxOutputsCountForInputs = 10
                    ),
                    feesMap = feesMap
                )
            }

            BlockchainType.Zcash -> zcashSendTransactionData(inboundAddress, amountIn, memo)

            else -> throw IllegalArgumentException()
        }
    }

    private fun zcashSendTransactionData(
        inboundAddress: String,
        amountIn: BigDecimal,
        memo: String,
    ): SendTransactionData.ZcashVault {
        if (memo.isBlank() || memo.encodeToByteArray().size > MAX_OP_RETURN_BYTES) throw SwapDepositMemoUnsupported()
        check(inboundAddress.startsWith("t1") || inboundAddress.startsWith("tex1")) { "Unexpected ZEC vault address" }
        return SendTransactionData.ZcashVault(inboundAddress, amountIn, memo)
    }

    // A protocol-native input has no inbound vault on its own chain (MsgDeposit); a vault on another
    // protocol's chain (Maya's THORChain inbound) takes a memo transfer.
    private fun protocolSendTransactionData(
        tokenIn: Token,
        amountIn: BigDecimal,
        quoteSwap: Response.QuoteSwap,
    ): SendTransactionData.Thorchain {
        val memo = checkNotNull(quoteSwap.memo)
        return when (val inboundAddress = quoteSwap.inbound_address) {
            null -> SendTransactionData.Thorchain.Deposit(asset(tokenIn), amountIn, memo)
            else -> SendTransactionData.Thorchain.Send(inboundAddress, amountIn, memo)
        }
    }

    data class Asset(val asset: String, val token: Token)

}

interface ThornodeAPI {
    @GET("pools")
    suspend fun pools(): List<Response.Pool>

    @GET("securedassets")
    suspend fun securedAssets(): List<Response.SecuredAsset>

    @GET("quote/swap")
    suspend fun quoteSwap(
        @Query("from_asset") fromAsset: String,
        @Query("to_asset") toAsset: String,
        @Query("amount") amount: Long,
        @Query("streaming_interval") streamingInterval: Long,
        @Query("streaming_quantity") streamingQuantity: Long,
        @Query("destination") destination: String? = null,
        @Query("affiliate") affiliate: String? = null,
        @Query("affiliate_bps") affiliateBps: Int? = null,
        @Query("tolerance_bps") toleranceBps: Long? = null,
    ): Response.QuoteSwap

    @GET("tx/status/{hash}")
    suspend fun txStatus(@Path("hash") hash: String): Response.TxStatus

    object Response {
        data class QuoteSwap(
            // Absent for a protocol-native input (MsgDeposit, no inbound vault).
            val inbound_address: String?,
//  "inbound_confirmation_blocks": 1,
//  "inbound_confirmation_seconds": 600,
//  "outbound_delay_blocks": 179,
//  "outbound_delay_seconds": 1074,
            val fees: Fees,
//  "fees": {
//    "asset": "ETH.ETH",
//    "affiliate": "0",
//    "outbound": "54840",
//    "liquidity": "2037232",
//    "total": "2092072",
//    "slippage_bps": 9,
//    "total_bps": 10
//  },
            val router: String?,
//  "slippage_bps": 41,
//  "streaming_slippage_bps": 9,
            val expiry: Long,
//  "warning": "Do not cache this response. Do not send funds after the expiry.",
//  "notes": "First output should be to inbound_address, second output should be change back to self, third output
//  should be OP_RETURN, limited to 80 bytes. Do not send below the dust threshold. Do not use exotic spend scripts,
//  locks or address formats (P2WSH with Bech32 address format preferred).",
            val dust_threshold: String?,
//  "recommended_min_amount_in": "10760",
            val recommended_gas_rate: String?,
//  "gas_rate_units": "satsperbyte",
            val memo: String?,
            val expected_amount_out: BigDecimal,
            val total_swap_seconds: Long? = null,
//  "expected_amount_out_streaming": "2035299208",
//  "max_streaming_quantity": 8,
//  "streaming_swap_blocks": 7,
//  "streaming_swap_seconds": 42,
        ) {
            data class Fees(
                val affiliate: BigDecimal,
                val outbound: BigDecimal,
                val liquidity: BigDecimal,
                val total: BigDecimal,
            )
        }

        data class Pool(
            val asset: String,
            val status: String,
// "short_code": "b",
// "decimals": 6,
// "pending_inbound_asset": "101713319",
// "pending_inbound_rune": "464993836",
// "balance_asset": "3197744873",
// "balance_rune": "13460619152985",
// "asset_tor_price": "123456",
// "pool_units": "14694928607473",
// "LP_units": "14694928607473",
// "synth_units": "0",
// "synth_supply": "0",
// "savers_depth": "199998",
// "savers_units": "199998",
// "savers_fill_bps": "4500",
// "savers_capacity_remaining": "1000",
// "synth_mint_paused": true,
// "synth_supply_remaining": "123456",
// "loan_collateral": "123456",
// "loan_collateral_remaining": "123456",
// "loan_cr": "123456",
// "derived_depth_bps": "123456"
        )

        data class SecuredAsset(val asset: String)

        data class TxStatus(
            val stages: Stages?,
            @SerializedName("out_txs") val outTxs: List<OutTx>?,
            @SerializedName("planned_out_txs") val plannedOutTxs: List<PlannedOutTx>?,
        ) {
            data class Stages(
                @SerializedName("inbound_observed") val inboundObserved: StageObserved?,
                @SerializedName("inbound_confirmation_counted") val inboundConfirmationCounted: StageCompleted?,
                @SerializedName("inbound_finalised") val inboundFinalised: StageCompleted?,
                @SerializedName("swap_status") val swapStatus: SwapStatus?,
                @SerializedName("swap_finalised") val swapFinalised: StageCompleted?,
                @SerializedName("outbound_signed") val outboundSigned: StageCompleted?,
            )

            data class StageObserved(val completed: Boolean?)
            data class StageCompleted(val completed: Boolean?)
            data class SwapStatus(val pending: Boolean?)
            data class OutTx(
                val chain: String?,
                @SerializedName("to_address") val toAddress: String?,
                val coins: List<Coin>?,
            )

            data class PlannedOutTx(
                val refund: Boolean?,
                val chain: String?,
                @SerializedName("to_address") val toAddress: String?,
                val coin: Coin?,
            )

            data class Coin(val asset: String?, val amount: BigDecimal?)
        }
    }
}

class DepositWithExpiryMethod(
    val inboundAddress: Address,
    val asset: Address,
    val amount: BigInteger,
    val memo: String,
    val expiry: BigInteger,
) : ContractMethod() {
    override val methodSignature = "depositWithExpiry(address,address,uint256,string,uint256)"
    override fun getArguments() = listOf(inboundAddress, asset, amount, memo, expiry)
}


sealed class SwapError : Exception() {
    class NoDestinationAddress : SwapError()
}

class SlippageNotApplicable(minSlippageApplicable: BigDecimal) : HSCaution(
    TranslatableString.ResString(Res.string.SwapWarning_SlippageNotApplicable_Title),
    Type.Warning,
    TranslatableString.ResString(
        Res.string.SwapWarning_SlippageNotApplicable_Description,
        minSlippageApplicable
    ),
)
