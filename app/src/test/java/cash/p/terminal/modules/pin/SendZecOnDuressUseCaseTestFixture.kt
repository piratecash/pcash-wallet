package cash.p.terminal.modules.pin

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.adapters.zcash.ZcashAddressDeriver
import cash.p.terminal.core.factories.AdapterFactory
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.usecase.OfflineModeUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAccountsStorage
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.zcash.AddressReceivers
import cash.p.zcash.Addresses
import cash.p.zcash.BroadcastResult
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import cash.p.zcash.addressReceivers
import cash.p.zcash.orchardOnlyAddress
import cash.p.zcash.saplingOnlyAddress
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ISmsNotificationSettings
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.MockKAnnotations
import io.mockk.coEvery
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Before
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
abstract class SendZecOnDuressUseCaseTestFixture {

    @MockK
    protected lateinit var smsNotificationSettings: ISmsNotificationSettings

    @MockK
    protected lateinit var accountsStorage: IAccountsStorage

    @MockK
    protected lateinit var walletManager: IWalletManager

    @MockK
    protected lateinit var dispatcherProvider: DispatcherProvider

    @MockK
    protected lateinit var adapterFactory: AdapterFactory

    @MockK
    protected lateinit var adapterManager: IAdapterManager

    @MockK
    protected lateinit var coinManager: ICoinManager

    @MockK
    protected lateinit var walletFactory: WalletFactory

    @MockK
    protected lateinit var accountManager: IAccountManager

    @MockK
    protected lateinit var offlineModeUseCase: OfflineModeUseCase

    @MockK
    protected lateinit var zcashAddressDeriver: ZcashAddressDeriver

    @MockK(relaxed = true)
    protected lateinit var pendingTransactionRegistrar: PendingTransactionRegistrar

    protected lateinit var testScope: TestScope
    protected lateinit var useCase: SendZecOnDuressUseCase

    @Before
    fun setup() {
        MockKAnnotations.init(this, relaxUnitFun = true)
        testScope = TestScope()
        every { dispatcherProvider.applicationScope } returns testScope
        every { smsNotificationSettings.getSmsNotificationEnabled(any()) } returns true
        coEvery { offlineModeUseCase.withTemporaryOnline<Any?>(any(), any(), any()) } coAnswers {
            thirdArg<suspend () -> Any?>().invoke()
        }
        // Duress adapters are detached: the AdapterManager knows no balance adapter for them.
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        coEvery { zcashAddressDeriver.addresses(any()) } returns OWN_ADDRESSES

        mockkObject(Translator)
        every { Translator.getString(any<StringResource>(), *anyVararg()) } answers {
            firstArg<StringResource>().key
        }

        stubZcashSdk()

        startKoin {
            modules(
                module {
                    single { pendingTransactionRegistrar }
                    single { zcashAddressDeriver }
                }
            )
        }

        useCase = SendZecOnDuressUseCase(
            smsNotificationSettings = smsNotificationSettings,
            accountsStorage = accountsStorage,
            walletManager = walletManager,
            dispatcherProvider = dispatcherProvider,
            adapterFactory = adapterFactory,
            adapterManager = adapterManager,
            coinManager = coinManager,
            walletFactory = walletFactory,
            accountManager = accountManager,
            offlineModeUseCase = offlineModeUseCase,
        )
    }

    private fun stubZcashSdk() {
        mockkStatic(ZCASH_SDK_EXTENSIONS)
        every { ZcashSdk.addressKind(any(), any()) } answers {
            val addr = secondArg<String>()
            when {
                addr.startsWith("zs1", ignoreCase = true) -> ZcashAddressKind.SAPLING
                addr.startsWith("u1", ignoreCase = true) -> ZcashAddressKind.UNIFIED
                addr.startsWith("tex1", ignoreCase = true) -> ZcashAddressKind.TEX
                addr.startsWith("t1", ignoreCase = true) || addr.startsWith("t3", ignoreCase = true) ->
                    ZcashAddressKind.TRANSPARENT

                else -> null
            }
        }
        every { ZcashSdk.addressReceivers(any(), any()) } answers {
            val addr = secondArg<String>()
            when {
                addr.equals(SAPLING_ONLY_UA, ignoreCase = true) ->
                    AddressReceivers(hasTransparent = false, hasSapling = true, hasOrchard = false)

                addr.startsWith("u1", ignoreCase = true) ->
                    AddressReceivers(hasTransparent = true, hasSapling = true, hasOrchard = true)

                else -> throw ZcashException("not a UA")
            }
        }
        every { ZcashSdk.orchardOnlyAddress(any(), any()) } returns null
        every { ZcashSdk.saplingOnlyAddress(any(), any()) } returns null
    }

    @After
    fun tearDown() {
        unmockkStatic(ZCASH_SDK_EXTENSIONS)
        unmockkObject(Translator)
        stopKoin()
    }

    protected fun createTestAccount(id: String = "account-123"): Account = Account(
        id = id,
        name = "Test Account",
        type = AccountType.Mnemonic(
            words = List(12) { "word$it" },
            passphrase = "",
            scheme = MnemonicScheme.Standard,
        ),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
        isFileBackedUp = true,
    )

    protected fun createTestWallet(
        account: Account,
        addressType: TokenType.AddressSpecType = TokenType.AddressSpecType.Shielded,
    ): Wallet {
        val token = createTestToken(addressType)
        return mockk {
            every { this@mockk.token } returns token
            every { this@mockk.account } returns account
            every { hardwarePublicKey } returns null
        }
    }

    protected fun createMockAdapter(
        balance: BigDecimal = BigDecimal("1.0"),
        availableBalance: BigDecimal = balance,
        synced: Boolean = true,
    ): ISendZcashAdapter {
        val syncFlow = MutableSharedFlow<Unit>(replay = 1)
        val feeFlow = MutableStateFlow(BigDecimal("0.0001"))
        return mockk<ISendZcashAdapter>(moreInterfaces = arrayOf(IAdapter::class)) {
            every { maxSpendableBalance } returns balance
            every { balanceData } returns BalanceData(available = availableBalance)
            every { balanceState } returns if (synced) AdapterState.Synced else AdapterState.Syncing()
            every { balanceStateUpdatedFlow } returns syncFlow
            every { fee } returns feeFlow
            every { start() } just runs
            every { stop() } just runs
            coEvery { validate(any()) } returns ZcashAdapter.ZCashAddressType.Unified
            coEvery { estimateFee(any(), any(), any()) } returns ZcashFeeEstimate.Planned(BigDecimal("0.0001"))
            coEvery { send(any(), any(), any()) } returns BroadcastResult(errorCode = 0, message = "a".repeat(64))
        }.also {
            if (synced) syncFlow.tryEmit(Unit)
        }
    }

    protected fun stubSmsNotificationSettings(level: Int) {
        every { smsNotificationSettings.getSmsNotificationAccountId(level) } returns "account-123"
        every { smsNotificationSettings.getSmsNotificationAddress(level) } returns SAPLING_RECIPIENT
        every { smsNotificationSettings.getSmsNotificationMemo(level) } returns "test memo"
    }

    protected fun stubWalletLookup(account: Account, wallet: Wallet) {
        coEvery { accountsStorage.loadAccount("account-123") } returns account
        coEvery { walletManager.getWallets(account) } returns listOf(wallet)
        every { accountManager.activeAccount } returns createTestAccount(id = "different-account")
    }

    protected fun stubWalletLookupForTestTransaction(
        account: Account,
        wallet: Wallet,
        wallets: List<Wallet> = listOf(wallet),
    ) {
        coEvery { accountsStorage.loadAccount(account.id) } returns account
        coEvery { walletManager.getWallets(account) } returns wallets
        every { accountManager.activeAccount } returns account
    }

    protected fun stubExistingAdapter(wallet: Wallet, adapter: ISendZcashAdapter) {
        stubSingleExistingAdapter(wallet, adapter, TokenType.AddressSpecType.Shielded)
    }

    protected fun stubSingleExistingAdapter(
        wallet: Wallet,
        adapter: ISendZcashAdapter,
        addressType: TokenType.AddressSpecType,
    ) {
        val (shieldedWallet, unifiedWallet) = stubTokenAndWalletFactories(wallet.account)
        val shieldedReturn = if (addressType == TokenType.AddressSpecType.Shielded) adapter else null
        val unifiedReturn = if (addressType == TokenType.AddressSpecType.Unified) adapter else null

        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(shieldedWallet) } returns shieldedReturn
        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(unifiedWallet) } returns unifiedReturn
        coEvery {
            adapterManager.awaitAdapterForWallet<ISendZcashAdapter>(shieldedWallet, any())
        } returns shieldedReturn
        coEvery { adapterManager.awaitAdapterForWallet<ISendZcashAdapter>(unifiedWallet, any()) } returns unifiedReturn
    }

    protected fun stubCreatedAdapters(
        wallet: Wallet,
        shieldedAdapter: ISendZcashAdapter,
        unifiedAdapter: ISendZcashAdapter,
    ) {
        stubBothExistingAdapters(wallet, shieldedAdapter, unifiedAdapter)
        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(any()) } returns null
        coEvery { adapterManager.awaitAdapterForWallet<ISendZcashAdapter>(any(), any()) } returns null
        coEvery { adapterFactory.getAdapterOrNull(any(), any()) } answers {
            val type = (firstArg<Wallet>().token.type as TokenType.AddressSpecTyped).type
            (if (type == TokenType.AddressSpecType.Shielded) shieldedAdapter else unifiedAdapter) as IAdapter
        }
    }

    protected fun stubBothExistingAdapters(
        wallet: Wallet,
        shieldedAdapter: ISendZcashAdapter,
        unifiedAdapter: ISendZcashAdapter,
    ) {
        val (shieldedWallet, unifiedWallet) = stubTokenAndWalletFactories(wallet.account)
        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(shieldedWallet) } returns shieldedAdapter
        every { adapterManager.getAdapterForWallet<ISendZcashAdapter>(unifiedWallet) } returns unifiedAdapter
        coEvery {
            adapterManager.awaitAdapterForWallet<ISendZcashAdapter>(shieldedWallet, any())
        } returns shieldedAdapter
        coEvery {
            adapterManager.awaitAdapterForWallet<ISendZcashAdapter>(unifiedWallet, any())
        } returns unifiedAdapter
    }

    private fun createTestToken(addressType: TokenType.AddressSpecType): Token = Token(
        coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
        blockchain = Blockchain(type = BlockchainType.Zcash, name = "Zcash", eip3091url = null),
        type = TokenType.AddressSpecTyped(addressType),
        decimals = 8,
    )

    private fun stubTokenAndWalletFactories(account: Account): Pair<Wallet, Wallet> {
        val shieldedToken = createTestToken(TokenType.AddressSpecType.Shielded)
        val unifiedToken = createTestToken(TokenType.AddressSpecType.Unified)
        val shieldedWallet = mockk<Wallet> {
            every { this@mockk.token } returns shieldedToken
            every { this@mockk.account } returns account
            every { hardwarePublicKey } returns null
        }
        val unifiedWallet = mockk<Wallet> {
            every { this@mockk.token } returns unifiedToken
            every { this@mockk.account } returns account
            every { hardwarePublicKey } returns null
        }
        every { coinManager.getToken(any<TokenQuery>()) } answers {
            when ((firstArg<TokenQuery>().tokenType as? TokenType.AddressSpecTyped)?.type) {
                TokenType.AddressSpecType.Shielded -> shieldedToken
                TokenType.AddressSpecType.Unified -> unifiedToken
                else -> null
            }
        }
        every { walletFactory.create(any(), any(), any()) } answers {
            when ((firstArg<Token>().type as? TokenType.AddressSpecTyped)?.type) {
                TokenType.AddressSpecType.Shielded -> shieldedWallet
                TokenType.AddressSpecType.Unified -> unifiedWallet
                else -> mockk()
            }
        }
        return shieldedWallet to unifiedWallet
    }

    protected companion object {
        const val SAPLING_RECIPIENT = "zs1recipient"
        const val UNIFIED_RECIPIENT = "u1recipient"
        const val SAPLING_ONLY_UA = "u1saplingonly"
        const val PQ_RECIPIENT = "u1pqonly"
        const val ZCASH_SDK_EXTENSIONS = "cash.p.zcash.ZcashSdkKt"
        val OWN_ADDRESSES = Addresses(
            unified = "u1own",
            sapling = "zs1own",
            orchard = "u1ownorchard",
            transparent = "t1own",
            diversifierIndex = 0,
        )
    }
}
