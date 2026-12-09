package cash.p.terminal.core.policy

import cash.p.terminal.core.usecase.AddMoneroToTrezorAccountUseCase
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.isMonero
import cash.p.terminal.wallet.useCases.ScanToAddUseCase
import kotlin.reflect.KClass

/** [scanners] holds the hardware types this platform supports; any other account adds nothing. */
class CompositeScanToAddUseCase(
    private val accountManager: IAccountManager,
    private val scanners: Map<KClass<out AccountType>, ScanToAddUseCase>,
    private val addMoneroToTrezorAccount: AddMoneroToTrezorAccountUseCase,
) : ScanToAddUseCase {

    override suspend fun addTokensByScan(
        blockchainsToDerive: List<TokenQuery>,
        cardId: String,
        accountId: String
    ): Boolean {
        val account = accountManager.account(accountId)
            ?: error("Account not found")
        val scanner = scanners[account.type::class] ?: return false
        return when (val accountType = account.type) {
            is AccountType.TrezorDevice -> {
                check(accountType.deviceId == cardId) {
                    "Trezor device does not match the selected account"
                }
                val publicKeyQueries = blockchainsToDerive.filterNot { it.isMonero }
                val publicKeysCreated = publicKeyQueries.isEmpty() ||
                    scanner.addTokensByScan(publicKeyQueries, cardId, accountId)
                if (blockchainsToDerive.any { it.isMonero }) addMoneroToTrezorAccount(account)
                publicKeysCreated
            }

            is AccountType.LedgerDevice -> {
                val keysCreated = scanner.addTokensByScan(blockchainsToDerive, cardId, accountId)
                // The Monero wallet is created from the device once its key is stored.
                if (blockchainsToDerive.any { it.isMonero }) addMoneroToTrezorAccount.provision(account)
                keysCreated
            }

            else -> scanner.addTokensByScan(blockchainsToDerive, cardId, accountId)
        }
    }
}
