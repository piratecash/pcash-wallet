package cash.p.terminal.shared.desktop

import cash.p.terminal.core.AppUpdateStorage
import cash.p.terminal.core.AppVersionStorage
import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.FeatureFlagsStorage
import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.ReleaseNotesStorage
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.decodeManualAssetOrder
import cash.p.terminal.core.encodeManualAssetOrder
import cash.p.terminal.core.tor.TorSettings
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.entities.AppVersion
import cash.p.terminal.entities.decodeAppVersions
import cash.p.terminal.entities.encodeToJson
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.modules.multiswap.providers.SwapProvidersStorage
import cash.p.terminal.modules.softwareupdate.domain.UpdateCheckInterval
import cash.p.terminal.shared.desktop.vault.DesktopAccountSettings
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.entities.EncryptedString
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import io.horizontalsystems.core.DesktopSettingsStore
import kotlinx.coroutines.flow.StateFlow

/** Same defaults as Android `LocalStorageManager`; the PIN arrives already encrypted. */
class DesktopWalletSettingsStorage(
    private val store: DesktopSettingsStore,
    private val accountSettings: DesktopAccountSettings,
    private val torSettings: TorSettings,
) :
    BalanceSettingsStorage,
    TransactionSettingsStorage,
    NetworkSettingsStorage,
    ReleaseNotesStorage,
    AppUpdateStorage,
    AppVersionStorage,
    SwapProvidersStorage,
    FeatureFlagsStorage {

    override var sortType: BalanceSortType
        get() = BalanceSortType.getTypeFromString(store.string(SORT_TYPE) ?: BalanceSortType.Value.getAsString())
        set(value) = store.setString(SORT_TYPE, value.getAsString())

    override var balanceHidden: Boolean
        get() = store.flag(BALANCE_HIDDEN) ?: false
        set(value) = store.setFlag(BALANCE_HIDDEN, value)

    override var balanceAutoHideEnabled: Boolean
        get() = store.flag(BALANCE_AUTO_HIDE) ?: false
        set(value) = store.setFlag(BALANCE_AUTO_HIDE, value)

    override var balanceTotalCoinUid: String?
        get() = store.string(BALANCE_TOTAL_COIN_UID)
        set(value) = store.setString(BALANCE_TOTAL_COIN_UID, value)

    override val isRoundingAmountMainPageFlow: StateFlow<Boolean> = store.flagFlow(ROUNDING_AMOUNT, default = true)

    override var isRoundingAmountMainPage: Boolean
        get() = isRoundingAmountMainPageFlow.value
        set(value) = store.setFlag(ROUNDING_AMOUNT, value)

    override val bitcoinUnitFlow: StateFlow<BitcoinUnit> = store.stringFlow(BITCOIN_UNIT, BitcoinUnit::fromName)

    override var bitcoinUnit: BitcoinUnit
        get() = bitcoinUnitFlow.value
        set(value) = store.setString(BITCOIN_UNIT, value.name)

    override val displayDiffPricePeriodFlow: StateFlow<DisplayPricePeriod> =
        store.stringFlow(PRICE_PERIOD) { it.toEnumOrNull<DisplayPricePeriod>() ?: DisplayPricePeriod.ONE_DAY }

    override var displayDiffPricePeriod: DisplayPricePeriod
        get() = displayDiffPricePeriodFlow.value
        set(value) = store.setString(PRICE_PERIOD, value.name)

    override val displayDiffOptionTypeFlow: StateFlow<DisplayDiffOptionType> =
        store.stringFlow(DIFF_OPTION_TYPE) { it.toEnumOrNull<DisplayDiffOptionType>() ?: DisplayDiffOptionType.BOTH }

    override var displayDiffOptionType: DisplayDiffOptionType
        get() = displayDiffOptionTypeFlow.value
        set(value) = store.setString(DIFF_OPTION_TYPE, value.name)

    override var nonRecommendedAccountAlertDismissedAccounts: Set<String>
        get() = accountSettings.strings(NON_RECOMMENDED_DISMISSED)
        set(value) = accountSettings.setStrings(NON_RECOMMENDED_DISMISSED, value) { it }

    override val showNftCollectionsFlow: StateFlow<Boolean> = store.flagFlow(SHOW_NFT_COLLECTIONS, default = true)

    override var showNftCollections: Boolean
        get() = showNftCollectionsFlow.value
        set(value) = store.setFlag(SHOW_NFT_COLLECTIONS, value)

    override var dismissedNftVersionHints: Set<String>
        get() = accountSettings.strings(NFT_VERSION_HINTS_DISMISSED)
        set(value) = accountSettings.setStrings(NFT_VERSION_HINTS_DISMISSED, value) { it.substringBefore(':') }

    override fun manualAssetOrder(accountId: String): List<String> =
        decodeManualAssetOrder(accountSettings.string(accountId, MANUAL_ASSET_ORDER))

    override fun setManualAssetOrder(accountId: String, tokenQueryIds: List<String>) =
        accountSettings.setString(accountId, MANUAL_ASSET_ORDER, encodeManualAssetOrder(tokenQueryIds))

    // Public data, the same for every user, so it lives in the plain settings file.
    override var trustedNftCollections: Set<String>
        get() = store.string(TRUSTED_NFT_COLLECTIONS)?.split('\n')?.filterTo(mutableSetOf()) { it.isNotEmpty() }.orEmpty()
        set(value) = store.setString(TRUSTED_NFT_COLLECTIONS, value.joinToString("\n"))

    override var transactionHideEnabled: Boolean
        get() = store.flag(TRANSACTION_HIDE) ?: false
        set(value) = store.setFlag(TRANSACTION_HIDE, value)

    override var transactionHideSecretPin: EncryptedString?
        get() = store.string(TRANSACTION_HIDE_PIN)?.let(::EncryptedString)
        set(value) = store.setString(TRANSACTION_HIDE_PIN, value?.value)

    override var transactionDisplayLevel: TransactionDisplayLevel
        get() = store.string(TRANSACTION_DISPLAY_LEVEL).toEnumOrNull() ?: TransactionDisplayLevel.NOTHING
        set(value) = store.setString(TRANSACTION_DISPLAY_LEVEL, value.name)

    override var transactionFiltersEnabled: Boolean
        get() = store.flag(TRANSACTION_FILTERS) ?: false
        set(value) = store.setFlag(TRANSACTION_FILTERS, value)

    override var hideSuspiciousTransactions: Boolean
        get() = store.flag(HIDE_SUSPICIOUS) ?: true
        set(value) = store.setFlag(HIDE_SUSPICIOUS, value)

    override var addressPoisoningViewMode: AddressPoisoningViewMode
        get() = store.string(ADDRESS_POISONING_VIEW_MODE).toEnumOrNull() ?: AddressPoisoningViewMode.STANDARD
        set(value) = store.setString(ADDRESS_POISONING_VIEW_MODE, value.name)

    override val smartMiddleEnabledFlow: StateFlow<Boolean> = store.flagFlow(SMART_MIDDLE_ENABLED, default = true)

    override var smartMiddleEnabled: Boolean
        get() = smartMiddleEnabledFlow.value
        set(value) = store.setFlag(SMART_MIDDLE_ENABLED, value)

    override var recipientAddressBaseCheckEnabled: Boolean
        get() = store.flag(RECIPIENT_ADDRESS_BASE_CHECK) ?: false
        set(value) = store.setFlag(RECIPIENT_ADDRESS_BASE_CHECK, value)

    override var recipientAddressContractCheckEnabled: Boolean
        get() = store.flag(RECIPIENT_ADDRESS_CONTRACT_CHECK) ?: true
        set(value) = store.setFlag(RECIPIENT_ADDRESS_CONTRACT_CHECK, value)

    override var bitcoinReplacementLinks: Set<String>
        get() = accountSettings.strings(BITCOIN_REPLACEMENT_LINKS)
        set(value) = accountSettings.setStrings(BITCOIN_REPLACEMENT_LINKS, value) { it.substringBefore('|') }

    override var amountInputType: AmountInputType?
        get() = store.string(AMOUNT_INPUT_TYPE).toEnumOrNull()
        set(value) = store.setString(AMOUNT_INPUT_TYPE, value?.name)

    override var rbfEnabled: Boolean
        get() = store.flag(RBF_ENABLED) ?: true
        set(value) = store.setFlag(RBF_ENABLED, value)

    override val utxoExpertModeEnabledFlow: StateFlow<Boolean> = store.flagFlow(UTXO_EXPERT_MODE, default = false)

    override var utxoExpertModeEnabled: Boolean
        get() = utxoExpertModeEnabledFlow.value
        set(value) = store.setFlag(UTXO_EXPERT_MODE, value)

    override var swapMevProtectionEnabled: Boolean
        get() = store.flag(SWAP_MEV_PROTECTION) ?: false
        set(value) = store.setFlag(SWAP_MEV_PROTECTION, value)

    override var transferPasscodeEnabled: Boolean
        get() = store.flag(TRANSFER_PASSCODE) ?: false
        set(value) = store.setFlag(TRANSFER_PASSCODE, value)

    override val torEnabled: Boolean
        get() = torSettings.torEnabled

    override var zcashIronwoodMigrationTxIds: Set<String>
        get() = accountSettings.strings(ZCASH_IRONWOOD_TX_IDS)
        set(value) = accountSettings.setStrings(ZCASH_IRONWOOD_TX_IDS, value) { it.substringBefore(':') }

    override var zcashAccountIds: Set<String>
        get() = accountSettings.strings(ZCASH_ACCOUNT_IDS)
        set(value) = accountSettings.setStrings(ZCASH_ACCOUNT_IDS, value) { it }

    override var moneroSkipNewAddressConfirm: Boolean
        get() = store.flag(MONERO_SKIP_NEW_ADDRESS_CONFIRM) ?: false
        set(value) = store.setFlag(MONERO_SKIP_NEW_ADDRESS_CONFIRM, value)

    override var changelogShownForAppVersion: String?
        get() = store.string(CHANGELOG_SHOWN_FOR_APP_VERSION)
        set(value) = store.setString(CHANGELOG_SHOWN_FOR_APP_VERSION, value)

    override var showChangelogAfterUpdate: Boolean
        get() = store.flag(SHOW_CHANGELOG_AFTER_UPDATE) ?: true
        set(value) = store.setFlag(SHOW_CHANGELOG_AFTER_UPDATE, value)

    override var updateCheckInterval: UpdateCheckInterval
        get() = store.string(UPDATE_CHECK_INTERVAL).toEnumOrNull() ?: UpdateCheckInterval.DAY
        set(value) = store.setString(UPDATE_CHECK_INTERVAL, value.name)

    override var lastUpdateCheckTimestamp: Long
        get() = store.string(LAST_UPDATE_CHECK_TIMESTAMP)?.toLongOrNull() ?: 0L
        set(value) = store.setString(LAST_UPDATE_CHECK_TIMESTAMP, value.toString())

    override var latestKnownVersion: String?
        get() = store.string(LATEST_KNOWN_VERSION)
        set(value) = store.setString(LATEST_KNOWN_VERSION, value)

    override var appVersions: List<AppVersion>
        get() = store.string(APP_VERSIONS)?.let { tryOrNull { it.decodeAppVersions() } }.orEmpty()
        set(value) = store.setString(APP_VERSIONS, value.encodeToJson())

    override var disabledProviderIds: Set<String>
        get() = stringSet(DISABLED_SWAP_PROVIDERS)
        set(value) = setStringSet(DISABLED_SWAP_PROVIDERS, value)

    override var backendProviders: String?
        get() = store.string(BACKEND_SWAP_PROVIDERS)
        set(value) = store.setString(BACKEND_SWAP_PROVIDERS, value)

    override var featureFlags: String?
        get() = store.string(FEATURE_FLAGS)
        set(value) = store.setString(FEATURE_FLAGS, value)

    override var featureFlagsUpdatedAt: Long
        get() = store.string(FEATURE_FLAGS_UPDATED_AT)?.toLongOrNull() ?: 0L
        set(value) = store.setString(FEATURE_FLAGS_UPDATED_AT, value.toString())

    override fun isNetworkFeeWarningDismissed(blockchainTypeUid: String): Boolean =
        store.flag(networkFeeWarningKey(blockchainTypeUid)) ?: false

    override fun dismissNetworkFeeWarning(blockchainTypeUid: String) =
        store.setFlag(networkFeeWarningKey(blockchainTypeUid), true)

    private fun networkFeeWarningKey(uid: String) = "$NETWORK_FEE_WARNING_PREFIX$uid"

    private fun stringSet(name: String): Set<String> =
        store.string(name)?.split(SEPARATOR)?.filter(String::isNotEmpty)?.toSet().orEmpty()

    private fun setStringSet(name: String, value: Set<String>) = store.setString(name, value.joinToString(SEPARATOR))

    private inline fun <reified T : Enum<T>> String?.toEnumOrNull(): T? =
        enumValues<T>().firstOrNull { it.name == this }

    private companion object {
        const val SEPARATOR = ","
        const val APP_VERSIONS = "appVersions"
        const val SORT_TYPE = "balanceSortType"
        const val BALANCE_HIDDEN = "balanceHidden"
        const val BALANCE_AUTO_HIDE = "balanceAutoHideEnabled"
        const val BALANCE_TOTAL_COIN_UID = "balanceTotalCoinUid"
        const val ROUNDING_AMOUNT = "roundingAmountMainPage"
        const val BITCOIN_UNIT = "bitcoinUnit"
        const val PRICE_PERIOD = "displayDiffPricePeriod"
        const val DIFF_OPTION_TYPE = "displayDiffOptionType"
        const val NON_RECOMMENDED_DISMISSED = "nonRecommendedAccountAlertDismissedAccounts"
        const val SHOW_NFT_COLLECTIONS = "showNftCollections"
        const val NFT_VERSION_HINTS_DISMISSED = "nftVersionHintsDismissed"
        const val TRUSTED_NFT_COLLECTIONS = "trustedNftCollections"
        const val MANUAL_ASSET_ORDER = "balanceManualAssetOrder"
        const val TRANSACTION_HIDE = "transactionHideEnabled"
        const val TRANSACTION_HIDE_PIN = "transactionHideSecretPin"
        const val TRANSACTION_DISPLAY_LEVEL = "transactionDisplayLevel"
        const val TRANSACTION_FILTERS = "transactionFiltersEnabled"
        const val HIDE_SUSPICIOUS = "hideSuspiciousTransactions"
        const val ADDRESS_POISONING_VIEW_MODE = "addressPoisoningViewMode"
        const val SMART_MIDDLE_ENABLED = "smartMiddleEnabled"
        const val RECIPIENT_ADDRESS_BASE_CHECK = "recipientAddressBaseCheckEnabled"
        const val RECIPIENT_ADDRESS_CONTRACT_CHECK = "recipientAddressContractCheckEnabled"
        const val BITCOIN_REPLACEMENT_LINKS = "bitcoinReplacementLinks"
        const val AMOUNT_INPUT_TYPE = "amountInputType"
        const val RBF_ENABLED = "rbfEnabled"
        const val UTXO_EXPERT_MODE = "utxoExpertModeEnabled"
        const val SWAP_MEV_PROTECTION = "swapMevProtectionEnabled"
        const val TRANSFER_PASSCODE = "transferPasscodeEnabled"
        const val ZCASH_IRONWOOD_TX_IDS = "zcashIronwoodMigrationTxIds"
        const val ZCASH_ACCOUNT_IDS = "zcashAccountIds"
        const val MONERO_SKIP_NEW_ADDRESS_CONFIRM = "moneroSkipNewAddressConfirm"
        const val CHANGELOG_SHOWN_FOR_APP_VERSION = "changelogShownForAppVersion"
        const val SHOW_CHANGELOG_AFTER_UPDATE = "showChangelogAfterUpdate"
        const val UPDATE_CHECK_INTERVAL = "updateCheckInterval"
        const val LAST_UPDATE_CHECK_TIMESTAMP = "lastUpdateCheckTimestamp"
        const val LATEST_KNOWN_VERSION = "latestKnownVersion"
        const val NETWORK_FEE_WARNING_PREFIX = "networkFeeWarningDismissed_"
        const val DISABLED_SWAP_PROVIDERS = "disabledSwapProviders"
        const val BACKEND_SWAP_PROVIDERS = "backendSwapProviders"
        const val FEATURE_FLAGS = "featureFlags"
        const val FEATURE_FLAGS_UPDATED_AT = "featureFlagsUpdatedAt"
    }
}
