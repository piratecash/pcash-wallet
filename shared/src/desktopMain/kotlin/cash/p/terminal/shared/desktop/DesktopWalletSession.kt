package cash.p.terminal.shared.desktop

import cash.p.terminal.core.PreferencesReloadable
import cash.p.terminal.core.StorageLockedException
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.core.managers.BitcoinKitDatabaseManager
import cash.p.terminal.core.managers.MoneroHardwareGateway
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.TonConnectManager
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.core.managers.WalletServicesStarter
import cash.p.terminal.ledger.domain.LedgerAppAccess
import cash.p.terminal.ledger.ethereum.LedgerTokenDescriptorSync
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.shared.desktop.vault.DesktopStorageSession
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.desktop.vault.DesktopVaultState
import cash.p.terminal.shared.desktop.vault.DesktopWalletLayer
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.managers.UserManager
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DesktopClipboardManager
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loads the wallet for every new storage session and drops it on wipe; a lock hides the UI only and changes nothing
 * here. The wallet services start on the first unlock only and then follow the accounts, whichever session holds them.
 */
class DesktopWalletSession(
    private val vault: DesktopVault,
    private val userManager: UserManager,
    private val accountManager: IAccountManager,
    private val contactsRepository: ContactsRepository,
    private val checkPremiumUseCase: Lazy<CheckPremiumUseCase>,
    private val walletServicesStarter: Lazy<WalletServicesStarter>,
    private val accountHolders: DesktopWalletAccountHolders,
    private val preferenceHolders: Lazy<List<PreferencesReloadable>>,
    private val dispatcherProvider: DispatcherProvider,
) : DesktopWalletLayer {
    private val logger = Logger.withTag("DesktopWalletSession")
    private val servicesStarted = AtomicBoolean(false)
    private val preferencesStale = AtomicBoolean(false)
    private val storageErased = AtomicBoolean(false)
    private val tonConnectStarted = AtomicBoolean(false)
    private val servicesMutex = Mutex()
    private var sessionOpen = false
    // Weak so a closed session's keys are never retained after vault unpublishes it.
    private var closingSession: WeakReference<DesktopStorageSession>? = null

    // Touched by the state collector only.
    private var loadedSession: DesktopStorageSession? = null

    fun start(scope: CoroutineScope): Job = scope.launch(dispatcherProvider.io) {
        vault.state.collect { state ->
            when (state) {
                is DesktopVaultState.Unlocked -> {
                    if (loadedSession !== state.session) {
                        loadedSession = state.session
                        onSessionOpened(state.session)
                    }
                    // Its own coroutine: the label sync waits on the network and must not hold up a wipe.
                    if (servicesStarted.compareAndSet(false, true)) {
                        launch { startWalletServices() }
                    } else if (storageErased.compareAndSet(true, false)) {
                        launch { restartErasedServices() }
                    }
                }
                DesktopVaultState.NoVault -> onWiped()
                DesktopVaultState.Locked -> accountHolders.onLocked()
            }
        }
    }

    override fun onLevelNarrowing() {
        accountHolders.onLevelNarrowing()
        if (checkPremiumUseCase.isInitialized()) checkPremiumUseCase.value.cancelWarmUp()
    }

    override suspend fun onLevelNarrowed(level: Int) {
        stopPremiumWarmUp()
        whileSessionOpen {
            userManager.setUserLevel(level)
            dropActiveAccountOfEmptyLevel(level)
            accountHolders.onLevelChanged()
            // The premium of a session lives in its root: it restarts from the new one.
            checkPremiumUseCase.value.startWarmUp()
        }
    }

    override suspend fun awaitReleased(keptAccountIds: Set<String>) {
        try {
            // Never built before the first unlock event: nothing of theirs can be running.
            if (!servicesStarted.get()) return
            accountHolders.awaitReleased(keptAccountIds)
        } finally {
            accountHolders.onReleaseEnded()
            withContext(NonCancellable) {
                servicesMutex.withLock {
                    if (sessionOpen && servicesStarted.get()) accountHolders.startDescriptorSync()
                }
            }
        }
    }

    /** Contacts stay: their file and the labels belong to the shared safe, the same for the session that follows. */
    override suspend fun onSessionClosing() {
        stopPremiumWarmUp()
        accountManager.unload()
        userManager.resetUserLevel()
        servicesMutex.withLock {
            closingSession = vault.openSession()?.let(::WeakReference)
            sessionOpen = false
            accountHolders.onSessionClosed()
        }
    }

    override fun onPreferencesReset() {
        // Some of them need the storage to be built, so before the first unlock this waits for the next session;
        // the menu may already hold one of them.
        if (servicesStarted.get()) reloadPreferences() else preferencesStale.set(true)
    }

    private fun reloadPreferences() = preferenceHolders.value.forEach(PreferencesReloadable::reload)

    override suspend fun onStorageErasing() = accountHolders.closeWalletConnect()

    override suspend fun onStorageErased() {
        // The services start once per process; a vault created in this one would never get what it lost.
        if (servicesStarted.get()) storageErased.set(true)
        stopPremiumWarmUp()
        accountManager.unload()
        contactsRepository.clear()
        userManager.resetUserLevel()
        // The terms too: a holder built after this reads the cleared store anyway.
        onPreferencesReset()
        // Not awaited: the clipboard wants the event thread, which may be waiting for the vault.
        dispatcherProvider.applicationScope.launch(dispatcherProvider.main) { accountHolders.clearCopiedSecret() }
    }

    /** From the session's own root: a narrowing may have overtaken this collector. */
    private suspend fun onSessionOpened(session: DesktopStorageSession) = whileSessionOpen {
        if (preferencesStale.compareAndSet(true, false)) reloadPreferences()
        // Before the level: its accounts bring adapters that read the offline flags at once.
        accountHolders.onSessionOpened()
        userManager.setUserLevel(session.rootLevel)
        accountHolders.onLevelChanged()
        checkPremiumUseCase.value.startWarmUp()
        servicesMutex.withLock {
            if (vault.openSession() === session && closingSession?.get() !== session) {
                closingSession = null
                sessionOpen = true
                if (servicesStarted.get()) startAccountHolderServicesLocked()
            }
        }
    }

    /** A saved selection of a deleted account makes setLevel keep the current one; a new load ignores it. */
    private fun dropActiveAccountOfEmptyLevel(level: Int) {
        if (accountManager.accounts.isEmpty() && accountManager.activeAccount != null) {
            accountManager.unload()
            accountManager.setLevel(level)
        }
    }

    private suspend fun startWalletServices() = whileSessionOpen {
        // Before the services: the cleanup of deleted accounts already uses the SDK.
        accountHolders.startWalletConnect()
        walletServicesStarter.value.start()
        servicesMutex.withLock {
            if (sessionOpen) startAccountHolderServicesLocked()
        }
    }

    private suspend fun restartErasedServices() = whileSessionOpen {
        accountHolders.startWalletConnect()
        walletServicesStarter.value.syncLabels()
    }

    private fun startAccountHolderServicesLocked() {
        if (tonConnectStarted.compareAndSet(false, true)) accountHolders.startTonConnect()
        accountHolders.startDescriptorSync()
    }

    private inline fun whileSessionOpen(block: () -> Unit) {
        try {
            block()
        } catch (e: StorageLockedException) {
            // A wipe right after the unlock closed the session; the NoVault state that follows cleans up.
            logger.w(e) { "Session closed while loading the wallet" }
        }
    }

    private suspend fun onWiped() {
        loadedSession = null
        onStorageErased()
        servicesMutex.withLock {
            closingSession = null
            sessionOpen = false
            accountHolders.stopDescriptorSync()
        }
    }

    private suspend fun stopPremiumWarmUp() {
        // Never built before an unlock: it reads the storage.
        if (checkPremiumUseCase.isInitialized()) checkPremiumUseCase.value.stopWarmUp()
    }
}

/** Ledger-owned per-session holders grouped so [DesktopWalletAccountHolders] stays compact. */
class DesktopLedgerSessionHolders(
    val tokenDescriptorSync: Lazy<LedgerTokenDescriptorSync>,
    val session: LedgerSession,
    val appAccess: LedgerAppAccess,
)

class DesktopHardwareSessionHolders(
    val moneroGateway: Lazy<MoneroHardwareGateway>,
    val ledger: DesktopLedgerSessionHolders,
)

class DesktopDappConnectors(
    val tonConnectManager: Lazy<TonConnectManager>,
    val walletConnect: Lazy<DesktopWalletConnect>,
)

/** The wallet services that keep per-account state beyond what follows the account flows on its own. */
class DesktopWalletAccountHolders(
    private val adapterManager: Lazy<IAdapterManager>,
    private val transactionAdapterManager: Lazy<TransactionAdapterManager>,
    private val offlineModeManager: Lazy<OfflineModeManager>,
    private val bitcoinKitDatabaseManager: Lazy<BitcoinKitDatabaseManager>,
    private val amlStatusManager: Lazy<AmlStatusManager>,
    private val dappConnectors: DesktopDappConnectors,
    private val hardware: DesktopHardwareSessionHolders,
    private val logGate: DesktopLogGate,
    private val clipboard: DesktopClipboardManager,
) {
    /** A recovery phrase copied from an account outlives it on the clipboard. Call on the event thread. */
    fun clearCopiedSecret() = clipboard.clearCopiedSecret()

    /** Until the release ends the kits above still log, and the router already points to the level below. */
    fun onLevelNarrowing() = logGate.releaseStarted()

    fun onReleaseEnded() = logGate.releaseEnded()

    suspend fun awaitReleased(keptAccountIds: Set<String>) {
        // First: a device session confirmed in a safe must not outlive it, even if the release below times out.
        hardware.moneroGateway.value.retainSessions(keptAccountIds)
        hardware.ledger.appAccess.retainProofs(keptAccountIds)
        hardware.ledger.session.close()
        stopDescriptorSync()
        adapterManager.value.awaitReleased(keptAccountIds)
        transactionAdapterManager.value.awaitReleased(keptAccountIds)
        offlineModeManager.value.retainAccounts(keptAccountIds)
        bitcoinKitDatabaseManager.value.retainAccounts(keptAccountIds)
        dappConnectors.tonConnectManager.value.retainAccounts(keptAccountIds)
    }

    /** A narrowing that fails before any release leaves no one to end it. */
    suspend fun onSessionClosed() {
        logGate.reset()
        WCDelegate.dropPendingProposal()
        stopDescriptorSync()
        hardware.ledger.appAccess.retainProofs(emptySet())
        hardware.ledger.session.close()
        if (dappConnectors.tonConnectManager.isInitialized()) {
            dappConnectors.tonConnectManager.value.retainAccounts(emptySet())
        }
        hardware.moneroGateway.value.retainSessions(emptySet())
    }

    /** As Android: nobody may approve later what was on screen when the wallet was locked. */
    fun onLocked() = WCDelegate.dropPendingProposal()

    suspend fun startWalletConnect() = dappConnectors.walletConnect.value.start()

    suspend fun closeWalletConnect() {
        if (dappConnectors.walletConnect.isInitialized()) dappConnectors.walletConnect.value.close()
    }

    fun startTonConnect() = dappConnectors.tonConnectManager.value.start()

    fun startDescriptorSync() = hardware.ledger.tokenDescriptorSync.value.start()

    suspend fun stopDescriptorSync() {
        if (hardware.ledger.tokenDescriptorSync.isInitialized()) hardware.ledger.tokenDescriptorSync.value.stop()
    }

    suspend fun onSessionOpened() = offlineModeManager.value.reload()

    /** Reads for the current level, so it comes after the level is set. */
    fun onLevelChanged() {
        amlStatusManager.value.reloadEnabled()
        // One that arrived under the lock belongs to the level that was locked.
        WCDelegate.dropPendingProposal()
    }
}
