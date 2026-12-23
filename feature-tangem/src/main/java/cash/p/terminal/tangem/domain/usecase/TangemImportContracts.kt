package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.strings.helpers.toMasked
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.wallet.entities.TokenQuery
import com.tangem.common.CompletionResult
import com.tangem.common.UserCodeType
import com.tangem.common.card.Card
import com.tangem.common.extensions.toHexString
import com.tangem.crypto.bip39.Mnemonic
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.math.BigDecimal

enum class TangemImportStage {
    AWAITING_BACKUP,
    FINALIZING_BACKUP,
    BACKUP_COMPLETED,
}

data class PendingTangemImport(
    val sourceAccountId: String,
    val primaryCardId: String,
    val primaryWalletPublicKeys: Set<String>,
    val backupCardIds: List<String>,
    val linkedBackupCount: Int,
    val stage: TangemImportStage,
)

data class UnsupportedAssetItem(
    val tokenQueryId: String,
    val blockchainName: String,
    val coinName: String,
    val coinCode: String,
    val coinUid: String,
    val badge: String?,
    val balanceTotal: BigDecimal?,
)

data class Step4WalletSnapshot(
    val unsupportedTokenQueryIds: Set<String>,
    val derivationQueries: List<TokenQuery>,
    val verificationTargets: List<TokenQuery>,
    val unsupportedAssets: List<UnsupportedAssetItem>,
)

data class SourceWalletData(
    val accountId: String,
    val accountName: String,
    val words: List<String>,
    val passphrase: String,
    val derivationQueries: List<TokenQuery>,
    val verificationTargets: List<TokenQuery>,
    val unsupportedAssets: List<UnsupportedAssetItem>,
) {
    override fun toString(): String =
        "SourceWalletData(accountId=$accountId, accountName=$accountName, " +
            "words=(${words.toMasked()}), passphrase='${passphrase.toMasked()}', " +
            "derivationQueries=${derivationQueries.size}, verificationTargets=${verificationTargets.size}, " +
            "unsupportedAssets=${unsupportedAssets.size})"
}

sealed class SourceWalletLoadResult {
    data class Loaded(val data: SourceWalletData) : SourceWalletLoadResult()
    data object NotVisible : SourceWalletLoadResult()
    data object Ineligible : SourceWalletLoadResult()
}

sealed class AddressVerificationResult {
    data class Matched(val verifiedNetworksCount: Int) : AddressVerificationResult()
    data class IncompleteDerivation(val missingChains: List<String>) : AddressVerificationResult()
    data class Mismatch(val failedChains: List<String>) : AddressVerificationResult()
}

sealed class TangemImportFinalizeResult {
    data object Success : TangemImportFinalizeResult()
    data object SuccessSourceDeletionFailed : TangemImportFinalizeResult()
    data object UnsupportedAssetsChanged : TangemImportFinalizeResult()
    data object SupportedChainsChanged : TangemImportFinalizeResult()
    data class Failure(val message: String?) : TangemImportFinalizeResult()
}

interface ITangemImportAccountProvider {
    suspend fun loadSourceWallet(accountId: String): SourceWalletLoadResult
    suspend fun loadStep4Snapshot(accountId: String): Step4WalletSnapshot?
    fun observeSourceAccountAvailability(accountId: String): Flow<Boolean>
    suspend fun retireResetHardwareAccount(cardId: String)
}

interface ITangemImportAddressVerifier {
    suspend fun verify(
        sourceAccountId: String,
        scanResponse: ScanResponse,
        verificationTargets: List<TokenQuery>,
    ): AddressVerificationResult
}

interface IFinalizeTangemImportUseCase {
    suspend fun finalize(
        sourceAccountId: String,
        scanResponse: ScanResponse,
        verifiedBackupCardsCount: Int,
        snapshot: Step4WalletSnapshot,
        deleteSourceWallet: Boolean,
    ): TangemImportFinalizeResult
}

sealed interface PendingTangemImportLookup {
    data class Found(val pending: PendingTangemImport) : PendingTangemImportLookup
    data object Missing : PendingTangemImportLookup
    data object Unreadable : PendingTangemImportLookup
}

interface IPendingTangemImportStore {
    val pendingMapFlow: StateFlow<Map<String, PendingTangemImport>>
    suspend fun refresh()
    suspend fun getPending(accountId: String): PendingTangemImport?
    suspend fun lookupPending(accountId: String): PendingTangemImportLookup
    suspend fun getAllPending(): List<PendingTangemImport>
    suspend fun save(pending: PendingTangemImport): Boolean
    suspend fun clear(accountId: String)
    fun clearSync(accountId: String)
    suspend fun clearAll(): Boolean
}

interface INfcStatusProvider {
    fun hasNfcHardware(): Boolean
    fun isNfcEnabled(): Boolean
}

interface ITangemImportMnemonicFactory {
    suspend fun create(words: List<String>): CompletionResult<Mnemonic>
}

interface ITangemImportNavigationFactory {
    fun hardwareWalletPage(): HSPage
    fun nextHardwareAccountName(): String
    fun navigateToBalanceAfterImport(navigation: HSNavigation)
}

fun Card.walletPublicKeyHexSet(): Set<String> =
    wallets.map { it.publicKey.toHexString() }.toSet()

enum class TangemAccessCodeValidationError {
    EMPTY,
    TOO_SHORT,
    WHITESPACE,
    DEFAULT_CODE,
}

object TangemAccessCodeValidator {
    const val MIN_LENGTH = 4

    fun validate(code: String): TangemAccessCodeValidationError? = when {
        code.isEmpty() -> TangemAccessCodeValidationError.EMPTY
        code != code.trim() -> TangemAccessCodeValidationError.WHITESPACE
        code.length < MIN_LENGTH -> TangemAccessCodeValidationError.TOO_SHORT
        code == UserCodeType.AccessCode.defaultValue -> TangemAccessCodeValidationError.DEFAULT_CODE
        else -> null
    }
}

internal data class TangemImportWalletServices(
    val accountProvider: ITangemImportAccountProvider,
    val addressVerifier: ITangemImportAddressVerifier,
    val finalizeTangemImportUseCase: IFinalizeTangemImportUseCase,
    val pendingStore: IPendingTangemImportStore,
    val clearPendingTangemImportUseCase: IClearPendingTangemImportUseCase,
)

internal data class TangemImportHardwareServices(
    val backupSession: ITangemBackupSession,
    val tangemSdkManager: TangemSdkManager,
    val resetToFactorySettingsUseCase: ResetToFactorySettingsUseCase,
    val nfcStatusProvider: INfcStatusProvider,
    val connectivityManager: IConnectivityManager,
    val mnemonicFactory: ITangemImportMnemonicFactory,
    val navigationFactory: ITangemImportNavigationFactory,
)
