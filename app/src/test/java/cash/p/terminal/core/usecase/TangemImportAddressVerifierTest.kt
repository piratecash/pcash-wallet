package cash.p.terminal.core.usecase

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.adapters.BitcoinAdapter
import cash.p.terminal.core.adapters.BitcoinCashAdapter
import cash.p.terminal.core.adapters.CosantaAdapter
import cash.p.terminal.core.adapters.DashAdapter
import cash.p.terminal.core.adapters.DogecoinAdapter
import cash.p.terminal.core.adapters.LitecoinAdapter
import cash.p.terminal.core.adapters.PirateCashAdapter
import cash.p.terminal.core.managers.TonKitManager
import cash.p.terminal.core.utils.TronAddressAndPublicKey
import cash.p.terminal.core.utils.TronAddressParser
import cash.p.terminal.tangem.common.CustomXPubKeyAddressParser
import cash.p.terminal.tangem.domain.model.AddressBytesWithPublicKey
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.usecase.AddressVerificationResult
import cash.p.terminal.tangem.domain.usecase.BuildHardwarePublicKeyUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.HardwarePublicKeyType
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TonWalletVersion
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.crypto.InternalBouncyCastleProvider
import io.horizontalsystems.ethereumkit.models.Chain
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.tronkit.TronKit
import io.horizontalsystems.tronkit.models.Address as TronAddress
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.security.Security
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class TangemImportAddressVerifierTest {

    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val tonKitManager = mockk<TonKitManager>(relaxed = true)
    private val buildKeys = mockk<BuildHardwarePublicKeyUseCase>()
    private val scanResponse = mockk<ScanResponse>(relaxed = true)
    private val account = Account(
        id = "src-1",
        name = "Software",
        type = AccountType.Mnemonic(TEST_WORDS, passphrase = "", scheme = MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )

    @Before
    fun setUp() {
        Security.addProvider(InternalBouncyCastleProvider.getInstance())
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun verify_sourceAccountMissing_returnsMismatch() = runTest {
        val targets = listOf(TokenQuery(BlockchainType.Ethereum, TokenType.Native))
        every { accountManager.account(account.id) } returns null

        val result = verifier().verify(account.id, scanResponse, targets)

        val mismatch = assertIs<AddressVerificationResult.Mismatch>(result)
        assertEquals(targets.map { it.id }, mismatch.failedChains)
    }

    @Test
    fun verify_missingDerivedKey_returnsIncompleteDerivation() = runTest {
        val targets = listOf(TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)))
        every { accountManager.account(account.id) } returns account
        every { buildKeys(scanResponse, account.id, targets) } returns emptyList()

        val result = verifier().verify(account.id, scanResponse, targets)

        val incomplete = assertIs<AddressVerificationResult.IncompleteDerivation>(result)
        assertEquals(targets.map { it.id }, incomplete.missingChains)
    }

    @Test
    fun verify_utxoChainsIncludingDogeExtendedKey_returnsMatched() = runTest {
        mockkObject(
            BitcoinAdapter.Companion,
            LitecoinAdapter.Companion,
            BitcoinCashAdapter.Companion,
            DashAdapter.Companion,
            DogecoinAdapter.Companion,
            PirateCashAdapter.Companion,
            CosantaAdapter.Companion,
        )
        val targets = listOf(
            TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)),
            TokenQuery(BlockchainType.Litecoin, TokenType.Derived(TokenType.Derivation.Bip84)),
            TokenQuery(BlockchainType.BitcoinCash, TokenType.AddressTyped(TokenType.AddressType.Type145)),
            TokenQuery(BlockchainType.Dash, TokenType.Native),
            TokenQuery(BlockchainType.Dogecoin, TokenType.Native),
            TokenQuery(BlockchainType.PirateCash, TokenType.Native),
            TokenQuery(BlockchainType.Cosanta, TokenType.Native),
        )
        every { accountManager.account(account.id) } returns account
        every { buildKeys(scanResponse, account.id, targets) } returns targets.map(::hwKeyFor)

        every { BitcoinAdapter.firstAddress(account.type, TokenType.Derived(TokenType.Derivation.Bip84)) } returns
            "btc-addr"
        every {
            BitcoinAdapter.firstAddress(
                AccountType.HdExtendedKey("xpub-bitcoin"),
                TokenType.Derived(TokenType.Derivation.Bip84),
            )
        } returns "btc-addr"
        every { LitecoinAdapter.firstAddress(account.type, TokenType.Derived(TokenType.Derivation.Bip84)) } returns
            "ltc-addr"
        every {
            LitecoinAdapter.firstAddress(
                AccountType.HdExtendedKey("xpub-litecoin"),
                TokenType.Derived(TokenType.Derivation.Bip84),
            )
        } returns "ltc-addr"
        every {
            BitcoinCashAdapter.firstAddress(account.type, TokenType.AddressTyped(TokenType.AddressType.Type145))
        } returns "bch-addr"
        every {
            BitcoinCashAdapter.firstAddress(
                AccountType.HdExtendedKey("xpub-bitcoin-cash"),
                TokenType.AddressTyped(TokenType.AddressType.Type145),
            )
        } returns "bch-addr"
        every { DashAdapter.firstAddress(account.type) } returns "dash-addr"
        every { DashAdapter.firstAddress(AccountType.HdExtendedKey("xpub-dash")) } returns "dash-addr"
        every { DogecoinAdapter.firstAddress(account.type) } returns "doge-addr"
        every { DogecoinAdapter.firstAddressForExtendedKey("xpub-dogecoin") } returns "doge-addr"
        every { PirateCashAdapter.firstAddress(account.type) } returns "pirate-addr"
        every { PirateCashAdapter.firstAddress(AccountType.HdExtendedKey("xpub-piratecash")) } returns "pirate-addr"
        every { CosantaAdapter.firstAddress(account.type) } returns "cosa-addr"
        every { CosantaAdapter.firstAddress(AccountType.HdExtendedKey("xpub-cosanta")) } returns "cosa-addr"

        val result = verifier().verify(account.id, scanResponse, targets)

        assertEquals(AddressVerificationResult.Matched(targets.size), result)
        verify(exactly = 1) { DogecoinAdapter.firstAddressForExtendedKey("xpub-dogecoin") }
        verify(exactly = 1) { DogecoinAdapter.firstAddress(account.type) }
    }

    @Test
    fun verify_utxoHardwareVsSoftwareAddressMismatch_returnsMismatch() = runTest {
        mockkObject(BitcoinAdapter.Companion)
        val btcTarget = TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84))
        every { accountManager.account(account.id) } returns account
        every { buildKeys(scanResponse, account.id, listOf(btcTarget)) } returns listOf(hwKeyFor(btcTarget))
        every { BitcoinAdapter.firstAddress(account.type, btcTarget.tokenType) } returns "sw-btc-addr"
        every {
            BitcoinAdapter.firstAddress(AccountType.HdExtendedKey("xpub-bitcoin"), btcTarget.tokenType)
        } returns "hw-btc-addr"

        val result = verifier().verify(account.id, scanResponse, listOf(btcTarget))

        assertEquals(AddressVerificationResult.Mismatch(listOf(btcTarget.id)), result)
    }

    @Test
    fun verify_evmTronStellarMatching_returnsMatched() = runTest {
        mockkObject(
            CustomXPubKeyAddressParser,
            TronAddressParser,
            TronKit.Companion,
            StellarKit.Companion,
        )
        val targets = listOf(
            TokenQuery(BlockchainType.Ethereum, TokenType.Native),
            TokenQuery(BlockchainType.Tron, TokenType.Native),
            TokenQuery(BlockchainType.Stellar, TokenType.Native),
        )
        val evmBytes = requireNotNull(account.type.evmAddress(Chain.Ethereum)).raw
        val tronAddress = mockk<TronAddress> { every { base58 } returns "TTronAddr" }
        every { accountManager.account(account.id) } returns account
        every { buildKeys(scanResponse, account.id, targets) } returns targets.map(::hwKeyFor)
        every { CustomXPubKeyAddressParser.parse("xpub-ethereum") } returns
            AddressBytesWithPublicKey(evmBytes, ByteArray(65))
        every { TronAddressParser.parseXpubToTronAddress("xpub-tron") } returns
            TronAddressAndPublicKey(tronAddress, ByteArray(65))
        every { TronKit.getAddress(any<ByteArray>(), any()) } returns tronAddress
        every { StellarKit.getAccountId(any()) } returns "G-STELLAR"

        val result = verifier().verify(account.id, scanResponse, targets)

        assertEquals(AddressVerificationResult.Matched(targets.size), result)
    }

    @Test
    fun verify_tonV4R2AndW5_verifiesBothVersionsUsingSingleNativeKey() = runTest {
        val targets = listOf(
            TokenQuery(BlockchainType.Ton, TokenType.Native),
            TokenQuery(BlockchainType.Ton, TokenType.TonW5Native),
        )
        val nativeKey = hwKeyFor(TokenQuery(BlockchainType.Ton, TokenType.Native))
        every { accountManager.account(account.id) } returns account
        every { buildKeys(scanResponse, account.id, listOf(TokenQuery(BlockchainType.Ton, TokenType.Native))) } returns
            listOf(nativeKey)
        every {
            tonKitManager.hardwareReceiveAddress(nativeKey.derivedPublicKey, TonWalletVersion.V4R2)
        } returns "v4-addr"
        every {
            tonKitManager.hardwareReceiveAddress(nativeKey.derivedPublicKey, TonWalletVersion.W5)
        } returns "w5-addr"
        coEvery { tonKitManager.getReceiveAddress(account, TonWalletVersion.V4R2) } returns "v4-addr"
        coEvery { tonKitManager.getReceiveAddress(account, TonWalletVersion.W5) } returns "w5-addr"

        val result = verifier().verify(account.id, scanResponse, targets)

        assertEquals(AddressVerificationResult.Matched(1), result)
        coVerify(exactly = 1) { tonKitManager.getReceiveAddress(account, TonWalletVersion.V4R2) }
        coVerify(exactly = 1) { tonKitManager.getReceiveAddress(account, TonWalletVersion.W5) }
    }

    @Test
    fun verify_mismatchAndMissingKey_prioritizesMismatch() = runTest {
        val tonTarget = TokenQuery(BlockchainType.Ton, TokenType.TonW5Native)
        val btcTarget = TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84))
        val tonKey = hwKeyFor(TokenQuery(BlockchainType.Ton, TokenType.Native))
        every { accountManager.account(account.id) } returns account
        every { buildKeys(scanResponse, account.id, any()) } returns listOf(tonKey)
        every { tonKitManager.hardwareReceiveAddress(tonKey.derivedPublicKey, TonWalletVersion.W5) } returns "hw-w5"
        coEvery { tonKitManager.getReceiveAddress(account, TonWalletVersion.W5) } returns "sw-w5"

        val result = verifier().verify(account.id, scanResponse, listOf(tonTarget, btcTarget))

        val mismatch = assertIs<AddressVerificationResult.Mismatch>(result)
        assertEquals(listOf(tonTarget.id), mismatch.failedChains)
    }

    @Test
    fun verify_tonDerivationCancelled_propagatesCancellation() = runTest {
        val tonTarget = TokenQuery(BlockchainType.Ton, TokenType.Native)
        val tonKey = hwKeyFor(tonTarget)
        every { accountManager.account(account.id) } returns account
        every { buildKeys(scanResponse, account.id, listOf(tonTarget)) } returns listOf(tonKey)
        every { tonKitManager.hardwareReceiveAddress(tonKey.derivedPublicKey, TonWalletVersion.V4R2) } returns "v4"
        coEvery { tonKitManager.getReceiveAddress(account, TonWalletVersion.V4R2) } throws CancellationException()

        assertFailsWith<CancellationException> {
            verifier().verify(account.id, scanResponse, listOf(tonTarget))
        }
    }

    private fun TestScope.verifier(): TangemImportAddressVerifier = TangemImportAddressVerifier(
        accountManager = accountManager,
        tonKitManager = tonKitManager,
        buildHardwarePublicKeyUseCase = buildKeys,
        dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler), backgroundScope),
    )

    private fun hwKeyFor(query: TokenQuery): HardwarePublicKey = HardwarePublicKey(
        accountId = account.id,
        blockchainType = query.blockchainType.uid,
        type = if (query.blockchainType == BlockchainType.Ton || query.blockchainType == BlockchainType.Stellar) {
            HardwarePublicKeyType.ADDRESS
        } else {
            HardwarePublicKeyType.PUBLIC_KEY
        },
        tokenType = query.tokenType,
        key = SecretString("xpub-${query.blockchainType.uid}"),
        derivationPath = "m/44'/0'/0'",
        publicKey = ByteArray(33) { 1 },
        derivedPublicKey = ByteArray(32) { 2 },
    )

    private companion object {
        val TEST_WORDS = listOf(
            "abandon", "abandon", "abandon", "abandon",
            "abandon", "abandon", "abandon", "abandon",
            "abandon", "abandon", "abandon", "about",
        )
    }
}
