package cash.p.terminal.tangem.domain.task

import cash.p.terminal.tangem.domain.card.CardConfig
import cash.p.terminal.tangem.domain.isExcluded
import cash.p.terminal.tangem.domain.isTangemTwins
import cash.p.terminal.tangem.domain.isWallet2
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.usecase.CollectDerivationsUseCase
import cash.p.terminal.wallet.entities.TokenQuery
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.card.EncryptionMode
import com.tangem.common.core.CardSession
import com.tangem.common.core.CardSessionRunnable
import com.tangem.common.core.TangemSdkError
import com.tangem.common.extensions.guard
import com.tangem.crypto.bip39.Mnemonic
import com.tangem.operations.attestation.Attestation
import com.tangem.operations.attestation.AttestationTask
import com.tangem.operations.backup.PrimaryCard
import com.tangem.operations.backup.StartPrimaryCardLinkingCommand

sealed class ImportPrimaryCardResult {
    data class Success(val response: ScanResponse) : ImportPrimaryCardResult()
    data object ExcludedCard : ImportPrimaryCardResult()
    data object UnsupportedTwinsCard : ImportPrimaryCardResult()
    data class UnsupportedWallet1Card(
        val card: Card,
        val scanResponse: ScanResponse,
    ) : ImportPrimaryCardResult()

    data class CardNotEmpty(val cardId: String) : ImportPrimaryCardResult()
    data object AttestationFailed : ImportPrimaryCardResult()
    data object AttestationOffline : ImportPrimaryCardResult()
    data class IncompleteDerivation(
        val cardId: String,
        val partialResponse: ScanResponse,
    ) : ImportPrimaryCardResult()
}

class ImportProductWalletTask(
    private val mnemonic: Mnemonic,
    private val passphrase: String,
    private val blockchainsToDerive: List<TokenQuery>,
    private val collectDerivationsUseCase: CollectDerivationsUseCase = CollectDerivationsUseCase(),
) : CardSessionRunnable<ImportPrimaryCardResult> {

    override val allowsRequestAccessCodeFromRepository: Boolean = false

    override fun run(
        session: CardSession,
        callback: (result: CompletionResult<ImportPrimaryCardResult>) -> Unit,
    ) {
        val card = session.environment.card.guard {
            callback(CompletionResult.Failure(TangemSdkError.MissingPreflightRead()))
            return
        }

        val rejection = validateCandidateCard(card, session)
        if (rejection != null) {
            callback(CompletionResult.Success(rejection))
            return
        }

        attestCard(card, session, callback)
    }

    private fun validateCandidateCard(card: Card, session: CardSession): ImportPrimaryCardResult? = when {
        card.isExcluded() -> ImportPrimaryCardResult.ExcludedCard
        card.isTangemTwins() -> ImportPrimaryCardResult.UnsupportedTwinsCard
        !card.isWallet2() -> ImportPrimaryCardResult.UnsupportedWallet1Card(
            card = card,
            scanResponse = ScanResponse(
                card = card,
                productType = resolveWalletProductType(card),
                walletData = session.environment.walletData,
            ),
        )

        !card.settings.isHDWalletAllowed || !card.settings.isBackupAllowed || card.backupStatus == null -> {
            ImportPrimaryCardResult.ExcludedCard
        }

        card.wallets.isNotEmpty() || card.backupStatus?.canBackup != true -> {
            ImportPrimaryCardResult.CardNotEmpty(card.cardId)
        }

        else -> null
    }

    private fun attestCard(
        card: Card,
        session: CardSession,
        callback: (result: CompletionResult<ImportPrimaryCardResult>) -> Unit,
    ) {
        // Bind Strong encryption to the attested card before CreateWalletCommand sends private keys.
        session.environment.encryptionMode = EncryptionMode.Strong
        session.environment.encryptionKey = null
        // Pause NFC discovery across online attestation so a replacement card cannot swap the live transport.
        val attestationTask = AttestationTask(
            mode = AttestationTask.Mode.Normal,
            secureStorage = session.environment.secureStorage,
        ).apply {
            shouldKeepSessionOpened = false
        }
        attestationTask.run(session) { result ->
            when (result) {
                is CompletionResult.Success -> handleAttestation(card, result.data, session, callback)
                is CompletionResult.Failure -> {
                    if (result.error is TangemSdkError.UserCancelled) {
                        callback(CompletionResult.Failure(result.error))
                    } else {
                        callback(CompletionResult.Success(ImportPrimaryCardResult.AttestationFailed))
                    }
                }
            }
        }
    }

    private fun handleAttestation(
        card: Card,
        attestation: Attestation,
        session: CardSession,
        callback: (result: CompletionResult<ImportPrimaryCardResult>) -> Unit,
    ) {
        when {
            attestation.status == Attestation.Status.Verified &&
                attestation.cardKeyAttestation == Attestation.Status.Verified -> {
                createWallets(session.environment.card ?: card, session, callback)
            }

            attestation.status == Attestation.Status.VerifiedOffline -> {
                callback(CompletionResult.Success(ImportPrimaryCardResult.AttestationOffline))
            }

            else -> {
                callback(CompletionResult.Success(ImportPrimaryCardResult.AttestationFailed))
            }
        }
    }

    private fun createWallets(
        card: Card,
        session: CardSession,
        callback: (result: CompletionResult<ImportPrimaryCardResult>) -> Unit,
    ) {
        val cardConfig = CardConfig.createConfig(card)
        CreateWalletsTask(cardConfig.mandatoryCurves, mnemonic, passphrase).run(session) { result ->
            when (result) {
                is CompletionResult.Success -> {
                    session.resume()
                    val currentCard = session.environment.card ?: card
                    validateWallets(currentCard, cardConfig, session, callback)
                }

                is CompletionResult.Failure -> callback(CompletionResult.Failure(result.error))
            }
        }
    }

    private fun validateWallets(
        card: Card,
        cardConfig: CardConfig,
        session: CardSession,
        callback: (result: CompletionResult<ImportPrimaryCardResult>) -> Unit,
    ) {
        validateCreatedWallets(card, cardConfig.mandatoryCurves, session) { result ->
            when (result) {
                is CompletionResult.Success -> {
                    if (result.data) {
                        linkPrimaryCard(session.environment.card ?: card, cardConfig, session, callback)
                    } else {
                        callback(CompletionResult.Success(ImportPrimaryCardResult.CardNotEmpty(card.cardId)))
                    }
                }

                is CompletionResult.Failure -> callback(CompletionResult.Failure(result.error))
            }
        }
    }

    private fun linkPrimaryCard(
        card: Card,
        cardConfig: CardConfig,
        session: CardSession,
        callback: (result: CompletionResult<ImportPrimaryCardResult>) -> Unit,
    ) {
        StartPrimaryCardLinkingCommand().run(session) { result ->
            when (result) {
                is CompletionResult.Success -> {
                    deriveKeys(
                        card = session.environment.card ?: card,
                        cardConfig = cardConfig,
                        primaryCard = result.data,
                        session = session,
                        callback = callback,
                    )
                }

                is CompletionResult.Failure -> callback(CompletionResult.Failure(result.error))
            }
        }
    }

    private fun deriveKeys(
        card: Card,
        cardConfig: CardConfig,
        primaryCard: PrimaryCard,
        session: CardSession,
        callback: (result: CompletionResult<ImportPrimaryCardResult>) -> Unit,
    ) {
        val baseResponse = ScanResponse(
            card = card,
            productType = resolveWalletProductType(card),
            walletData = session.environment.walletData,
            primaryCard = primaryCard,
        )
        val derivations = collectDerivationsUseCase(card, cardConfig, blockchainsToDerive)
        deriveRequestedKeys(session, derivations) { outcome ->
            val taskResult = when (outcome) {
                is DerivationOutcome.Complete -> ImportPrimaryCardResult.Success(
                    response = baseResponse.copy(derivedKeys = outcome.derivedKeys),
                )

                is DerivationOutcome.Incomplete -> ImportPrimaryCardResult.IncompleteDerivation(
                    cardId = card.cardId,
                    partialResponse = baseResponse.copy(derivedKeys = outcome.partialKeys),
                )

                is DerivationOutcome.Failed -> ImportPrimaryCardResult.IncompleteDerivation(
                    cardId = card.cardId,
                    partialResponse = baseResponse,
                )
            }
            callback(CompletionResult.Success(taskResult))
        }
    }
}
