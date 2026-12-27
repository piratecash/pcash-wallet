package cash.p.terminal.shared.desktop

import cash.p.terminal.core.managers.TonConnectManager
import androidx.compose.runtime.Composable
import cash.p.terminal.core.NonFatalReporter
import cash.p.terminal.core.StorageLockedException
import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.core.WalletOnboardingStorage
import cash.p.terminal.core.managers.BeamResetMarker
import cash.p.terminal.core.managers.KitStorageNaming
import cash.p.terminal.core.managers.PlatformAccountDataCleaner
import cash.p.terminal.core.managers.TonHardwareSigners
import cash.p.terminal.core.providers.AddressResolutionConfig
import cash.p.terminal.core.storage.desktop.LevelSetting
import cash.p.terminal.core.storage.desktop.VaultSafeDao
import cash.p.terminal.core.usecase.MoneroWalletStorage
import cash.p.terminal.core.usecase.walletsRootOrNull
import cash.p.terminal.modules.balance.BalancePlatformActions
import cash.p.terminal.modules.balance.openDAppLink
import cash.p.terminal.modules.contacts.DeleteContactsPinSettings
import cash.p.terminal.modules.walletconnect.ConnectionLinkResult
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.network.data.EncodedSecrets
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.desktop.vault.DesktopVaultFiles
import cash.p.terminal.shared.desktop.vault.KitDecoys
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountDeletionBlockedException
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.useCases.IGetMoneroWalletFilesNameUseCase
import cash.p.terminal.wallet.useCases.IRemoveMoneroWalletFilesUseCase
import cash.p.terminal.wallet.useCases.MoneroWalletFiles
import co.touchlab.kermit.Logger
import com.tonapps.blockchain.ton.contract.HashSigner
import io.horizontalsystems.core.DesktopSettingsStore
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IThirdKeyboard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom

/** No store rating; the app content is not composed while locked. */
class DesktopBalancePlatformActions(
    private val walletConnectEntry: WalletConnectEntry,
    private val tonConnectManager: TonConnectManager,
) : BalancePlatformActions {
    override val appLocked: StateFlow<Boolean> = MutableStateFlow(false)
    override val connectionsSupported = true

    override suspend fun openConnectionLink(text: String, scope: CoroutineScope): ConnectionLinkResult? =
        openDAppLink(text, scope, walletConnectEntry, tonConnectManager)

    override fun onBalancePageActive() = Unit
    override fun onBalancePageInactive() = Unit
}

/** TON has no Trezor signer and desktop has no cards, so no hardware account reaches the TON kit. */
object DesktopNoTonHardwareSigners : TonHardwareSigners {
    override fun cardHashSigner(hardwarePublicKey: HardwarePublicKey): HashSigner =
        throw UnsupportedAccountException()
}

/** The SMS notification settings this would clear exist only on Android. */
object DesktopPlatformAccountDataCleaner : PlatformAccountDataCleaner {
    override fun clear(accountId: String) = Unit
}

/** Readable before the vault exists (the intro needs it) and cleared by the wipe with the other settings. */
class DesktopWalletOnboardingStorage(private val settingsStore: DesktopSettingsStore) : WalletOnboardingStorage {
    override var termsAccepted: Boolean
        get() = settingsStore.flag(TERMS_ACCEPTED) ?: false
        set(value) = settingsStore.setFlag(TERMS_ACCEPTED, value)

    override var mainShowedOnce: Boolean
        get() = settingsStore.flag(MAIN_SHOWED_ONCE) ?: false
        set(value) = settingsStore.setFlag(MAIN_SHOWED_ONCE, value)

    override var passphraseTermsAgreed: Boolean
        get() = settingsStore.flag(PASSPHRASE_TERMS_AGREED) ?: false
        set(value) = settingsStore.setFlag(PASSPHRASE_TERMS_AGREED, value)

    override var safetyRulesAgreed: Boolean
        get() = settingsStore.flag(SAFETY_RULES_AGREED) ?: false
        set(value) = settingsStore.setFlag(SAFETY_RULES_AGREED, value)

    private companion object {
        const val TERMS_ACCEPTED = "termsAccepted"
        const val MAIN_SHOWED_ONCE = "mainShowedOnce"
        const val PASSPHRASE_TERMS_AGREED = "passphraseTermsAgreed"
        const val SAFETY_RULES_AGREED = "safetyRulesAgreed"
    }
}

/**
 * Wallet files live under the kits directory, so the wipe erases them. A wallet is created before its account
 * exists and its name is stored with the account, so the root is the same for all levels and opaque, not the
 * file names. The file password has no KeyStore to live in: it is random and stored in the account, in the
 * encrypted passphrase column.
 */
class DesktopMoneroWalletStorage(
    private val files: DesktopVaultFiles,
    private val storageNaming: KitStorageNaming,
) : MoneroWalletStorage {
    private val secureRandom = SecureRandom()

    override fun walletsRoot(): File =
        File(files.kitsDirectory, storageNaming.sharedResolver.resolve(MONERO_DIRECTORY)).apply { mkdirs() }

    override fun newWalletPassword(): String =
        ByteArray(PASSWORD_BYTES).also(secureRandom::nextBytes).joinToString("") { "%02x".format(it) }

    /** Named like the Monero decoys, so the file shows neither the account nor that it is a device's. */
    override fun deviceWalletBaseName(account: Account, attempt: Int): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("${account.id}:$attempt".toByteArray())
        val ageMs = Math.floorMod(ByteBuffer.wrap(digest).long, KitDecoys.MONERO_MAX_AGE_MS)
        return KitDecoys.moneroWalletName(ageMs)
    }

    private companion object {
        const val MONERO_DIRECTORY = "monero"
        const val PASSWORD_BYTES = 32
    }
}

object DesktopDeleteContactsPinSettings : DeleteContactsPinSettings {
    @Composable
    override fun Section(navigation: HSNavigation) = Unit
}

/** No crash reporting service on desktop: the report goes to the log. */
object DesktopNonFatalReporter : NonFatalReporter {
    private val logger = Logger.withTag("NonFatal")

    override fun report(error: Throwable, message: String) = logger.w(error) { message }
}

/** Desktop has no build types: the release endpoint, as the Android release build. */
object DesktopAddressResolutionConfig : AddressResolutionConfig {
    override val udnApiKey: String get() = EncodedSecrets.UDN_API_KEY
    override val blocksDecodedEthereumRpc = "https://api.blocksdecoded.com/v1/ethereum-rpc/mainnet"
}

/** A desktop keyboard is never a third-party IME, so there is nothing to warn about. */
object DesktopThirdKeyboard : IThirdKeyboard {
    override var isThirdPartyKeyboardAllowed: Boolean
        get() = true
        set(_) = Unit
}

/** Monero wallet files are the only kit files on desktop; the file password lives in the account row. */
class DesktopRemoveMoneroWalletFilesUseCase(
    private val storage: MoneroWalletStorage,
    private val getMoneroWalletFilesNameUseCase: IGetMoneroWalletFilesNameUseCase,
    private val dispatcherProvider: DispatcherProvider,
) : IRemoveMoneroWalletFilesUseCase {
    override suspend fun invoke(account: Account): Boolean =
        getMoneroWalletFilesNameUseCase(account)?.let { invoke(it) } ?: false

    override suspend fun invoke(walletInnerName: String): Boolean = withContext(dispatcherProvider.io) {
        storage.walletsRootOrNull()?.let { MoneroWalletFiles(File(it, walletInnerName)).delete() } ?: false
    }
}

/** In the safe of the session's root, which the wipe erases with the rest. */
class DesktopBeamResetMarker(private val vault: DesktopVault) : BeamResetMarker {
    override val isSet: Boolean get() = vault.openSession()?.rootSafe?.setting(RESET_PENDING) != null

    override fun set() = write { putSetting(LevelSetting(RESET_PENDING, true.toString())) }

    override fun clear() = write { deleteSetting(RESET_PENDING) }

    private fun write(change: VaultSafeDao.() -> Unit) = try {
        (vault.openSession() ?: throw StorageLockedException()).rootSafe.change()
    } catch (e: Exception) {
        throw AccountDeletionBlockedException(e)
    }

    private companion object {
        const val RESET_PENDING = "beamResetPending"
    }
}
