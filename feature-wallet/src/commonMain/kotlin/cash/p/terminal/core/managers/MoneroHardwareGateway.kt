package cash.p.terminal.core.managers

import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import com.piratecash.monero.signer.ExternalSignerRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job

/** Runs a Monero kit call with the account's hardware wallet registered as the kit's external signer. */
interface MoneroHardwareGateway {
    /** Verifies the device belongs to [account]; [block] receives the live wallet public key. */
    suspend fun <T> execute(account: Account, block: (String) -> T): T

    /**
     * [execute] for work nobody asked for: it must never prompt the user, on the phone or on the device.
     * Ledger: it never reaches the device while the app is in the background.
     */
    suspend fun <T> executeUnattended(account: Account, block: (String) -> T): T = execute(account, block)

    /**
     * [executeUnattended] whose caller gives the device up when [isUserOperationWaiting].
     * Ledger: gives the device up to a user operation by throwing LedgerSessionYieldedException.
     */
    suspend fun <T> executeYielding(account: Account, block: (String) -> T): T = executeUnattended(account, block)

    /** A user operation is waiting for the device that a running [executeYielding] block holds. */
    val isUserOperationWaiting: Boolean get() = false

    /** The device confirmed Live Refresh for [account] in the current session, so unattended work may resume it. */
    fun markLiveRefreshConfirmed(account: Account) = Unit

    /** Wipes the cached device sessions of every account not in [accountIds]. */
    fun retainSessions(accountIds: Set<String>) = Unit
}

/** The device of a Monero device wallet; choose per vendor with an exhaustive `when`, never an `else`. */
val Account.moneroHardwareDevice: AccountType.HardwareDevice
    get() = type as? AccountType.HardwareDevice ?: throw UnsupportedAccountException()

@OptIn(InternalCoroutinesApi::class)
suspend fun <T> withExternalSignerRegistration(
    registration: ExternalSignerRegistration,
    block: suspend () -> T,
): T {
    val cancellationHandle = currentCoroutineContext().job.invokeOnCompletion(
        onCancelling = true,
        invokeImmediately = true,
    ) { cause ->
        if (cause is CancellationException) {
            try {
                registration.signalCancellation()
            } catch (error: Throwable) {
                cause.addSuppressed(error)
            }
        }
    }
    return try {
        val outcome = try {
            RegistrationOutcome.Success(block())
        } catch (error: Throwable) {
            RegistrationOutcome.Failure(error)
        }
        val cleanupFailure = try {
            registration.release()
            null
        } catch (error: Throwable) {
            error
        }
        when (outcome) {
            is RegistrationOutcome.Success -> {
                if (cleanupFailure != null) {
                    throw cleanupFailure
                }
                outcome.value
            }

            is RegistrationOutcome.Failure -> {
                cleanupFailure?.let(outcome.error::addSuppressed)
                throw outcome.error
            }
        }
    } finally {
        cancellationHandle.dispose()
    }
}

private sealed interface RegistrationOutcome<out T> {
    data class Success<T>(val value: T) : RegistrationOutcome<T>
    data class Failure(val error: Throwable) : RegistrationOutcome<Nothing>
}
