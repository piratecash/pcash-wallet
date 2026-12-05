package cash.p.terminal.modules.managewallets

import cash.p.terminal.core.usecase.AddMoneroToTrezorAccountUseCase
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.modules.send.userMessageRes
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.platform_not_supported_yet
import cash.p.terminal.resources.trezor_not_initialized_description
import cash.p.terminal.trezor.domain.usecase.FetchTrezorPublicKeysUseCase
import cash.p.terminal.trezorkit.TrezorNotInitializedException
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.hardware.HardwareCancelledException
import cash.p.terminal.wallet.isMonero
import cash.p.terminal.wallet.latestAccountOr
import co.touchlab.kermit.Logger
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.core.Translator

/** Trezor keys only; a platform with other hardware handles those accounts itself. */
class TrezorHardwareWalletKeyProvisioner(
    private val fetchTrezorPublicKeys: FetchTrezorPublicKeysUseCase,
    private val addMoneroToTrezorAccount: AddMoneroToTrezorAccountUseCase,
    private val accountManager: IAccountManager,
) : HardwareWalletKeyProvisioner {

    private val logger = Logger.withTag("TrezorKeyProvisioner")

    override suspend fun provisionPublicKeys(
        account: Account,
        tokenQueries: List<TokenQuery>,
        moneroRestoreHeight: Long?,
    ): ProvisionResult =
        if (account.type is AccountType.TrezorDevice) {
            fetchTrezorKeys(account, tokenQueries, moneroRestoreHeight)
        } else {
            ProvisionResult.Failed(Translator.getString(Res.string.platform_not_supported_yet))
        }

    private suspend fun fetchTrezorKeys(
        account: Account,
        tokenQueries: List<TokenQuery>,
        moneroRestoreHeight: Long?,
    ): ProvisionResult =
        try {
            val publicKeys = fetchTrezorPublicKeys(
                tokenQueries.filterNot { it.isMonero },
                account.id,
            )
            val refreshedAccount = accountManager.latestAccountOr(account)
            moneroRestoreHeight?.let { addMoneroToTrezorAccount.provision(refreshedAccount, it) }
            ProvisionResult.Success(publicKeys, refreshedAccount)
        } catch (e: TrezorNotInitializedException) {
            logger.w(e) { "Trezor is not set up" }
            ProvisionResult.Failed(Translator.getString(Res.string.trezor_not_initialized_description))
        } catch (_: HardwareCancelledException) {
            ProvisionResult.Cancelled
        } catch (e: HardwareWalletOperationException) {
            if (e.isHardwareWalletCancelled()) {
                ProvisionResult.Cancelled
            } else {
                logger.e(e) { "Trezor: failed to add Monero wallet" }
                ProvisionResult.Failed(Translator.getString(e.userMessageRes()))
            }
        } catch (e: Exception) {
            logger.e(e) { "Trezor: failed to fetch public keys" }
            ProvisionResult.Failed(e.message)
        }
}
