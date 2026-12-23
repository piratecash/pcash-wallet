package cash.p.terminal.tangem.domain.task

import cash.p.terminal.tangem.domain.card.CardConfig
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.usecase.CollectDerivationsUseCase
import cash.p.terminal.tangem.domain.usecase.walletPublicKeyHexSet
import cash.p.terminal.wallet.entities.TokenQuery
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.core.CardSession
import com.tangem.common.core.CardSessionRunnable
import com.tangem.common.core.TangemSdkError
import com.tangem.common.extensions.guard

sealed class VerifyPrimaryCardResult {
    data class Success(val scanResponse: ScanResponse) : VerifyPrimaryCardResult()
    data object EmptyCard : VerifyPrimaryCardResult()
    data object PublicKeyMismatch : VerifyPrimaryCardResult()
    data object InvalidBackupStatus : VerifyPrimaryCardResult()
    data object IncompleteDerivation : VerifyPrimaryCardResult()
}

class VerifyPrimaryAndDeriveTask(
    private val expectedWalletPublicKeys: Set<String>,
    private val requireNoBackup: Boolean,
    private val blockchainsToDerive: List<TokenQuery>,
    private val collectDerivationsUseCase: CollectDerivationsUseCase = CollectDerivationsUseCase(),
) : CardSessionRunnable<VerifyPrimaryCardResult> {

    override val allowsRequestAccessCodeFromRepository: Boolean = false

    override fun run(
        session: CardSession,
        callback: (result: CompletionResult<VerifyPrimaryCardResult>) -> Unit,
    ) {
        val card = session.environment.card.guard {
            callback(CompletionResult.Failure(TangemSdkError.MissingPreflightRead()))
            return
        }

        val rejection = validatePrimaryCard(card)
        if (rejection != null) {
            callback(CompletionResult.Success(rejection))
            return
        }

        val cardConfig = CardConfig.createConfig(card)
        val derivations = collectDerivationsUseCase(card, cardConfig, blockchainsToDerive)
        val baseResponse = ScanResponse(
            card = card,
            productType = resolveWalletProductType(card),
            walletData = session.environment.walletData,
        )

        deriveRequestedKeys(session, derivations) { outcome ->
            when (outcome) {
                is DerivationOutcome.Complete -> callback(
                    CompletionResult.Success(
                        VerifyPrimaryCardResult.Success(
                            scanResponse = baseResponse.copy(derivedKeys = outcome.derivedKeys),
                        ),
                    ),
                )

                is DerivationOutcome.Incomplete -> callback(
                    CompletionResult.Success(VerifyPrimaryCardResult.IncompleteDerivation),
                )

                is DerivationOutcome.Failed -> callback(CompletionResult.Failure(outcome.error))
            }
        }
    }

    private fun validatePrimaryCard(card: Card): VerifyPrimaryCardResult? {
        if (card.wallets.isEmpty()) return VerifyPrimaryCardResult.EmptyCard
        if (card.walletPublicKeyHexSet() != expectedWalletPublicKeys) {
            return VerifyPrimaryCardResult.PublicKeyMismatch
        }
        val isStatusValid = if (requireNoBackup) {
            card.backupStatus is Card.BackupStatus.NoBackup
        } else {
            card.backupStatus != null
        }
        if (!isStatusValid) return VerifyPrimaryCardResult.InvalidBackupStatus
        return null
    }
}
