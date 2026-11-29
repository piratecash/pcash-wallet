package cash.p.terminal.core.managers

import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.core.UnsupportedException
import cash.p.terminal.core.hexToByteArray
import cash.p.terminal.core.onPollingStartedSuspend
import cash.p.terminal.core.onPollingStoppedSuspend
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.isLedgerMnemonic
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.entities.HardwarePublicKey
import com.solana.core.HotAccount
import com.solana.core.PublicKey
import com.solana.vendor.TweetNaclFast
import com.solana.vendor.bip32.wallet.DerivableType
import com.solana.vendor.bip32.wallet.SolanaBip44
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.BackgroundManagerState
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Base58
import io.horizontalsystems.solanakit.Signer
import io.horizontalsystems.solanakit.SolanaKit
import io.reactivex.Observable
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.asFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.java.KoinJavaComponent.inject
import co.touchlab.kermit.Logger
import java.util.concurrent.atomic.AtomicInteger

private val logger = Logger.withTag("SolanaKitManager")

class SolanaKitManager(
    private val rpcSourceManager: SolanaRpcSourceManager,
    private val walletManager: SolanaWalletManager,
    private val backgroundManager: IBackgroundManager,
    private val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
    private val deviceSigners: DeviceSignerFactory,
    private val platformContexts: KitPlatformContexts,
    private val backgroundKeepAliveManager: BackgroundKeepAliveManager,
    private val networkErrorTracker: NetworkErrorTracker,
    private val offlineModeManager: OfflineModeManager,
    private val solanaKitDatabaseKeyProvider: SolanaKitDatabaseKeyProvider,
) {
    private val hardwareSigners: SolanaHardwareSigners by inject(SolanaHardwareSigners::class.java)


    private companion object {
        const val FRESH_SYNC_TIMEOUT_MS = 20_000L
    }

    private val pollingSessionCount = AtomicInteger(0)

    private val coroutineScope =
        CoroutineScope(Dispatchers.IO + CoroutineExceptionHandler { _, throwable ->
            logger.d(throwable) { "Coroutine error" }
        })
    private var backgroundEventListenerJob: Job? = null
    private var rpcUpdatedJob: Job? = null
    private var tokenAccountJob: Job? = null

    var solanaKitWrapper: SolanaKitWrapper? = null

    private var useCount = 0
    var currentAccount: Account? = null
        private set
    private val solanaKitStoppedSubject = PublishSubject.create<Unit>()

    private val mutex = Mutex()

    val kitStoppedObservable: Observable<Unit>
        get() = solanaKitStoppedSubject

    val statusInfo: Map<String, Any>?
        get() = networkErrorTracker.mergedStatusInfo(
            solanaKitWrapper?.solanaKit?.statusInfo(),
            BlockchainType.Solana,
            currentAccount?.id,
        )

    private fun handleUpdateNetwork() {
        stopKit()
        solanaKitStoppedSubject.onNext(Unit)
    }

    private suspend fun getHardwarePublicKey(accountId: String): HardwarePublicKey {
        return hardwarePublicKeyStorage.getAllPublicKeys(accountId)
            .firstOrNull { it.blockchainType == BlockchainType.Solana.uid }
            ?: throw UnsupportedException("Hardware card does not have a public key for Solana")
    }

    suspend fun getAddress(account: Account): String = when (val accountType = account.type) {
        is SeedAccountType -> solanaHotAccount(accountType.seed, account.type.isLedgerMnemonic).publicKey.toBase58()
        is AccountType.SolanaAddress -> accountType.address
        is AccountType.HardwareCard,
        is AccountType.HardwareDevice -> {
            val key = getHardwarePublicKey(account.id)
            Base58.encode(key.key.value.hexToByteArray())
        }
        is AccountType.BitcoinAddress,
        is AccountType.EvmAddress,
        is AccountType.EvmPrivateKey,
        is AccountType.HdExtendedKey,
        is AccountType.MayachainAddress,
        is AccountType.MnemonicMonero,
        is AccountType.StellarAddress,
        is AccountType.StellarSecretKey,
        is AccountType.ThorchainAddress,
        is AccountType.TonAddress,
        is AccountType.TronAddress,
        is AccountType.ZCashUfvKey,
        is AccountType.ZCashSaplingKey -> throw UnsupportedAccountException()
    }

    suspend fun getSolanaKitWrapper(account: Account): SolanaKitWrapper = mutex.withLock {
        if (this.solanaKitWrapper != null && currentAccount != account) {
            stopKit()
            solanaKitWrapper = null
        }

        this.solanaKitWrapper?.let { existingWrapper ->
            useCount++
            return@withLock existingWrapper
        }

        val newWrapper = when (val accountType = account.type) {
            is SeedAccountType -> {
                createKitInstance(accountType, account)
            }
            is AccountType.SolanaAddress -> {
                createKitInstance(accountType, account)
            }
            is AccountType.HardwareCard -> {
                createKitInstance(account.id)
            }
            is AccountType.HardwareDevice -> {
                createDeviceKitInstance(account, accountType)
            }
            else -> throw UnsupportedAccountException()
        }

        this.solanaKitWrapper = newWrapper
        startKit(account)
        subscribeToEvents(account)
        useCount = 1
        currentAccount = account

        return@withLock newWrapper
    }

    private suspend fun createKitInstance(
        accountType: SeedAccountType,
        account: Account
    ): SolanaKitWrapper {
        val hotAccount = solanaHotAccount(accountType.seed, account.type.isLedgerMnemonic)
        return SolanaKitWrapper(createKit(hotAccount.publicKey.toBase58(), account.id), Signer(hotAccount))
    }

    // Ledger Live derives m/44'/501'/0'; the kit's own Signer derives m/44'/501'/0'/0'.
    private fun solanaHotAccount(seed: ByteArray, isLedger: Boolean): HotAccount {
        val derivableType = if (isLedger) DerivableType.BIP44 else DerivableType.BIP44CHANGE
        val privateKey = SolanaBip44().getPrivateKeyFromSeed(seed, derivableType)
        return HotAccount(TweetNaclFast.Signature.keyPair_fromSeed(privateKey).secretKey)
    }

    private suspend fun createKitInstance(
        accountType: AccountType.SolanaAddress,
        account: Account
    ): SolanaKitWrapper {
        val address = accountType.address
        return SolanaKitWrapper(createKit(address, account.id), null)
    }

    private suspend fun createKitInstance(
        accountId: String
    ): SolanaKitWrapper {
        val hardwarePublicKey = getHardwarePublicKey(accountId)
        val account = hardwareSigners.cardAccount(
            publicKey = PublicKey(hardwarePublicKey.key.value.hexToByteArray()),
            hardwarePublicKey = hardwarePublicKey
        )
        return createHardwareKitInstance(accountId, hardwarePublicKey, account)
    }

    private suspend fun createDeviceKitInstance(
        account: Account,
        accountType: AccountType.HardwareDevice
    ): SolanaKitWrapper {
        val hardwarePublicKey = getHardwarePublicKey(account.id)
        return createHardwareKitInstance(
            account.id,
            hardwarePublicKey,
            deviceSigners.solana(account, accountType, hardwarePublicKey, online = true),
            deviceSigners.solana(account, accountType, hardwarePublicKey, online = false),
        )
    }

    private suspend fun createHardwareKitInstance(
        accountId: String,
        hardwarePublicKey: HardwarePublicKey,
        account: com.solana.core.Account,
        offlineAccount: com.solana.core.Account = account,
    ): SolanaKitWrapper {
        return SolanaKitWrapper(
            createKit(Base58.encode(hardwarePublicKey.key.value.hexToByteArray()), accountId),
            Signer(account),
            Signer(offlineAccount),
        )
    }

    suspend fun clear(accountId: String) = mutex.withLock {
        if (currentAccount?.id == accountId) {
            stopKit()
        }
        SolanaKit.clear(platformContexts.solana(accountId), accountId, platformContexts.resolverFor(accountId))
        solanaKitDatabaseKeyProvider.remove(accountId)
    }

    suspend fun unlink(account: Account) = mutex.withLock {
        if (account == currentAccount) {
            useCount -= 1

            if (useCount < 1) {
                stopKit()
            }
        }
    }

    suspend fun startForPolling() = mutex.withLock {
        pollingSessionCount.onPollingStartedSuspend {
            val account = currentAccount
            if (account == null || !isNetworkPaused(account)) {
                solanaKitWrapper?.solanaKit?.let { kit ->
                    kit.resume()
                    kit.refresh()
                }
            }
        }
    }

    suspend fun stopForPolling() = mutex.withLock {
        pollingSessionCount.onPollingStoppedSuspend(backgroundManager) {
            solanaKitWrapper?.solanaKit?.pause()
        }
    }

    suspend fun pauseNetwork(account: Account) = mutex.withLock {
        if (account != currentAccount) return@withLock
        val wrapper = solanaKitWrapper ?: return@withLock
        if (!wrapper.networkStarted) return@withLock
        wrapper.solanaKit.stop()
        wrapper.networkStarted = false
    }

    suspend fun resumeNetwork(account: Account) = mutex.withLock {
        if (account != currentAccount) return@withLock
        val wrapper = solanaKitWrapper ?: return@withLock
        if (wrapper.networkStarted) return@withLock
        wrapper.solanaKit.start()
        wrapper.networkStarted = true
    }

    /**
     * Waits for a fresh Syncing → Synced cycle. Drops the current (possibly
     * stale) Synced value, then waits for the next Synced emission that
     * arrives after a Syncing transition.
     *
     * Callers must subscribe (e.g. via `async(CoroutineStart.UNDISPATCHED)`)
     * BEFORE triggering [startForPolling], otherwise the refresh can complete
     * before the observer is active and the wait will hit timeout.
     */
    suspend fun awaitFreshSync(timeoutMs: Long = FRESH_SYNC_TIMEOUT_MS): Boolean {
        val kit = solanaKitWrapper?.solanaKit ?: return false
        return withTimeoutOrNull(timeoutMs) {
            kit.transactionsSyncStateFlow
                .dropWhile { it is SolanaKit.SyncState.Synced }
                .first { it is SolanaKit.SyncState.Synced }
            true
        } ?: false
    }

    private fun stopKit() {
        solanaKitWrapper?.solanaKit?.stop()
        solanaKitWrapper = null
        currentAccount = null
        tokenAccountJob?.cancel()
        backgroundEventListenerJob?.cancel()
        rpcUpdatedJob?.cancel()
    }

    private fun isNetworkPaused(account: Account): Boolean =
        offlineModeManager.isNetworkPaused(account, BlockchainType.Solana)

    private fun startKit(account: Account) {
        solanaKitWrapper?.let { wrapper ->
            tokenAccountJob = coroutineScope.launch {
                if (!isNetworkPaused(account)) {
                    wrapper.solanaKit.start()
                    wrapper.networkStarted = true
                }
                wrapper.solanaKit.fungibleTokenAccountsFlow.collect {
                    walletManager.add(it)
                }
            }
        }
    }

    private suspend fun createKit(address: String, walletId: String): SolanaKit {
        val databaseKey = solanaKitDatabaseKeyProvider.awaitKey(walletId)
        val context = platformContexts.solana(walletId)
        val nameResolver = platformContexts.resolverFor(walletId)
        SolanaKit.migrateDatabase(context, walletId, databaseKey, nameResolver)
        return SolanaKit.getInstance(
            context = context,
            nameResolver = nameResolver,
            addressString = address,
            rpcSource = rpcSourceManager.rpcSource,
            walletId = walletId,
            databaseKey = databaseKey,
            rpcApiKeys = SharedAppConfig.alchemySolanaApiKeys,
            networkErrorListener = { error ->
                networkErrorTracker.record(BlockchainType.Solana, walletId, error.toNetworkErrorInfo())
            }
        )
    }

    private fun subscribeToEvents(account: Account) {
        backgroundEventListenerJob = coroutineScope.launch {
            backgroundManager.stateFlow.collect { state ->
                if (state == BackgroundManagerState.EnterForeground) {
                    if (!isNetworkPaused(account)) {
                        solanaKitWrapper?.solanaKit?.let { kit ->
                            kit.resume()
                            delay(1000)
                            if (!isNetworkPaused(account)) kit.refresh()
                        }
                    }
                } else if (state == BackgroundManagerState.EnterBackground) {
                    if (pollingSessionCount.get() == 0 &&
                        !backgroundKeepAliveManager.isKeepAlive(BlockchainType.Solana)
                    ) {
                        solanaKitWrapper?.solanaKit?.pause()
                    } else {
                        Logger.withTag("TxPoller").d { "SolanaKit staying alive" }
                    }
                }
            }
        }
        rpcUpdatedJob = coroutineScope.launch {
            rpcSourceManager.rpcSourceUpdateObservable.asFlow().collect {
                handleUpdateNetwork()
            }
        }
    }
}

/** [offlineSigner] signs for offline export: it must not reach the network. */
class SolanaKitWrapper(val solanaKit: SolanaKit, val signer: Signer?, val offlineSigner: Signer? = signer) {
    /** True once [SolanaKit.start] has been called and no matching [SolanaKit.stop] followed it. */
    var networkStarted: Boolean = false
}
