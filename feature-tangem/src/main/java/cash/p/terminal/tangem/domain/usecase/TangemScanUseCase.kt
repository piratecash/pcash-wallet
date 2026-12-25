package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.tangem.domain.TangemCardOwnershipMatcher
import cash.p.terminal.tangem.domain.TangemConfig
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.hardware.HardwareCardVerificationStorage
import cash.p.terminal.wallet.useCases.ScanToAddUseCase
import com.tangem.Message
import com.tangem.common.CompletionResult
import com.tangem.common.extensions.ByteArrayKey
import com.tangem.crypto.hdWallet.DerivationPath
import com.tangem.operations.derivation.DerivationTaskResponse
import kotlinx.coroutines.CancellationException

class TangemScanUseCase(
    private val tangemSdkManager: TangemSdkManager,
    private val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
    private val hardwareCardVerificationStorage: HardwareCardVerificationStorage,
) : ScanToAddUseCase {

    sealed interface ValidateKeysResult {
        data class Success(val keys: List<HardwarePublicKey>) : ValidateKeysResult
        data object WrongCard : ValidateKeysResult
        data object StorageError : ValidateKeysResult
    }

    suspend fun scanProduct(
        blockchainsToDerive: List<TokenQuery> = emptyList(),
        message: Message? = null,
        cardId: String? = null,
    ): CompletionResult<ScanResponse> = tangemSdkManager.scanProduct(
        cardId = cardId,
        blockchainsToDerive = blockchainsToDerive,
        message = message,
    )

    suspend fun validateAndBuildPublicKeys(
        scanResponse: ScanResponse,
        accountId: String,
        cardId: String,
        cardPublicKeyHex: String?,
        tokenQueries: List<TokenQuery>,
    ): ValidateKeysResult {
        val existingKeys = try {
            hardwarePublicKeyStorage.getAllPublicKeys(accountId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return ValidateKeysResult.StorageError
        }
        val pinnedKeys = hardwareCardVerificationStorage.getPinnedWalletPublicKeys(accountId)
        val matches = TangemCardOwnershipMatcher.matchesCanonical(
            card = scanResponse.card,
            cardId = cardId,
            cardPublicKeyHex = cardPublicKeyHex,
            storedKeys = existingKeys,
            pinnedWalletKeys = pinnedKeys,
        )
        if (!matches) return ValidateKeysResult.WrongCard
        return ValidateKeysResult.Success(
            BuildHardwarePublicKeyUseCase().invoke(
                scanResponse = scanResponse,
                accountId = accountId,
                blockchainTypeList = tokenQueries,
            )
        )
    }

    override suspend fun addTokensByScan(
        blockchainsToDerive: List<TokenQuery>,
        cardId: String,
        accountId: String
    ): Boolean {
        val filtered = blockchainsToDerive.filterNot(TangemConfig::isExcludedForHardwareCard)
        if (filtered.isEmpty()) return false
        val scanResponse = scanProduct(
            blockchainsToDerive = filtered,
            cardId = cardId
        )
        if (scanResponse is CompletionResult.Success) {
            val result = validateAndBuildPublicKeys(
                scanResponse = scanResponse.data,
                accountId = accountId,
                cardId = cardId,
                cardPublicKeyHex = null,
                tokenQueries = filtered,
            )
            val publicKeys = (result as? ValidateKeysResult.Success)?.keys ?: return false
            hardwarePublicKeyStorage.save(publicKeys)
            return blockchainsToDerive.size == publicKeys.size
        } else {
            return false
        }
    }

    /*suspend fun deriveExtendedPublicKey(
        cardId: String,
        walletPublicKey: ByteArray,
        derivationPath: DerivationPath
    ): CompletionResult<ExtendedPublicKey> {
        return tangemSdkManager.deriveExtendedPublicKey(
            cardId = cardId,
            walletPublicKey = walletPublicKey,
            derivation = derivationPath
        )
    }*/

    suspend fun derivePublicKeys(
        cardId: String?,
        derivations: Map<ByteArrayKey, List<DerivationPath>>
    ): CompletionResult<DerivationTaskResponse> {
        return tangemSdkManager.derivePublicKeys(
            cardId = cardId,
            derivations = derivations,
            preflightReadFilter = null
        )
    }
}
