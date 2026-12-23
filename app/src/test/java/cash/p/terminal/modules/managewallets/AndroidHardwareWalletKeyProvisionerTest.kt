package cash.p.terminal.modules.managewallets

import cash.p.terminal.core.usecase.AddMoneroToTrezorAccountUseCase
import cash.p.terminal.ledger.domain.LedgerScanToAddUseCase
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.tangem_card_not_scanned_snackbar
import cash.p.terminal.resources.tangem_wrong_card_title
import cash.p.terminal.tangem.domain.model.ProductType
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.tangem.domain.usecase.TangemScanUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareCardVerificationStorage
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.card.CardWallet
import com.tangem.common.card.EllipticCurve
import com.tangem.common.card.FirmwareVersion
import com.tangem.common.extensions.ByteArrayKey
import com.tangem.common.extensions.toHexString
import com.tangem.crypto.hdWallet.DerivationPath
import com.tangem.crypto.hdWallet.bip32.ExtendedPublicKey
import com.tangem.operations.derivation.ExtendedPublicKeysMap
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AndroidHardwareWalletKeyProvisionerTest {

    private val tangemSdkManager = mockk<TangemSdkManager>()
    private val trezor = mockk<TrezorHardwareWalletKeyProvisioner>()
    private val addMonero = mockk<AddMoneroToTrezorAccountUseCase>()
    private val accountManager = mockk<IAccountManager>()
    private val ledgerScanToAdd = mockk<LedgerScanToAddUseCase>()
    private val hardwarePublicKeyStorage = mockk<IHardwarePublicKeyStorage>()
    private val hardwareCardVerificationStorage = mockk<HardwareCardVerificationStorage>()
    private val tangemScanUseCase = TangemScanUseCase(
        tangemSdkManager = tangemSdkManager,
        hardwarePublicKeyStorage = hardwarePublicKeyStorage,
        hardwareCardVerificationStorage = hardwareCardVerificationStorage,
    )

    private val provisioner = AndroidHardwareWalletKeyProvisioner(
        tangemScanUseCase = tangemScanUseCase,
        trezor = trezor,
        addMoneroToTrezorAccount = addMonero,
        accountManager = accountManager,
        ledgerScanToAdd = ledgerScanToAdd,
        hardwarePublicKeyStorage = hardwarePublicKeyStorage,
    )

    private val pinnedKey = byteArrayOf(0x01, 0x02, 0x03)
    private val foreignKey = byteArrayOf(0x09, 0x08, 0x07)
    private val enrollmentPubKey = byteArrayOf(0xAA.toByte(), 0xBB.toByte())
    private val query = TokenQuery(BlockchainType.Ethereum, TokenType.Native)
    private val account = Account(
        id = "tangem-1",
        name = "Tangem",
        type = AccountType.HardwareCard(
            cardId = "CARD-1",
            backupCardsCount = 1,
            walletPublicKey = enrollmentPubKey.toHexString(),
            signedHashes = 0,
        ),
        origin = AccountOrigin.Created,
        level = 0,
    )

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(Res.string.tangem_wrong_card_title) } returns WRONG_CARD_MESSAGE
        every { Translator.getString(Res.string.tangem_card_not_scanned_snackbar) } returns SCAN_FAILED_MESSAGE
    }

    @After
    fun tearDown() {
        unmockkObject(Translator)
    }

    @Test
    fun provisionPublicKeys_emptyCard_returnsWrongCardFailure() = runTest {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys(account.id) } returns emptyList()
        every { hardwareCardVerificationStorage.getPinnedWalletPublicKeys(account.id) } returns emptySet()
        coEvery {
            tangemSdkManager.scanProduct(
                cardId = null,
                blockchainsToDerive = listOf(query),
                message = null,
            )
        } returns CompletionResult.Success(scanResponse("CARD-1", enrollmentPubKey, emptyList()))

        val result = provisioner.provisionPublicKeys(account, listOf(query), moneroRestoreHeight = null)

        val failed = assertIs<ProvisionResult.Failed>(result)
        assertEquals(WRONG_CARD_MESSAGE, failed.message)
    }

    @Test
    fun provisionPublicKeys_pinnedZeroDbRows_backupCardSucceeds() = runTest {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys(account.id) } returns emptyList()
        every { hardwareCardVerificationStorage.getPinnedWalletPublicKeys(account.id) } returns
            setOf(pinnedKey.toHexString().lowercase())
        val extendedKey = ExtendedPublicKey(secp256k1GeneratorPubKey, ByteArray(32) { 0x02 }, 5, ByteArray(4), 0L)
        val derivedKeys = mapOf(
            ByteArrayKey(pinnedKey) to ExtendedPublicKeysMap(
                mapOf(DerivationPath(ETHEREUM_DERIVATION_PATH) to extendedKey)
            )
        )
        coEvery {
            tangemSdkManager.scanProduct(
                cardId = null,
                blockchainsToDerive = listOf(query),
                message = null,
            )
        } returns CompletionResult.Success(scanResponse("BACKUP-CARD", foreignKey, listOf(pinnedKey), derivedKeys))

        val result = provisioner.provisionPublicKeys(account, listOf(query), moneroRestoreHeight = null)

        val success = assertIs<ProvisionResult.Success>(result)
        assertTrue(success.keys.isNotEmpty())
        assertEquals(ETHEREUM_DERIVATION_PATH, success.keys.single().derivationPath)
    }

    @Test
    fun provisionPublicKeys_pinnedZeroDbRows_reinitializedEnrollmentCardRejected() = runTest {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys(account.id) } returns emptyList()
        every { hardwareCardVerificationStorage.getPinnedWalletPublicKeys(account.id) } returns
            setOf(pinnedKey.toHexString().lowercase())
        coEvery {
            tangemSdkManager.scanProduct(
                cardId = null,
                blockchainsToDerive = listOf(query),
                message = null,
            )
        } returns CompletionResult.Success(scanResponse("CARD-1", enrollmentPubKey, listOf(foreignKey)))

        val result = provisioner.provisionPublicKeys(account, listOf(query), moneroRestoreHeight = null)

        val failed = assertIs<ProvisionResult.Failed>(result)
        assertEquals(WRONG_CARD_MESSAGE, failed.message)
    }

    @Test
    fun provisionPublicKeys_storageReadThrows_returnsScanFailureNotWrongCard() = runTest {
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys(account.id) } throws NullPointerException("decrypt")
        coEvery {
            tangemSdkManager.scanProduct(
                cardId = null,
                blockchainsToDerive = listOf(query),
                message = null,
            )
        } returns CompletionResult.Success(scanResponse("CARD-1", enrollmentPubKey, listOf(pinnedKey)))

        val result = provisioner.provisionPublicKeys(account, listOf(query), moneroRestoreHeight = null)

        val failed = assertIs<ProvisionResult.Failed>(result)
        assertEquals(SCAN_FAILED_MESSAGE, failed.message)
    }

    private fun scanResponse(
        cardId: String,
        cardPubKey: ByteArray,
        walletKeys: List<ByteArray>,
        derivedKeys: Map<ByteArrayKey, ExtendedPublicKeysMap> = emptyMap(),
    ): ScanResponse {
        val cardWallets = walletKeys.map { key ->
            mockk<CardWallet> {
                every { publicKey } returns key
                every { curve } returns EllipticCurve.Secp256k1
            }
        }
        val card = mockk<Card>(relaxed = true) {
            every { this@mockk.cardId } returns cardId
            every { cardPublicKey } returns cardPubKey
            every { wallets } returns cardWallets
            every { settings.isHDWalletAllowed } returns true
            every { settings.isKeysImportAllowed } returns true
            every { firmwareVersion } returns FirmwareVersion.Ed25519Slip0010Available
            every { batchId } returns "AF99"
        }
        return ScanResponse(
            card = card,
            productType = ProductType.Wallet2,
            walletData = null,
            derivedKeys = derivedKeys,
        )
    }

    private val secp256k1GeneratorPubKey = byteArrayOf(
        0x02, 0x79, 0xBE.toByte(), 0x66, 0x7E, 0xF9.toByte(), 0xDC.toByte(), 0xBB.toByte(),
        0xAC.toByte(), 0x55, 0xA0.toByte(), 0x62, 0x95.toByte(), 0xCE.toByte(), 0x87.toByte(), 0x0B,
        0x07, 0x02, 0x9B.toByte(), 0xFC.toByte(), 0xDB.toByte(), 0x2D, 0xCE.toByte(), 0x28,
        0xD9.toByte(), 0x59, 0xF2.toByte(), 0x81.toByte(), 0x5B, 0x16, 0xF8.toByte(), 0x17,
        0x98.toByte(),
    )

    companion object {
        private const val WRONG_CARD_MESSAGE = "This card belongs to another wallet"
        private const val SCAN_FAILED_MESSAGE = "Card not scanned"
        private const val ETHEREUM_DERIVATION_PATH = "m/44'/60'/0'/0/0"
    }
}
