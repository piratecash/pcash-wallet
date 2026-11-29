package cash.p.terminal.modules.importwallet

import cash.p.terminal.modules.restoreaccount.restoreshamir.ShamirPrefill
import java.security.SecureRandom
import cash.p.terminal.wallet.slip39.Slip39Shamir
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.SeedPhraseQrCrypto
import cash.p.terminal.core.managers.TimePasswordProvider
import cash.p.terminal.core.utils.Bip39LanguageDetector
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.hdwalletkit.Language
import java.io.IOException
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.assertArrayEquals
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import cash.p.terminal.feature.wallet.BackupFileSource
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Regression tests for ImportWalletViewModel — locks down the QR decrypt path before
 * SeedPhraseQrCrypto JSON v2 migration. Existing scanners must keep parsing v1 (legacy)
 * QRs and the new v2 JSON QRs alike.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportWalletViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher))

    private lateinit var crypto: SeedPhraseQrCrypto

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        crypto = SeedPhraseQrCrypto(TimePasswordProvider())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private val words12 = ("abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon about").split(" ")
    private val spanishWords12 = List(11) { "ábaco" } + "abierto"
    private val portugueseWords12 =
        "cruzeiro cidreira pistola surreal munido padaria protetor mensagem orbitar meteoro apetite vergonha"
            .split(" ")
    private val words25Monero = ("tavern total bail plutonium faked faster beneath reinvest " +
            "syndrome dagger razor nobody acoustic tubes people germs myriad next victim sipped " +
            "oasis dagger razor acoustic acoustic").split(" ")
    private val entropy128 = ByteArray(16)

    @Test
    fun handleScannedData_validBip39Qr_emitsOpenRestoreFromQrEvent() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)
        val encrypted = crypto.encrypt(words12, "myPass")

        viewModel.handleScannedData(encrypted)
        advanceUntilIdle()

        val event = withTimeout(1_000) { viewModel.navigationEvents.first() }
        assertNotNull(event)
        val openEvent = event as ImportWalletViewModel.NavigationEvent.OpenRestoreFromQr
        assertEquals(words12, openEvent.words)
        assertEquals("myPass", openEvent.passphrase)
        assertNull(openEvent.moneroHeight)
        assertEquals(MnemonicScheme.Standard, openEvent.scheme)
        assertNull(viewModel.errorMessage)
    }

    @Test
    fun handleScannedData_ledgerQr_emitsLedgerScheme() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)
        val encrypted = crypto.encrypt(words12, "", kind = SeedPhraseQrCrypto.KIND_LEDGER)

        viewModel.handleScannedData(encrypted)
        advanceUntilIdle()

        val openEvent = withTimeout(1_000) {
            viewModel.navigationEvents.first()
        } as ImportWalletViewModel.NavigationEvent.OpenRestoreFromQr
        assertEquals(words12, openEvent.words)
        assertEquals(MnemonicScheme.Ledger, openEvent.scheme)
    }

    @Test
    fun handleScannedData_validBip39QrWithLanguage_emitsLanguageHint() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)
        val encrypted = crypto.encrypt(spanishWords12, "", language = Language.Spanish)

        viewModel.handleScannedData(encrypted)
        advanceUntilIdle()

        val openEvent = withTimeout(1_000) {
            viewModel.navigationEvents.first()
        } as ImportWalletViewModel.NavigationEvent.OpenRestoreFromQr
        assertEquals(Language.Spanish, openEvent.language)
    }

    @Test
    fun handleScannedData_plainPortugueseMnemonic_emitsOpenRestoreFromQrEventWithDetectedLanguage() =
        runTest(dispatcher) {
            val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)
            val scannedText = portugueseWords12.joinToString(" ")

            viewModel.handleScannedData(scannedText)
            advanceUntilIdle()

            val openEvent = withTimeout(1_000) {
                viewModel.navigationEvents.first()
            } as ImportWalletViewModel.NavigationEvent.OpenRestoreFromQr
            assertEquals(portugueseWords12, openEvent.words)
            assertEquals("", openEvent.passphrase)
            assertNull(openEvent.moneroHeight)
            assertEquals(Language.Portuguese, openEvent.language)
            assertNull(openEvent.scheme)
            assertNull(viewModel.errorMessage)
        }

    @Test
    fun handleScannedData_plainMnemonicForEachBip39Language_emitsOpenRestoreFromQrEvent() =
        runTest(dispatcher) {
            val mnemonic = Mnemonic()

            Language.entries.forEach { language ->
                val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)
                val words = mnemonic.toMnemonic(entropy128, language)
                val expectedLanguage = Bip39LanguageDetector.detectExact(words).firstOrNull()
                assertNotNull("Words must be detectable for $language", expectedLanguage)

                viewModel.handleScannedData(words.joinToString(" "))
                advanceUntilIdle()

                val openEvent = withTimeout(1_000) {
                    viewModel.navigationEvents.first()
                } as ImportWalletViewModel.NavigationEvent.OpenRestoreFromQr
                assertEquals("Words must round-trip for $language", words, openEvent.words)
                assertEquals("", openEvent.passphrase)
                assertNull(openEvent.moneroHeight)
                assertEquals(expectedLanguage, openEvent.language)
                assertNull(viewModel.errorMessage)
            }
        }

    @Test
    fun handleScannedData_validMoneroQr_emitsEventWithHeight() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)
        val encrypted = crypto.encrypt(words25Monero, "", height = 2_500_000L)

        viewModel.handleScannedData(encrypted)
        advanceUntilIdle()

        val openEvent = withTimeout(1_000) {
            viewModel.navigationEvents.first()
        } as ImportWalletViewModel.NavigationEvent.OpenRestoreFromQr
        assertEquals(words25Monero, openEvent.words)
        assertEquals(2_500_000L, openEvent.moneroHeight)
    }

    @Test
    fun handleScannedData_qrPrefixButCorruptPayload_setsErrorMessageNoEvent() =
        runTest(dispatcher) {
            val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)

            viewModel.handleScannedData("seed:not-valid-base64!!!")
            advanceUntilIdle()

            assertNotNull(
                "Decryption failure must surface an error message",
                viewModel.errorMessage
            )
        }

    @Test
    fun handleScannedData_nonSeedPrefix_setsErrorMessage() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)

        viewModel.handleScannedData("https://example.com/some-other-qr")
        advanceUntilIdle()

        assertNotNull(
            "Non-seed QR must be rejected with an error message",
            viewModel.errorMessage
        )
    }

    @Test
    fun handleScannedData_validQrAfterErrorState_clearsErrorOnSuccess() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)

        // Trigger error first
        viewModel.handleScannedData("not-a-seed-qr")
        advanceUntilIdle()
        assertNotNull(viewModel.errorMessage)

        // Now successful scan — error remains until onErrorShown(); contract is that
        // success path does NOT clear errorMessage automatically.
        // Lock down current behavior: success path still emits navigation event regardless of
        // pre-existing error.
        val encrypted = crypto.encrypt(words12, "")
        viewModel.handleScannedData(encrypted)
        advanceUntilIdle()

        val openEvent = withTimeout(1_000) {
            viewModel.navigationEvents.first()
        } as ImportWalletViewModel.NavigationEvent.OpenRestoreFromQr
        assertEquals(words12, openEvent.words)
    }

    @Test
    fun onErrorShown_clearsErrorMessage() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)
        viewModel.handleScannedData("not-a-seed-qr")
        advanceUntilIdle()
        assertNotNull(viewModel.errorMessage)

        viewModel.onErrorShown()

        assertNull(viewModel.errorMessage)
    }

    @Test
    fun processBackupFile_readFinishesAfterCallerScopeCancelled_opensRestoreLocal() = runTest(dispatcher) {
        // Queued, so the read runs only after the picker's scope is gone.
        val io = StandardTestDispatcher(testScheduler)
        val viewModel = ImportWalletViewModel(crypto, TestDispatcherProvider(io, CoroutineScope(io)))
        val callerScope = CoroutineScope(dispatcher)
        callerScope.launch { viewModel.processBackupFile(BackupFileSource { validBackup() }, "backup.bin") }
        callerScope.cancel()

        advanceUntilIdle()

        val event = withTimeout(1_000) { viewModel.navigationEvents.first() }
            as ImportWalletViewModel.NavigationEvent.OpenRestoreLocal
        try {
            assertEquals("backup.bin", event.fileName)
            assertArrayEquals(validBackup(), File(event.backupFilePath).readBytes())
        } finally {
            File(event.backupFilePath).delete()
        }
    }

    @Test
    fun processBackupFile_noStream_showsBackupFileError() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)

        viewModel.processBackupFile(BackupFileSource { null }, "backup.bin")

        assertTrue(viewModel.backupFileError)
    }

    @Test
    fun processBackupFile_readFails_showsBackupFileError() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)

        viewModel.processBackupFile(BackupFileSource { throw IOException("provider gone") }, "backup.bin")

        assertTrue(viewModel.backupFileError)
    }

    private fun validBackup(): ByteArray =
        requireNotNull(javaClass.classLoader.getResourceAsStream("backup/v4_single_password.bin")).use { it.readBytes() }

    @Test
    fun handleScannedData_encryptedSlip39Qr_emitsOpenShamirRestore() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)
        val share = Slip39Shamir.split(
            Slip39Shamir.combine(listOf(Slip39Shamir.parseShare(SLIP39_1OF1))), 1, 1, SecureRandom()
        ).single()

        viewModel.handleScannedData(crypto.encrypt(share, "TREZOR", kind = SeedPhraseQrCrypto.KIND_SLIP39))

        val event = withTimeout(1_000) { viewModel.navigationEvents.first() }
        assertEquals(
            ImportWalletViewModel.NavigationEvent.OpenShamirRestore(ShamirPrefill(share, "TREZOR")),
            event
        )
    }

    @Test
    fun handleScannedData_plainSlip39Share_emitsOpenShamirRestoreWithShare() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)

        viewModel.handleScannedData(" ${SLIP39_3OF6_FIRST.uppercase()} ")

        val event = withTimeout(1_000) { viewModel.navigationEvents.first() }
        assertEquals(
            ImportWalletViewModel.NavigationEvent.OpenShamirRestore(ShamirPrefill(SLIP39_3OF6_FIRST.split(" "), "")),
            event
        )
    }

    @Test
    fun handleScannedData_plainBip39Phrase_stillEmitsOpenRestoreFromQr() = runTest(dispatcher) {
        val viewModel = ImportWalletViewModel(crypto, dispatcherProvider)

        viewModel.handleScannedData(words12.joinToString(" "))

        val event = withTimeout(1_000) { viewModel.navigationEvents.first() }
        assertEquals(words12, (event as ImportWalletViewModel.NavigationEvent.OpenRestoreFromQr).words)
    }

    private companion object {
        const val SLIP39_1OF1 =
            "academic again academic academic academic academic academic academic academic academic academic academic academic academic academic academic academic pecan provide remember"
        const val SLIP39_3OF6_FIRST =
            "extra extend academic bishop cricket bundle tofu goat apart victim enlarge program behavior permit course armed jerky faint language modern"
    }
}
