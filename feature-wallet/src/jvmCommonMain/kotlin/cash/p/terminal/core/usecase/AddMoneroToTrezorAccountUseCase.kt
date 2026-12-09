package cash.p.terminal.core.usecase

import cash.p.terminal.core.managers.MoneroDeviceWalletProvisioner
import cash.p.terminal.core.managers.WalletActivator
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.latestAccountOr
import cash.p.terminal.wallet.monero
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AddMoneroToTrezorAccountUseCase internal constructor(
    private val provisioner: MoneroDeviceWalletProvisioner,
    private val validateMoneroHeightUseCase: ValidateMoneroHeightUseCase,
    private val walletActivator: WalletActivator,
    private val accountManager: IAccountManager,
) {
    private val provisioningMutex = Mutex()

    suspend operator fun invoke(account: Account) {
        val provisionedAccount = provision(account)
        walletActivator.activateWalletsSuspended(provisionedAccount, listOf(TokenQuery.monero))
    }

    suspend fun provision(account: Account, restoreHeight: Long? = null): Account = provisioningMutex.withLock {
        val latestAccount = accountManager.latestAccountOr(account)
        check(latestAccount.type is AccountType.HardwareDevice) {
            "Monero device wallet requires a hardware account"
        }
        val walletPublicKey = provisioner.provision(
            account = latestAccount,
            restoreHeight = restoreHeight ?: validateMoneroHeightUseCase.getTodayHeight(),
        )
        // A Ledger is identified by its stored keys, which the Monero app was checked against before the wallet.
        val accountType = latestAccount.type as? AccountType.TrezorDevice ?: return@withLock latestAccount
        val updatedAccount = if (accountType.walletPublicKey.isNotEmpty()) {
            check(accountType.walletPublicKey == walletPublicKey) {
                "Connected Trezor passphrase wallet does not match the account"
            }
            latestAccount
        } else {
            latestAccount.copy(type = accountType.copy(walletPublicKey = walletPublicKey))
                .also(accountManager::update)
        }
        updatedAccount
    }
}
