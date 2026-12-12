package cash.p.terminal.shared.desktop.journal

import cash.p.terminal.feature.logging.settings.LoginJournalSecrets
import cash.p.terminal.modules.pin.core.ILockoutManager
import cash.p.terminal.modules.pin.core.LockoutState
import cash.p.terminal.shared.desktop.vault.DesktopStorageSession
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.vault.PasswordVault
import cash.p.terminal.vault.VaultAction
import cash.p.terminal.wallet.managers.ITransactionHiddenManager
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext

enum class JournalSecretOutcome { SUCCESS, WRONG_PASSWORD, LOCKED_OUT, PASSWORD_IN_USE, FAILED }

/**
 * The journal password, the delete-contacts password and the secure-reset password of the session root. None may equal
 * a vault password, and a wrong one counts into the lockout of the lock screen. Every operation wipes the passwords
 * handed to it.
 */
class DesktopLoginJournalSecrets(
    private val vault: DesktopVault,
    private val passwordVault: PasswordVault,
    private val lockoutManager: ILockoutManager,
    private val dispatcherProvider: DispatcherProvider,
    private val transactionHiddenManager: ITransactionHiddenManager,
) : LoginJournalSecrets {
    private val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override val changes: Flow<Unit> = changed

    override fun isJournalSecretSet(): Boolean = vault.openSession()?.rootSafe?.let(JournalPassword::isSet) ?: false

    override fun isDeleteContactsSecretSet(): Boolean = isSet(VaultAction.ERASE_CONTACTS)

    fun isSecureResetSet(): Boolean = isSet(VaultAction.SECURE_RESET)

    override fun disableJournalSecret() = change { JournalPassword.clear(it.rootSafe) }

    override fun disableDeleteContactsSecret() = change { disable(it, VaultAction.ERASE_CONTACTS) }

    /** The caller has already confirmed the wallet password, as Android does. */
    fun disableSecureReset() = change { disable(it, VaultAction.SECURE_RESET) }

    suspend fun setJournalPassword(password: CharArray) = operation(password) { session ->
        unlessTaken(session, password, owner = null) {
            JournalPassword.set(session.rootSafe, password, passwordVault)
        }
    }

    suspend fun verifyJournalPassword(password: CharArray) = operation(password) { session ->
        checked { JournalPassword.matches(session.rootSafe, password, passwordVault) } ?: JournalSecretOutcome.SUCCESS
    }

    suspend fun setDeleteContactsPassword(password: CharArray) = operation(password) { session ->
        installUnlessTaken(session, VaultAction.ERASE_CONTACTS, password)
    }

    suspend fun setSecureResetPassword(password: CharArray) = operation(password) { session ->
        installUnlessTaken(session, VaultAction.SECURE_RESET, password)
    }

    suspend fun verifyDeleteContactsPassword(password: CharArray) = operation(password) { session ->
        checkedDeleteContacts(session, password) ?: JournalSecretOutcome.SUCCESS
    }

    /** As on Android, turning it off takes the delete-contacts password itself. */
    suspend fun disableDeleteContactsPassword(password: CharArray) = operation(password) { session ->
        checkedDeleteContacts(session, password) ?: run {
            disable(session, VaultAction.ERASE_CONTACTS)
            JournalSecretOutcome.SUCCESS
        }
    }

    suspend fun changeDeleteContactsPassword(current: CharArray, new: CharArray) = operation(current, new) { session ->
        checkedDeleteContacts(session, current) ?: installUnlessTaken(session, VaultAction.ERASE_CONTACTS, new)
    }

    private fun checkedDeleteContacts(session: DesktopStorageSession, password: CharArray) =
        checked { passwordVault.matchesEraseTag(VaultAction.ERASE_CONTACTS, password, session.rootSlot) }

    /** Read from what the lock screen acts on: on exactly while the published tag is one this level put there. */
    private fun isSet(action: VaultAction): Boolean =
        vault.openSession()?.let { tagsInForce(it, action) }?.isNotEmpty() ?: false

    private fun installUnlessTaken(session: DesktopStorageSession, action: VaultAction, password: CharArray) =
        unlessTaken(session, password, TagOwner(session.chain.root, action)) { install(session, action, password) }

    /**
     * The copy goes in beside the one in force before the tag is published, so after a failure at any step the
     * switch still shows what the lock screen does with the old password or the new one.
     */
    private fun install(session: DesktopStorageSession, action: VaultAction, password: CharArray) {
        val tag = passwordVault.eraseTag(action, password, session.rootSlot)
        EraseTagCopies.write(session.rootSafe, action, tagsInForce(session, action) + tag)
        passwordVault.publishEraseTag(action, session.rootSlot, tag)
        tidying { EraseTagCopies.write(session.rootSafe, action, listOf(tag)) }
    }

    /** Off the moment the tag is noise; a copy left behind matches nothing. */
    private fun disable(session: DesktopStorageSession, action: VaultAction) {
        passwordVault.clearEraseTag(action, session.rootSlot)
        tidying { EraseTagCopies.clear(session.rootSafe, action) }
    }

    private fun tagsInForce(session: DesktopStorageSession, action: VaultAction): List<ByteArray> =
        EraseTagCopies.read(session.rootSafe, action)
            .filter { passwordVault.eraseTagEquals(action, session.rootSlot, it) }

    private inline fun unlessTaken(
        session: DesktopStorageSession,
        password: CharArray,
        owner: TagOwner?,
        apply: () -> Unit,
    ): JournalSecretOutcome {
        // A level that did not open could hold a verifier of the password.
        if (!session.chain.isComplete) return JournalSecretOutcome.FAILED
        if (passwordVault.opensAny(password) ||
            session.levels.matchesStoredVerifier(password, owner) ||
            isTransactionsHidePassword(password)
        ) {
            return JournalSecretOutcome.PASSWORD_IN_USE
        }
        apply()
        return JournalSecretOutcome.SUCCESS
    }

    private fun isTransactionsHidePassword(password: CharArray): Boolean =
        transactionHiddenManager.transactionHiddenFlow.value.transactionAutoHidePinExists &&
            transactionHiddenManager.isPinMatches(password.concatToString())

    /** Null when [matches]; otherwise the lock screen's lockout answers. */
    private inline fun checked(matches: () -> Boolean): JournalSecretOutcome? {
        if (lockoutManager.currentState is LockoutState.Locked) return JournalSecretOutcome.LOCKED_OUT
        if (matches()) {
            lockoutManager.dropFailedAttempts()
            return null
        }
        lockoutManager.didFailUnlock()
        return if (lockoutManager.currentState is LockoutState.Locked) {
            JournalSecretOutcome.LOCKED_OUT
        } else {
            JournalSecretOutcome.WRONG_PASSWORD
        }
    }

    /**
     * Under the vault lock: the vault file and the erase tags take one writer at a time. Readers are told on every
     * exit, since a step may have landed even when the caller was cancelled or a later step failed.
     */
    private suspend fun operation(
        vararg passwords: CharArray,
        block: (DesktopStorageSession) -> JournalSecretOutcome,
    ): JournalSecretOutcome = try {
        withContext(dispatcherProvider.io) {
            vault.exclusive { vault.openSession()?.let(block) ?: JournalSecretOutcome.FAILED }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.w(e) { "Journal secret operation failed" }
        JournalSecretOutcome.FAILED
    } finally {
        passwords.forEach { it.fill('\u0000') }
        changed.tryEmit(Unit)
    }

    private fun change(block: (DesktopStorageSession) -> Unit) {
        try {
            vault.exclusive { vault.openSession()?.let(block) }
        } finally {
            changed.tryEmit(Unit)
        }
    }
}

private val logger = Logger.withTag("LoginJournalSecrets")

/** For a step after which the state is already right either way. */
private inline fun tidying(block: () -> Unit) = try {
    block()
} catch (e: Exception) {
    logger.w(e) { "Removing a stale action tag copy failed" }
}
