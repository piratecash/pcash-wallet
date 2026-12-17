package cash.p.terminal.core.managers

import cash.p.terminal.core.onPollingStarted
import cash.p.terminal.core.onPollingStopped
import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.core.UnsupportedException
import cash.p.terminal.core.adapters.TronAdapter
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.core.utils.TronAddressParser
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.entities.HardwarePublicKey
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.BackgroundManagerState
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tronkit.TronKit
import io.horizontalsystems.tronkit.models.Address
import io.horizontalsystems.tronkit.models.RpcSource
import io.horizontalsystems.tronkit.models.TransactionSource
import io.horizontalsystems.tronkit.network.Network
import io.horizontalsystems.tronkit.transaction.Signer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import co.touchlab.kermit.Logger
import java.util.concurrent.atomic.AtomicInteger

class TronKitManager(
    private val backgroundManager: IBackgroundManager,
    private val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
    private val backgroundKeepAliveManager: BackgroundKeepAliveManager,
    private val networkErrorTracker: NetworkErrorTracker,
    private val hardwareSigners: TronHardwareSigners,
    private val deviceSigners: DeviceSignerFactory,
    private val platformContexts: KitPlatformContexts,
    private val storageNaming: KitStorageNaming,
    private val offlineModeManager: OfflineModeManager,
    private val tronKitDatabaseKeyProvider: TronKitDatabaseKeyProvider,
) {

    private val lifecycleMutex = Mutex()
    private val pollingSessionCount = AtomicInteger(0)
    private val scope = CoroutineScope(Dispatchers.Default)
    private var job: Job? = null
    private val network = Network.Mainnet
    private val _kitStartedFlow = MutableStateFlow(false)
    val kitStartedFlow: StateFlow<Boolean> = _kitStartedFlow

    var tronKitWrapper: TronKitWrapper? = null
        private set(value) {
            field = value

            _kitStartedFlow.update { value != null }
        }

    private var useCount = 0
    var currentAccount: Account? = null
        private set

    val statusInfo: Map<String, Any>?
        get() = networkErrorTracker.mergedStatusInfo(
            tronKitWrapper?.tronKit?.statusInfo(),
            BlockchainType.Tron,
            currentAccount?.id,
        )

    suspend fun getTronKitWrapper(account: Account): TronKitWrapper = lifecycleMutex.withLock {
        if (this.tronKitWrapper != null && currentAccount != account) {
            stop()
        }

        if (this.tronKitWrapper == null) {
            val accountType = account.type
            val databaseKey = tronKitDatabaseKeyProvider.awaitKey(account.id)
            TronKit.migrateDatabase(
                platformContexts.tron(account.id),
                network,
                account.id,
                databaseKey,
                storageNaming.resolverFor(account.id),
            )
            this.tronKitWrapper = when (accountType) {
                is SeedAccountType -> {
                    createKitInstance(accountType, account, databaseKey)
                }

                is AccountType.TronAddress ->
                    createAddressKitInstance(address(account), account, signer = null, databaseKey)

                is AccountType.HardwareCard ->
                    createKitInstance(account, databaseKey)

                is AccountType.HardwareDevice ->
                    createDeviceKitInstance(account, accountType, databaseKey)

                else -> throw UnsupportedAccountException()
            }
            start(account)
            useCount = 0
            currentAccount = account
        }

        useCount++
        requireNotNull(this.tronKitWrapper)
    }

    private fun eventListenerFactory(account: Account): NetworkErrorEventListener.Factory =
        NetworkErrorEventListener.Factory(BlockchainType.Tron, account.id, networkErrorTracker)

    private fun createKitInstance(
        accountType: SeedAccountType,
        account: Account,
        databaseKey: ByteArray,
    ): TronKitWrapper {
        val seed = accountType.seed
        val signer = Signer.getInstance(seed, network)

        val kit = TronKit.getInstance(
            application = platformContexts.tron(account.id),
            nameResolver = storageNaming.resolverFor(account.id),
            walletId = account.id,
            seed = seed,
            network = network,
            rpcSource = rpcSource,
            transactionSource = TransactionSource.tronGrid(network, SharedAppConfig.trongridApiKeys),
            databaseKey = databaseKey,
            eventListenerFactory = eventListenerFactory(account)
        )

        return TronKitWrapper(kit, signer)
    }

    /** Tron address of [account] from its keys or stored hardware key, without building a kit. */
    suspend fun address(account: Account): Address = when (val type = account.type) {
        is SeedAccountType -> TronKit.getAddress(type.seed, network)
        is AccountType.TronAddress -> Address.fromBase58(type.address)
        is AccountType.HardwareCard -> cardAddress(hardwareKey(account)).address
        is AccountType.HardwareDevice -> deviceAddress(hardwareKey(account))
        else -> throw UnsupportedAccountException()
    }

    private suspend fun createKitInstance(
        account: Account,
        databaseKey: ByteArray,
    ): TronKitWrapper {
        val hardwarePublicKey = hardwareKey(account)
        val addressAndPublicKey = cardAddress(hardwarePublicKey)
        val signer = hardwareSigners.cardSigner(
            hardwarePublicKey = hardwarePublicKey,
            expectedPublicKeyBytes = addressAndPublicKey.publicKey
        )
        return createAddressKitInstance(addressAndPublicKey.address, account, signer, databaseKey)
    }

    private suspend fun createDeviceKitInstance(
        account: Account,
        accountType: AccountType.HardwareDevice,
        databaseKey: ByteArray,
    ): TronKitWrapper {
        val key = hardwareKey(account)
        val signer = deviceSigners.tron(account, accountType, key)
        return createAddressKitInstance(deviceAddress(key), account, signer, databaseKey)
    }

    private fun cardAddress(key: HardwarePublicKey) = TronAddressParser.parseXpubToTronAddress(key.key.value)

    private fun deviceAddress(key: HardwarePublicKey) = Address.fromBase58(key.key.value)

    private suspend fun hardwareKey(account: Account) =
        hardwarePublicKeyStorage.getKeyByBlockchain(account.id, BlockchainType.Tron)
            ?: throw UnsupportedException("Hardware wallet does not have a key for Tron")

    private fun createAddressKitInstance(
        address: Address,
        account: Account,
        signer: Signer?,
        databaseKey: ByteArray,
    ): TronKitWrapper {
        val kit = TronKit.getInstance(
            application = platformContexts.tron(account.id),
            nameResolver = storageNaming.resolverFor(account.id),
            address = address,
            network = network,
            rpcSource = rpcSource,
            transactionSource = TransactionSource.tronGrid(network, SharedAppConfig.trongridApiKeys),
            walletId = account.id,
            databaseKey = databaseKey,
            eventListenerFactory = eventListenerFactory(account)
        )

        return TronKitWrapper(kit, signer)
    }

    suspend fun clear(accountId: String) = lifecycleMutex.withLock {
        if (currentAccount?.id == accountId) {
            stop()
        }
        TronAdapter.clear(platformContexts.tron(accountId), accountId, storageNaming.resolverFor(accountId))
        tronKitDatabaseKeyProvider.remove(accountId)
    }

    suspend fun unlink(account: Account) = lifecycleMutex.withLock {
        if (account == currentAccount) {
            useCount -= 1

            if (useCount < 1) {
                stop()
            }
        }
    }

    suspend fun startForPolling() = lifecycleMutex.withLock {
        pollingSessionCount.onPollingStarted {
            val account = currentAccount
            if (account == null || !isNetworkPaused(account)) {
                tronKitWrapper?.tronKit?.let { kit ->
                    kit.resume()
                    kit.refresh()
                }
            }
        }
    }

    suspend fun stopForPolling() = lifecycleMutex.withLock {
        pollingSessionCount.onPollingStopped(backgroundManager) {
            if (!backgroundKeepAliveManager.isKeepAlive(BlockchainType.Tron)) {
                tronKitWrapper?.tronKit?.pause()
            }
        }
    }

    suspend fun pauseNetwork(account: Account) = lifecycleMutex.withLock {
        if (account != currentAccount) return@withLock
        val wrapper = tronKitWrapper ?: return@withLock
        if (!wrapper.networkStarted) return@withLock
        wrapper.tronKit.stop()
        wrapper.networkStarted = false
    }

    suspend fun resumeNetwork(account: Account) = lifecycleMutex.withLock {
        if (account != currentAccount) return@withLock
        val wrapper = tronKitWrapper ?: return@withLock
        if (wrapper.networkStarted) return@withLock
        wrapper.tronKit.start()
        wrapper.networkStarted = true
    }

    private fun stop() {
        tronKitWrapper?.tronKit?.stop()
        job?.cancel()
        tronKitWrapper = null
        currentAccount = null
    }

    private fun isNetworkPaused(account: Account): Boolean =
        offlineModeManager.isNetworkPaused(account, BlockchainType.Tron)

    private fun start(account: Account) {
        if (!isNetworkPaused(account)) {
            tronKitWrapper?.let { wrapper ->
                wrapper.tronKit.start()
                wrapper.tronKit.refresh()
                wrapper.networkStarted = true
            }
        }
        job = scope.launch {
            backgroundManager.stateFlow.collect { state ->
                if (state == BackgroundManagerState.EnterForeground) {
                    if (!isNetworkPaused(account)) {
                        tronKitWrapper?.tronKit?.let { kit ->
                            kit.resume()
                            launch {
                                delay(1000)
                                if (!isNetworkPaused(account)) kit.refresh()
                            }
                        }
                    }
                } else if (state == BackgroundManagerState.EnterBackground) {
                    if (pollingSessionCount.get() == 0 && !backgroundKeepAliveManager.isKeepAlive(
                            BlockchainType.Tron
                        )
                    ) {
                        tronKitWrapper?.tronKit?.pause()
                    } else {
                        Logger.withTag("TxPoller").d { "TronKit staying alive" }
                    }
                }
            }
        }
    }

    companion object {
        /** TronGrid first with our keys; PublicNode takes over when TronGrid fails. History stays on TronGrid. */
        val rpcSource: RpcSource by lazy {
            RpcSource(
                listOf(
                    RpcSource.Endpoint(Network.Mainnet.tronGridUrl, SharedAppConfig.trongridApiKeys),
                    RpcSource.Endpoint(PUBLIC_NODE_URL),
                )
            )
        }

        private const val PUBLIC_NODE_URL = "https://tron-rpc.publicnode.com/"
    }
}

class TronKitWrapper(val tronKit: TronKit, val signer: Signer?) {
    /** True once [TronKit.start] has been called and no matching [TronKit.stop] followed it. */
    var networkStarted: Boolean = false
}
