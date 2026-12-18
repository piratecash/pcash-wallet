package cash.p.terminal.modules.emergencytransfer

import cash.p.beam.BeamAddress
import cash.p.beam.BeamAddressType
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.adapters.CosantaAdapter
import cash.p.terminal.core.adapters.ECashAdapter
import cash.p.terminal.core.adapters.PirateCashAdapter
import cash.p.terminal.core.managers.BeamSessionOwner
import cash.p.terminal.core.managers.EvmSignerFactory
import cash.p.terminal.core.managers.SolanaKitManager
import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.core.managers.ThorchainKitManagers
import cash.p.terminal.core.managers.TronKitManager
import cash.p.terminal.core.utils.MoneroAddressDeriver
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.FallbackAddressProvider
import cash.p.terminal.wallet.IWalletStorage
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import cash.p.beam.BeamNetwork as SdkBeamNetwork

class DestinationAddressResolverTest {

    private val dispatcher = StandardTestDispatcher()
    private val walletStorage = mockk<IWalletStorage> { coEvery { wallets(any()) } returns emptyList() }
    private val walletFactory = WalletFactory(mockk(relaxed = true))
    private val solanaKitManager = mockk<SolanaKitManager>()
    private val stellarKitManager = mockk<StellarKitManager>()
    private val thorchainKitManagers = mockk<ThorchainKitManagers>()
    private val fallbackAddressProvider = mockk<FallbackAddressProvider>()
    private val beamSessionOwner = mockk<BeamSessionOwner> { every { current } returns null }
    private val resolver = resolver(TestDispatcherProvider(dispatcher, TestScope(dispatcher)))
    private val mnemonic = AccountType.Mnemonic(AddressVectors.ABANDON_ABOUT.split(" "), "", MnemonicScheme.Standard)
    private val account = account(mnemonic)

    @Test
    fun destination_anyCaller_readsEnabledWalletsOnIo() = runTest(dispatcher) {
        val io = MarkingDispatcher(dispatcher)
        var onIo = false
        coEvery { walletStorage.wallets(any()) } answers {
            onIo = io.isCurrent
            emptyList()
        }

        resolver(TestDispatcherProvider(dispatcher, TestScope(dispatcher), io))
            .destination(account, bitcoin(TokenType.Derivation.Bip84))

        assertTrue(onIo)
    }

    private fun resolver(dispatcherProvider: TestDispatcherProvider) = DestinationAddressResolver(
        walletStorage = walletStorage,
        walletFactory = walletFactory,
        evmSignerFactory = EvmSignerFactory(mockk(), mockk()),
        kitManagerAddresses = KitManagerAddresses(
            solanaKitManager, stellarKitManager, mockk<TronKitManager>(), thorchainKitManagers,
        ),
        fallbackAddressProvider = fallbackAddressProvider,
        beamSessionOwner = beamSessionOwner,
        dispatcherProvider = dispatcherProvider,
    )

    @Test
    fun resolve_bitcoinNoEnabledWallet_usesTokenDerivation() = runTest(dispatcher) {
        assertEquals(AddressVectors.BTC_BIP84, resolver.resolve(account, bitcoin(TokenType.Derivation.Bip84)))
    }

    @Test
    fun resolve_bitcoinOtherDerivationEnabled_usesEnabledWalletDerivation() = runTest(dispatcher) {
        val bip44 = bitcoin(TokenType.Derivation.Bip44)
        val bip84 = bitcoin(TokenType.Derivation.Bip84)
        enable(bip44)

        assertEquals(AddressVectors.BTC_BIP44, resolver.resolve(account, bip84))
    }

    @Test
    fun destination_bitcoinOtherDerivationEnabled_returnsEnabledToken() = runTest(dispatcher) {
        val bip44 = bitcoin(TokenType.Derivation.Bip44)
        enable(bip44)

        val destination = resolver.destination(account, bitcoin(TokenType.Derivation.Bip84))

        assertEquals(DestinationAddress(AddressVectors.BTC_BIP44, bip44), destination)
    }

    @Test
    fun destination_enabledWalletsGiven_usesThemWithoutReadingStorage() = runTest(dispatcher) {
        val bip44 = bitcoin(TokenType.Derivation.Bip44)
        val enabled = listOf(requireNotNull(walletFactory.create(bip44, account, null)))

        val destination = resolver.destination(account, bitcoin(TokenType.Derivation.Bip84), enabled)

        assertEquals(DestinationAddress(AddressVectors.BTC_BIP44, bip44), destination)
        coVerify(exactly = 0) { walletStorage.wallets(any()) }
    }

    @Test
    fun resolve_bitcoinSameDerivationAmongEnabled_prefersExactToken() = runTest(dispatcher) {
        val bip44 = bitcoin(TokenType.Derivation.Bip44)
        val bip84 = bitcoin(TokenType.Derivation.Bip84)
        enable(bip44, bip84)

        assertEquals(AddressVectors.BTC_BIP84, resolver.resolve(account, bip84))
    }

    @Test
    fun resolve_litecoinWithMwebEnabled_keepsTransparentDerivation() = runTest(dispatcher) {
        val speculos = account(AccountType.Mnemonic(AddressVectors.SPECULOS.split(" "), "", MnemonicScheme.Standard))
        enable(speculos, litecoin(TokenType.Mweb))

        val resolved = resolver.resolve(speculos, litecoin(TokenType.Derived(TokenType.Derivation.Bip84)))

        assertEquals("ltc1qrxrnmaczk7dfle83a5sxvap73320eh5zkuv05e", resolved)
    }

    @Test
    fun resolve_litecoinMwebNonSeedAccount_null() = runTest(dispatcher) {
        assertNull(resolver.resolve(account(AccountType.EvmPrivateKey(BigInteger.TEN)), litecoin(TokenType.Mweb)))
    }

    @Test
    fun resolve_otherPassphrase_givesOtherAddress() = runTest(dispatcher) {
        val other = account(AccountType.Mnemonic(mnemonic.words, "other", MnemonicScheme.Standard))
        val bip84 = bitcoin(TokenType.Derivation.Bip84)

        assertNotEquals(resolver.resolve(account, bip84), resolver.resolve(other, bip84))
    }

    // No published vector for these; Bip44FirstAddressKitDesktopTest checks the companions against the kits.
    @Test
    fun resolve_bip44ForksWithoutVectors_routeToAdapterCompanions() = runTest(dispatcher) {
        mapOf(
            BlockchainType.ECash to ECashAdapter.firstAddress(mnemonic),
            BlockchainType.PirateCash to PirateCashAdapter.firstAddress(mnemonic),
            BlockchainType.Cosanta to CosantaAdapter.firstAddress(mnemonic),
        ).forEach { (type, expected) ->
            assertNotNull(expected)
            assertEquals(expected, resolver.resolve(account, token(type, TokenType.Native)))
        }
    }

    @Test
    fun resolve_moneroMnemonic_equalsDerivedPrimaryAddress() = runTest(dispatcher) {
        assertEquals(
            MoneroAddressDeriver.address(mnemonic),
            resolver.resolve(account, token(BlockchainType.Monero, TokenType.Native)),
        )
    }

    @Test
    fun resolve_kitManagerChains_returnManagerAddressForThatAccount() = runTest(dispatcher) {
        coEvery { solanaKitManager.getAddress(account) } returns "sol"
        coEvery { stellarKitManager.getAddress(account) } returns "xlm"
        coEvery { thorchainKitManagers.forType(BlockchainType.Mayachain).getAddress(account) } returns "maya"

        assertEquals("sol", resolver.resolve(account, token(BlockchainType.Solana, TokenType.Native)))
        assertEquals("xlm", resolver.resolve(account, token(BlockchainType.Stellar, TokenType.Native)))
        assertEquals("maya", resolver.resolve(account, token(BlockchainType.Mayachain, TokenType.Native)))
    }

    @Test
    fun resolve_tonOtherVersionEnabled_asksFallbackForEnabledVersion() = runTest(dispatcher) {
        val v4 = token(BlockchainType.Ton, TokenType.Native)
        enable(token(BlockchainType.Ton, TokenType.TonW5Native))
        coEvery { fallbackAddressProvider.getAddress(any()) } answers {
            if (firstArg<Wallet>().token.type == TokenType.TonW5Native) "w5" else "v4"
        }

        assertEquals("w5", resolver.resolve(account, v4))
    }

    @Test
    fun resolve_zcashSlip39_nullWithoutDerivation() = runTest(dispatcher) {
        val slip39 = account(AccountType.Slip39(List(20) { "academic" }, "", ByteArray(16)))

        assertNull(resolver.resolve(slip39, token(BlockchainType.Zcash, TokenType.Native)))
        coVerify(exactly = 0) { fallbackAddressProvider.getAddress(any()) }
    }

    @Test
    fun resolve_beamMnemonic_returnsPeekedToken() = runTest(dispatcher) {
        val address = BeamAddress("beam-token", BeamAddressType.PublicOffline, SdkBeamNetwork.Mainnet)
        coEvery { beamSessionOwner.peekReceiveAddress(account) } returns BeamSessionOwner.PeekResult.Address(address)

        assertEquals("beam-token", resolver.resolve(account, token(BlockchainType.Beam, TokenType.Native)))
    }

    @Test
    fun resolve_beamAccountOfRunningSession_sessionAddressWithoutPeek() = runTest(dispatcher) {
        val own = BeamAddress("own-token", BeamAddressType.PublicOffline, SdkBeamNetwork.Mainnet)
        val session = mockk<BeamSessionOwner.Session> {
            every { accountId } returns account.id
            every { receiveAddress } returns own
        }
        every { beamSessionOwner.current } returns session

        assertEquals("own-token", resolver.resolve(account, token(BlockchainType.Beam, TokenType.Native)))
        coVerify(exactly = 0) { beamSessionOwner.peekReceiveAddress(any()) }
    }

    @Test
    fun resolve_beamUnavailable_null() = runTest(dispatcher) {
        coEvery { beamSessionOwner.peekReceiveAddress(account) } returns
            BeamSessionOwner.PeekResult.Unavailable(BeamSessionOwner.PeekResult.Reason.NoSession)

        assertNull(resolver.resolve(account, token(BlockchainType.Beam, TokenType.Native)))
    }

    @Test
    fun destination_beamPeekUnavailable_unavailableNotUnsupported() = runTest(dispatcher) {
        coEvery { beamSessionOwner.peekReceiveAddress(account) } returns
            BeamSessionOwner.PeekResult.Unavailable(BeamSessionOwner.PeekResult.Reason.NoSession)

        val lookup = resolver.destination(account, token(BlockchainType.Beam, TokenType.Native))

        assertEquals(DestinationUnavailable, lookup)
    }

    @Test
    fun destination_beamNonMnemonic_unsupported() = runTest(dispatcher) {
        val slip39 = account(AccountType.Slip39(List(20) { "academic" }, "", ByteArray(16)))

        val lookup = resolver.destination(slip39, token(BlockchainType.Beam, TokenType.Native))

        assertEquals(DestinationUnsupported, lookup)
    }

    @Test
    fun resolve_beamNonMnemonic_nullWithoutOpeningSession() = runTest(dispatcher) {
        val slip39 = account(AccountType.Slip39(List(20) { "academic" }, "", ByteArray(16)))

        assertNull(resolver.resolve(slip39, token(BlockchainType.Beam, TokenType.Native)))
        coVerify(exactly = 0) { beamSessionOwner.peekReceiveAddress(any()) }
    }

    @Test
    fun resolve_unsupportedAccountTypes_null() = runTest(dispatcher) {
        val evmWatch = account(AccountType.EvmAddress("0x1111111111111111111111111111111111111111"))

        assertNull(resolver.resolve(evmWatch, bitcoin(TokenType.Derivation.Bip84)))
        assertNull(resolver.resolve(evmWatch, token(BlockchainType.Dash, TokenType.Native)))
        assertNull(resolver.resolve(account, token(BlockchainType.Unsupported("unknown"), TokenType.Native)))
    }

    private fun enable(vararg tokens: Token) = enable(account, *tokens)

    private fun enable(account: Account, vararg tokens: Token) {
        val wallets = tokens.map { requireNotNull(walletFactory.create(it, account, null)) }
        coEvery { walletStorage.wallets(account) } returns wallets
    }

    private fun bitcoin(derivation: TokenType.Derivation) =
        token(BlockchainType.Bitcoin, TokenType.Derived(derivation))

    private fun litecoin(type: TokenType) = token(BlockchainType.Litecoin, type)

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
