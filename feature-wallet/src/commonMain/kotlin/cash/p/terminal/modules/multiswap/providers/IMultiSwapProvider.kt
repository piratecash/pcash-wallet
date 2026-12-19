package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.modules.multiswap.ISwapFinalQuote
import cash.p.terminal.modules.multiswap.ISwapQuote
import cash.p.terminal.modules.multiswap.action.ActionCreate
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.useCases.WalletUseCase
import java.math.BigDecimal
import org.jetbrains.compose.resources.DrawableResource
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.swap_create_wallet_description

interface IMultiSwapProvider {
    val id: String
    val title: String
    val icon: DrawableResource
    val iconUrl: String? get() = null

    val walletUseCase: WalletUseCase

    val mevProtectionAvailable: Boolean

    /** The final quote creates an order signed with the account key, before the deposit is signed. */
    val signsOrderWithAccountKey: Boolean
        get() = false

    val riskType: ProviderRiskType
        get() = ProviderRiskType.Auto

    val isCex: Boolean
        get() = false

    suspend fun start() = Unit

    suspend fun supports(tokenFrom: Token, tokenTo: Token): Boolean {
        return (tokenFrom.blockchainType == tokenTo.blockchainType) &&
            supports(tokenFrom)
    }

    suspend fun supports(token: Token): Boolean
    suspend fun fetchQuote(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        settings: Map<String, Any?>
    ): ISwapQuote

    suspend fun fetchFinalQuote(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        swapSettings: Map<String, Any?>,
        sendTransactionSettings: SendTransactionSettings?,
        swapQuote: ISwapQuote
    ) : ISwapFinalQuote

    fun getCreateTokenActionRequired(tokens: List<Token>): ActionCreate? {
        val tokensToAdd = tokens.filterTo(mutableSetOf()) { token ->
            walletUseCase.getWallet(token) == null
        }

        return if (tokensToAdd.isNotEmpty()) {
            ActionCreate(
                inProgress = false,
                descriptionResId = Res.string.swap_create_wallet_description,
                tokensToAdd = tokensToAdd
            )
        } else {
            null
        }
    }

    /** Null when the order does not carry a temporary refund address; throws [ZcashRefundAddressUnavailable]. */
    suspend fun temporaryRefundAddress(tokenIn: Token, tokenOut: Token): String? = null

    /** The order is created through the P.CASH server, which forwards the refund address to the provider. */
    val createsOrderThroughPcashServer: Boolean
        get() = false

    fun getProviderTransactionId(): String? = null

    fun onTransactionCompleted(result: SendTransactionResult) = Unit
}
