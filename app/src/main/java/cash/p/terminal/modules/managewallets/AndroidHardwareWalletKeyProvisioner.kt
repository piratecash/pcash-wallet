package cash.p.terminal.modules.managewallets

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.error_no_active_account
import cash.p.terminal.resources.tangem_card_not_scanned_snackbar
import cash.p.terminal.resources.tangem_wrong_card_title
import cash.p.terminal.tangem.domain.usecase.TangemScanUseCase
import cash.p.terminal.tangem.domain.usecase.TangemScanUseCase.ValidateKeysResult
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
        when (val type = account.type) {
            is AccountType.HardwareCard -> scanTangem(account, type, tokenQueries)
            is AccountType.TrezorDevice -> trezor.provisionPublicKeys(account, tokenQueries, moneroRestoreHeight)
            is AccountType.LedgerDevice -> ledger.provisionPublicKeys(account, tokenQueries, moneroRestoreHeight)
            else -> ProvisionResult.Failed(Translator.getString(Res.string.error_no_active_account))
        }

    private suspend fun scanTangem(
        account: Account,
        hardwareCard: AccountType.HardwareCard,
        tokenQueries: List<TokenQuery>,
    ): ProvisionResult =
        when (val response = tangemScanUseCase.scanProduct(blockchainsToDerive = tokenQueries)) {
            is CompletionResult.Success -> {
                when (
                    val validation = tangemScanUseCase.validateAndBuildPublicKeys(
                        scanResponse = response.data,
                        accountId = account.id,
                        cardId = hardwareCard.cardId,
                        cardPublicKeyHex = hardwareCard.walletPublicKey,
                        tokenQueries = tokenQueries,
                    )
                ) {
                    is ValidateKeysResult.Success -> ProvisionResult.Success(keys = validation.keys, account = account)
                    ValidateKeysResult.WrongCard ->
                        ProvisionResult.Failed(Translator.getString(Res.string.tangem_wrong_card_title))
                    ValidateKeysResult.StorageError ->
                        ProvisionResult.Failed(Translator.getString(Res.string.tangem_card_not_scanned_snackbar))
                }
            }

            is CompletionResult.Failure -> if (response.error is UserCancelled) {
                ProvisionResult.Cancelled
            } else {
                ProvisionResult.Failed(response.error.customMessage)
            }
        }
}
