package cash.p.terminal.modules.importwallet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.managers.SeedPhraseQrCrypto
import cash.p.terminal.core.managers.toSeedQrErrorMessage
import cash.p.terminal.core.utils.Bip39LanguageDetector
import cash.p.terminal.core.utils.MNEMONIC_WORD_REGEX
import cash.p.terminal.core.validateAndSaveBackup
import cash.p.terminal.feature.wallet.BackupFileSource
import cash.p.terminal.modules.restoreaccount.restoreshamir.ShamirPrefill
import cash.p.terminal.modules.restoreaccount.restoreshamir.toShamirPrefillOrNull
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.seed_qr_invalid_format
import io.horizontalsystems.core.Translator
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.normalizeNFKD
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class ImportWalletViewModel(
    private val seedPhraseQrCrypto: SeedPhraseQrCrypto,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModel() {

    private val _navigationEvents = Channel<NavigationEvent>(Channel.BUFFERED)
    val navigationEvents = _navigationEvents.receiveAsFlow()

    var errorMessage by mutableStateOf<String?>(null)
        private set

    var backupFileError by mutableStateOf(false)
        private set

    fun processBackupFile(source: BackupFileSource, fileName: String?) {
        viewModelScope.launch(dispatcherProvider.io) {
            try {
                val bytes = checkNotNull(source.read()) { "Cannot open input stream" }
                val backupFilePath = validateAndSaveBackup(bytes)
                _navigationEvents.send(
                    NavigationEvent.OpenRestoreLocal(backupFilePath, fileName)
                )
            } catch (e: Throwable) {
                backupFileError = true
            }
        }
    }

    fun onBackupFileErrorShown() {
        backupFileError = false
    }

    fun handleScannedData(scannedText: String) {
        if (scannedText.startsWith(SeedPhraseQrCrypto.QR_PREFIX)) {
            seedPhraseQrCrypto.decrypt(scannedText).onSuccess(::openRestoreFromQr)
                .onFailure { error ->
                    errorMessage = error.toSeedQrErrorMessage()
                }
        } else {
            val shamirShare = scannedText.toShamirPrefillOrNull()
            val mnemonic = scannedText.toPlainBip39Mnemonic()
            when {
                shamirShare != null -> openShamirRestore(shamirShare)
                mnemonic != null -> openRestoreFromQr(mnemonic)
                else -> errorMessage = Translator.getString(Res.string.seed_qr_invalid_format)
            }
        }
    }

    fun onErrorShown() {
        errorMessage = null
    }

    private fun openRestoreFromQr(seed: SeedPhraseQrCrypto.DecryptedSeed) {
        seed.toShamirPrefillOrNull()?.let { return openShamirRestore(it) }
        viewModelScope.launch {
            _navigationEvents.send(
                NavigationEvent.OpenRestoreFromQr(
                    words = seed.words,
                    passphrase = seed.passphrase,
                    moneroHeight = seed.height,
                    language = seed.language,
                    scheme = seed.scheme
                )
            )
        }
    }

    private fun openShamirRestore(prefill: ShamirPrefill) {
        viewModelScope.launch {
            _navigationEvents.send(NavigationEvent.OpenShamirRestore(prefill))
        }
    }

    private fun String.toPlainBip39Mnemonic(): SeedPhraseQrCrypto.DecryptedSeed? {
        val words = MNEMONIC_WORD_REGEX.findAll(trim().lowercase())
            .map { it.value.normalizeNFKD() }
            .toList()
        if (words.size !in BIP39_WORD_COUNTS) return null

        val language = Bip39LanguageDetector.detectExact(words).firstOrNull() ?: return null
        return SeedPhraseQrCrypto.DecryptedSeed(
            words = words,
            passphrase = "",
            height = null,
            language = language
        )
    }

    sealed class NavigationEvent {
        data class OpenRestoreFromQr(
            val words: List<String>,
            val passphrase: String,
            val moneroHeight: Long?,
            val language: Language?,
            val scheme: MnemonicScheme?
        ) : NavigationEvent()

        data class OpenShamirRestore(val prefill: ShamirPrefill) : NavigationEvent()

        data class OpenRestoreLocal(
            val backupFilePath: String,
            val fileName: String?
        ) : NavigationEvent()
    }

    private companion object {
        val BIP39_WORD_COUNTS = Mnemonic.EntropyStrength.entries.map { it.wordCount }.toSet()
    }
}
