package cash.p.terminal.trezor.emulator

import cash.p.terminal.trezor.client.TrezorPublicKeySpecs
import cash.p.terminal.trezor.domain.TrezorAccountIdentityValidator
import cash.p.terminal.trezor.domain.TrezorFirmwareVersionRecorder
import cash.p.terminal.trezor.domain.TrezorModelSupport
import cash.p.terminal.trezor.domain.model.TrezorModel
import cash.p.terminal.trezor.domain.usecase.FetchTrezorPublicKeysUseCaseImpl
import cash.p.terminal.trezor.emulator.TrezorFirmwareVectors.BTC_BIP44_ADDRESS
import cash.p.terminal.trezor.emulator.TrezorFirmwareVectors.BTC_BIP84_ADDRESS
import cash.p.terminal.trezor.emulator.TrezorFirmwareVectors.ETHEREUM_ADDRESS
import cash.p.terminal.trezor.emulator.TrezorFirmwareVectors.SOLANA_ADDRESS
import cash.p.terminal.trezor.emulator.TrezorFirmwareVectors.TRON_ADDRESS
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareKeyCoin
import cash.p.terminal.wallet.hardware.HardwareKeySpec
import cash.p.terminal.wallet.hardware.HardwarePublicKeySpecs
import cash.p.terminal.wallet.hardware.HardwareVendor
import io.horizontalsystems.bitcoincore.models.PublicKey
import io.horizontalsystems.bitcoincore.transactions.scripts.ScriptType
import io.horizontalsystems.bitcoincore.utils.Base58AddressConverter
import io.horizontalsystems.bitcoincore.utils.SegwitAddressConverter
import io.horizontalsystems.bitcoincore.utils.Utils
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Base58
import io.horizontalsystems.hdwalletkit.ExtendedKeyCoinType
import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.hdwalletkit.HDExtendedKeyVersion
import io.horizontalsystems.hdwalletkit.HDKeychain
import io.horizontalsystems.hdwalletkit.HDWallet
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.stellarkit.StellarWallet
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.bouncycastle.jce.ECNamedCurveTable
import org.web3j.crypto.Keys
import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Expected values come from outside the device: account keys are derived from [TrezorEmulator.MNEMONIC] in software
 * (hd-wallet-kit, stellar-kit), addresses are [TrezorFirmwareVectors].
 */
class TrezorEmulatorKeysTest {

    @Test
    fun getFeatures_safe5Emulator_reportsInitializedSafe5WithoutPassphrase() = runBlocking {
        val features = emulatorTrezorClient.connect { getFeatures() }

        assertEquals(TrezorModel.Safe5, TrezorModel.fromInternalModel(features.internalModel))
        assertTrue(features.initialized)
        assertFalse(features.passphraseProtection)
        assertTrue(features.supportsMonero && features.supportsTron && features.supportsZcash)
    }

    @Test
    fun fetchPublicKeys_everySafe5ChainWithKeySpec_matchesMnemonic() = runBlocking {
        val queries = safe5KeyQueries()

        val keys = fetchKeys(queries)

        assertEquals(queries, keys.map { TokenQuery(BlockchainType.fromUid(it.blockchainType), it.tokenType) })
        keys.forEach(::assertMatchesMnemonic)
        assertEquals(BTC_BIP44_ADDRESS, bitcoinAddress(keys.key(BlockchainType.Bitcoin, Bip44), ScriptType.P2PKH))
        assertEquals(BTC_BIP84_ADDRESS, bitcoinAddress(keys.key(BlockchainType.Bitcoin, Bip84), ScriptType.P2WPKH))
        assertEquals(ETHEREUM_ADDRESS, ethereumAddress(keys.key(BlockchainType.Ethereum, TokenType.Native)))
        assertEquals(SOLANA_ADDRESS, Base58.encode(keys.key(BlockchainType.Solana, TokenType.Native).publicKey))
        assertEquals(TRON_ADDRESS, keys.key(BlockchainType.Tron, TokenType.Native).key.value)
    }

    private suspend fun fetchKeys(queries: List<TokenQuery>): List<HardwarePublicKey> {
        val account = TrezorEmulator.account
        val accountManager = mockk<IAccountManager>(relaxed = true) {
            every { account(account.id) } returns account
        }
        val validator = TrezorAccountIdentityValidator(mockk(relaxed = true))
        return FetchTrezorPublicKeysUseCaseImpl(
            emulatorTrezorClient,
            accountManager,
            validator,
            TrezorFirmwareVersionRecorder(accountManager, validator),
        ).invoke(queries, account.id)
    }

    // Path and version come from the query's spec, never from the result, so mislabeled results cannot pass.
    private fun assertMatchesMnemonic(key: HardwarePublicKey) {
        val query = TokenQuery(BlockchainType.fromUid(key.blockchainType), key.tokenType)
        val spec = requireNotNull(HardwarePublicKeySpecs.specFor(query, HardwareVendor.Trezor))
        assertEquals("$query", spec.derivationPath, key.derivationPath)
        val expected = when (query.blockchainType) {
            BlockchainType.Solana -> SOLANA_ADDRESS
            BlockchainType.Stellar -> StellarKit.getAccountId(StellarWallet.Seed(TrezorEmulator.seed))
            BlockchainType.Tron -> TRON_ADDRESS
            else -> HDKeychain(TrezorEmulator.seed).getKeyByPath(spec.derivationPath)
                .serializePublic(extendedKeyVersion(spec).value)
        }
        val actual = if (query.blockchainType == BlockchainType.Solana) Base58.encode(key.publicKey) else key.key.value
        assertEquals("$query", expected, actual)
    }

    private fun extendedKeyVersion(spec: HardwareKeySpec): HDExtendedKeyVersion {
        val coinType = when (spec.coin) {
            HardwareKeyCoin.Litecoin -> ExtendedKeyCoinType.Litecoin
            HardwareKeyCoin.Dogecoin -> ExtendedKeyCoinType.Dogecoin
            else -> ExtendedKeyCoinType.Bitcoin
        }
        return HDExtendedKeyVersion.initFrom(spec.expectedPurpose ?: HDWallet.Purpose.BIP44, coinType, false)
    }

    private fun safe5KeyQueries(): List<TokenQuery> {
        val tokenTypes = listOf(TokenType.Native) +
            TokenType.Derivation.entries.map(TokenType::Derived) +
            TokenType.AddressType.entries.map(TokenType::AddressTyped) +
            TokenType.AddressSpecType.entries.map(TokenType::AddressSpecTyped)
        return TrezorModelSupport.getSupportedBlockchains(TrezorModel.Safe5).flatMap { blockchainType ->
            tokenTypes.filter { TrezorPublicKeySpecs.supports(TrezorModel.Safe5, blockchainType, it) }
                .map { TokenQuery(blockchainType, it) }
        }
    }

    private fun List<HardwarePublicKey>.key(blockchainType: BlockchainType, tokenType: TokenType) =
        single { it.blockchainType == blockchainType.uid && it.tokenType == tokenType }

    private fun firstReceivePublicKey(key: HardwarePublicKey): ByteArray =
        HDKeychain(HDExtendedKey(key.key.value).key).getKeyByPath("0/0").pubKey

    private fun bitcoinAddress(key: HardwarePublicKey, scriptType: ScriptType): String {
        val publicKeyBytes = firstReceivePublicKey(key)
        val publicKey = PublicKey(0, 0, true, publicKeyBytes, Utils.sha256Hash160(publicKeyBytes))
        val converter =
            if (scriptType == ScriptType.P2WPKH) SegwitAddressConverter("bc") else Base58AddressConverter(0, 5)
        return converter.convert(publicKey, scriptType).stringValue
    }

    private fun ethereumAddress(key: HardwarePublicKey): String {
        val point = ECNamedCurveTable.getParameterSpec("secp256k1").curve.decodePoint(key.publicKey)
        val uncompressed = point.getEncoded(false)
        return Keys.toChecksumAddress(Keys.getAddress(BigInteger(1, uncompressed.copyOfRange(1, uncompressed.size))))
    }

    private companion object {
        val Bip44 = TokenType.Derived(TokenType.Derivation.Bip44)
        val Bip84 = TokenType.Derived(TokenType.Derivation.Bip84)
    }
}
