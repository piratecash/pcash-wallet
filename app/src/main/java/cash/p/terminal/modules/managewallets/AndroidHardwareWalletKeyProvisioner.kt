package cash.p.terminal.modules.managewallets

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.error_no_active_account
import cash.p.terminal.tangem.domain.usecase.BuildHardwarePublicKeyUseCase
import cash.p.terminal.tangem.domain.usecase.TangemScanUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.TokenQuery
import com.tangem.common.CompletionResult
import com.tangem.common.core.TangemSdkError.UserCancelled
import io.horizontalsystems.core.Translator

internal class AndroidHardwareWalletKeyProvisioner(
    private val tangemScanUseCase: TangemScanUseCase,
    private val trezor: TrezorHardwareWalletKeyProvisioner,
    private val ledger: LedgerHardwareWalletKeyProvisioner,
) : HardwareWalletKeyProvisioner {

    override suspend fun provisionPublicKeys(
        account: Account,
        tokenQueries: List<TokenQuery>,
        moneroRestoreHeight: Long?,
    ): ProvisionResult =
        when (account.type) {
            is AccountType.HardwareCard -> scanTangem(account, tokenQueries)
            is AccountType.TrezorDevice -> trezor.provisionPublicKeys(account, tokenQueries, moneroRestoreHeight)
            is AccountType.LedgerDevice -> ledger.provisionPublicKeys(account, tokenQueries, moneroRestoreHeight)
            else -> ProvisionResult.Failed(Translator.getString(Res.string.error_no_active_account))
        }

    private suspend fun scanTangem(account: Account, tokenQueries: List<TokenQuery>): ProvisionResult =
        when (val response = tangemScanUseCase.scanProduct(blockchainsToDerive = tokenQueries)) {
            is CompletionResult.Success -> ProvisionResult.Success(
                keys = BuildHardwarePublicKeyUseCase().invoke(
                    scanResponse = response.data,
                    accountId = account.id,
                    blockchainTypeList = tokenQueries
                ),
                account = account,
            )

            is CompletionResult.Failure -> if (response.error is UserCancelled) {
                ProvisionResult.Cancelled
            } else {
                ProvisionResult.Failed(response.error.customMessage)
            }
        }
}
