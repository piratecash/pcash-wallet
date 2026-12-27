package cash.p.terminal.core

import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.BitcoinUnitProvider
import cash.p.terminal.wallet.entities.EncryptedString
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

interface BalanceSettingsStorage : BitcoinUnitProvider {
    var sortType: BalanceSortType
    var balanceHidden: Boolean
    var balanceAutoHideEnabled: Boolean
    var balanceTotalCoinUid: String?
    var isRoundingAmountMainPage: Boolean
    val isRoundingAmountMainPageFlow: StateFlow<Boolean>
    var bitcoinUnit: BitcoinUnit
    var displayDiffPricePeriod: DisplayPricePeriod
    val displayDiffPricePeriodFlow: StateFlow<DisplayPricePeriod>
    var displayDiffOptionType: DisplayDiffOptionType
    val displayDiffOptionTypeFlow: StateFlow<DisplayDiffOptionType>
    var nonRecommendedAccountAlertDismissedAccounts: Set<String>
    var showNftCollections: Boolean
    val showNftCollectionsFlow: StateFlow<Boolean>

    /** Entries are `accountId:version`. */
    var dismissedNftVersionHints: Set<String>

    /** Entries are `blockchainUid|collectionAddress`. */
    var trustedNftCollections: Set<String>

    /** Token query ids of [accountId] in the order the user arranged them. */
    fun manualAssetOrder(accountId: String): List<String>
    fun setManualAssetOrder(accountId: String, tokenQueryIds: List<String>)
}

/** Token ids come from backups and may hold any character, so no separator join. */
fun encodeManualAssetOrder(tokenQueryIds: List<String>): String = Json.encodeToString(tokenQueryIds)

fun decodeManualAssetOrder(encoded: String?): List<String> = encoded?.let {
    try {
        Json.decodeFromString<List<String>>(it)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}.orEmpty()

interface TransactionSettingsStorage {
    var transactionHideEnabled: Boolean

    /** Already encrypted by the caller with `IEncryptionManager`. */
    var transactionHideSecretPin: EncryptedString?
    var transactionDisplayLevel: TransactionDisplayLevel
    var transactionFiltersEnabled: Boolean
    var hideSuspiciousTransactions: Boolean
    var addressPoisoningViewMode: AddressPoisoningViewMode
    var smartMiddleEnabled: Boolean
    val smartMiddleEnabledFlow: StateFlow<Boolean>
    var recipientAddressBaseCheckEnabled: Boolean
    var recipientAddressContractCheckEnabled: Boolean
    var amountInputType: AmountInputType?
    var rbfEnabled: Boolean
    var utxoExpertModeEnabled: Boolean
    val utxoExpertModeEnabledFlow: StateFlow<Boolean>
    var swapMevProtectionEnabled: Boolean
    var transferPasscodeEnabled: Boolean

    /** Speed-up links written by `BitcoinReplacementRegistry`; the encoding is owned by it. */
    var bitcoinReplacementLinks: Set<String>
}

interface NetworkSettingsStorage {
    val torEnabled: Boolean

    /** Orchard -> Ironwood migration transactions, keyed as `accountId:canonicalTransactionHash`. */
    var zcashIronwoodMigrationTxIds: Set<String>
    var zcashAccountIds: Set<String>
    var moneroSkipNewAddressConfirm: Boolean
    fun isNetworkFeeWarningDismissed(blockchainTypeUid: String): Boolean
    fun dismissNetworkFeeWarning(blockchainTypeUid: String)
}
