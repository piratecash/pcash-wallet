package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.tangem.domain.model.ProductType
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.HardwarePublicKeyType
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareCardVerificationStorage
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.card.CardWallet
import com.tangem.common.card.EllipticCurve
import com.tangem.common.card.FirmwareVersion
import com.tangem.common.extensions.toHexString
import com.tangem.common.extensions.toMapKey
import com.tangem.crypto.hdWallet.DerivationPath
import com.tangem.crypto.hdWallet.bip32.ExtendedPublicKey
import com.tangem.operations.derivation.ExtendedPublicKeysMap
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TangemScanUseCaseTest {

    private val tangemSdkManager = mockk<TangemSdkManager>()
    private val hardwarePublicKeyStorage = mockk<IHardwarePublicKeyStorage>(relaxed = true)
    private val hardwareCardVerificationStorage = mockk<HardwareCardVerificationStorage>()

    private val useCase = TangemScanUseCase(
        tangemSdkManager = tangemSdkManager,
        hardwarePublicKeyStorage = hardwarePublicKeyStorage,
        hardwareCardVerificationStorage = hardwareCardVerificationStorage,
    )

    private val originalKey = byteArrayOf(0x01, 0x02, 0x03)
    private val reinitializedKey = byteArrayOf(0x09, 0x08, 0x07)
    private val query = TokenQuery(BlockchainType.Ethereum, TokenType.Native)

    @Test
    fun addTokensByScan_matchingCardIdReinitializedWithCanonicalDbRows_returnsFalseWithoutSaving() = runTest {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys("acc-1") } returns listOf(
            HardwarePublicKey(
                id = 1,
                accountId = "acc-1",
                blockchainType = BlockchainType.Ethereum.uid,
                type = HardwarePublicKeyType.PUBLIC_KEY,
                tokenType = TokenType.Native,
                key = SecretString("xpub"),
                derivationPath = "m/44'/60'/0'/0/0",
                publicKey = originalKey,
                derivedPublicKey = originalKey,
            )
        )
        every { hardwareCardVerificationStorage.getPinnedWalletPublicKeys("acc-1") } returns emptySet()
        coEvery {
            tangemSdkManager.scanProduct(cardId = "CARD-1", blockchainsToDerive = listOf(query), message = null)
        } returns CompletionResult.Success(scanResponse("CARD-1", listOf(reinitializedKey)))

        val added = useCase.addTokensByScan(listOf(query), cardId = "CARD-1", accountId = "acc-1")

        assertFalse(added)
        coVerify(exactly = 0) { hardwarePublicKeyStorage.save(any()) }
    }

    @Test
    fun addTokensByScan_matchingCardIdEmptyCard_returnsFalseWithoutSaving() = runTest {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys("acc-1") } returns emptyList()
        every { hardwareCardVerificationStorage.getPinnedWalletPublicKeys("acc-1") } returns emptySet()
        coEvery {
            tangemSdkManager.scanProduct(cardId = "CARD-1", blockchainsToDerive = listOf(query), message = null)
        } returns CompletionResult.Success(scanResponse("CARD-1", emptyList()))

        val added = useCase.addTokensByScan(listOf(query), cardId = "CARD-1", accountId = "acc-1")

        assertFalse(added)
        coVerify(exactly = 0) { hardwarePublicKeyStorage.save(any()) }
    }

    @Test
    fun addTokensByScan_matchingCardIdReinitializedWithPinnedZeroDbRows_returnsFalseWithoutSaving() = runTest {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys("acc-1") } returns emptyList()
        every { hardwareCardVerificationStorage.getPinnedWalletPublicKeys("acc-1") } returns
            setOf(originalKey.toHexString().lowercase())
        coEvery {
            tangemSdkManager.scanProduct(cardId = "CARD-1", blockchainsToDerive = listOf(query), message = null)
        } returns CompletionResult.Success(scanResponse("CARD-1", listOf(reinitializedKey)))

        val added = useCase.addTokensByScan(listOf(query), cardId = "CARD-1", accountId = "acc-1")

        assertFalse(added)
        coVerify(exactly = 0) { hardwarePublicKeyStorage.save(any()) }
    }

    @Test
    fun addTokensByScan_matchingCardIdPinnedBackupZeroDbRows_savesKeys() = runTest {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys("acc-1") } returns emptyList()
        every { hardwareCardVerificationStorage.getPinnedWalletPublicKeys("acc-1") } returns
            setOf(originalKey.toHexString().lowercase())
        coEvery {
            tangemSdkManager.scanProduct(cardId = "CARD-1", blockchainsToDerive = listOf(query), message = null)
        } returns CompletionResult.Success(scanResponse("CARD-1", listOf(originalKey)))

        val added = useCase.addTokensByScan(listOf(query), cardId = "CARD-1", accountId = "acc-1")

        assertTrue(added)
        coVerify(exactly = 1) { hardwarePublicKeyStorage.save(match { it.isNotEmpty() }) }
    }

    @Test
    fun validateAndBuildPublicKeys_storageReadThrows_returnsStorageError() = runTest {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys("acc-1") } throws NullPointerException("decrypt")

        val result = useCase.validateAndBuildPublicKeys(
            scanResponse = scanResponse("CARD-1", listOf(originalKey)),
            accountId = "acc-1",
            cardId = "CARD-1",
            cardPublicKeyHex = null,
            tokenQueries = listOf(query),
        )

        assertEquals(TangemScanUseCase.ValidateKeysResult.StorageError, result)
    }

    private fun scanResponse(cardId: String, walletKeys: List<ByteArray>): ScanResponse {
        val cardWallets = walletKeys.map { key ->
            mockk<CardWallet> {
                every { publicKey } returns key
                every { curve } returns EllipticCurve.Secp256k1
            }
        }
        val card = mockk<Card>(relaxed = true) {
            every { this@mockk.cardId } returns cardId
            every { wallets } returns cardWallets
            every { settings.isHDWalletAllowed } returns true
            every { settings.isKeysImportAllowed } returns true
            every { firmwareVersion } returns FirmwareVersion.Ed25519Slip0010Available
            every { batchId } returns "AF99"
        }
        val extendedKey = ExtendedPublicKey(DERIVED_PUBLIC_KEY, ByteArray(32) { 2 }, 0, ByteArray(4), 0L)
        val derivedKeys = walletKeys.associate { key ->
            key.toMapKey() to ExtendedPublicKeysMap(mapOf(DerivationPath(ETH_PATH) to extendedKey))
        }
        return ScanResponse(
            card = card,
            productType = ProductType.Wallet2,
            walletData = null,
            derivedKeys = derivedKeys,
        )
    }

    private companion object {
        const val ETH_PATH = "m/44'/60'/0'/0/0"
        val DERIVED_PUBLIC_KEY = byteArrayOf(
            0x02, 0x79, 0xBE.toByte(), 0x66, 0x7E, 0xF9.toByte(), 0xDC.toByte(), 0xBB.toByte(),
            0xAC.toByte(), 0x55, 0xA0.toByte(), 0x62, 0x95.toByte(), 0xCE.toByte(), 0x87.toByte(), 0x0B,
            0x07, 0x02, 0x9B.toByte(), 0xFC.toByte(), 0xDB.toByte(), 0x2D, 0xCE.toByte(), 0x28,
            0xD9.toByte(), 0x59, 0xF2.toByte(), 0x81.toByte(), 0x5B, 0x16, 0xF8.toByte(), 0x17,
            0x98.toByte(),
        )
    }
}
