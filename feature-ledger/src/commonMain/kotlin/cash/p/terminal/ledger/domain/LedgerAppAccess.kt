package cash.p.terminal.ledger.domain

import cash.p.terminal.ledger.bitcoin.LedgerTaprootSafety
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.ledgerkit.apdu.LedgerException
import cash.p.terminal.ledgerkit.transport.LedgerTransport
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.useCases.GetHardwarePublicKeyForWalletUseCase
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The device was proven to be the account's one; [app] is null when a proof of this connection was reused. */
class LedgerIdentityProof(
    val app: String?,
    val connectionId: Long,
    val transportGeneration: Long = 0,
)

/** Every device operation of a Ledger account goes through here, so it never runs on another wallet. */
class LedgerAppAccess(
    private val session: LedgerSession,
    private val fetchers: LedgerAppKeyFetchers,
    private val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
    private val userOperations: LedgerUserOperations,
    private val taprootSafety: LedgerTaprootSafety,
) {
    private val storedKeyFor = GetHardwarePublicKeyForWalletUseCase(hardwarePublicKeyStorage)

    // Account id -> connection and transport generation on which the device last held one of the account's stored keys.
    private data class ProofEpoch(val connectionId: Long, val transportGeneration: Long)

    private val proofs = MutableStateFlow<Map<String, ProofEpoch>>(emptyMap())

    val transportGeneration: Long get() = session.transportGeneration

    /**
     * Whether [appName] is open on a held connection, asked without a prompt, so a check never switches apps.
     * False as well when [admit], called once the device is held, throws.
     */
    suspend fun isOpen(appName: String, admit: () -> Unit): Boolean = openAppName(admit) == appName

    fun appNameFor(query: TokenQuery): String? = fetchers.fetcherFor(query)?.appName

    private suspend fun openAppName(admit: () -> Unit): String? = try {
        session.openAppName(admit)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    suspend fun <T> withLedgerApp(
        account: Account,
        query: TokenQuery,
        block: suspend (LedgerTransport) -> T,
    ): T = withLedgerAppAtLeast(account, query, minVersion = null, block)

    /**
     * [withLedgerApp] that runs only if [admit], called once the device is held, does not throw.
     * Without [switchApp] it throws [LedgerException.WrongAppOpen] unless the app is already open.
     */
    suspend fun <T> withLedgerApp(
        account: Account,
        query: TokenQuery,
        admit: () -> Unit,
        switchApp: Boolean,
        block: suspend (LedgerTransport) -> T,
    ): T = withLedgerApp(account, query, admit, switchApp, minVersion = null, block)

    private suspend fun <T> withLedgerAppAtLeast(
        account: Account,
        query: TokenQuery,
        minVersion: String?,
        block: suspend (LedgerTransport) -> T,
    ): T = userOperations.run { withLedgerApp(account, query, admit = {}, switchApp = true, minVersion, block) }

    /** [minVersion] replaces the app's usual minimum from [LedgerAppRequirements]; null keeps it. */
    private suspend fun <T> withLedgerApp(
        account: Account,
        query: TokenQuery,
        admit: () -> Unit,
        switchApp: Boolean,
        minVersion: String?,
        block: suspend (LedgerTransport) -> T,
    ): T {
        val storedKey = checkNotNull(storedKeyFor(account, query)) { "No Ledger key stored for ${query.id}" }
        // A token may live on its chain's key; the device is asked for the key that was stored.
        val keyQuery = storedKey.tokenQuery
        val fetcher = checkNotNull(fetchers.fetcherFor(keyQuery)) { "Ledger cannot serve ${keyQuery.id}" }
        val requiredVersion = minVersion ?: LedgerAppRequirements.minVersion(fetcher.appName)
        val checkedBlock: suspend (LedgerTransport) -> T = { transport ->
            if (!fetcher.holdsKey(transport, keyQuery, storedKey.key.value, storedKey.publicKey)) {
                forgetProof(account.id)
                throw LedgerIdentityMismatchException()
            }
            proofs.update { it + (account.id to ProofEpoch(session.connectionId, session.transportGeneration)) }
            taprootSafety.refresh(transport, keyQuery, storedKey.key.value)
            block(transport)
        }
        return try {
            if (switchApp) {
                session.withApp(fetcher.appName, requiredVersion, admit, checkedBlock)
            } else {
                session.withOpenApp(fetcher.appName, requiredVersion, admit, checkedBlock)
            }
        } catch (error: LedgerException) {
            throw error.forApp(fetcher.appName)
        }
    }

    /** [withLedgerApp] for signing: a refused or garbled answer is a failed signature. */
    suspend fun <T> signWithLedgerApp(
        account: Account,
        query: TokenQuery,
        block: suspend (LedgerTransport) -> T,
    ): T = signWithLedgerApp(account, query, minVersion = null, block)

    /** [signWithLedgerApp] for an operation that needs [minVersion] of the app instead of its usual minimum. */
    suspend fun <T> signWithLedgerApp(
        account: Account,
        query: TokenQuery,
        minVersion: String?,
        block: suspend (LedgerTransport) -> T,
    ): T = try {
        withLedgerAppAtLeast(account, query, minVersion, block)
    } catch (error: LedgerException.MalformedResponse) {
        throw LedgerSigningFailedException(error.message.orEmpty())
    } catch (error: LedgerException.InvalidRequest) {
        throw LedgerSigningFailedException(error.message.orEmpty())
    }

    fun forgetProof(accountId: String) {
        proofs.update { it - accountId }
    }

    fun retainProofs(accountIds: Set<String>) {
        proofs.update { it.filterKeys(accountIds::contains) }
    }

    internal suspend fun matchesStoredKey(account: Account, fetched: LedgerKey): Boolean {
        val stored = storedKeyFor(account, fetched.spec.query) ?: return false
        return stored.key.value == fetched.key && stored.publicKey.contentEquals(fetched.publicKey)
    }

    internal fun refreshProof(accountId: String, expectedConnection: Long, verifiedGeneration: Long) {
        if (session.connectionId != expectedConnection) throw LedgerConnectionChangedException()
        proofs.update { it + (accountId to ProofEpoch(expectedConnection, verifiedGeneration)) }
    }

    /** Re-verifies [account] directly against the device without trusting cached proofs. */
    suspend fun confirmIdentity(
        account: Account,
        preferredApp: String?,
        expectedConnection: Long,
    ): LedgerIdentityProof = userOperations.run {
        if (session.connectionId != expectedConnection) throw LedgerConnectionChangedException()
        val proof = proveIdentity(account, preferredApp, requestedApps = emptySet())
        if (proof.connectionId != expectedConnection) {
            forgetProof(account.id)
            throw LedgerConnectionChangedException()
        }
        proof
    }

    /**
     * Checks the connected device against the account's stored keys, unless this connection already passed
     * such a check. Any installed app holding its stored key proves the device; a removed or outdated app is
     * skipped. Apps that need no extra prompt go first: the one already open, then those the [requested]
     * queries will open anyway.
     */
    suspend fun verifyIdentity(
        account: Account,
        requested: List<TokenQuery>,
    ): LedgerIdentityProof = userOperations.run {
        val connectionId = session.connectionId
        val generation = session.transportGeneration
        if (proofs.value[account.id] == ProofEpoch(connectionId, generation)) {
            return@run LedgerIdentityProof(app = null, connectionId, generation)
        }
        proveIdentity(account, preferredApp = null, requestedApps = requested.mapNotNull(::appNameFor).toSet())
    }

    private suspend fun proveIdentity(
        account: Account,
        preferredApp: String?,
        requestedApps: Set<String>,
    ): LedgerIdentityProof {
        val walletPublicKey = requireNotNull(account.type as? AccountType.LedgerDevice).walletPublicKey
        val storedKeys = hardwarePublicKeyStorage.getAllPublicKeys(account.id)
        val identityKey = storedKeys.firstOrNull { it.key.value == walletPublicKey }
            ?: run {
                forgetProof(account.id)
                throw LedgerIdentityMismatchException()
            }
        val openApp = preferredApp ?: openAppName(admit = {})
        val candidates = (listOf(identityKey) + storedKeys)
            .mapNotNull { key -> appNameFor(key.tokenQuery)?.let { it to key.tokenQuery } }
            .distinctBy { (appName, _) -> appName }
            .preferringApps(openApp, requestedApps)
        var tooOld: LedgerException.AppVersionTooOld? = null
        for ((appName, query) in candidates) {
            try {
                val epoch = withLedgerApp(account, query) {
                    ProofEpoch(session.connectionId, session.transportGeneration)
                }
                return LedgerIdentityProof(appName, epoch.connectionId, epoch.transportGeneration)
            } catch (_: LedgerAppMissingException) {
            } catch (error: LedgerException.AppVersionTooOld) {
                tooOld = tooOld ?: error
            }
        }
        throw tooOld ?: LedgerIdentityAppMissingException(candidates.map { (appName, _) -> appName })
    }

    private fun List<Pair<String, TokenQuery>>.preferringApps(openApp: String?, requestedApps: Set<String>) =
        sortedBy { (appName, _) ->
            when (appName) {
                openApp -> 0
                in requestedApps -> 1
                else -> 2
            }
        }
}

/** The query a stored key was read for. */
internal val HardwarePublicKey.tokenQuery: TokenQuery
    get() = TokenQuery(BlockchainType.fromUid(blockchainType), tokenType)
