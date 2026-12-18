package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.EvmSignerFactory
import cash.p.terminal.core.managers.IdentityKitStorageNaming
import cash.p.terminal.core.managers.SolanaKitManager
import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.core.managers.ThorchainKitManagers
import cash.p.terminal.core.managers.TonKitManager
import cash.p.terminal.core.managers.TronKitManager
import cash.p.terminal.core.providers.TonFallbackAddressProvider
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.IWalletStorage
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.HardwarePublicKeyType
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.hdwalletkit.Base58
import io.horizontalsystems.hdwalletkit.HDExtendedKeyVersion
import io.horizontalsystems.hdwalletkit.HDKeychain
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.macs.HMac
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.junit.Test
import org.stellar.sdk.KeyPair
import java.nio.ByteBuffer

/** Resolver output against addresses published by kit and app tests; nothing here is derived by the app. */
class DestinationAddressResolverVectorsTest {

    private companion object {
        init {
            EthereumKit.init()
        }
    }

    private val dispatcher = StandardTestDispatcher()
    private val dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher))
    private val hardwareKeys = mockk<IHardwarePublicKeyStorage>()
    private val tronKitManager = TronKitManager(
        backgroundManager = mockk(relaxed = true),
        hardwarePublicKeyStorage = hardwareKeys,
        backgroundKeepAliveManager = mockk(relaxed = true),
        networkErrorTracker = mockk(relaxed = true),
        hardwareSigners = mockk(relaxed = true),
        deviceSigners = mockk(relaxed = true),
        platformContexts = mockk(relaxed = true),
        storageNaming = IdentityKitStorageNaming,
        offlineModeManager = mockk(relaxed = true),
        tronKitDatabaseKeyProvider = mockk(relaxed = true),
    )
    private val stellarKitManager = StellarKitManager(
        backgroundManager = mockk(relaxed = true),
        hardwarePublicKeyStorage = hardwareKeys,
        hardwareSigners = mockk(relaxed = true),
        deviceSigners = mockk(relaxed = true),
        platformContexts = mockk(relaxed = true),
        storageNaming = IdentityKitStorageNaming,
        backgroundKeepAliveManager = mockk(relaxed = true),
        networkErrorTracker = mockk(relaxed = true),
        offlineModeManager = mockk(relaxed = true),
        stellarKitDatabaseKeyProvider = mockk(relaxed = true),
    )
    private val thorchainKitManagers = ThorchainKitManagers(
        platformContexts = mockk(relaxed = true),
        kitDatabaseKeys = mockk(relaxed = true),
        backgroundManager = mockk(relaxed = true),
        backgroundKeepAliveManager = mockk(relaxed = true),
        networkErrorTracker = mockk(relaxed = true),
        offlineModeManager = mockk(relaxed = true),
        hardwarePublicKeyStorage = hardwareKeys,
        deviceSigners = mockk(relaxed = true),
    )
    private val tonKitManager = TonKitManager(
        backgroundManager = mockk(relaxed = true),
        hardwarePublicKeyStorage = hardwareKeys,
        platformContexts = mockk(relaxed = true),
        storageNaming = IdentityKitStorageNaming,
        backgroundKeepAliveManager = mockk(relaxed = true),
        networkErrorTracker = mockk(relaxed = true),
        offlineModeManager = mockk(relaxed = true),
        tonKitDatabaseKeyProvider = mockk(relaxed = true),
        deviceSigners = mockk(relaxed = true),
    )
    private val solanaKitManager = SolanaKitManager(
        rpcSourceManager = mockk(relaxed = true),
        walletManager = mockk(relaxed = true),
        backgroundManager = mockk(relaxed = true),
        hardwarePublicKeyStorage = hardwareKeys,
        deviceSigners = mockk(relaxed = true),
        platformContexts = mockk(relaxed = true),
        backgroundKeepAliveManager = mockk(relaxed = true),
        networkErrorTracker = mockk(relaxed = true),
        offlineModeManager = mockk(relaxed = true),
        solanaKitDatabaseKeyProvider = mockk(relaxed = true),
    )
    private val resolver = DestinationAddressResolver(
        walletStorage = mockk<IWalletStorage> { coEvery { wallets(any()) } returns emptyList() },
        walletFactory = WalletFactory(mockk(relaxed = true)),
        evmSignerFactory = EvmSignerFactory(mockk(), mockk()),
        kitManagerAddresses = KitManagerAddresses(
            solanaKitManager, stellarKitManager, tronKitManager, thorchainKitManagers,
        ),
        fallbackAddressProvider = TonFallbackAddressProvider(tonKitManager, dispatcherProvider),
        beamSessionOwner = mockk(),
        dispatcherProvider = dispatcherProvider,
    )
    private val abandon = account(AccountType.Mnemonic(
        AddressVectors.ABANDON_ABOUT.split(" "),
        "",
        MnemonicScheme.Standard,
    ))
    private val speculos = account(AccountType.Mnemonic(
        AddressVectors.SPECULOS.split(" "),
        "",
        MnemonicScheme.Standard,
    ))

    @Test
    fun resolve_bitcoinEachPurpose_matchesBip39Vectors() = runTest(dispatcher) {
        mapOf(
            TokenType.Derivation.Bip44 to AddressVectors.BTC_BIP44,
            TokenType.Derivation.Bip49 to AddressVectors.BTC_BIP49,
            TokenType.Derivation.Bip84 to AddressVectors.BTC_BIP84,
            TokenType.Derivation.Bip86 to AddressVectors.BTC_BIP86,
        ).forEach { (derivation, expected) ->
            assertEquals(expected, resolve(abandon, BlockchainType.Bitcoin, TokenType.Derived(derivation)))
        }
    }

    @Test
    fun resolve_evmChains_matchBip39Vector() = runTest(dispatcher) {
        listOf(BlockchainType.Ethereum, BlockchainType.BinanceSmartChain).forEach { type ->
            assertEquals(AddressVectors.ETH, resolve(abandon, type, TokenType.Native))
        }
    }

    // Speculos vectors: the Ledger apps' own derivation from the speculos seed, cross-checked with embit.
    @Test
    fun resolve_litecoinSupportedPurposes_matchSpeculosVectors() = runTest(dispatcher) {
        val bip44 = TokenType.Derived(TokenType.Derivation.Bip44)
        val bip84 = TokenType.Derived(TokenType.Derivation.Bip84)

        assertEquals("LbSAY7xS2BB78yDx97z7L3PmqDVgAkNnRh", resolve(speculos, BlockchainType.Litecoin, bip44))
        assertEquals("ltc1qrxrnmaczk7dfle83a5sxvap73320eh5zkuv05e", resolve(speculos, BlockchainType.Litecoin, bip84))
    }

    @Test
    fun resolve_bitcoinCashType145_matchesSpeculosVector() = runTest(dispatcher) {
        val type145 = TokenType.AddressTyped(TokenType.AddressType.Type145)

        assertEquals(
            "bitcoincash:qprmyef6dfj04h2prr9tjtsuyf4ed3q4sym63lgrmm",
            resolve(speculos, BlockchainType.BitcoinCash, type145),
        )
    }

    @Test
    fun resolve_dashAndDogecoin_matchSpeculosVectors() = runTest(dispatcher) {
        assertEquals("XjtH43LhcLXa9F7A7WKei1QkQtqMFfsJCY", resolve(speculos, BlockchainType.Dash, TokenType.Native))
        assertEquals("DGKP5HY3Rk1CAiB9we92JPpjQXDb9RCPzo", resolve(speculos, BlockchainType.Dogecoin, TokenType.Native))
    }

    @Test
    fun resolve_thorchain_matchesKitAndSpeculosVectors() = runTest(dispatcher) {
        assertEquals(
            "thor1gm00vwsfcp48enm4uv9e5dhm37jtd0ye27wrx0",
            resolve(abandon, BlockchainType.Thorchain, TokenType.Native),
        )
        assertEquals(
            "thor19hzdfmktztey2vuqpa3tv7dqe0kw3u24km6yca",
            resolve(speculos, BlockchainType.Thorchain, TokenType.Native),
        )
    }

    // Maya shares THORChain's coin type 931: the same key under the "maya" prefix.
    @Test
    fun resolve_maya_isTheThorchainKeyUnderMayaPrefix() = runTest(dispatcher) {
        val thorData = Bech32.decode("thor1gm00vwsfcp48enm4uv9e5dhm37jtd0ye27wrx0").second

        assertEquals(Bech32.encode("maya", thorData), resolve(abandon, BlockchainType.Mayachain, TokenType.Native))
    }

    @Test
    fun resolve_solana_matchesSlip10Ed25519Derivation() = runTest(dispatcher) {
        val seed = AccountType.Mnemonic(AddressVectors.ABANDON_ABOUT.split(" "), "", MnemonicScheme.Standard).seed
        val publicKey = Ed25519PrivateKeyParameters(slip10Ed25519(seed, SOLANA_PATH)).generatePublicKey().encoded

        assertEquals(Base58.encode(publicKey), resolve(abandon, BlockchainType.Solana, TokenType.Native))
    }

    @Test
    fun resolve_stellar_matchesSpeculosPublicKey() = runTest(dispatcher) {
        val expected = KeyPair.fromPublicKey(hex(SPECULOS_STELLAR_PUBLIC_KEY)).accountId

        assertEquals(expected, resolve(speculos, BlockchainType.Stellar, TokenType.Native))
    }

    @Test
    fun resolve_tonVersions_matchTonVectors() = runTest(dispatcher) {
        assertEquals(AddressVectors.TON_V4R2, resolve(abandon, BlockchainType.Ton, TokenType.Native))
        assertEquals(AddressVectors.TON_W5, resolve(abandon, BlockchainType.Ton, TokenType.TonW5Native))
    }

    @Test
    fun resolve_tronMnemonic_matchesTronKitVector() = runTest(dispatcher) {
        val account = account(AccountType.Mnemonic(TRON_VECTOR_WORDS, "", MnemonicScheme.Standard))

        assertEquals(TRON_VECTOR_ADDRESS, resolve(account, BlockchainType.Tron, TokenType.Native))
    }

    @Test
    fun resolve_tronHardwareCard_returnsAddressOfStoredXpub() = runTest(dispatcher) {
        val card = account(AccountType.HardwareCard("card", 0, "wallet-public-key", 0))
        // The card stores the xpub of the Tron vector's m/44'/195'/0'/0/0 key.
        val xpub = HDKeychain(AccountType.Mnemonic(TRON_VECTOR_WORDS, "", MnemonicScheme.Standard).seed)
            .getKeyByPath("m/44'/195'/0'/0/0")
            .serializePublic(HDExtendedKeyVersion.xpub.value)
        storeTronKey(card, xpub)

        assertEquals(TRON_VECTOR_ADDRESS, resolve(card, BlockchainType.Tron, TokenType.Native))
    }

    @Test
    fun resolve_tronHardwareDevice_returnsStoredAddress() = runTest(dispatcher) {
        val device = account(AccountType.LedgerDevice("device", "nanoX", "wallet-public-key"))
        storeTronKey(device, TRON_VECTOR_ADDRESS)

        assertEquals(TRON_VECTOR_ADDRESS, resolve(device, BlockchainType.Tron, TokenType.Native))
    }

    @Test
    fun resolve_tronForOtherChainWatchAccount_null() = runTest(dispatcher) {
        val tonWatch = account(AccountType.TonAddress("ton"))

        assertNull(resolve(tonWatch, BlockchainType.Tron, TokenType.Native))
    }

    private suspend fun resolve(account: Account, blockchainType: BlockchainType, type: TokenType) =
        resolver.resolve(account, token(blockchainType, type))

    private fun storeTronKey(account: Account, key: String) {
        coEvery { hardwareKeys.getKeyByBlockchain(account.id, BlockchainType.Tron) } returns HardwarePublicKey(
            accountId = account.id,
            blockchainType = BlockchainType.Tron.uid,
            type = HardwarePublicKeyType.PUBLIC_KEY,
            tokenType = TokenType.Native,
            key = SecretString(key),
            derivationPath = "m/44'/195'/0'/0/0",
            publicKey = byteArrayOf(),
            derivedPublicKey = byteArrayOf(),
        )
    }

    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    // SLIP-0010 for ed25519: hardened steps only.
    private fun slip10Ed25519(seed: ByteArray, path: List<Int>): ByteArray {
        var node = hmacSha512("ed25519 seed".toByteArray(), seed)
        path.forEach { index ->
            val hardenedIndex = ByteBuffer.allocate(4).putInt(index or HARDENED).array()
            val data = byteArrayOf(0) + node.copyOfRange(0, 32) + hardenedIndex
            node = hmacSha512(node.copyOfRange(32, 64), data)
        }
        return node.copyOfRange(0, 32)
    }

    private fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray {
        val mac = HMac(SHA512Digest())
        mac.init(KeyParameter(key))
        mac.update(data, 0, data.size)
        return ByteArray(mac.macSize).also { mac.doFinal(it, 0) }
    }

    private fun token(blockchainType: BlockchainType, type: TokenType) = Token(
        coin = Coin(uid = blockchainType.uid, name = blockchainType.uid, code = blockchainType.uid),
        blockchain = Blockchain(blockchainType, blockchainType.uid, null),
        type = type,
        decimals = 8,
    )

    private fun account(type: AccountType) = Account(
        id = type::class.simpleName ?: "account",
        name = "Account",
        type = type,
        origin = AccountOrigin.Created,
        level = 0,
    )
}

// m/44'/501'/0'/0', the path of Phantom and solana-kit.
private val SOLANA_PATH = listOf(44, 501, 0, 0)
private const val HARDENED = 0x80000000.toInt()

/** BIP-173 bech32, written here so the Maya vector does not come from the kit under test. */
private object Bech32 {
    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private val GENERATOR = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

    fun decode(address: String): Pair<String, List<Int>> {
        val separator = address.lastIndexOf('1')
        val values = address.substring(separator + 1).map { CHARSET.indexOf(it) }
        return address.substring(0, separator) to values.dropLast(6)
    }

    fun encode(hrp: String, data: List<Int>): String {
        val polymod = polymod(expand(hrp) + data + List(6) { 0 }) xor 1
        val checksum = List(6) { (polymod shr (5 * (5 - it))) and 31 }
        return hrp + "1" + (data + checksum).joinToString("") { CHARSET[it].toString() }
    }

    private fun expand(hrp: String) = hrp.map { it.code shr 5 } + 0 + hrp.map { it.code and 31 }

    private fun polymod(values: List<Int>): Int = values.fold(1) { checksum, value ->
        val top = checksum ushr 25
        GENERATOR.foldIndexed(((checksum and 0x1ffffff) shl 5) xor value) { i, acc, g ->
            if ((top shr i) and 1 == 1) acc xor g else acc
        }
    }
}

// tron-kit LegacySignerVector: the dev-chain phrase and its m/44'/195'/0'/0/0 mainnet address.
private val TRON_VECTOR_WORDS = List(11) { "test" } + "junk"
private const val TRON_VECTOR_ADDRESS = "TWer2Ygk5TEheHp3TPuYeqxmB6SsGZmaL6"

// ledger-kit StellarSpeculosTest: the m/44'/148'/0' public key of the speculos seed.
private const val SPECULOS_STELLAR_PUBLIC_KEY = "9a222500cf47b03d05edec04ed3294cece1de727ccadb401f47d6b4b230e81a0"

/** Public test phrases and their published addresses, for offline tests only. */
internal object AddressVectors {
    const val ABANDON_ABOUT =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

    // speculos' default seed, behind every ledger-kit *SpeculosTest vector.
    const val SPECULOS = "glory promote mansion idle axis finger extra february uncover one trip resource lawn turtle" +
        " enact monster seven myth punch hobby comfort wild raise skin"

    // bitcoin-kit MessageSignerTest.
    const val BTC_BIP44 = "1LqBGSKuX5yYUonjxT5qGfpUsXKYYWeabA"
    const val BTC_BIP49 = "37VucYSaXLCAsxYyAPfbSi9eh4iEcbShgf"
    const val BTC_BIP84 = "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu"
    const val BTC_BIP86 = "bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"

    // DesktopWalletAdaptersTest, m/44'/60'/0'/0/0.
    const val ETH = "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"

    // TonFallbackAddressProviderTest, from @ton/ton.
    const val TON_V4R2 = "UQAzWZa6nM5mJev91wGc7VCSfBoIsYRqKJpV78N8Add9-RKY"
    const val TON_W5 = "UQBHyu-oZVDHRYQ1-rKlGqpHy5yAqanPBirEQNMNOmfHLtaT"
}
