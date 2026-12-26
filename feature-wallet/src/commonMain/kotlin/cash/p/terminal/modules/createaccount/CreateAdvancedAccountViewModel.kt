package cash.p.terminal.modules.createaccount

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.IAccountFactory
import cash.p.terminal.core.WalletOnboardingStorage
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.RestoreSettings
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.WalletActivator
import cash.p.terminal.core.managers.WordsManager
import cash.p.terminal.core.providers.PredefinedBlockchainSettingsProvider
import cash.p.terminal.core.managers.MoneroKitManager
import cash.p.terminal.core.usecase.MoneroWalletUseCase
import cash.p.terminal.modules.createaccount.humanentropy.toEntropyStrengthOrNull
import cash.p.terminal.modules.mnemonic.mnemonicLanguagesOrdered
import cash.p.terminal.resources.CreateWallet_Error_EmptyPassphrase
import cash.p.terminal.resources.CreateWallet_Error_InvalidConfirmation
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.create_wallet_error_failed
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.PassphraseValidator
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.data.MnemonicKind
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.isCompatibleWith
import cash.p.terminal.wallet.normalizeNFKD
import cash.p.terminal.wallet.slip39.Slip39AccountTypeFactory
import cash.p.terminal.wallet.slip39.Slip39SecretSize
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import cash.p.terminal.wallet.MnemonicScheme

/** What the create screen generates; BIP-39 lengths stay in [MnemonicKind], which also classifies restores. */
sealed interface WalletKind {
    data class Mnemonic(val kind: MnemonicKind) : WalletKind
    data class Shamir(val size: Slip39SecretSize) : WalletKind
}

sealed interface AdvancedDraftAction {
    data object Begin : AdvancedDraftAction
    data class SetName(val name: String) : AdvancedDraftAction
    data class SetKind(val kind: WalletKind) : AdvancedDraftAction
    data class SetLanguage(val language: Language) : AdvancedDraftAction
    data class SetPassphraseEnabled(val enabled: Boolean) : AdvancedDraftAction
    data class SetPassphrase(val value: String) : AdvancedDraftAction
    data class SetPassphraseConfirmation(val value: String) : AdvancedDraftAction
    data object Discard : AdvancedDraftAction
}

data class CreateAccountAdvancedDraft(
    val sessionId: Long,
    val name: String,
    val kind: WalletKind,
    val language: Language,
    val passphraseEnabled: Boolean,
    val passphrase: String,
    val passphraseConfirmation: String,
    val passphraseState: DataState.Error? = null,
    val passphraseConfirmState: DataState.Error? = null,
) {
    val isShamir: Boolean
        get() = kind is WalletKind.Shamir

    val isBip39: Boolean
        get() = (kind as? WalletKind.Mnemonic)?.kind?.toEntropyStrengthOrNull() != null

    val showPassphraseBlock: Boolean
        get() = kind != WalletKind.Mnemonic(MnemonicKind.Mnemonic25)

    val languageSelectionEnabled: Boolean
        get() = isBip39

    val displayedLanguage: Language
        get() = if (languageSelectionEnabled) language else Language.English

    val isPassphraseValid: Boolean
        get() = !showPassphraseBlock || !passphraseEnabled || (
            passphrase.isNotBlank() &&
                passphraseState == null &&
                passphraseConfirmState == null &&
                passphrase == passphraseConfirmation
            )

    val canEnterHumanEntropy: Boolean
        get() = isBip39 && isPassphraseValid
}

/** Creates a new account and its restore points; shared by the create screen and the emergency transfer. */
class CreateMnemonicAccountUseCase(
    private val accountFactory: IAccountFactory,
    private val wordsManager: WordsManager,
    private val accountManager: IAccountManager,
    private val predefinedBlockchainSettingsProvider: PredefinedBlockchainSettingsProvider,
    private val restoreSettingsManager: RestoreSettingsManager,
) {
    fun mnemonic(wordCount: Int, language: Language, passphrase: String): AccountType.Mnemonic =
        mnemonic(wordsManager.generateWords(wordCount, language), passphrase)

    fun mnemonic(entropy: ByteArray, language: Language, passphrase: String): AccountType.Mnemonic =
        mnemonic(wordsManager.generateWords(entropy, language), passphrase)

    private fun mnemonic(words: List<String>, passphrase: String) =
        AccountType.Mnemonic(words.map { it.normalizeNFKD() }, passphrase.normalizeNFKD(), MnemonicScheme.Standard)

    fun account(name: String, type: AccountType): Account = accountFactory.account(
        name = name,
        type = type,
        origin = AccountOrigin.Created,
        backedUp = false,
        fileBackedUp = false,
    )

    /** Saves [account] and the birthdays its chains need before their first sync; enables no wallets. */
    fun save(account: Account, updateActive: Boolean = true) {
        accountManager.save(account, updateActive)
        val accountType = account.type

        if (accountType is AccountType.MnemonicMonero) {
            val restoreSettings = RestoreSettings()
            restoreSettings.birthdayHeight = accountType.height
            restoreSettingsManager.save(restoreSettings, account, BlockchainType.Monero)
        }
        if (accountType is AccountType.Mnemonic) {
            predefinedBlockchainSettingsProvider.prepareNew(account, BlockchainType.Zcash)
        }
        if (accountType is SeedAccountType) {
            predefinedBlockchainSettingsProvider.prepareNew(account, BlockchainType.Monero)
        }
    }
}

class CreateAdvancedAccountViewModel(
    accountFactory: IAccountFactory,
    private val createAccountUseCase: CreateMnemonicAccountUseCase,
    private val accountManager: IAccountManager,
    private val walletActivator: WalletActivator,
    private val passphraseValidator: PassphraseValidator,
    private val localStorage: WalletOnboardingStorage,
    private val slip39AccountTypeFactory: Slip39AccountTypeFactory,
) : ViewModel() {

    private var passphrase = ""
    private var passphraseConfirmation = ""
    private var nextDraftSessionId = 1L

    val passphraseTermsAgreed: Boolean
        get() = localStorage.passphraseTermsAgreed

    var loading by mutableStateOf(false)
        private set

    val walletKinds: List<WalletKind> =
        MnemonicKind.entries.filter { it != MnemonicKind.Unknown }.map(WalletKind::Mnemonic) +
            Slip39SecretSize.entries.map(WalletKind::Shamir)
    val mnemonicLanguages = mnemonicLanguagesOrdered

    private val moneroWalletUseCase: MoneroWalletUseCase by lazy { getKoinInstance<MoneroWalletUseCase>() }
    private val moneroKitManager: MoneroKitManager by lazy { getKoinInstance<MoneroKitManager>() }

    val defaultAccountName = accountFactory.getNextAccountName()
    private var rawAccountName by mutableStateOf(defaultAccountName)
    val accountNameInput: String
        get() = rawAccountName
    val accountName: String
        get() = rawAccountName.ifBlank { defaultAccountName }

    var selectedKind by mutableStateOf<WalletKind>(WalletKind.Mnemonic(MnemonicKind.Mnemonic12))
        private set

    val isShamir: Boolean
        get() = selectedKind is WalletKind.Shamir

    val entropyStrength: Mnemonic.EntropyStrength?
        get() = (selectedKind as? WalletKind.Mnemonic)?.kind?.toEntropyStrengthOrNull()

    var selectedLanguage by mutableStateOf(Language.English)
        private set

    val languageSelectionEnabled: Boolean
        get() = selectedKind.let { it is WalletKind.Mnemonic && it != MONERO_KIND }

    val displayedLanguage: Language
        get() = if (languageSelectionEnabled) selectedLanguage else Language.English

    val showPassphraseBlock: Boolean
        get() = selectedKind != MONERO_KIND

    var passphraseEnabled by mutableStateOf(false)
        private set

    var passphraseConfirmState by mutableStateOf<DataState.Error?>(null)
        private set

    var passphraseState by mutableStateOf<DataState.Error?>(null)
        private set

    var advancedDraft by mutableStateOf<CreateAccountAdvancedDraft?>(null)
        private set

    var success by mutableStateOf<AccountType?>(null)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    fun createMnemonicAccount() = viewModelScope.launch {
        if (loading || (showPassphraseBlock && passphraseEnabled && passphraseIsInvalid())) {
            return@launch
        }
        persistAndActivate { newAccountType(selectedKind) }
    }

    suspend fun createAccountFromEntropy(entropy: ByteArray): Boolean = try {
        persistAndActivate { mnemonicAccountTypeFromEntropy(entropy) }
    } finally {
        entropy.fill(0)
    }

    fun onAdvancedAction(action: AdvancedDraftAction) {
        when (action) {
            AdvancedDraftAction.Begin -> {
                if (advancedDraft != null) return
                val snapshot = CreateAccountAdvancedDraft(
                    sessionId = nextDraftSessionId++,
                    name = rawAccountName,
                    kind = selectedKind,
                    language = selectedLanguage,
                    passphraseEnabled = passphraseEnabled,
                    passphrase = passphrase,
                    passphraseConfirmation = passphraseConfirmation,
                )
                advancedDraft = validateDraftPassphrase(snapshot)
            }

            AdvancedDraftAction.Discard -> advancedDraft = null
            else -> updateActiveDraft(action)
        }
    }

    fun commitAdvancedDraft(): Boolean {
        val current = advancedDraft ?: return false
        val validated = validateDraftPassphrase(current)
        if (!validated.isPassphraseValid) {
            advancedDraft = validated
            return false
        }
        rawAccountName = validated.name
        selectedKind = validated.kind
        selectedLanguage = validated.language
        val keepPassphrase = validated.showPassphraseBlock && validated.passphraseEnabled
        passphraseEnabled = keepPassphrase
        passphrase = if (keepPassphrase) validated.passphrase else ""
        passphraseConfirmation = if (keepPassphrase) validated.passphraseConfirmation else ""
        passphraseState = null
        passphraseConfirmState = null
        advancedDraft = null
        return true
    }

    fun onChangeAccountName(name: String) {
        rawAccountName = name
    }

    fun onChangePassphrase(v: String) {
        passphrase = v
        passphraseState = passphraseValidator.forbiddenCharactersError(v, slip39 = isShamir)?.let(::errorState)
    }

    fun onChangePassphraseConfirmation(v: String) {
        passphraseConfirmState = null
        passphraseConfirmation = v
    }

    fun setKind(kind: WalletKind) {
        selectedKind = kind
        // Hiding the block drops its fields; a kept passphrase would be applied without being shown.
        if (!showPassphraseBlock) setPassphraseEnabledState(false)
    }

    fun setMnemonicLanguage(language: Language) {
        if (languageSelectionEnabled) {
            selectedLanguage = language
        }
    }

    fun shouldConfirmNonEnglishMnemonic(): Boolean {
        return languageSelectionEnabled && selectedLanguage != Language.English
    }

    fun setPassphraseEnabledState(enabled: Boolean) {
        passphraseEnabled = enabled
        if (!enabled) {
            passphrase = ""
            passphraseConfirmation = ""
        }
    }

    fun onSuccessMessageShown() {
        success = null
    }

    fun onErrorShown() {
        error = null
    }

    private fun updateActiveDraft(action: AdvancedDraftAction) {
        val current = advancedDraft ?: return
        val next = when (action) {
            is AdvancedDraftAction.SetName -> current.copy(name = action.name)
            is AdvancedDraftAction.SetKind -> {
                val updated = current.copy(kind = action.kind)
                if (!updated.showPassphraseBlock) updated.clearPassphrase() else updated
            }

            is AdvancedDraftAction.SetLanguage -> {
                if (current.languageSelectionEnabled) current.copy(language = action.language) else current
            }

            is AdvancedDraftAction.SetPassphraseEnabled -> {
                if (action.enabled) current.copy(passphraseEnabled = true) else current.clearPassphrase()
            }

            is AdvancedDraftAction.SetPassphrase -> current.copy(passphrase = action.value)
            is AdvancedDraftAction.SetPassphraseConfirmation -> current.copy(passphraseConfirmation = action.value)
            AdvancedDraftAction.Begin,
            AdvancedDraftAction.Discard,
            -> current
        }
        advancedDraft = validateDraftPassphrase(next)
    }

    private fun CreateAccountAdvancedDraft.clearPassphrase(): CreateAccountAdvancedDraft = copy(
        passphraseEnabled = false,
        passphrase = "",
        passphraseConfirmation = "",
        passphraseState = null,
        passphraseConfirmState = null,
    )

    private fun validateDraftPassphrase(draft: CreateAccountAdvancedDraft): CreateAccountAdvancedDraft {
        if (!draft.showPassphraseBlock || !draft.passphraseEnabled) {
            return draft.copy(passphraseState = null, passphraseConfirmState = null)
        }
        val (passError, confirmError) = validatePassphraseFields(
            passphrase = draft.passphrase,
            confirmation = draft.passphraseConfirmation,
            isShamir = draft.isShamir,
        )
        return draft.copy(
            passphraseState = passError,
            passphraseConfirmState = confirmError,
        )
    }

    private fun passphraseIsInvalid(): Boolean {
        // Re-checked against the current kind: the text may have been typed under a looser character rule.
        val (passError, confirmError) = validatePassphraseFields(
            passphrase = passphrase,
            confirmation = passphraseConfirmation,
            isShamir = isShamir,
        )
        passphraseState = passError
        if (passError != null) {
            return true
        }
        passphraseConfirmState = confirmError
        return confirmError != null
    }

    private fun validatePassphraseFields(
        passphrase: String,
        confirmation: String,
        isShamir: Boolean,
    ): Pair<DataState.Error?, DataState.Error?> {
        val forbiddenError = passphraseValidator.forbiddenCharactersError(passphrase, slip39 = isShamir)
        val passphraseError = forbiddenError
            ?: Res.string.CreateWallet_Error_EmptyPassphrase.takeIf { passphrase.isBlank() }
        val confirmError = Res.string.CreateWallet_Error_InvalidConfirmation.takeIf {
            passphrase.isNotBlank() && passphrase != confirmation
        }
        return passphraseError?.let(::errorState) to confirmError?.let(::errorState)
    }

    private fun errorState(message: StringResource) = DataState.Error(Exception(Translator.getString(message)))

    private suspend fun persistAndActivate(createAccountType: suspend () -> AccountType?): Boolean {
        if (loading || success != null) return false
        loading = true
        return try {
            val accountType = createAccountType() ?: return false
            withContext(NonCancellable) {
                val account = createAccountUseCase.account(accountName, accountType)
                try {
                    // Activated only once complete, so a rollback leaves the previous active wallet in place.
                    createAccountUseCase.save(account, updateActive = false)
                    activateDefaultWallets(account)
                    accountManager.setActiveAccountId(account.id)
                } catch (e: Throwable) {
                    // A retry would otherwise save a second account with the same keys.
                    discardPartialAccount(account)
                    throw e
                }
                success = accountType
                true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.withTag("CreateAdvancedAccountViewModel").e(e) { "Failed to persist new wallet" }
            error = Translator.getString(Res.string.create_wallet_error_failed)
            false
        } finally {
            loading = false
        }
    }

    private suspend fun discardPartialAccount(account: Account) {
        try {
            accountManager.delete(account.id)
        } catch (e: Exception) {
            Logger.withTag("CreateAdvancedAccountViewModel").e(e) { "Failed to roll back new wallet" }
        }
    }

    private suspend fun activateDefaultWallets(account: Account) {
        val tokenQueries = if (account.type is AccountType.MnemonicMonero) {
            listOf(TokenQuery(BlockchainType.Monero, TokenType.Native))
        } else {
            getDefaultTokens(account.type)
        }
        walletActivator.activateWalletsSuspended(account, tokenQueries)
    }

    private fun getDefaultTokens(accountType: AccountType) = TokenQuery.defaultTokenQueries.filter {
        accountType.isCompatibleWith(it.blockchainType, it.tokenType)
    }

    private suspend fun newAccountType(kind: WalletKind): AccountType? {
        if (kind == MONERO_KIND) return moneroKitManager.replaceNativeWallet { moneroWalletUseCase.createNew() }
        return try {
            when (kind) {
                is WalletKind.Shamir -> slip39AccountTypeFactory.createNew(kind.size, passphrase.normalizeNFKD())
                is WalletKind.Mnemonic -> mnemonicAccountType(kind.kind.wordsCount)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.withTag("CreateAdvancedAccountViewModel").e(e) { "Failed to generate a new wallet" }
            error = Translator.getString(Res.string.create_wallet_error_failed)
            null
        }
    }

    private fun mnemonicAccountType(wordCount: Int): AccountType.Mnemonic =
        createAccountUseCase.mnemonic(wordCount, selectedLanguage, activePassphrase)

    private fun mnemonicAccountTypeFromEntropy(entropy: ByteArray): AccountType.Mnemonic? {
        val expectedBytes = entropyStrength?.let { it.entropyLength / 8 }
        if (expectedBytes == null || entropy.size != expectedBytes) {
            error = Translator.getString(Res.string.create_wallet_error_failed)
            return null
        }
        return try {
            createAccountUseCase.mnemonic(entropy, selectedLanguage, activePassphrase)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.withTag("CreateAdvancedAccountViewModel").e(e) { "Failed to derive mnemonic from entropy" }
            error = Translator.getString(Res.string.create_wallet_error_failed)
            null
        }
    }

    private val activePassphrase: String
        get() = if (showPassphraseBlock && passphraseEnabled) passphrase else ""

    private companion object {
        val MONERO_KIND = WalletKind.Mnemonic(MnemonicKind.Mnemonic25)
    }
}
