package cash.p.terminal.modules.managewallets

import cash.p.terminal.core.usecase.AddMoneroToTrezorAccountUseCase
import cash.p.terminal.ledger.domain.LedgerScanToAddUseCase
import cash.p.terminal.ledger.monero.LEDGER_MONERO_APP
import cash.p.terminal.ledger.ui.ledgerErrorMessage
import cash.p.terminal.ledger.ui.ledgerSkippedAppsMessage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.platform_not_supported_yet
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.hardware.HardwareCancelledException
import cash.p.terminal.wallet.isMonero
import cash.p.terminal.wallet.latestAccountOr
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.Translator
import kotlinx.coroutines.CancellationException

/** Provisions public keys and optional Monero wallet setup for Ledger accounts. */
class LedgerHardwareWalletKeyProvisioner(
    private val addMoneroToTrezorAccount: AddMoneroToTrezorAccountUseCase,
    private val accountManager: IAccountManager,
    private val ledgerScanToAdd: LedgerScanToAddUseCase,
    private val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
) : HardwareWalletKeyProvisioner {

    private val logger = Logger.withTag("LedgerKeyProvisioner")

    override suspend fun provisionPublicKeys(
        account: Account,
        tokenQueries: List<TokenQuery>,
        moneroRestoreHeight: Long?,
    ): ProvisionResult {
        if (account.type !is AccountType.LedgerDevice) {
            return ProvisionResult.Failed(Translator.getString(Res.string.platform_not_supported_yet))
        }
        return try {
            val read = ledgerScanToAdd.scan(tokenQueries, account.id)
            val moneroReady = LEDGER_MONERO_APP !in read.skippedApps
            val refreshedAccount = accountManager.latestAccountOr(account)
            if (moneroReady && tokenQueries.any { it.isMonero }) {
                addMoneroToTrezorAccount.provision(refreshedAccount)
            }
            ProvisionResult.Success(
                keys = hardwarePublicKeyStorage.getAllPublicKeys(account.id),
                account = refreshedAccount,
                notFoundMessage = ledgerSkippedAppsMessage(read.skipped),
                moneroReady = moneroReady,
            )
        } catch (_: HardwareCancelledException) {
            ProvisionResult.Cancelled
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Ledger: failed to fetch public keys" }
            ProvisionResult.Failed(ledgerErrorMessage(e))
        }
    }
}
