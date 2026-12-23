package cash.p.terminal.modules.tonconnect

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.userMessage
import io.horizontalsystems.core.DispatcherProvider
import cash.p.terminal.core.managers.TonConnectManager
import cash.p.terminal.core.managers.TonConnectWalletId
import cash.p.terminal.core.managers.toTonWalletFullAccess
import cash.p.terminal.wallet.entities.TonWalletVersion
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IEnabledWalletStorage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.hardware_wallet_not_detected_error
import cash.p.terminal.resources.tangem_card_not_scanned_snackbar
import cash.p.terminal.resources.tangem_wrong_card_title
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.tonAsset
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationResult
import cash.p.terminal.wallet.supportsTonConnect
import com.tonapps.wallet.data.tonconnect.entities.DAppManifestEntity
import com.tonapps.wallet.data.tonconnect.entities.DAppRequestEntity
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.tonconnect.TonConnectKit
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TonConnectNewViewModel(
    uri: String,
    private val tonConnectManager: TonConnectManager,
    private val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
    private val accountManager: IAccountManager,
    private val enabledWalletStorage: IEnabledWalletStorage,
    private val dispatchers: DispatcherProvider,
    private val hardwareCardVerificationManager: HardwareCardVerificationManager,
) : ViewModelUiState<TonConnectNewUiState>() {

    private var manifest: DAppManifestEntity? = null
    private var accounts: List<Account> = listOf()
    private var account: Account? = null
    private var walletVersions: List<TonWalletVersion> = emptyList()
    private var walletVersion = TonWalletVersion.V4R2
    private var walletVersionsJob: Job? = null
    private var connectJob: Job? = null
    private var connecting = false
    private var finish = false
    private var error: Throwable? = null
    private var toast: String? = null

    // Comes from a QR code or deeplink, so it may be malformed.
    private val requestEntity: DAppRequestEntity? = try {
        TonConnectKit.readData(uri)
    } catch (_: Exception) {
        error = InvalidRequestError()
        null
    }

    override fun createState() = TonConnectNewUiState(
        manifest = manifest,
        accounts = accounts,
        account = account,
        walletVersions = walletVersions,
        walletVersion = walletVersion,
        connecting = connecting,
        finish = finish,
        error = error,
        toast = toast,
    )

    init {
        viewModelScope.launch {
            accountManager.accountsLoadedFlow.first { it }
            selectAccount()
            // The manifest is read through the selected account's kit.
            val account = account ?: return@launch
            requestEntity?.let { loadManifest(account.id, it.payload.manifestUrl) }
        }
    }

    private fun selectAccount() {
        accounts = accountManager.accounts.filter {
            it.supportsTonConnect()
        }

        accountManager.activeAccount?.let { activeAccount ->
            accounts.find { it.id == activeAccount.id }?.let {
                account = it
            } ?: run {
                account = accounts.firstOrNull()
            }
        }

        if (accounts.isEmpty()) {
            error = NoTonAccountError()
        }

        refreshWalletVersions()
    }

    /** The version choice is offered only to an account that already uses W5 for some token. */
    private fun refreshWalletVersions() {
        walletVersionsJob?.cancel()
        walletVersions = emptyList()
        walletVersion = TonWalletVersion.V4R2
        emitState()

        val account = account ?: return
        walletVersionsJob = viewModelScope.launch {
            val usesW5 = withContext(dispatchers.io) {
                enabledWalletStorage.enabledWallets(account.id).any {
                    TokenQuery.fromId(it.tokenQueryId)?.tonAsset?.version == TonWalletVersion.W5
                }
            }
            if (usesW5) {
                walletVersions = TonWalletVersion.entries
                emitState()
            }
        }
    }

    private fun loadManifest(accountId: String, url: String) {
        viewModelScope.launch(dispatchers.io) {
            for (attempt in 1..MAX_MANIFEST_RETRIES) {
                try {
                    manifest = tonConnectManager.getManifest(accountId, url)
                    if (error is NoManifestError) {
                        error = null
                    }
                    emitState()
                    return@launch
                } catch (e: Throwable) {
                    if (attempt < MAX_MANIFEST_RETRIES) {
                        delay(MANIFEST_RETRY_DELAY_MS)
                    } else {
                        error = NoManifestError(e.message)
                        emitState()
                    }
                }
            }
        }
    }

    fun onSelectAccount(account: Account) {
        this.account = account
        refreshWalletVersions()
    }

    fun onSelectWalletVersion(version: TonWalletVersion) {
        walletVersion = version
        emitState()
    }

    fun connect() {
        if (connecting) return

        connecting = true
        emitState()

        connectJob = viewModelScope.launch(dispatchers.io) {
            try {
                val requestEntity = checkNotNull(requestEntity) { "Invalid TON Connect request" }
                val manifest = manifest ?: throw NoManifestError()
                val account = account ?: throw IllegalArgumentException("Empty account")
                if (!verifyCardIfLocked(account)) {
                    connecting = false
                    emitState()
                    return@launch
                }
                val version = walletVersion

                tonConnectManager.connect(
                    account.id,
                    requestEntity,
                    manifest,
                    TonConnectWalletId(account.id, version).value,
                    account.toTonWalletFullAccess(
                        version,
                        hardwarePublicKeyStorage,
                        BlockchainType.Ton,
                    )
                )
                finish = true
            } catch (e: Throwable) {
                ensureActive()
                toast = e.userMessage
                connecting = false
            }

            emitState()
        }
    }

    private suspend fun verifyCardIfLocked(account: Account): Boolean {
        if (!hardwareCardVerificationManager.isAccountLocked(account)) return true
        return when (hardwareCardVerificationManager.verifyCard(account)) {
            HardwareCardVerificationResult.SUCCESS -> true
            HardwareCardVerificationResult.ALREADY_IN_PROGRESS -> false
            HardwareCardVerificationResult.WRONG_CARD -> {
                toast = Translator.getString(Res.string.tangem_wrong_card_title)
                false
            }
            HardwareCardVerificationResult.NFC_DISABLED -> {
                toast = Translator.getString(Res.string.hardware_wallet_not_detected_error)
                false
            }
            HardwareCardVerificationResult.CANCELLED_OR_FAILED -> {
                toast = Translator.getString(Res.string.tangem_card_not_scanned_snackbar)
                false
            }
        }
    }

    fun reject() {
        connectJob?.cancel()
        // Navigation is handled by onResult callback.
        // Do NOT set finish=true here — it would trigger a second
        // popBackStack via LaunchedEffect(uiState.finish) on top of
        // the one in onResult, double-popping the back stack.
    }

    fun onToastShow() {
        toast = null
        emitState()
    }
}

private const val MAX_MANIFEST_RETRIES = 3
private const val MANIFEST_RETRY_DELAY_MS = 1000L

sealed class TonConnectError : Error()
class NoManifestError(override val message: String? = null) : TonConnectError()
class NoTonAccountError : TonConnectError()
class InvalidRequestError : TonConnectError()

data class TonConnectNewUiState(
    val manifest: DAppManifestEntity?,
    val accounts: List<Account>,
    val account: Account?,
    val walletVersions: List<TonWalletVersion>,
    val walletVersion: TonWalletVersion,
    val connecting: Boolean,
    val finish: Boolean,
    val error: Throwable?,
    val toast: String?
) {
    val connectEnabled get() = error == null && account != null && !connecting
}
