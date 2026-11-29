package cash.p.terminal.modules.restoreaccount

import androidx.lifecycle.ViewModel
import cash.p.terminal.modules.enablecoin.restoresettings.TokenConfig
import cash.p.terminal.modules.restoreaccount.restoremnemonic.QrSchemeTag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.hdwalletkit.Language

class RestoreViewModel: ViewModel() {

    var accountType: AccountType? = null
        private set

    var accountName: String = ""
        private set

    var manualBackup: Boolean = false
        private set

    var fileBackup: Boolean = false
        private set

    val qrSchemeTag = QrSchemeTag()

    // QR scan prefill data - shared across navigation
    var prefillWords: List<String>? = null
        private set
    var prefillPassphrase: String? = null
        private set
    var prefillMoneroHeight: Long? = null
        private set
    var prefillMnemonicLanguage: Language? = null
        private set
    var prefillScheme: MnemonicScheme? = null
        private set

    fun setPrefillData(
        words: List<String>?,
        passphrase: String?,
        moneroHeight: Long?,
        mnemonicLanguage: Language?,
        scheme: MnemonicScheme?
    ) {
        prefillWords = words
        prefillPassphrase = passphrase
        prefillMoneroHeight = moneroHeight
        prefillMnemonicLanguage = mnemonicLanguage
        prefillScheme = scheme
    }

    private val _tokenConfigResult = MutableStateFlow<TokenConfigResult?>(null)
    val tokenConfigResult = _tokenConfigResult.asStateFlow()

    private var tokenConfigResultId = 0

    var tokenInitialConfig: TokenConfig? = null
        private set

    fun setAccountData(accountType: AccountType, accountName: String, manualBackup: Boolean, fileBackup: Boolean) {
        this.accountType = accountType
        this.accountName = accountName
        this.manualBackup = manualBackup
        this.fileBackup = fileBackup
    }

    fun setTokenInitialConfig(config: TokenConfig?) {
        tokenInitialConfig = config
    }

    fun setTokenConfig(config: TokenConfig) {
        _tokenConfigResult.value = TokenConfigResult.Entered(nextTokenConfigResultId(), config)
        tokenInitialConfig = null
    }

    fun cancelTokenConfig() {
        _tokenConfigResult.value = TokenConfigResult.Cancelled(nextTokenConfigResultId())
        tokenInitialConfig = null
    }

    fun clearTokenConfigResult(id: Int) {
        if (_tokenConfigResult.value?.id == id) {
            _tokenConfigResult.value = null
        }
    }

    private fun nextTokenConfigResultId(): Int {
        tokenConfigResultId += 1
        return tokenConfigResultId
    }
}

sealed interface TokenConfigResult {
    val id: Int

    data class Entered(override val id: Int, val config: TokenConfig) : TokenConfigResult
    data class Cancelled(override val id: Int) : TokenConfigResult
}
