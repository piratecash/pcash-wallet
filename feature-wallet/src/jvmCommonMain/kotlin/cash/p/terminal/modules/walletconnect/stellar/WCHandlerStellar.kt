package cash.p.terminal.modules.walletconnect.stellar

import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.handler.IWCHandler
import cash.p.terminal.modules.walletconnect.handler.MethodData
import cash.p.terminal.modules.walletconnect.handler.UnsupportedMethodException
import cash.p.terminal.modules.walletconnect.request.AbstractWCAction
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.WCRequestPayload
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.entities.BlockchainType
import org.koin.java.KoinJavaComponent.inject

class WCHandlerStellar(
    private val stellarKitManager: StellarKitManager,
    private val accountManager: IAccountManager,
    private val marketKit: MarketKitWrapper,
) : IWCHandler {
    private val logger = Logger.withTag("WCHandlerStellar")

    // Lazy: the session manager depends on the WCManager that owns this handler.
    private val sessionManager: WCSessionManager by inject(WCSessionManager::class.java)

    override val chainNamespace = "stellar"

    override val supportedChains = listOf("stellar:pubnet")
    override val supportedMethods = listOf("stellar_signAndSubmitXDR", "stellar_signXDR")
    override val supportedEvents = listOf<String>()

    override fun getAction(request: WCRequest): AbstractWCAction {
        val account = requireNotNull(accountManager.activeAccount?.takeIf { it.id == request.ownerAccountId })
        val payload = request.payload as WCRequestPayload.StellarTransaction
        val peerName = request.sessionRequest.peerMetaData?.name.orEmpty()
        // Best effort: null only skips the foreign-source check.
        val walletAddress = tryOrNull { stellarKitManager.getAddress(account) }

        return when (val method = request.sessionRequest.request.method) {
            "stellar_signAndSubmitXDR" -> WCActionStellarSignAndSubmitXdr(
                payload,
                peerName,
                walletAddress,
                account,
                stellarKitManager,
                checkNotNull(marketKit.token(TokenQuery(BlockchainType.Stellar, TokenType.Native))),
                broadcastGuard = { sessionManager.ensureRequestValid(request) },
            )

            "stellar_signXDR" -> WCActionStellarSignXdr(
                payload,
                peerName,
                walletAddress,
                account,
                stellarKitManager,
            )

            else -> throw UnsupportedMethodException(method)
        }
    }

    override fun getAccountAddresses(account: Account): List<String> {
        return try {
            val address = stellarKitManager.getAddress(account)
            supportedChains.map { "$it:$address" }
        } catch (ex: Exception) {
            logger.d { "getAccountAddresses failed: ${ex::class.simpleName}" }
            emptyList()
        }
    }

    override fun getMethodData(method: String, chainInternalId: String?): MethodData {
        val title = when (method) {
            "stellar_signAndSubmitXDR" -> "Approve Transaction"
            "stellar_signXDR" -> "Sign Request"
            else -> method
        }

        return MethodData(title, "Stellar")
    }

    override fun getChainName(chainInternalId: String) = "Stellar"
}
