package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.tangem.domain.card.Wallet2CardConfig
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import com.tangem.common.card.Card
import com.tangem.common.card.CardWallet
import com.tangem.common.card.EllipticCurve
import com.tangem.common.card.FirmwareVersion
import com.tangem.common.extensions.toMapKey
import com.tangem.crypto.hdWallet.DerivationPath
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectDerivationsUseCaseTest {

    private val useCase = CollectDerivationsUseCase()
    private val secpKey = ByteArray(33) { 1 }
    private val edKey = ByteArray(32) { 2 }

    @Test
    fun invoke_duplicatePathsAcrossEvmChains_deduplicatesPreservingOrder() {
        val card = wallet2Card(
            wallets = listOf(
                wallet(EllipticCurve.Secp256k1, secpKey),
                wallet(EllipticCurve.Ed25519Slip0010, edKey),
            ),
        )

        val result = useCase(
            card = card,
            config = Wallet2CardConfig,
            blockchainsToDerive = listOf(
                TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)),
                TokenQuery(BlockchainType.Ethereum, TokenType.Native),
                TokenQuery(BlockchainType.BinanceSmartChain, TokenType.Native),
                TokenQuery(BlockchainType.Polygon, TokenType.Native),
                TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip44)),
                TokenQuery(BlockchainType.Ethereum, TokenType.Eip20("0xabc")),
                TokenQuery(BlockchainType.Ton, TokenType.Native),
                TokenQuery(BlockchainType.Ton, TokenType.TonW5Native),
            ),
        )

        assertEquals(
            listOf(
                DerivationPath("m/84'/0'/0'"),
                DerivationPath("m/44'/60'/0'/0/0"),
                DerivationPath("m/44'/0'/0'"),
            ),
            result[secpKey.toMapKey()],
        )
        assertEquals(
            listOf(DerivationPath("m/44'/607'/0'")),
            result[edKey.toMapKey()],
        )
    }

    @Test
    fun invoke_unsupportedBlockchains_skippedCleanly() {
        val card = wallet2Card(wallets = listOf(wallet(EllipticCurve.Secp256k1, secpKey)))

        val result = useCase(
            card = card,
            config = Wallet2CardConfig,
            blockchainsToDerive = listOf(
                TokenQuery(BlockchainType.Monero, TokenType.Native),
                TokenQuery(BlockchainType.Zcash, TokenType.Native),
                TokenQuery(BlockchainType.Ethereum, TokenType.Native),
            ),
        )

        assertEquals(
            listOf(DerivationPath("m/44'/60'/0'/0/0")),
            result[secpKey.toMapKey()],
        )
    }

    @Test
    fun invoke_hdWalletDisabledOrEmptyWallets_returnsEmptyMap() {
        val hdDisabled = wallet2Card(
            wallets = listOf(wallet(EllipticCurve.Secp256k1, secpKey)),
            isHdWalletAllowed = false,
        )
        val noWallets = wallet2Card(wallets = emptyList())
        val queries = listOf(TokenQuery(BlockchainType.Ethereum, TokenType.Native))

        assertTrue(useCase(hdDisabled, Wallet2CardConfig, queries).isEmpty())
        assertTrue(useCase(noWallets, Wallet2CardConfig, queries).isEmpty())
    }

    @Test
    fun invoke_walletWithoutChainCode_skipped() {
        val card = wallet2Card(wallets = listOf(wallet(EllipticCurve.Secp256k1, secpKey, chainCode = null)))

        val result = useCase(
            card = card,
            config = Wallet2CardConfig,
            blockchainsToDerive = listOf(TokenQuery(BlockchainType.Ethereum, TokenType.Native)),
        )

        assertTrue(result.isEmpty())
    }

    private fun wallet2Card(
        wallets: List<CardWallet>,
        isHdWalletAllowed: Boolean = true,
    ): Card = mockk(relaxed = true) {
        every { settings.isHDWalletAllowed } returns isHdWalletAllowed
        every { settings.isKeysImportAllowed } returns true
        every { firmwareVersion } returns FirmwareVersion.Ed25519Slip0010Available
        every { batchId } returns "AF99"
        every { this@mockk.wallets } returns wallets
    }

    private fun wallet(
        curve: EllipticCurve,
        publicKey: ByteArray,
        chainCode: ByteArray? = ByteArray(32) { 9 },
    ): CardWallet = mockk(relaxed = true) {
        every { this@mockk.curve } returns curve
        every { this@mockk.publicKey } returns publicKey
        every { this@mockk.chainCode } returns chainCode
    }
}
