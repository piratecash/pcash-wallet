package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.tangem.domain.AndroidNfcStateProvider
import cash.p.terminal.tangem.domain.TangemCardOwnershipMatcher
import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

class VerifyTangemCardUseCase(
    private val tangemSdkManager: TangemSdkManager,
    private val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
    private val nfcStateProvider: AndroidNfcStateProvider,
    private val dispatcherProvider: DispatcherProvider,
) {
    sealed interface VerificationOutcome {
        data class Matched(val walletPublicKeys: Set<String>) : VerificationOutcome
        data object WrongCard : VerificationOutcome
        data object CancelledOrFailed : VerificationOutcome
        data object NfcDisabled : VerificationOutcome
        data object AlreadyInProgress : VerificationOutcome
    }

    private val scanMutex = Mutex()

    suspend fun verifyAgainstPinnedKeys(pinnedWalletKeys: Set<String>): VerificationOutcome {
        if (pinnedWalletKeys.isEmpty()) return VerificationOutcome.WrongCard
        return scanAndVerify { card ->
            TangemCardOwnershipMatcher.matchesPinned(card, pinnedWalletKeys)
        }
    }

    suspend fun verifyForEnable(account: Account): VerificationOutcome {
        val hardwareCard = account.type as? AccountType.HardwareCard
            ?: return VerificationOutcome.CancelledOrFailed
        return scanAndVerify { card ->
            val storedKeys = withContext(dispatcherProvider.io) {
                hardwarePublicKeyStorage.getAllPublicKeys(account.id)
            }
            TangemCardOwnershipMatcher.matchesCanonical(
                card = card,
                cardId = hardwareCard.cardId,
                cardPublicKeyHex = hardwareCard.walletPublicKey,
                storedKeys = storedKeys,
            )
        }
    }

    private suspend fun scanAndVerify(matcher: suspend (Card) -> Boolean): VerificationOutcome {
        if (!scanMutex.tryLock()) return VerificationOutcome.AlreadyInProgress
        try {
            if (!nfcStateProvider.refresh()) return VerificationOutcome.NfcDisabled
            return when (
                val result = tangemSdkManager.scanCard(
                    cardId = null,
                    allowRequestAccessCodeFromRepository = true,
                )
            ) {
                is CompletionResult.Success -> {
                    // Tangem SDK closes its NFC session 100 ms after delivering Success (NfcSessionDialog.onSuccess).
                    delay(SDK_SESSION_TEARDOWN_DELAY_MS)
                    val matched = try {
                        matcher(result.data)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        return VerificationOutcome.CancelledOrFailed
                    }
                    if (matched) {
                        VerificationOutcome.Matched(TangemCardOwnershipMatcher.extractWalletPublicKeys(result.data))
                    } else {
                        VerificationOutcome.WrongCard
                    }
                }

                is CompletionResult.Failure -> VerificationOutcome.CancelledOrFailed
            }
        } finally {
            scanMutex.unlock()
        }
    }

    private companion object {
        const val SDK_SESSION_TEARDOWN_DELAY_MS = 200L
    }
}
