package cash.p.terminal.modules.walletconnect

import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.modules.walletconnect.handler.IWCHandler
import cash.p.terminal.modules.walletconnect.handler.MethodData
import cash.p.terminal.modules.walletconnect.request.AbstractWCAction
import cash.p.terminal.modules.walletconnect.request.WCChainData
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.session.ValidationError
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import co.touchlab.kermit.Logger
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class WCManager(
    private val accountManager: IAccountManager,
    private val dispatcherProvider: DispatcherProvider,
    private val hardwareCardVerificationManager: HardwareCardVerificationManager,
    private val evmBlockchainManager: EvmBlockchainManager,
    private val availability: WalletConnectAvailability,
) {
    private val handlersMap = mutableMapOf<String, IWCHandler>()
    private val logger = Logger.withTag("WCManager")

    fun addWcHandler(wcHandler: IWCHandler) {
        handlersMap[wcHandler.chainNamespace] = wcHandler
    }

    fun isUnsupportedMethod(sessionRequest: Wallet.Model.SessionRequest): Boolean {
        val handler = handlersMap[sessionRequest.chainId?.substringBefore(":")] ?: return false
        return sessionRequest.request.method !in handler.supportedMethods
    }

    fun getMethodData(sessionRequest: Wallet.Model.SessionRequest): MethodData? {
        val chainId = sessionRequest.chainId ?: return null
        val chainParts = chainId.split(":")

        val chainNamespace = chainParts.getOrNull(0)
        val chainInternalId = chainParts.getOrNull(1)

        val handler = handlersMap[chainNamespace] ?: return null

        return handler.getMethodData(sessionRequest.request.method, chainInternalId)
    }

    fun getActionForRequest(request: WCRequest): AbstractWCAction? {
        val handler = handlersMap[request.sessionRequest.chainId?.substringBefore(":")] ?: return null

        return try {
            handler.getAction(request)
        } catch (e: Exception) {
            with(request.sessionRequest.request) {
                logger.w { "Failed to build action for $method $id: ${e::class.simpleName}" }
            }
            null
        }
    }

    // Requests only get red alerts: an unverified origin was already accepted when the session was approved.
    suspend fun getRequestVerifyAlert(requestId: Long): WCVerifyAlert? = withContext(dispatcherProvider.io) {
        awaitVerifyContext(requestId)?.toAlert(reportUnverified = false)
    }

    /** The SDK lists a request before it has checked the site; after a restart the result may never come. */
    private suspend fun awaitVerifyContext(requestId: Long): Wallet.Model.VerifyContext? =
        withTimeoutOrNull(5.seconds) {
            var context = findVerifyContext(requestId)
            while (context == null) {
                delay(200.milliseconds)
                context = findVerifyContext(requestId)
            }
            context
        }

    private fun findVerifyContext(requestId: Long) = tryOrNull { WalletKit.getVerifyContext(requestId) }

    fun getWalletConnectSupportState(): SupportState {
        val tmpAccount = accountManager.activeAccount
        return when {
            !availability.isAvailable -> SupportState.Unavailable
            tmpAccount == null -> SupportState.NotSupportedDueToNoActiveAccount
            hardwareCardVerificationManager.isActiveAccountLocked ->
                SupportState.NotSupportedDueToLockedHardwareCard
            tmpAccount.supportsBackup && !tmpAccount.isBackedUp && !tmpAccount.isFileBackedUp ->
                SupportState.NotSupportedDueToNonBackedUpAccount(tmpAccount)

            tmpAccount.type.supportsWalletConnect -> SupportState.Supported
            else -> SupportState.NotSupported
        }
    }

    fun getBlockchainType(sessionChainId: String?): BlockchainType? {
        val chainId = getChainData(sessionChainId)?.id
        return chainId?.let { evmBlockchainManager.getBlockchain(it) }?.type
    }

    fun getChainData(chainId: String?): WCChainData? {
        return WCUtils.getChainData(chainId ?: return null)
    }

    fun validate(requiredNamespaces: Map<String, Wallet.Model.Namespace.Proposal>) {
        requiredNamespaces.forEach { (chainNamespace, proposal) ->
            findValidationError(chainNamespace, proposal)?.let { throw it }
        }
    }

    private fun findValidationError(
        chainNamespace: String,
        proposal: Wallet.Model.Namespace.Proposal,
    ): ValidationError? {
        val handler = handlersMap[chainNamespace]
            ?: return ValidationError.UnsupportedChainNamespace(chainNamespace)

        val unsupportedChains = proposal.chains.orEmpty() - handler.supportedChains
        val unsupportedMethods = proposal.methods - handler.supportedMethods
        val unsupportedEvents = proposal.events - handler.supportedEvents

        return when {
            unsupportedChains.isNotEmpty() -> ValidationError.UnsupportedChains(unsupportedChains)
            unsupportedMethods.isNotEmpty() -> ValidationError.UnsupportedMethods(unsupportedMethods)
            unsupportedEvents.isNotEmpty() -> ValidationError.UnsupportedEvents(unsupportedEvents)
            else -> null
        }
    }

    fun getSupportedNamespaces(account: Account) =
        handlersMap.map { (chainNamespace, handler) ->
            chainNamespace to Wallet.Model.Namespace.Session(
                chains = handler.supportedChains,
                methods = handler.supportedMethods,
                events = handler.supportedEvents,
                accounts = handler.getAccountAddresses(account)
            )
        }.toMap()

    fun getChainNames(namespaces: Map<String, Wallet.Model.Namespace.Session>): List<String> {
        val res = mutableListOf<String>()

        for ((chainNamespace, session) in namespaces) {
            val handler = handlersMap[chainNamespace] ?: continue

            for (accountId in session.accounts) {
                val accountIdParts = accountId.split(":")
                val chainInternalId = accountIdParts.getOrNull(1) ?: continue

                handler.getChainName(chainInternalId)?.let {
                    res.add(it)
                }
            }
        }

        return res
    }
}
