package cash.p.terminal.modules.manageaccount

import cash.p.terminal.core.getKoinInstance
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.adapters.zcash.ZcashKeyExporter
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.core.utils.MoneroSecretKeys
import cash.p.terminal.core.utils.MoneroWalletSeedConverter
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.modules.balance.headerNote
import cash.p.terminal.modules.emergencytransfer.canTakePartInEmergencyTransfer
import cash.p.terminal.modules.manageaccount.ManageAccountModule.BackupItem
import cash.p.terminal.modules.manageaccount.ManageAccountModule.KeyAction
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.canBeDuplicated
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationResult
import cash.p.terminal.wallet.isEligibleForTangemImport
import cash.p.terminal.wallet.isLedgerMnemonic
import cash.p.terminal.wallet.normalizedAccountName
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import cash.p.terminal.resources.BackupRecoveryPhrase_BackupRecomendedText
import cash.p.terminal.resources.BackupRecoveryPhrase_BackupRequiredText
import cash.p.terminal.resources.Res

class ManageAccountViewModel(
    val account: Account,
    private val accountManager: IAccountManager,
    private val hardwareCardVerificationManager: HardwareCardVerificationManager,
) : ViewModel() {
    val deletionState = AccountDeletionState()

    private val walletPlatformPages: WalletPlatformPages by lazy { getKoinInstance<WalletPlatformPages>() }
    private val walletManager: IWalletManager by lazy { getKoinInstance<IWalletManager>() }

    private val zcashKeyExporter: ZcashKeyExporter by lazy { getKoinInstance<ZcashKeyExporter>() }

    private val showCardVerification =
        account.type is AccountType.HardwareCard && hardwareCardVerificationManager.isSupported

    var viewState by mutableStateOf(
        ManageAccountModule.ViewState(
            title = account.name,
            newName = account.name,
            canSave = false,
            closeScreen = false,
            headerNote = account.headerNote(false),
            keyActions = emptyList(),
            backupActions = getBackupItems(account),
            signedHashes = (account.type as? AccountType.HardwareCard)?.signedHashes,
            canBeDuplicated = account.canBeDuplicated(),
            isLedgerMnemonic = account.type.isLedgerMnemonic,
            canEmergencyTransfer = account.canTakePartInEmergencyTransfer,
            canShowTransferToTangem = account.isEligibleForTangemImport(),
            canTransferToTangem = account.isEligibleForTangemImport() && account.hasAnyBackup,
            showCardVerification = showCardVerification,
            cardVerificationEnabled = showCardVerification &&
                hardwareCardVerificationManager.isVerificationEnabled(account.id),
            nfcEnabled = showCardVerification && hardwareCardVerificationManager.nfcEnabledFlow.value,
            isAppLocked = showCardVerification && hardwareCardVerificationManager.isAppLockedFlow.value,
        )
    )
        private set

    private var newName = account.name

    private val _accessCodeRecoveryPages = Channel<HSPage>(Channel.UNLIMITED)
    val accessCodeRecoveryPages = _accessCodeRecoveryPages.receiveAsFlow()

    private val _cardVerificationEvents = Channel<ManageAccountModule.CardVerificationEvent>(Channel.UNLIMITED)
    val cardVerificationEvents = _cardVerificationEvents.receiveAsFlow()

    private val moneroKeys: MoneroSecretKeys? by lazy {
        (account.type as? AccountType.MnemonicMonero)?.let {
            tryOrNull { MoneroWalletSeedConverter.getSecretKeys(it.words) }
        }
    }

    fun getMoneroViewKey(): String? = moneroKeys?.viewKey

    fun getMoneroSpendKey(): String? = moneroKeys?.spendKey

    init {
        viewModelScope.launch {
            viewState = viewState.copy(keyActions = getKeyActions(account))
            accountManager.accountsFlow
                .collect { handleUpdatedAccounts(it) }
        }
        if (showCardVerification) {
            viewModelScope.launch {
                hardwareCardVerificationManager.enabledAccountIdsFlow.collect { enabledIds ->
                    viewState = viewState.copy(cardVerificationEnabled = account.id in enabledIds)
                }
            }
            viewModelScope.launch {
                hardwareCardVerificationManager.nfcEnabledFlow.collect { nfcEnabled ->
                    viewState = viewState.copy(nfcEnabled = nfcEnabled)
                }
            }
            viewModelScope.launch {
                hardwareCardVerificationManager.isAppLockedFlow.collect { locked ->
                    viewState = viewState.copy(
                        isAppLocked = locked,
                        pendingCardVerificationToggle = if (locked) {
                            null
                        } else {
                            viewState.pendingCardVerificationToggle
                        },
                    )
                }
            }
        }
    }

    fun onCardVerificationToggleClick(targetEnabled: Boolean) {
        if (!showCardVerification || viewState.isScanningCard) return
        if (hardwareCardVerificationManager.isAppLockedFlow.value) return
        viewState = viewState.copy(pendingCardVerificationToggle = targetEnabled)
    }

    fun onDismissCardVerificationSheet() {
        if (viewState.isScanningCard) return
        viewState = viewState.copy(pendingCardVerificationToggle = null)
    }

    fun onConfirmCardVerificationToggle() {
        val targetEnabled = viewState.pendingCardVerificationToggle ?: return
        if (viewState.isScanningCard) return
        if (hardwareCardVerificationManager.isAppLockedFlow.value) return

        viewState = viewState.copy(isScanningCard = true)
        viewModelScope.launch {
            val result = try {
                hardwareCardVerificationManager.setVerificationEnabled(account, targetEnabled)
            } finally {
                viewState = viewState.copy(isScanningCard = false)
            }
            handleCardVerificationResult(result, targetEnabled)
        }
    }

    private fun handleCardVerificationResult(
        result: HardwareCardVerificationResult,
        targetEnabled: Boolean,
    ) {
        when (result) {
            HardwareCardVerificationResult.SUCCESS -> {
                viewState = viewState.copy(
                    pendingCardVerificationToggle = null,
                    cardVerificationEnabled = targetEnabled,
                )
                val event = if (targetEnabled) {
                    ManageAccountModule.CardVerificationEvent.Enabled
                } else {
                    ManageAccountModule.CardVerificationEvent.Disabled
                }
                _cardVerificationEvents.trySend(event)
            }

            HardwareCardVerificationResult.WRONG_CARD -> {
                viewState = viewState.copy(pendingCardVerificationToggle = null)
                _cardVerificationEvents.trySend(ManageAccountModule.CardVerificationEvent.WrongCard)
            }

            HardwareCardVerificationResult.CANCELLED_OR_FAILED -> {
                viewState = viewState.copy(pendingCardVerificationToggle = null)
                _cardVerificationEvents.trySend(ManageAccountModule.CardVerificationEvent.NotScanned)
            }

            HardwareCardVerificationResult.NFC_DISABLED,
            HardwareCardVerificationResult.ALREADY_IN_PROGRESS -> Unit
        }
    }

    private fun changeAccessCode() = viewModelScope.launch {
        walletPlatformPages.changeAccessCode()
    }

    private fun accessCodeRecovery() = viewModelScope.launch {
        walletPlatformPages.accessCodeRecovery()?.let { _accessCodeRecoveryPages.trySend(it) }
    }

    private fun forgotAccessCode() = viewModelScope.launch {
        val accessType = account.type as? AccountType.HardwareCard ?: return@launch
        walletPlatformPages.forgotAccessCode(accessType.cardId)
    }

    fun onActionClick(action: KeyAction) {
        when (action) {
            KeyAction.ResetToFactorySettings -> deleteAccount()
            KeyAction.ChangeAccessCode -> changeAccessCode()
            KeyAction.AccessCodeRecovery -> accessCodeRecovery()
            KeyAction.ForgotAccessCode -> forgotAccessCode()

            KeyAction.RecoveryPhrase,
            KeyAction.RecoveryPhraseMonero,
            KeyAction.PublicKeys,
            KeyAction.ViewKey,
            KeyAction.SpendKey,
            KeyAction.PrivateKeys -> Unit
        }
    }

    fun onChange(name: String) {
        newName = name.normalizedAccountName()
        val canSave = newName != account.name && newName.isNotEmpty()
        viewState = viewState.copy(
            canSave = canSave,
            newName = newName
        )
    }

    fun onSave() {
        accountManager.updateName(account.id, newName)
        viewState = viewState.copy(closeScreen = true)
    }

    fun onClose() {
        viewState = viewState.copy(closeScreen = false)
    }

    private fun deleteAccount() = viewModelScope.launch {
        if (deletionState.run { accountManager.delete(account.id) }) {
            viewState = viewState.copy(closeScreen = true)
        }
    }

    private fun getBackupItems(account: Account): List<BackupItem> {
        if (account.isWatchAccount || !account.supportsBackup) {
            return emptyList()
        }
        if (!account.type.hasRecoveryPhrase) {
            return listOf(BackupItem.LocalBackup(false))
        }

        val noBackup = !account.isBackedUp && !account.isFileBackedUp
        return buildList {
            add(BackupItem.ManualBackup(showAttention = !account.isBackedUp, completed = account.isBackedUp))
            if (account.type is AccountType.Slip39) add(BackupItem.ShamirBackup(showAttention = !account.isBackedUp))
            add(BackupItem.LocalBackup(showAttention = noBackup))
            add(
                BackupItem.InfoText(
                    if (noBackup) {
                        Res.string.BackupRecoveryPhrase_BackupRequiredText
                    } else {
                        Res.string.BackupRecoveryPhrase_BackupRecomendedText
                    }
                )
            )
        }
    }

    /** Manual backup shows words; key-based accounts have none to show. */
    private val AccountType.hasRecoveryPhrase: Boolean
        get() = this is SeedAccountType || this is AccountType.MnemonicMonero

    private suspend fun hasMoneroTokenEnabled(account: Account): Boolean {
        return walletManager.getWallets(account)
            .find {
                it.token.blockchainType == BlockchainType.Monero && it.token.type == TokenType.Native
            } != null
    }

    private fun moneroKeyActions(): List<KeyAction> = buildList {
        add(KeyAction.RecoveryPhrase)
        if (moneroKeys != null) {
            add(KeyAction.ViewKey)
            add(KeyAction.SpendKey)
        }
    }

    private suspend fun getKeyActions(account: Account): List<KeyAction> {
        if (!account.hasAnyBackup && account.supportsBackup) {
            return emptyList()
        }
        return when (account.type) {
            is SeedAccountType -> buildList {
                add(KeyAction.RecoveryPhrase)
                if (hasMoneroTokenEnabled(account)) {
                    add(KeyAction.RecoveryPhraseMonero)
                }
                add(KeyAction.PrivateKeys)
                add(KeyAction.PublicKeys)
            }

            is AccountType.MnemonicMonero -> moneroKeyActions()

            is AccountType.EvmPrivateKey -> listOf(
                KeyAction.PrivateKeys,
                KeyAction.PublicKeys,
            )

            is AccountType.StellarSecretKey -> listOf(
                KeyAction.PrivateKeys
            )

            is AccountType.HardwareCard -> listOf(
                KeyAction.AccessCodeRecovery,
                KeyAction.ChangeAccessCode,
                KeyAction.ForgotAccessCode,
                KeyAction.ResetToFactorySettings
            )

            is AccountType.HardwareDevice -> listOf()

            is AccountType.ZCashUfvKey,
            is AccountType.ZCashSaplingKey -> zcashKeyActions(account.type, zcashKeyExporter)

            is AccountType.EvmAddress,
            is AccountType.SolanaAddress,
            is AccountType.TronAddress,
            is AccountType.TonAddress,
            is AccountType.StellarAddress,
            is AccountType.ThorchainAddress,
            is AccountType.MayachainAddress,
            is AccountType.BitcoinAddress -> listOf()

            is AccountType.HdExtendedKey -> {
                if ((account.type as AccountType.HdExtendedKey).hdExtendedKey.isPublic) {
                    listOf(KeyAction.PublicKeys)
                } else {
                    listOf(KeyAction.PrivateKeys, KeyAction.PublicKeys)
                }
            }
        }
    }

    private suspend fun handleUpdatedAccounts(accounts: List<Account>) {
        val account = accounts.find { it.id == account.id }
        viewState = if (account != null) {
            val canShowTangemImport = account.isEligibleForTangemImport()
            viewState.copy(
                keyActions = getKeyActions(account),
                backupActions = getBackupItems(account),
                canShowTransferToTangem = canShowTangemImport,
                canTransferToTangem = canShowTangemImport && account.hasAnyBackup,
            )
        } else {
            viewState.copy(closeScreen = true)
        }
    }
}

/** Rows reflect what the exporter yields now; a later derivation failure is reported on the screen. */
internal suspend fun zcashKeyActions(
    type: AccountType,
    exporter: ZcashKeyExporter,
): List<KeyAction> = buildList {
    if (exporter.privateKeyTypes(type).isNotEmpty()) add(KeyAction.PrivateKeys)
    if (exporter.viewingKey(type) != null) add(KeyAction.PublicKeys)
}
