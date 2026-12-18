package cash.p.terminal.wallet

import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.EnabledWallet
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import cash.p.terminal.wallet.useCases.GetHardwarePublicKeyForWalletUseCase
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WalletStorageTest {

    private val account = Account(
        id = "account-id",
        name = "Account",
        type = AccountType.Mnemonic(
            words = List(12) { "abandon" },
            passphrase = "",
            scheme = MnemonicScheme.Standard
        ),
        origin = AccountOrigin.Created,
        level = 0
    )

    private val blockchain = Blockchain(
        type = BlockchainType.BinanceSmartChain,
        name = "BSC",
        eip3091url = null
    )

    private val token = Token(
        coin = Coin(
            uid = "coin-uid",
            name = "Coin",
            code = "COIN"
        ),
        blockchain = blockchain,
        type = TokenType.Native,
        decimals = 18
    )

    private val walletFactory = WalletFactory(object : HardwareWalletTokenPolicy {
        override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType) = true
    })

    private val hardwareStorage = object : IHardwarePublicKeyStorage {
        override fun deleteAll() = Unit
        override suspend fun save(keys: List<cash.p.terminal.wallet.entities.HardwarePublicKey>) =
            Unit

        override suspend fun getKey(
            accountId: String,
            blockchainType: BlockchainType,
            tokenType: TokenType
        ) = null

        override suspend fun getKeyByBlockchain(
            accountId: String,
            blockchainType: BlockchainType
        ) = null

        override suspend fun getAllPublicKeys(accountId: String) =
            emptyList<cash.p.terminal.wallet.entities.HardwarePublicKey>()
    }

    private val deletedWalletChecker = object : IDeletedWalletChecker {
        override suspend fun getDeletedTokenQueryIds(accountId: String) = emptySet<String>()
    }

    @Test
    fun save_duplicateWalletsInSameBatch_ignoresDuplicates() {
        val enabledWalletStorage = InMemoryEnabledWalletStorage()
        val walletStorage = WalletStorage(
            marketKit = mockk(relaxed = true),
            storage = enabledWalletStorage,
            getHardwarePublicKeyForWalletUseCase = GetHardwarePublicKeyForWalletUseCase(
                hardwareStorage
            ),
            walletFactory = walletFactory,
            deletedWalletChecker = deletedWalletChecker
        )

        val wallet = walletFactory.create(token, account, null)!!

        walletStorage.save(listOf(wallet, wallet))

        assertSingleWalletStored(enabledWalletStorage, wallet)
    }

    @Test
    fun save_walletAlreadyPersistedForAccount_skipsWallet() {
        val enabledWalletStorage = InMemoryEnabledWalletStorage()
        val walletStorage = WalletStorage(
            marketKit = mockk(relaxed = true),
            storage = enabledWalletStorage,
            getHardwarePublicKeyForWalletUseCase = GetHardwarePublicKeyForWalletUseCase(
                hardwareStorage
            ),
            walletFactory = walletFactory,
            deletedWalletChecker = deletedWalletChecker
        )

        val wallet = walletFactory.create(token, account, null)!!

        // seed storage with existing wallet
        enabledWalletStorage.save(
            listOf(
                EnabledWallet(
                    tokenQueryId = wallet.token.tokenQuery.id,
                    accountId = account.id,
                    coinName = wallet.coin.name,
                    coinCode = wallet.coin.code,
                    coinDecimals = wallet.decimal,
                    coinImage = wallet.coin.image
                )
            )
        )

        walletStorage.save(listOf(wallet))

        assertSingleWalletStored(enabledWalletStorage, wallet)
    }

    @Test
    fun forgetLoadedWallets_savedWallet_deleteNoLongerReachesIt() {
        val enabledWalletStorage = InMemoryEnabledWalletStorage()
        val walletStorage = walletStorage(enabledWalletStorage, mockk(relaxed = true))
        val wallet = assertNotNull(walletFactory.create(token, account, null))
        walletStorage.save(listOf(wallet))

        walletStorage.forgetLoadedWallets()
        walletStorage.delete(listOf(wallet))

        assertSingleWalletStored(enabledWalletStorage, wallet)
    }

    @Test
    fun walletFactory_unsupportedTokenForMoneroMnemonicAccount_skipsWallet() {
        val moneroAccount = Account(
            id = "monero-account-id",
            name = "Monero",
            type = AccountType.MnemonicMonero(
                words = List(25) { "abandon" },
                password = "",
                height = 0,
                walletInnerName = "wallet"
            ),
            origin = AccountOrigin.Created,
            level = 0
        )
        val evmToken = Token(
            coin = Coin(uid = "eth", name = "Ethereum", code = "ETH"),
            blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
            type = TokenType.Native,
            decimals = 18
        )
        val moneroToken = Token(
            coin = Coin(uid = "monero", name = "Monero", code = "XMR"),
            blockchain = Blockchain(BlockchainType.Monero, "Monero", null),
            type = TokenType.Native,
            decimals = 12
        )

        assertNull(walletFactory.create(evmToken, moneroAccount, null))
        assertNotNull(walletFactory.create(moneroToken, moneroAccount, null))
    }

    @Test
    fun walletFactory_moneroTokenWithBip39MnemonicAccount_createsWallet() {
        val moneroToken = Token(
            coin = Coin(uid = "monero", name = "Monero", code = "XMR"),
            blockchain = Blockchain(BlockchainType.Monero, "Monero", null),
            type = TokenType.Native,
            decimals = 12
        )

        assertNotNull(walletFactory.create(moneroToken, account, null))
    }

    @Test
    fun wallets_unsupportedTokenWithoutCoinMetadata_skipsWallet() = runTest {
        val enabledWalletStorage = InMemoryEnabledWalletStorage()
        val marketKit = mockk<MarketKitWrapper> {
            every { tokens(any<List<TokenQuery>>()) } returns emptyList()
            every { blockchains(listOf(BlockchainType.Litecoin.uid)) } returns listOf(
                Blockchain(BlockchainType.Litecoin, "Litecoin", null)
            )
        }
        val walletStorage = WalletStorage(
            marketKit = marketKit,
            storage = enabledWalletStorage,
            getHardwarePublicKeyForWalletUseCase = GetHardwarePublicKeyForWalletUseCase(
                hardwareStorage
            ),
            walletFactory = walletFactory,
            deletedWalletChecker = deletedWalletChecker
        )
        enabledWalletStorage.save(
            listOf(
                EnabledWallet(
                    tokenQueryId = "litecoin|future",
                    accountId = account.id,
                    coinName = null,
                    coinCode = null,
                    coinDecimals = null,
                    coinImage = null
                )
            )
        )

        val wallets = walletStorage.wallets(account)

        assertTrue(wallets.isEmpty())
    }

    @Test
    fun wallets_partialZcashAddressSpec_expandsFullGroupInMemory() = runTest {
        val enabledWalletStorage = InMemoryEnabledWalletStorage()
        val zcashTokens = zcashTokens()
        val marketKit = zcashMarketKit(zcashTokens)
        val walletStorage = walletStorage(enabledWalletStorage, marketKit)
        val unifiedQuery = zcashDefaultTokenQuery

        enabledWalletStorage.save(listOf(enabledWallet(unifiedQuery)))

        val wallets = walletStorage.wallets(account)

        assertEquals(
            zcashAddressSpecTokenQueries.map { it.id }.toSet(),
            wallets.map { it.token.tokenQuery.id }.toSet()
        )
        assertEquals(
            listOf(unifiedQuery.id),
            enabledWalletStorage.enabledWallets(account.id).map { it.tokenQueryId })
    }

    @Test
    fun wallets_legacyZcashNative_expandsFullGroupInMemoryWithoutWritingRows() = runTest {
        val enabledWalletStorage = InMemoryEnabledWalletStorage()
        val zcashTokens = zcashTokens()
        val marketKit = zcashMarketKit(zcashTokens)
        val walletStorage = walletStorage(enabledWalletStorage, marketKit)

        enabledWalletStorage.save(listOf(enabledWallet(zcashLegacyNativeTokenQuery)))

        val wallets = walletStorage.wallets(account)

        assertEquals(
            zcashAddressSpecTokenQueries.map { it.id }.toSet(),
            wallets.map { it.token.tokenQuery.id }.toSet()
        )
        assertEquals(
            listOf(zcashLegacyNativeTokenQuery.id),
            enabledWalletStorage.enabledWallets(account.id).map { it.tokenQueryId }
        )
    }

    @Test
    fun wallets_fullyDeletedZcash_doesNotRecreateGroup() = runTest {
        val enabledWalletStorage = InMemoryEnabledWalletStorage()
        val zcashTokens = zcashTokens()
        val marketKit = zcashMarketKit(zcashTokens)
        val walletStorage = walletStorage(
            storage = enabledWalletStorage,
            marketKit = marketKit,
            deletedTokenQueryIds = zcashDisableTokenQueryIds
        )

        enabledWalletStorage.save(zcashAddressSpecTokenQueries.map(::enabledWallet))

        val wallets = walletStorage.wallets(account)

        assertTrue(wallets.isEmpty())
    }

    @Test
    fun wallets_activeZcashWithStaleDeletedFlag_returnsFullGroupInMemory() = runTest {
        val enabledWalletStorage = InMemoryEnabledWalletStorage()
        val zcashTokens = zcashTokens()
        val marketKit = zcashMarketKit(zcashTokens)
        val shieldedQuery = zcashAddressSpecTokenQueries.first {
            it.tokenType == TokenType.AddressSpecTyped(TokenType.AddressSpecType.Shielded)
        }
        val unifiedQuery = zcashDefaultTokenQuery
        val walletStorage = walletStorage(
            storage = enabledWalletStorage,
            marketKit = marketKit,
            deletedTokenQueryIds = setOf(shieldedQuery.id)
        )

        enabledWalletStorage.save(listOf(enabledWallet(shieldedQuery), enabledWallet(unifiedQuery)))

        val wallets = walletStorage.wallets(account)

        assertEquals(
            zcashAddressSpecTokenQueries.map { it.id }.toSet(),
            wallets.map { it.token.tokenQuery.id }.toSet()
        )
    }

    private fun assertSingleWalletStored(
        storage: InMemoryEnabledWalletStorage,
        wallet: Wallet
    ) {
        val storedWallets = storage.enabledWallets(wallet.account.id)
        assertEquals(1, storedWallets.size)
        assertEquals(
            expected = wallet.token.tokenQuery.id,
            actual = storedWallets.single().tokenQueryId
        )
    }

    private fun walletStorage(
        storage: InMemoryEnabledWalletStorage,
        marketKit: MarketKitWrapper,
        deletedTokenQueryIds: Set<String> = emptySet()
    ): WalletStorage {
        val deletedWalletChecker = object : IDeletedWalletChecker {
            override suspend fun getDeletedTokenQueryIds(accountId: String) = deletedTokenQueryIds
        }

        return WalletStorage(
            marketKit = marketKit,
            storage = storage,
            getHardwarePublicKeyForWalletUseCase = GetHardwarePublicKeyForWalletUseCase(
                hardwareStorage
            ),
            walletFactory = walletFactory,
            deletedWalletChecker = deletedWalletChecker
        )
    }

    @Test
    fun wallets_persistedRawTonJettons_preservesFullRawAddressesWithoutCollision() = runTest {
        val rawMasterA = "0:b113a994b5024a16719f69139328eb759596c38a25f59028b146fecdc3621dfe"
        val rawMasterB = "0:1111111111111111111111111111111111111111111111111111111111111111"
        val expectedQueries = listOf(
            TokenQuery(BlockchainType.Ton, TokenType.Jetton(rawMasterA)),
            TokenQuery(BlockchainType.Ton, TokenType.Jetton(rawMasterB)),
            TokenQuery(BlockchainType.Ton, TokenType.TonW5Jetton(rawMasterA)),
        )
        val enabledWalletStorage = InMemoryEnabledWalletStorage()
        enabledWalletStorage.save(expectedQueries.mapIndexed { index, query ->
            enabledWallet(query, name = "Token $index", code = "TK$index", decimals = 6)
        })
        val marketKit = mockk<MarketKitWrapper> {
            every { tokens(any<List<TokenQuery>>()) } returns emptyList()
            every { blockchains(any<List<String>>()) } returns listOf(Blockchain(BlockchainType.Ton, "TON", null))
        }

        val wallets = walletStorage(enabledWalletStorage, marketKit).wallets(account)

        assertEquals(expectedQueries.toSet(), wallets.map { it.token.tokenQuery }.toSet())
    }

    @Test
    fun wallets_persistedNativeBeam_allowsOnlyMnemonicWithAndWithoutCatalog() = runTest {
        val accountTypes = listOf(
            account.type,
            mockk<AccountType.MnemonicMonero>(), mockk<AccountType.HardwareCard>(),
            mockk<AccountType.TrezorDevice>(), mockk<AccountType.HdExtendedKey>(),
            AccountType.BitcoinAddress("address", BlockchainType.Beam, TokenType.Native),
            mockk<AccountType.EvmAddress>(), mockk<AccountType.EvmPrivateKey>(),
            mockk<AccountType.SolanaAddress>(), mockk<AccountType.TronAddress>(),
            mockk<AccountType.TonAddress>(), mockk<AccountType.StellarAddress>(),
            mockk<AccountType.StellarSecretKey>(), mockk<AccountType.ZCashUfvKey>()
        )

        listOf(true, false).forEach { catalogAvailable ->
            val storage = storedBeamWallets(catalogAvailable)
            accountTypes.forEach { type ->
                val wallets = storage.wallets(account.copy(type = type))
                assertEquals(if (type is AccountType.Mnemonic) 1 else 0, wallets.size)
                wallets.firstOrNull()?.let {
                    assertEquals(TokenQuery(BlockchainType.Beam, TokenType.Native), it.token.tokenQuery)
                    assertEquals(8, it.decimal)
                }
            }
        }
    }

    private fun storedBeamWallets(catalogAvailable: Boolean): WalletStorage {
        val beam = token.copy(
            coin = Coin(uid = "beam", name = "BEAM", code = "BEAM"),
            blockchain = Blockchain(BlockchainType.Beam, "BEAM", null),
            decimals = 8
        )
        val storage = InMemoryEnabledWalletStorage()
        storage.save(listOf(EnabledWallet(
            tokenQueryId = "beam|native",
            accountId = account.id,
            coinName = "BEAM",
            coinCode = "BEAM",
            coinDecimals = 8,
            coinImage = null
        )))
        val marketKit = mockk<MarketKitWrapper> {
            every { tokens(any<List<TokenQuery>>()) } returns if (catalogAvailable) listOf(beam) else emptyList()
            every { blockchains(any<List<String>>()) } returns listOf(beam.blockchain)
        }
        return walletStorage(storage, marketKit)
    }

    private fun zcashMarketKit(zcashTokens: List<Token>) = mockk<MarketKitWrapper> {
        every { tokens(any<List<TokenQuery>>()) } answers {
            zcashTokens.filter { it.tokenQuery in firstArg<List<TokenQuery>>() }
        }
        every { blockchains(any<List<String>>()) } returns listOf(
            Blockchain(BlockchainType.Zcash, "Zcash", null)
        )
    }

    private fun zcashTokens(): List<Token> {
        val coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC")
        val blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null)

        return TokenType.AddressSpecType.entries.map {
            Token(
                coin = coin,
                blockchain = blockchain,
                type = TokenType.AddressSpecTyped(it),
                decimals = 8
            )
        }
    }

    private fun enabledWallet(
        tokenQuery: TokenQuery,
        name: String = "Zcash",
        code: String = "ZEC",
        decimals: Int = 8,
    ): EnabledWallet {
        return EnabledWallet(
            tokenQueryId = tokenQuery.id,
            accountId = account.id,
            coinName = name,
            coinCode = code,
            coinDecimals = decimals,
            coinImage = null
        )
    }

    private class InMemoryEnabledWalletStorage : IEnabledWalletStorage {
        private val items = mutableListOf<EnabledWallet>()
        private var idSequence = 0L

        override val enabledWallets: List<EnabledWallet>
            get() = items.toList()

        override fun enabledWallets(accountId: String): List<EnabledWallet> =
            items.filter { it.accountId == accountId }

        override fun save(enabledWallets: List<EnabledWallet>): List<Long> {
            return enabledWallets.map { wallet ->
                val id = ++idSequence
                items += wallet.copy(id = id)
                id
            }
        }

        override fun deleteAll() {
            items.clear()
        }

        override fun delete(accountId: String, enabledWalletIds: List<Long>) {
            items.removeAll { it.accountId == accountId && it.id in enabledWalletIds.toSet() }
        }

        override fun deleteByTokenQueryId(accountId: String, tokenQueryId: String) {
            items.removeAll { it.accountId == accountId && it.tokenQueryId == tokenQueryId }
        }
    }
}
