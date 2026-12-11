package cash.p.terminal.core.managers

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType

/** Hands each operation to the gateway of the account's device vendor. */
class MoneroDeviceOperationGateway(
    private val trezor: MoneroTrezorOperationGateway,
    private val ledger: MoneroLedgerOperationGateway,
) : MoneroHardwareGateway {
    override suspend fun <T> execute(account: Account, block: (String) -> T): T =
        gatewayFor(account).execute(account, block)

    override suspend fun <T> executeUnattended(account: Account, block: (String) -> T): T =
        gatewayFor(account).executeUnattended(account, block)

    override suspend fun <T> executeYielding(account: Account, block: (String) -> T): T =
        gatewayFor(account).executeYielding(account, block)

    override val isUserOperationWaiting: Boolean
        get() = trezor.isUserOperationWaiting

    override fun markLiveRefreshConfirmed(account: Account) = gatewayFor(account).markLiveRefreshConfirmed(account)

    override fun retainSessions(accountIds: Set<String>) = trezor.retainSessions(accountIds)

    private fun gatewayFor(account: Account): MoneroHardwareGateway = when (account.moneroHardwareDevice) {
        is AccountType.TrezorDevice -> trezor
        is AccountType.LedgerDevice -> ledger
    }
}
