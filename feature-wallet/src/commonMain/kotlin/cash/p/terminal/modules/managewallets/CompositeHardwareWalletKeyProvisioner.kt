package cash.p.terminal.modules.managewallets

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.platform_not_supported_yet
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.TokenQuery
import io.horizontalsystems.core.Translator
import kotlin.reflect.KClass

/** Routes key provisioning to the provisioner registered for the account's type. */
class CompositeHardwareWalletKeyProvisioner(
    private val provisioners: Map<KClass<out AccountType>, HardwareWalletKeyProvisioner>,
) : HardwareWalletKeyProvisioner {

    override suspend fun provisionPublicKeys(
        account: Account,
        tokenQueries: List<TokenQuery>,
        moneroRestoreHeight: Long?,
    ): ProvisionResult =
        provisioners[account.type::class]?.provisionPublicKeys(account, tokenQueries, moneroRestoreHeight)
            ?: ProvisionResult.Failed(Translator.getString(Res.string.platform_not_supported_yet))
}
