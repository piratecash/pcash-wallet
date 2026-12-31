package cash.p.terminal.shared.desktop.vault

import cash.p.terminal.core.StorageLockedException
import cash.p.terminal.modules.pin.LevelOutcome
import cash.p.terminal.modules.pin.core.ILockoutManager
import cash.p.terminal.modules.pin.core.LockoutState
import cash.p.terminal.vault.CreateResult
import cash.p.terminal.vault.PasswordVault
import cash.p.terminal.vault.UnlockResult
import cash.p.terminal.vault.VaultAction
import cash.p.terminal.vault.VaultSession
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.PasswordlessMarkStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.Date
import kotlin.time.Duration.Companion.seconds

/**
 * The desktop password gate: owns the slot file, the storage session and the lockout counter.
 * Every operation takes ownership of the passwords handed to it and wipes them.
 */
class DesktopVault(
    private val files: DesktopVaultFiles,
    private val passwordVault: PasswordVault,
    private val lockoutManager: ILockoutManager,
    private val passwordlessMark: PasswordlessMarkStorage,
    private val preferencesReset: DesktopPreferencesReset,
    private val dispatcherProvider: DispatcherProvider,
    driverFactory: SqlCipherDriverFactory,
    checkpoints: StorageCheckpoints,
    private val walletLayer: Lazy<DesktopWalletLayer>,
    private val loginEvents: Lazy<VaultLoginEvents> = lazyOf(VaultLoginEvents.None),
    private val incompleteReset: Lazy<IncompleteResetHandler> = lazyOf(IncompleteResetHandler.None),
    noise: VaultNoise = VaultNoise(),
) {
    private val logger = Logger.withTag("DesktopVault")
    private val releaseScope = CoroutineScope(dispatcherProvider.io + SupervisorJob())

    /** Held by every vault operation; a coroutine takes it directly, blocking code goes through [exclusive]. */
    internal val mutex = Mutex()
    private val lock = object : VaultLock {
        override fun <T> exclusive(block: () -> T): T = runBlocking { mutex.withLock { block() } }
    }
    private val environment = StorageEnvironment(files, passwordVault, driverFactory, checkpoints, lock, noise)

    /** The login mailbox is part of the storage, but the journal works on it outside vault operations. */
    internal val mailbox get() = environment.mailbox

    private val session = MutableStateFlow<DesktopStorageSession?>(null)
    internal val sessions: StateFlow<DesktopStorageSession?> = session.asStateFlow()

    // Written and read under the mutex only.
    private var wipeStarted = false

    @Volatile
    internal var levelRelease: Job? = null
        private set

    private val _state = MutableStateFlow<DesktopVaultState>(
        if (passwordVault.exists()) DesktopVaultState.Locked else DesktopVaultState.NoVault
    )
    val state: StateFlow<DesktopVaultState> = _state.asStateFlow()

    private val _passwordEmpty = MutableStateFlow(false)

    /** Whether the last accepted password was empty; written before the session it opens is published. */
    val passwordEmpty: StateFlow<Boolean> = _passwordEmpty.asStateFlow()

    /** Lets the lock screen skip the silent attempt, and its spinner, when there is nothing to try. */
    val passwordlessHinted: Boolean get() = passwordlessMark.mainPasswordEmpty

    suspend fun create(password: CharArray): CreateOutcome =
        operation("create", CreateOutcome.FAILED, password) { createInternal(password) }

    /**
     * [silent] tries a password the lock screen did not ask for and leaves no trace when it does not open:
     * no lockout check or reset, no failed attempt, no journal entry, no contact erase.
     */
    suspend fun unlock(password: CharArray, silent: Boolean = false): UnlockOutcome {
        var admission: Admission = Admission.Done(UnlockOutcome.Failed)
        val outcome: UnlockOutcome
        try {
            operation("unlock", Unit, password) {
                // Silently: only the empty password, only from the lock screen, only after an empty one was accepted.
                val silentRefused = silent && (
                    password.isNotEmpty() ||
                        _state.value !is DesktopVaultState.Locked ||
                        !passwordlessMark.mainPasswordEmpty
                    )
                admission = if (silentRefused) {
                    Admission.Done(UnlockOutcome.Failed)
                } else {
                    admit(password, silent)
                }
            }
        } finally {
            // A password already accepted owns a key and maybe a half-made level change: it always finishes,
            // journal entry included, even when the published Unlocked state cancels the caller.
            outcome = withContext(NonCancellable + dispatcherProvider.io) {
                complete(admission).also { outcome ->
                    if (outcome == UnlockOutcome.Success && admission.enters) {
                        if (!silent && _passwordEmpty.value) markPasswordless(true)
                        session.value?.let(loginEvents.value::onEntered)
                    }
                }
            }
        }
        return outcome
    }

    /**
     * Re-asks the password inside the app, of this level only, or, with [matches], a secret kept outside the vault.
     * Failures count into the same lockout as unlock.
     */
    suspend fun verifyPassword(password: CharArray, matches: ((CharArray) -> Boolean)? = null): UnlockOutcome =
        operation("verifyPassword", UnlockOutcome.Failed, password) {
            if (matches != null) return@operation checkSecret(password, matches)
            when (val check = checkPassword(password, ::opensCurrentLevel)) {
                is PasswordCheck.Correct -> {
                    check.vaultSession.close()
                    UnlockOutcome.Success
                }
                is PasswordCheck.Rejected -> check.outcome()
            }
        }

    /** The persisted lockout, so a restarted unlock screen shows it before any attempt. */
    suspend fun lockedOutUntil(): Date? = withContext(dispatcherProvider.io) {
        (lockoutManager.currentState as? LockoutState.Locked)?.until
    }

    suspend fun changePassword(old: CharArray, new: CharArray): ChangePasswordOutcome =
        operation("changePassword", ChangePasswordOutcome.FAILED, old, new) { resealEnvelope(old, new) }

    /**
     * The storage of the current process: null before the first unlock or create and after a wipe or quit.
     * The lock does not close it, so screens and singletons that outlive a lock keep working.
     */
    fun openSession(): DesktopStorageSession? = session.value

    /** For changes to the open storage from outside a vault operation; blocks the calling thread. */
    internal fun <T> exclusive(block: () -> T): T = lock.exclusive(block)

    /** Covers the application with the unlock screen; the storage stays open until wipe or quit. */
    suspend fun lock() = mutex.withLock {
        if (_state.value is DesktopVaultState.Unlocked) _state.value = DesktopVaultState.Locked
    }

    /** App quit: covers the application first, then takes the data down. */
    suspend fun close() = mutex.withLock {
        if (_state.value is DesktopVaultState.Unlocked) _state.value = DesktopVaultState.Locked
        // Once the screen says locked, the keys have to go down even if the caller is cancelled.
        withContext(NonCancellable + dispatcherProvider.io) {
            try {
                if (session.value != null) walletLayer.value.onSessionClosing()
            } finally {
                closeSession()
            }
        }
    }

    suspend fun wipe(): WipeOutcome = operation("wipe", WipeOutcome.FAILED) { wipeInternal() }

    suspend fun setDuressPassword(password: CharArray): LevelOutcome =
        operation("setDuressPassword", LevelOutcome.FAILED, password) { requireLevels().setDuressPassword(password) }

    suspend fun createHiddenWallet(password: CharArray): LevelOutcome =
        operation("createHiddenWallet", LevelOutcome.FAILED, password) { requireLevels().createHidden(password) }

    suspend fun resolveHiddenPassword(password: CharArray): HiddenPasswordResolution =
        operation("resolveHiddenPassword", HiddenPasswordResolution.FAILED, password) {
            requireLevels().resolveHiddenPassword(password)
        }

    suspend fun duressAvailability(): DuressAvailability =
        operation("duressAvailability", DuressAvailability.UNAVAILABLE) { requireLevels().duressAvailability }

    private fun requireLevels(): LevelProvisioner = (session.value ?: throw StorageLockedException()).levels

    /** An empty password is possible only at creation. */
    private fun resealEnvelope(old: CharArray, new: CharArray): ChangePasswordOutcome {
        if (new.isEmpty()) return ChangePasswordOutcome.FAILED
        return when (val check = checkPassword(old, ::opensCurrentLevel)) {
            is PasswordCheck.Correct -> check.vaultSession.use { reseal(it, new) }
            is PasswordCheck.Wrong, PasswordCheck.ResetRequested -> ChangePasswordOutcome.WRONG_PASSWORD
            is PasswordCheck.LockedOut -> ChangePasswordOutcome.LOCKED_OUT
            PasswordCheck.Corrupted, PasswordCheck.LegacyFormat -> ChangePasswordOutcome.CORRUPTED
        }
    }

    /** An unopened level below may hold a journal password the new one must not equal. */
    private fun reseal(current: VaultSession, new: CharArray): ChangePasswordOutcome {
        val open = session.value
        if (open?.chain?.isComplete == false) return ChangePasswordOutcome.FAILED
        if (opensAnotherEnvelope(new, current) || open?.levels?.matchesStoredVerifier(new) == true) {
            return ChangePasswordOutcome.PASSWORD_IN_USE
        }
        checkNotNull(current.payload()).use { passwordVault.sealEnvelope(current.envelopeIndex, new, it) }
        _passwordEmpty.value = false
        markPasswordless(false)
        return ChangePasswordOutcome.SUCCESS
    }

    /** As Android's `isUnique`: a level may keep its own password, not take another's. */
    private fun opensAnotherEnvelope(password: CharArray, current: VaultSession): Boolean =
        when (val result = passwordVault.unlock(password)) {
            is UnlockResult.Success -> result.session.use { it.envelopeIndex != current.envelopeIndex }
            UnlockResult.EraseContacts, UnlockResult.SecureReset -> true
            UnlockResult.WrongPassword -> false
            UnlockResult.Corrupted, UnlockResult.LegacyFormat -> throw IOException("Vault file is unusable")
        }

    /** With no storage open there is no level to compare with: any password of the vault will do. */
    private fun opensCurrentLevel(candidate: VaultSession): Boolean =
        session.value?.let { it.levelOpenedBy(candidate) == it.rootLevel } ?: true

    private fun createInternal(password: CharArray): CreateOutcome {
        // A second press after a successful first one must not touch the storage it just created.
        if (_state.value !is DesktopVaultState.NoVault) return CreateOutcome.SUCCESS
        if (passwordVault.exists()) {
            _state.value = DesktopVaultState.Locked
            return CreateOutcome.SUCCESS
        }
        // Whatever the wipe outcome, only a new process may open the storage again.
        if (wipeStarted) return CreateOutcome.FAILED
        return createVault(password)
    }

    /** The state stays as it was while nothing has been published, so a retry starts over. */
    private fun createVault(password: CharArray): CreateOutcome {
        if (!deleteResidualData()) return CreateOutcome.FAILED
        var opened: DesktopStorageSession? = null
        val result = passwordVault.create(password) { created -> opened = createStorage(created) }
        val storage = opened
        if (result is CreateResult.Created && storage != null) {
            _passwordEmpty.value = password.isEmpty()
            publish(storage)
            markPasswordless(password.isEmpty())
            return CreateOutcome.SUCCESS
        }
        storage?.close()
        if (result !is CreateResult.AlreadyExists) return CreateOutcome.FAILED
        _state.value = DesktopVaultState.Locked
        return CreateOutcome.SUCCESS
    }

    /** Missing SQLCipher natives surface as a LinkageError; that is a storage failure like any other. */
    private fun createStorage(created: CreateResult.Created): DesktopStorageSession = try {
        DesktopStorageSession.create(created, environment)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw IOException("Creating the storage failed", e)
    } catch (e: LinkageError) {
        throw IOException("Creating the storage failed", e)
    }

    private fun publish(storage: DesktopStorageSession) {
        session.value = storage
        _state.value = DesktopVaultState.Unlocked(storage)
    }

    /** Same work for every password up to here; what the accepted one means decides what follows. */
    private fun admit(password: CharArray, silent: Boolean): Admission {
        // A second press after a successful first one must not open a second session over the open one.
        if (_state.value is DesktopVaultState.Unlocked) return Admission.Done(UnlockOutcome.Success)
        val check = if (silent) {
            checkPassword(password, counted = false) { _ ->
                markPasswordless(false)
                PasswordCheck.Wrong(attemptsLeft = null)
            }
        } else {
            checkPassword(password, rejected = ::refusedAtLockScreen)
        }
        val vaultSession = when (check) {
            is PasswordCheck.Correct -> check.vaultSession
            PasswordCheck.ResetRequested -> return Admission.Resetting(session.value, password.copyOf())
            is PasswordCheck.Rejected -> return Admission.Done(check.outcome())
        }
        // Before any publish below: whoever sees the session must see which password opened it.
        _passwordEmpty.value = password.isEmpty()
        val open = session.value ?: return Admission.Done(
            startSession(vaultSession, UnlockOutcome.Success, UnlockOutcome.StorageUnavailable),
            enters = true,
        )
        val level = open.levelOpenedBy(vaultSession)
        // Before the entry: only an open parent can repair its child's key.
        if (level != null) open.levels.linkEntryKeys()
        return when {
            // A level or journal that did not open earlier gets another chance through a full switch.
            level == open.rootLevel && open.chain.isComplete && open.journalReady -> {
                // The storage stayed open under the lock: the password only proves who came back.
                vaultSession.close()
                _state.value = DesktopVaultState.Unlocked(open)
                Admission.Done(UnlockOutcome.Success, enters = true)
            }
            level != null && level > open.rootLevel -> beginNarrowing(open, level, vaultSession)
            else -> Admission.Switching(open, vaultSession)
        }
    }

    /** The target is known, so a narrowing that cannot begin still reaches it by a cold start. */
    private fun beginNarrowing(open: DesktopStorageSession, level: Int, proof: VaultSession): Admission = try {
        walletLayer.value.onLevelNarrowing()
        Admission.Narrowing(open, open.narrowTo(level, proof), level)
    } catch (e: Exception) {
        logger.w(e) { "Narrowing the storage session failed" }
        Admission.Switching(open, proof)
    }

    private suspend fun complete(admission: Admission): UnlockOutcome = when (admission) {
        is Admission.Done -> admission.outcome
        is Admission.Narrowing -> completeNarrowing(admission)
        is Admission.Switching -> completeSwitch(admission)
        is Admission.Resetting -> try {
            completeReset(admission)
        } finally {
            admission.password.fill('\u0000')
        }
    }

    private suspend fun completeNarrowing(narrowing: Admission.Narrowing): UnlockOutcome {
        val open = narrowing.open
        try {
            // Before the screen opens: it must never show the accounts of the level above.
            walletLayer.value.onLevelNarrowed(narrowing.level)
        } catch (e: Exception) {
            logger.w(e) { "The wallet did not follow the level change" }
            closeWallet()
            mutex.withLock { if (session.value === open) closeSession() }
            return UnlockOutcome.StorageUnavailable
        }
        levelRelease = releaseScope.launch { releaseLevels(narrowing) }
        return mutex.withLock {
            if (session.value !== open) return@withLock UnlockOutcome.Failed
            _state.value = DesktopVaultState.Unlocked(open)
            UnlockOutcome.Success
        }
    }

    /** An adapter that does not stop must not keep the keys of the level above alive. */
    private suspend fun releaseLevels(narrowing: Admission.Narrowing) {
        awaitWalletRelease(narrowing.open.accountIds)
        mutex.withLock { narrowing.retired.close() }
    }

    private suspend fun completeSwitch(switching: Admission.Switching): UnlockOutcome {
        // Outside the mutex: stopping a kit may need it.
        closeWallet()
        awaitWalletRelease(emptySet())
        return mutex.withLock {
            if (session.value !== switching.open) {
                switching.vaultSession.close()
                return@withLock UnlockOutcome.Failed
            }
            closeSession()
            startSession(switching.vaultSession, UnlockOutcome.Success, UnlockOutcome.StorageUnavailable)
        }
    }

    /** As a switch, but the vault is erased and created again with the reset password in between. */
    private suspend fun completeReset(reset: Admission.Resetting): UnlockOutcome {
        // Outside the mutex: stopping a kit may need it.
        closeWallet()
        val released = awaitWalletRelease(emptySet())
        return mutex.withLock {
            // A wipe or a switch that came in between owns what follows.
            if (session.value !== reset.open || wipeStarted) return@withLock UnlockOutcome.Failed
            // Closed either way: a refused reset leaves the wallet released, so the next unlock loads it again.
            closeSession()
            if (released) eraseAndCreate(reset.password) else refuseReset()
        }
    }

    /** Until the slot file is gone the reset may still refuse and leave the wallet; past it, it only goes on. */
    private suspend fun eraseAndCreate(password: CharArray): UnlockOutcome {
        val erased = try {
            resetPreferences()
            deleteSlotFiles()
        } catch (e: Exception) {
            logger.w(e) { "The secure reset stopped before the erase" }
            false
        }
        if (!erased) return refuseReset()
        return if (forgetErasedVault()) createAfterReset(password) else failReset()
    }

    private suspend fun resetPreferences() {
        try {
            preferencesReset.resetStored(secureReset = true)
        } finally {
            // Also after a partial reset: no singleton may go on showing what the store no longer holds.
            walletLayer.value.onPreferencesReset()
        }
    }

    /**
     * The keys went with the slot file; this only drops what the process still holds of the old vault.
     * False when a library kept its files open: they stay for the next process to delete.
     */
    private suspend fun forgetErasedVault(): Boolean {
        // Journal entries queued before the reset must not land in the new vault's mailbox.
        mailbox.dropQueued()
        val released = releaseStorageFiles()
        if (released && !deleteStorageFiles()) {
            logger.w { "Storage files outlived the reset; creating the vault deletes them" }
        }
        bestEffort("Releasing the erased storage") { walletLayer.value.onStorageErased() }
        bestEffort("Dropping the failed attempts") { lockoutManager.dropFailedAttempts() }
        return released
    }

    private suspend fun releaseStorageFiles(): Boolean = try {
        walletLayer.value.onStorageErasing()
        true
    } catch (e: Exception) {
        logger.w(e) { "Closing the files of the erased storage failed" }
        false
    }

    /** Without the wipe guard of createInternal: the wallet was released above, before the erase. */
    private fun createAfterReset(password: CharArray): UnlockOutcome {
        val created = try {
            createVault(password)
        } catch (e: Exception) {
            logger.w(e) { "Creating the vault after the reset failed" }
            CreateOutcome.FAILED
        }
        if (created == CreateOutcome.FAILED) return failReset()
        bestEffort("Switching to the system language") { preferencesReset.applySystemLanguage() }
        return if (_state.value is DesktopVaultState.Unlocked) UnlockOutcome.Success else UnlockOutcome.Failed
    }

    /** Nothing readable of the old vault is left, and this process may not open a storage again. */
    private fun failReset(): UnlockOutcome {
        wipeStarted = true
        _state.value = DesktopVaultState.NoVault
        incompleteReset.value.restartAfterIncompleteReset()
        return UnlockOutcome.Failed
    }

    /** Counts as a wrong password; a counter that cannot be written must not leave the form waiting. */
    private fun refuseReset(): UnlockOutcome = try {
        refusedAtLockScreen(action = null).outcome()
    } catch (e: Exception) {
        logger.w(e) { "Counting the refused reset failed" }
        UnlockOutcome.WrongPassword(attemptsLeft = null)
    }

    private inline fun bestEffort(step: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            logger.w(e) { "$step failed" }
        }
    }

    /** A release left running could clean up what the next session loads; the session close covers its levels. */
    private suspend fun closeWallet() {
        releaseScope.coroutineContext.job.children.toList().forEach { it.cancelAndJoin() }
        walletLayer.value.onSessionClosing()
    }

    /** False when the wallet did not let go in time. */
    private suspend fun awaitWalletRelease(keptAccountIds: Set<String>): Boolean {
        val released = withTimeoutOrNull(WALLET_RELEASE_TIMEOUT) { walletLayer.value.awaitReleased(keptAccountIds) }
        if (released == null) logger.w { "The wallet did not release the accounts in time" }
        return released != null
    }

    /**
     * The slot check under the shared lockout counter; a correct password hands over its vault session.
     * Only the lock screen passes a [rejected] that acts on the action whose tag the password matched; an uncounted
     * check neither waits for nor resets the lockout.
     */
    private fun checkPassword(
        password: CharArray,
        accepts: (VaultSession) -> Boolean = { true },
        counted: Boolean = true,
        rejected: (action: VaultAction?) -> PasswordCheck.Rejected = { failedAttempt() },
    ): PasswordCheck {
        // Covers a request queued on the mutex before the lockout began.
        if (counted) {
            (lockoutManager.currentState as? LockoutState.Locked)?.let { return PasswordCheck.LockedOut(it.until) }
        }
        return when (val result = passwordVault.unlock(password)) {
            is UnlockResult.Success -> if (!accepts(result.session)) {
                result.session.close()
                failedAttempt()
            } else if (counted) {
                passwordAccepted(result.session)
            } else {
                PasswordCheck.Correct(result.session)
            }
            UnlockResult.WrongPassword -> rejected(null)
            UnlockResult.EraseContacts -> rejected(VaultAction.ERASE_CONTACTS)
            UnlockResult.SecureReset -> rejected(VaultAction.SECURE_RESET)
            UnlockResult.Corrupted -> PasswordCheck.Corrupted
            UnlockResult.LegacyFormat -> PasswordCheck.LegacyFormat
        }
    }

    private fun checkSecret(secret: CharArray, matches: (CharArray) -> Boolean): UnlockOutcome {
        (lockoutManager.currentState as? LockoutState.Locked)?.let { return UnlockOutcome.LockedOut(it.until) }
        if (!matches(secret)) return failedAttempt().outcome()
        lockoutManager.dropFailedAttempts()
        return UnlockOutcome.Success
    }

    /** The hint was wrong: the empty password does not open the main level. */
    /** Only a hint, so a failed write leaves at most one extra unlock screen or one extra silent attempt. */
    private fun markPasswordless(empty: Boolean) {
        try {
            passwordlessMark.mainPasswordEmpty = empty
        } catch (e: Exception) {
            logger.w(e) { "Storing the passwordless hint failed" }
        }
    }

    /** The delete-contacts password erases and then looks like any wrong password, lockout included. */
    private fun refusedAtLockScreen(action: VaultAction?): PasswordCheck.Rejected {
        if (action == VaultAction.SECURE_RESET) return PasswordCheck.ResetRequested
        if (action == VaultAction.ERASE_CONTACTS) eraseContacts()
        return failedAttempt().also { loginEvents.value.onFailedUnlock() }
    }

    private fun eraseContacts() {
        try {
            loginEvents.value.onEraseContacts()
        } finally {
            if (files.contactsFile.exists() && !files.contactsFile.delete()) logger.w { "The contacts file stayed" }
        }
    }

    private fun failedAttempt(): PasswordCheck.Rejected {
        lockoutManager.didFailUnlock()
        return when (val lockout = lockoutManager.currentState) {
            is LockoutState.Locked -> PasswordCheck.LockedOut(lockout.until)
            is LockoutState.Unlocked -> PasswordCheck.Wrong(lockout.attemptsLeft)
        }
    }

    /** The counter reset writes to disk, so its failure must not leave the fresh vault session open. */
    private fun passwordAccepted(vaultSession: VaultSession): PasswordCheck {
        try {
            lockoutManager.dropFailedAttempts()
        } catch (e: Throwable) {
            vaultSession.close()
            throw e
        }
        return PasswordCheck.Correct(vaultSession)
    }

    private fun <T> startSession(vaultSession: VaultSession, success: T, failure: T): T {
        // Whatever the wipe outcome, only a new process may open the storage again.
        if (wipeStarted) {
            vaultSession.close()
            logger.w { "Storage session refused: this process has started a wipe" }
            return failure
        }
        val opened = openStorage(vaultSession)
        if (opened == null) {
            _state.value = DesktopVaultState.Locked
            return failure
        }
        publish(opened)
        return success
    }

    /** Missing SQLCipher natives surface as a LinkageError; that is an open failure like any other. */
    private fun openStorage(vaultSession: VaultSession): DesktopStorageSession? {
        val cause = try {
            return DesktopStorageSession.open(vaultSession, environment)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        } catch (e: LinkageError) {
            e
        }
        logger.w(cause) { "Opening the storage session failed" }
        return null
    }

    /** Unpublished before it is closed, so no reader gets a session that is going down. */
    private fun closeSession() {
        val closing = session.value ?: return
        session.value = null
        closing.close()
    }

    private suspend fun wipeInternal(): WipeOutcome {
        wipeStarted = true
        _passwordEmpty.value = false
        try {
            if (session.value != null) walletLayer.value.onSessionClosing()
        } finally {
            closeSession()
            _state.value = DesktopVaultState.Locked
        }
        // Before the erase: a restart without slots must not find the old preferences.
        preferencesReset.resetStored()
        // Deleting the slots is the crypto-erase: without them neither the database nor kit keys open.
        if (!deleteSlotFiles()) return WipeOutcome.FAILED
        // Past this point the keys are gone, so a leftover file is data nobody can read.
        if (!deleteStorageFiles()) {
            logger.w { "Storage files outlived the wipe; the next create() deletes them" }
        }
        preferencesReset.applySystemLanguage()
        _state.value = DesktopVaultState.NoVault
        return WipeOutcome.SUCCESS
    }

    private fun deleteResidualData(): Boolean = deleteSlotFiles() && deleteStorageFiles()

    /** The canonical file last: while it is there nothing is erased, whichever temp copy could not go. */
    private fun deleteSlotFiles(): Boolean = delete(files.slotFiles().asReversed())

    private fun deleteStorageFiles(): Boolean {
        val databaseDeleted = delete(files.databaseFiles())
        val vaultDeleted = files.vaultDirectory.deleteRecursively()
        return files.kitsDirectory.deleteRecursively() && vaultDeleted && databaseDeleted
    }

    private fun delete(targets: List<File>): Boolean = targets.all { !it.exists() || it.delete() }

    private suspend fun <T> operation(
        name: String,
        failure: T,
        vararg passwords: CharArray,
        block: suspend () -> T,
    ): T = try {
        mutex.withLock {
            try {
                withContext(dispatcherProvider.io) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(e) { "Vault operation $name failed" }
                failure
            }
        }
    } finally {
        // Outside the lock on purpose: a request cancelled while queued owns its password too.
        passwords.forEach { it.fill('\u0000') }
    }

    private companion object {
        val WALLET_RELEASE_TIMEOUT = 30.seconds
    }
}

/** What an accepted password leads to; decided under the mutex, finished outside it. */
private sealed interface Admission {
    /** True when a password at the lock screen enters a level, not for a repeated press. */
    val enters: Boolean get() = true

    class Done(val outcome: UnlockOutcome, override val enters: Boolean = false) : Admission
    class Narrowing(val open: DesktopStorageSession, val retired: AutoCloseable, val level: Int) : Admission
    class Switching(val open: DesktopStorageSession, val vaultSession: VaultSession) : Admission

    /** [password] is a copy: the caller's is wiped when the vault operation ends, before the reset completes. */
    class Resetting(val open: DesktopStorageSession?, val password: CharArray) : Admission
}

private sealed interface PasswordCheck {
    class Correct(val vaultSession: VaultSession) : PasswordCheck

    sealed interface Rejected : PasswordCheck
    class Wrong(val attemptsLeft: Int?) : Rejected
    class LockedOut(val until: Date) : Rejected

    /** Only the lock screen asks for it: the password is a secure-reset password. */
    data object ResetRequested : Rejected
    data object Corrupted : Rejected
    data object LegacyFormat : Rejected
}

private fun PasswordCheck.Rejected.outcome(): UnlockOutcome = when (this) {
    is PasswordCheck.Wrong -> UnlockOutcome.WrongPassword(attemptsLeft)
    PasswordCheck.ResetRequested -> UnlockOutcome.WrongPassword(attemptsLeft = null)
    is PasswordCheck.LockedOut -> UnlockOutcome.LockedOut(until)
    PasswordCheck.Corrupted -> UnlockOutcome.Corrupted
    PasswordCheck.LegacyFormat -> UnlockOutcome.LegacyFormat
}
