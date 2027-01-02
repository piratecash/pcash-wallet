package cash.p.terminal.core.factories

import androidx.annotation.VisibleForTesting
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.logger.AppLogger
import cash.p.terminal.core.AppearanceSettingsStore
import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.ISendEthereumAdapter
import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.core.UnsupportedException
import cash.p.terminal.core.adapters.BitcoinAdapter
import cash.p.terminal.core.adapters.BeamAdapter
import cash.p.terminal.core.adapters.BitcoinCashAdapter
import cash.p.terminal.core.adapters.CosantaAdapter
import cash.p.terminal.core.adapters.DashAdapter
import cash.p.terminal.core.adapters.DogecoinAdapter
import cash.p.terminal.core.adapters.ECashAdapter
import cash.p.terminal.core.adapters.Eip20Adapter
import cash.p.terminal.core.adapters.EvmAdapter
import cash.p.terminal.core.adapters.EvmTransactionsAdapter
import cash.p.terminal.core.adapters.JettonAdapter
import cash.p.terminal.core.adapters.LitecoinAdapter
import cash.p.terminal.core.adapters.MoneroAdapter
import cash.p.terminal.core.adapters.MoneroTransactionsAdapter
import cash.p.terminal.core.adapters.PirateCashAdapter
import cash.p.terminal.core.adapters.SolanaAdapter
import cash.p.terminal.core.adapters.SolanaTransactionConverter
import cash.p.terminal.core.adapters.SolanaTransactionsAdapter
import cash.p.terminal.core.adapters.SplAdapter
import cash.p.terminal.core.adapters.TonAdapter
import cash.p.terminal.core.adapters.TonTransactionConverter
import cash.p.terminal.core.adapters.TonTransactionsAdapter
import cash.p.terminal.core.adapters.Trc20Adapter
import cash.p.terminal.core.adapters.TronAdapter
import cash.p.terminal.core.adapters.TronTransactionConverter
import cash.p.terminal.core.adapters.TronTransactionsAdapter
import cash.p.terminal.core.adapters.stellar.StellarAdapter
import cash.p.terminal.core.adapters.stellar.StellarAssetAdapter
import cash.p.terminal.core.adapters.stellar.StellarTransactionsAdapter
import cash.p.terminal.core.adapters.thorchain.ThorchainAdapter
import cash.p.terminal.core.adapters.thorchain.ThorchainTransactionsAdapter
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.adapters.zcash.ZcashHardwareSigners
import cash.p.terminal.core.adapters.zcash.ZcashSpendingKeySigner
import cash.p.terminal.core.adapters.zcash.ZcashTransactionSigner
import cash.p.terminal.core.adapters.zcash.zcashKey
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.providers.BitcoinCashFeeRateProvider
import cash.p.terminal.core.providers.BitcoinFeeRateProvider
import cash.p.terminal.core.providers.CosantaFeeRateProvider
import cash.p.terminal.core.providers.DashFeeRateProvider
import cash.p.terminal.core.providers.DogecoinFeeRateProvider
import cash.p.terminal.core.providers.ECashFeeRateProvider
import cash.p.terminal.core.providers.FeeRateProvider
import cash.p.terminal.core.providers.LitecoinFeeRateProvider
import cash.p.terminal.core.providers.PirateCashFeeRateProvider
import cash.p.terminal.core.managers.BtcBlockchainManager
import cash.p.terminal.core.managers.BeamLifecycleCoordinator
import cash.p.terminal.core.managers.BeamSendCoordinator
import cash.p.terminal.core.managers.BeamSessionOwner
import cash.p.terminal.core.managers.BitcoinKitDatabaseManager
import cash.p.terminal.core.managers.DeviceSignerFactory
import cash.p.terminal.core.managers.BitcoinKitEnvironment
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.EvmLabelManager
import cash.p.terminal.core.managers.EvmSyncSourceManager
import cash.p.terminal.core.managers.LitecoinKitKey
import cash.p.terminal.core.managers.LitecoinKitPool
import cash.p.terminal.core.managers.MoneroKitManager
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.RestoreSettings
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.SolanaKitManager
import cash.p.terminal.core.managers.StackingManager
import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.core.managers.ThorchainKitManagers
import cash.p.terminal.core.managers.TonKitManager
import cash.p.terminal.core.managers.TronKitManager
import cash.p.terminal.modules.blockchainstatus.logTag
import cash.p.terminal.data.repository.EvmTransactionRepository
import cash.p.terminal.network.pirate.domain.repository.MasterNodesRepository
import cash.p.terminal.premium.domain.usecase.GetBnbAddressUseCase
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.terminal.wallet.entities.TonAsset
import cash.p.terminal.wallet.entities.tokenQuery
import cash.p.terminal.wallet.entities.tonAsset
import cash.p.terminal.wallet.tonWalletVersion
import cash.p.terminal.wallet.isStakingWallet
import cash.p.terminal.wallet.litecoinMwebAccountIds
import cash.p.terminal.wallet.policy.PlatformChainSupport
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.core.TonKit
import org.koin.core.parameter.parametersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AdapterFactory(
    private val btcBlockchainManager: BtcBlockchainManager,
    private val evmBlockchainManager: EvmBlockchainManager,
    private val evmSyncSourceManager: EvmSyncSourceManager,
    private val solanaKitManager: SolanaKitManager,
    private val tronKitManager: TronKitManager,
    private val tonKitManager: TonKitManager,
    private val stellarKitManager: StellarKitManager,
    private val thorchainKitManagers: ThorchainKitManagers,
    private val moneroKitManager: MoneroKitManager,
    private val backgroundManager: IBackgroundManager,
    private val restoreSettingsManager: RestoreSettingsManager,
    private val coinManager: ICoinManager,
    private val evmLabelManager: EvmLabelManager,
    private val appearanceSettingsStore: AppearanceSettingsStore,
    private val masterNodesRepository: MasterNodesRepository,
    private val getBnbAddressUseCase: GetBnbAddressUseCase,
    private val feeRateProvider: FeeRateProvider,
    private val dispatcherProvider: DispatcherProvider,
    private val walletManager: IWalletManager,
    private val platformChainSupport: PlatformChainSupport,
    private val zcashHardwareSigners: ZcashHardwareSigners,
    private val stackingManager: StackingManager,
) {
    private val logger = AppLogger("adapter-factory")
    private val kermit = Logger.withTag("AdapterFactory")
    private val bitcoinKitDatabaseManager by lazy { getKoinInstance<BitcoinKitDatabaseManager>() }
    private val litecoinKitPool by lazy { getKoinInstance<LitecoinKitPool>() }
    private val beamSessionOwner by lazy { getKoinInstance<BeamSessionOwner>() }
    private val offlineModeManager by lazy { getKoinInstance<OfflineModeManager>() }
    private val beamMutex = Mutex()
    private var beamAdapter: Pair<Wallet, BeamAdapter>? = null

    private suspend fun getBeamAdapter(wallet: Wallet): BeamAdapter? {
        if (wallet.account.type !is AccountType.Mnemonic) return null
        return beamMutex.withLock {
            beamAdapter?.second?.let { withContext(NonCancellable) { it.close() } }
            beamAdapter = null
            try {
                val session = beamSessionOwner.acquire(wallet.account)
                currentCoroutineContext().ensureActive()
                BeamAdapter(
                    beamSessionOwner, session, dispatcherProvider, wallet,
                    getKoinInstance<BeamLifecycleCoordinator>(), getKoinInstance<BeamSendCoordinator>(),
                ).also {
                    beamAdapter = wallet to it
                }
            } catch (error: Throwable) {
                withContext(NonCancellable) { beamSessionOwner.close() }
                throw error
            }
        }
    }

    private suspend fun bitcoinKitEnvironment(wallet: Wallet): BitcoinKitEnvironment =
        bitcoinKitDatabaseManager.prepare(wallet.account.id)

    /** The public BIP84 and MWEB adapters of one account resolve to one key and so share one kit. */
    private suspend fun createLitecoinAdapter(
        wallet: Wallet,
        mode: LitecoinAdapter.Mode,
        restoreSettings: RestoreSettings?,
    ): LitecoinAdapter {
        val syncMode = btcBlockchainManager.syncMode(BlockchainType.Litecoin, wallet.account.origin)
        val environment = bitcoinKitEnvironment(wallet)
        val key = LitecoinKitKey(
            accountId = wallet.account.id,
            syncModeClass = syncMode::class,
            purpose = mode.purpose,
            mwebEnabled = mode == LitecoinAdapter.Mode.Mweb || restoreSettings != null,
        )
        val kit = litecoinKitPool.acquire(key) {
            LitecoinAdapter.createKit(wallet, syncMode, mode, environment, dispatcherProvider, restoreSettings)
        }
        return LitecoinAdapter(
            kit = kit,
            syncMode = syncMode,
            backgroundManager = backgroundManager,
            wallet = wallet,
            mode = mode,
            kitPool = litecoinKitPool,
            dispatcherProvider = dispatcherProvider,
            feeRateProvider = LitecoinFeeRateProvider(feeRateProvider)
        )
    }

    private fun createZcashAdapter(wallet: Wallet, addressSpecTyped: AddressSpecType?) =
        ZcashAdapter(
            wallet = wallet,
            addressSpecTyped = addressSpecTyped,
            backgroundManager = backgroundManager,
            singleUseAddressManager = getKoinInstance { parametersOf(wallet.account.id) },
            sessionManager = getKoinInstance(),
            ironwoodMigrations = getKoinInstance(),
            addressDeriver = getKoinInstance(),
            signer = buildZcashSigner(wallet, zcashHardwareSigners),
            dispatcherProvider = dispatcherProvider,
        )

    private suspend fun getEvmAdapter(wallet: Wallet): IAdapter? {
        val blockchainType = evmBlockchainManager.getBlockchain(wallet.token)?.type ?: return null

        val evmTransactionRepository = getKoinInstance<EvmTransactionRepository>()
        evmTransactionRepository.setup(
            account = wallet.account,
            blockchainType = blockchainType
        )

        return EvmAdapter(evmTransactionRepository, coinManager, dispatcherProvider)
    }

    private suspend fun getEip20Adapter(wallet: Wallet, address: String): IAdapter? {
        val blockchainType = evmBlockchainManager.getBlockchain(wallet.token)?.type ?: return null
        val baseToken = evmBlockchainManager.getBaseToken(blockchainType) ?: return null

        val evmTransactionRepository = getKoinInstance<EvmTransactionRepository>()
        evmTransactionRepository.setup(
            account = wallet.account,
            blockchainType = blockchainType
        )
        val eip20Kit = try {
            evmTransactionRepository.buildErc20Kit(address)
        } catch (error: Throwable) {
            // No adapter will exist to unlink the EVM kit that setup() just linked.
            withContext(NonCancellable) { evmTransactionRepository.release() }
            throw error
        }

        return Eip20Adapter(
            eip20Kit = eip20Kit,
            evmTransactionRepository = evmTransactionRepository,
            contractAddress = address,
            baseToken = baseToken,
            coinManager = coinManager,
            wallet = wallet,
            evmLabelManager = evmLabelManager,
            stackingManager = stackingManager,
        )
    }

    private suspend fun getSplAdapter(wallet: Wallet, address: String): IAdapter? {
        val solanaKitWrapper = solanaKitManager.getSolanaKitWrapper(wallet.account)
        try {
            solanaKitWrapper.solanaKit.addTokenAccount(address, wallet.decimal)
        } catch (e: Throwable) {
            // No adapter will own the reference taken above, so nothing else would release it.
            withContext(NonCancellable) { solanaKitManager.unlink(wallet.account) }
            throw e
        }

        return SplAdapter(solanaKitWrapper, wallet, address)
    }

    private suspend fun getTrc20Adapter(wallet: Wallet, address: String): IAdapter? {
        val tronKitWrapper = tronKitManager.getTronKitWrapper(wallet.account)

        val baseToken =
            coinManager.getToken(TokenQuery(BlockchainType.Tron, TokenType.Native)) ?: return null
        return Trc20Adapter(tronKitWrapper, address, wallet, baseToken)
    }

    private suspend fun getTonAdapter(wallet: Wallet): IAdapter {
        val tonAsset = requireNotNull(wallet.token.tonAsset)
        val tonKitWrapper = tonKitManager.getTonKitWrapper(
            account = wallet.account,
            version = tonAsset.version,
            blockchainType = wallet.token.blockchainType,
        )

        return when (tonAsset) {
            is TonAsset.Native -> TonAdapter(tonKitWrapper)
            is TonAsset.Jetton -> JettonAdapter(
                coinManager = coinManager,
                tonKitWrapper = tonKitWrapper,
                addressStr = tonAsset.masterAddress,
                wallet = wallet
            )
        }
    }

    private suspend fun getStellarAssetAdapter(wallet: Wallet, code: String, issuer: String): IAdapter {
        val stellarKitWrapper = stellarKitManager.getStellarKitWrapper(wallet.account)

        return StellarAssetAdapter(stellarKitWrapper, code, issuer)
    }

    private suspend fun getThorchainAdapter(wallet: Wallet): IAdapter {
        val thorchainKitWrapper = thorchainKitManagers.forType(wallet.token.blockchainType)
            .getThorchainKitWrapper(wallet.account)

        return ThorchainAdapter(thorchainKitWrapper, wallet, dispatcherProvider)
    }

    private suspend fun getMoneroAdapter(wallet: Wallet): IAdapter {
        val moneroKitWrapper = moneroKitManager.getMoneroKitWrapper(wallet.account)

        return MoneroAdapter(moneroKitWrapper)
    }

    suspend fun getAdapterOrNull(
        wallet: Wallet,
        activeLitecoinMwebAccounts: Set<String>? = null,
    ): IAdapter? {
        if (!platformChainSupport.isSupported(wallet)) return null
        return try {
            getAdapter(wallet, activeLitecoinMwebAccounts)?.also {
                storeBnbAddresses(it, wallet)
            }
        } catch (e: CancellationException) {
            if (wallet.token.blockchainType == BlockchainType.Beam) throw e
            logAdapterCreationFailure(wallet, e)
        } catch (e: Throwable) {
            if (wallet.token.blockchainType == BlockchainType.Beam) {
                // SDK failures can include private wallet data; do not forward their text or causes.
                kermit.e { "Failed to create BEAM adapter" }
                null
            } else {
                logAdapterCreationFailure(wallet, e)
            }
        }
    }

    private fun logAdapterCreationFailure(wallet: Wallet, e: Throwable): Nothing? {
        val message = "Failed to create adapter for ${wallet.coin.code} (${wallet.token.type})"
        // Scope the log to the wallet's blockchain so the failure shows up in that blockchain's
        // APP LOG on the status screen (it filters by BlockchainType.logTag via a LIKE match),
        // not only under the generic "adapter-factory" tag.
        logger.getScoped(wallet.token.blockchainType.logTag).warning(message, e)
        kermit.e(e) { message }
        return null
    }

    /***
     * Store bnb addresses for hardware wallets only
     * to detect premium by addresses
     */
    private suspend fun storeBnbAddresses(adapter: IAdapter, wallet: Wallet) {
        if (!wallet.account.isHardwareWalletAccount || !wallet.isStakingWallet()) return

        (adapter as? IReceiveAdapter)?.receiveAddress?.let {
            getBnbAddressUseCase.saveAddress(it, wallet.account.id)
        }
    }

    private suspend fun getAdapter(
        wallet: Wallet,
        activeLitecoinMwebAccounts: Set<String>?,
    ) =
        when (val tokenType = wallet.token.type) {
            is TokenType.Derived -> {
                when (wallet.token.blockchainType) {
                    BlockchainType.Bitcoin -> {
                        val syncMode = btcBlockchainManager.syncMode(
                            BlockchainType.Bitcoin,
                            wallet.account.origin
                        )
                        BitcoinAdapter(
                            wallet = wallet,
                            syncMode = syncMode,
                            backgroundManager = backgroundManager,
                            derivation = tokenType.derivation,
                            environment = bitcoinKitEnvironment(wallet),
                            dispatcherProvider = dispatcherProvider,
                            feeRateProvider = BitcoinFeeRateProvider(feeRateProvider)
                        )
                    }

                    BlockchainType.Litecoin -> {
                        val mwebRestoreSettings = restoreSettingsManager.settings(
                            wallet.account,
                            BlockchainType.Litecoin
                        ).takeIf { litecoinMwebActive(wallet, activeLitecoinMwebAccounts) }
                        createLitecoinAdapter(
                            wallet = wallet,
                            mode = LitecoinAdapter.Mode.Public(tokenType.derivation),
                            restoreSettings = mwebRestoreSettings,
                        )
                    }

                    else -> null
                }
            }

            is TokenType.AddressTyped -> {
                if (wallet.token.blockchainType == BlockchainType.BitcoinCash) {
                    val syncMode = btcBlockchainManager.syncMode(
                        BlockchainType.BitcoinCash,
                        wallet.account.origin
                    )
                    BitcoinCashAdapter(
                        wallet = wallet,
                        syncMode = syncMode,
                        backgroundManager = backgroundManager,
                        addressType = tokenType.type,
                        environment = bitcoinKitEnvironment(wallet),
                        feeRateProvider = BitcoinCashFeeRateProvider(feeRateProvider)
                    )
                } else null
            }

            is TokenType.AddressSpecTyped -> {
                when (wallet.token.blockchainType) {
                    BlockchainType.Zcash -> createZcashAdapter(wallet, tokenType.type)

                    else -> null
                }
            }

            TokenType.Mweb -> {
                if (wallet.token.blockchainType != BlockchainType.Litecoin) {
                    null
                } else {
                    createLitecoinAdapter(
                        wallet = wallet,
                        mode = LitecoinAdapter.Mode.Mweb,
                        restoreSettings = restoreSettingsManager.settings(
                            wallet.account,
                            wallet.token.blockchainType
                        ),
                    )
                }
            }

            TokenType.Native -> when (wallet.token.blockchainType) {
                BlockchainType.Beam -> getBeamAdapter(wallet)
                BlockchainType.ECash -> {
                    val syncMode =
                        btcBlockchainManager.syncMode(BlockchainType.ECash, wallet.account.origin)
                    ECashAdapter(
                        wallet = wallet,
                        syncMode = syncMode,
                        backgroundManager = backgroundManager,
                        environment = bitcoinKitEnvironment(wallet),
                        feeRateProvider = ECashFeeRateProvider(),
                    )
                }

                BlockchainType.Dash -> {
                    val syncMode =
                        btcBlockchainManager.syncMode(BlockchainType.Dash, wallet.account.origin)
                    DashAdapter(
                        wallet = wallet,
                        syncMode = syncMode,
                        backgroundManager = backgroundManager,
                        customPeers = appearanceSettingsStore.customDashPeers,
                        masterNodesRepository = masterNodesRepository,
                        environment = bitcoinKitEnvironment(wallet),
                        feeRateProvider = DashFeeRateProvider(feeRateProvider)
                    )
                }

                BlockchainType.Cosanta -> {
                    val syncMode =
                        btcBlockchainManager.syncMode(BlockchainType.Cosanta, wallet.account.origin)
                    CosantaAdapter(
                        wallet = wallet,
                        syncMode = syncMode,
                        backgroundManager = backgroundManager,
                        environment = bitcoinKitEnvironment(wallet),
                        feeRateProvider = CosantaFeeRateProvider(feeRateProvider)
                    )
                }

                BlockchainType.PirateCash -> {
                    val syncMode =
                        btcBlockchainManager.syncMode(
                            BlockchainType.PirateCash,
                            wallet.account.origin
                        )
                    PirateCashAdapter(
                        wallet = wallet,
                        syncMode = syncMode,
                        backgroundManager = backgroundManager,
                        environment = bitcoinKitEnvironment(wallet),
                        feeRateProvider = PirateCashFeeRateProvider(feeRateProvider)
                    )
                }

                BlockchainType.Dogecoin -> {
                    val syncMode = btcBlockchainManager.syncMode(
                        BlockchainType.Dogecoin,
                        wallet.account.origin
                    )
                    DogecoinAdapter(
                        wallet = wallet,
                        syncMode = syncMode,
                        backgroundManager = backgroundManager,
                        environment = bitcoinKitEnvironment(wallet),
                        feeRateProvider = DogecoinFeeRateProvider(feeRateProvider)
                    )
                }

                BlockchainType.Zcash -> createZcashAdapter(wallet, addressSpecTyped = null)

                BlockchainType.Ethereum,
                BlockchainType.BinanceSmartChain,
                BlockchainType.Polygon,
                BlockchainType.Avalanche,
                BlockchainType.Optimism,
                BlockchainType.Base,
                BlockchainType.ZkSync,
                BlockchainType.RobinhoodChain,
                BlockchainType.Gnosis,
                BlockchainType.Fantom,
                BlockchainType.ArbitrumOne -> {
                    getEvmAdapter(wallet)
                }

                BlockchainType.Solana -> {
                    val solanaKitWrapper = solanaKitManager.getSolanaKitWrapper(wallet.account)
                    SolanaAdapter(solanaKitWrapper)
                }

                BlockchainType.Tron -> {
                    TronAdapter(tronKitManager.getTronKitWrapper(wallet.account))
                }

                BlockchainType.Ton -> getTonAdapter(wallet)

                BlockchainType.Stellar -> {
                    StellarAdapter(stellarKitManager.getStellarKitWrapper(wallet.account))
                }

                BlockchainType.Monero -> {
                    getMoneroAdapter(wallet)
                }

                BlockchainType.Thorchain,
                BlockchainType.Mayachain -> getThorchainAdapter(wallet)

                else -> null
            }

            is TokenType.Eip20 -> {
                if (wallet.token.blockchainType == BlockchainType.Tron) {
                    getTrc20Adapter(wallet, tokenType.address)
                } else {
                    getEip20Adapter(wallet, tokenType.address)
                }
            }

            is TokenType.Spl -> getSplAdapter(wallet, tokenType.address)
            TokenType.TonW5Native,
            is TokenType.Jetton,
            is TokenType.TonW5Jetton -> getTonAdapter(wallet)
            is TokenType.Asset -> getStellarAssetAdapter(wallet, tokenType.code, tokenType.issuer)
            is TokenType.Trc10 -> null
            is TokenType.ThorchainAsset -> getThorchainAdapter(wallet)
            is TokenType.Unsupported -> null
        }

    suspend fun evmTransactionsAdapter(
        source: TransactionSource,
        blockchainType: BlockchainType
    ): ITransactionsAdapter? {
        val evmTransactionRepository = getKoinInstance<EvmTransactionRepository>()
        val evmKitWrapper = evmTransactionRepository.setup(
            account = source.account,
            blockchainType = blockchainType
        )
        val baseCoin = evmBlockchainManager.getBaseToken(blockchainType) ?: return null
        val syncSource = evmSyncSourceManager.getSyncSource(blockchainType)

        return EvmTransactionsAdapter(
            evmKitWrapper = evmKitWrapper,
            evmTransactionRepository = evmTransactionRepository,
            baseToken = baseCoin,
            coinManager = coinManager,
            source = source,
            evmTransactionSource = syncSource.transactionSource,
            evmLabelManager = evmLabelManager
        )
    }

    private fun litecoinMwebActive(
        wallet: Wallet,
        activeLitecoinMwebAccounts: Set<String>?,
    ): Boolean {
        if (wallet.account.type !is SeedAccountType) return false

        val activeAccountIds = activeLitecoinMwebAccounts ?: walletManager.activeWallets.litecoinMwebAccountIds()
        return wallet.account.id in activeAccountIds
    }

    suspend fun solanaTransactionsAdapter(source: TransactionSource): ITransactionsAdapter? {
        val solanaKitWrapper = solanaKitManager.getSolanaKitWrapper(source.account)
        val baseToken =
            coinManager.getToken(TokenQuery(BlockchainType.Solana, TokenType.Native)) ?: return null
        val solanaTransactionConverter =
            SolanaTransactionConverter(
                coinManager = coinManager,
                source = source,
                baseToken = baseToken,
                solanaKitWrapper = solanaKitWrapper
            )

        return SolanaTransactionsAdapter(solanaKitWrapper, solanaTransactionConverter)
    }

    suspend fun tronTransactionsAdapter(source: TransactionSource): ITransactionsAdapter? {
        val tronKitWrapper = tronKitManager.getTronKitWrapper(source.account)
        val baseToken =
            coinManager.getToken(TokenQuery(BlockchainType.Tron, TokenType.Native)) ?: return null
        val tronTransactionConverter = TronTransactionConverter(
            coinManager,
            tronKitWrapper,
            source,
            baseToken,
            evmLabelManager
        )

        return TronTransactionsAdapter(tronKitWrapper, tronTransactionConverter, dispatcherProvider)
    }

    suspend fun tonTransactionsAdapter(source: TransactionSource): ITransactionsAdapter? {
        val tonKitWrapper = tonKitManager.getTonKitWrapper(
            account = source.account,
            version = source.requireTonWalletVersion(),
            blockchainType = source.blockchain.type,
        )
        val tonTransactionConverter = tonTransactionConverter(tonKitWrapper.tonKit, source) ?: return null

        return TonTransactionsAdapter(tonKitWrapper, tonTransactionConverter)
    }

    suspend fun stellarTransactionsAdapter(source: TransactionSource): ITransactionsAdapter? {
        val stellarKitWrapper = stellarKitManager.getStellarKitWrapper(source.account)

        val tokenQuery = TokenQuery(BlockchainType.Stellar, TokenType.Native)
        val baseToken = coinManager.getToken(tokenQuery) ?: return null

        val transactionConverter = StellarTransactionConverter(
            source,
            stellarKitWrapper.stellarKit.receiveAddress,
            coinManager,
            baseToken
        )

        return StellarTransactionsAdapter(stellarKitWrapper, transactionConverter)
    }

    suspend fun thorchainTransactionsAdapter(source: TransactionSource): ITransactionsAdapter? {
        val blockchainType = source.blockchain.type
        val thorchainKitWrapper = thorchainKitManagers.forType(blockchainType)
            .getThorchainKitWrapper(source.account)
        val baseToken = coinManager.getToken(TokenQuery(blockchainType, TokenType.Native)) ?: return null
        val thorchainKit = thorchainKitWrapper.thorchainKit

        val transactionConverter = ThorchainTransactionConverter(
            coinManager = coinManager,
            source = source,
            userAddress = thorchainKit.receiveAddress,
            baseToken = baseToken,
            network = thorchainKit.network,
        )

        return ThorchainTransactionsAdapter(thorchainKitWrapper, transactionConverter)
    }

    suspend fun moneroTransactionsAdapter(source: TransactionSource): ITransactionsAdapter? {
        val nativeToken = coinManager.getToken(TokenQuery(BlockchainType.Monero, TokenType.Native)) ?: return null
        val moneroKitWrapper = moneroKitManager.getMoneroKitWrapper(source.account)
        return MoneroTransactionsAdapter(moneroKitWrapper, source, offlineModeManager, nativeToken)
    }

    fun tonTransactionConverter(
        tonKit: TonKit,
        source: TransactionSource,
    ): TonTransactionConverter? {
        val version = source.requireTonWalletVersion()
        val baseToken = coinManager.getToken(TonAsset.Native(version).tokenQuery) ?: return null
        return TonTransactionConverter(
            tonKit,
            coinManager,
            source,
            baseToken,
            version,
        )
    }

    suspend fun unlinkAdapter(wallet: Wallet, adapter: IAdapter) {
        when (wallet.token.blockchainType) {
            BlockchainType.Beam -> unlinkBeamAdapter(wallet, adapter)
            // Membership in the canonical list, not a hand-copied one: a chain added there must not
            // stay linked here, keeping its kit syncing after the user disabled it.
            in EvmBlockchainManager.blockchainTypes ->
                (adapter as? ISendEthereumAdapter)?.evmTransactionRepository?.release()

            else -> unlinkAdapter(wallet.transactionSource)
        }
    }

    suspend fun unlinkAdapter(source: TransactionSource, adapter: ITransactionsAdapter) {
        if (source.blockchain.type in EvmBlockchainManager.blockchainTypes) {
            (adapter as? EvmTransactionsAdapter)?.release()
        } else {
            unlinkAdapter(source)
        }
    }

    private suspend fun unlinkBeamAdapter(wallet: Wallet, expected: IAdapter) {
        withContext(NonCancellable) {
            beamMutex.withLock {
                val linked = beamAdapter ?: return@withLock
                if (linked.first != wallet || linked.second !== expected) return@withLock
                linked.second.close()
                beamAdapter = null
            }
        }
    }

    suspend fun unlinkAdapter(transactionSource: TransactionSource) {
        val account = transactionSource.account
        when (val blockchainType = transactionSource.blockchain.type) {
            BlockchainType.Solana -> solanaKitManager.unlink(account)
            BlockchainType.Tron -> tronKitManager.unlink(account)
            BlockchainType.Ton -> tonKitManager.unlink(account, transactionSource.requireTonWalletVersion())
            BlockchainType.Monero -> moneroKitManager.unlink(account)
            BlockchainType.Stellar -> stellarKitManager.unlink(account)
            BlockchainType.Thorchain,
            BlockchainType.Mayachain -> thorchainKitManagers.forType(blockchainType).unlink(account)
            // TransactionAdapterManager only borrows the wallet adapter's BEAM session.
            BlockchainType.Beam -> Unit
            else -> Unit
        }
    }

    private fun TransactionSource.requireTonWalletVersion() = requireNotNull(tonWalletVersion)

    companion object {
        /** A device account signs on the device; anything else signs with its own spending key. */
        @VisibleForTesting
        internal fun buildZcashSigner(wallet: Wallet, hardwareSigners: ZcashHardwareSigners): ZcashTransactionSigner =
            when (val accountType = wallet.account.type) {
                is AccountType.TrezorDevice -> hardwareSigners.trezorSigner(wallet, accountType)
                is AccountType.LedgerDevice -> getKoinInstance<DeviceSignerFactory>()
                    .ledgerZcash(wallet.account, wallet.requireDeviceKey("Ledger"))
                else -> ZcashSpendingKeySigner(wallet.zcashKey() ?: throw UnsupportedAccountException())
            }

        private fun Wallet.requireDeviceKey(vendor: String) =
            hardwarePublicKey ?: throw UnsupportedException("$vendor does not have a key for Zcash")
    }
}
