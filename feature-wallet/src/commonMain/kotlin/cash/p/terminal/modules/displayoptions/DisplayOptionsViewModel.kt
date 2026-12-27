package cash.p.terminal.modules.displayoptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.nft.AccountVersions
import cash.p.terminal.core.nft.NftGramHintsRepository
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.amount.BitcoinUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal class DisplayOptionsViewModel(
    private val accountManager: IAccountManager,
    private val localStorage: BalanceSettingsStorage,
    private val walletManager: IWalletManager,
    private val gramHints: NftGramHintsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DisplayOptionsUiState(
        isRoundingAmountMainPage = localStorage.isRoundingAmountMainPage,
        isCoinManagerEnabled = true,
        bitcoinUnit = localStorage.bitcoinUnit,
    ))
    val uiState: StateFlow<DisplayOptionsUiState> = _uiState.asStateFlow()

    init {
        loadSettings()
        viewModelScope.launch {
            combine(
                gramHints.eligibleVersions(),
                walletManager.activeWalletsFlow,
                localStorage.showNftCollectionsFlow,
                ::nftSection,
            )
                .collect { section -> updateUiState { it.copy(nftSection = section) } }
        }
    }

    private fun loadSettings() {
        viewModelScope.launch {
            val pricePeriod = localStorage.displayDiffPricePeriod
            val displayDiffOptionType = localStorage.displayDiffOptionType

            updateUiState {
                it.copy(
                    isCoinManagerEnabled = accountManager.activeAccount?.type !is AccountType.MnemonicMonero,
                    isRoundingAmountMainPage = localStorage.isRoundingAmountMainPage,
                    pricePeriod = pricePeriod,
                    displayDiffOptionType = displayDiffOptionType,
                )
            }
        }
    }

    fun onBitcoinUnitChanged(unit: BitcoinUnit) {
        localStorage.bitcoinUnit = unit
        updateUiState { it.copy(bitcoinUnit = unit) }
    }

    fun onPricePeriodChanged(period: DisplayPricePeriod) {
        viewModelScope.launch {
            localStorage.displayDiffPricePeriod = period
            updateUiState { it.copy(pricePeriod = period) }
        }
    }

    fun onDiffOptionTypeChanged(type: DisplayDiffOptionType) {
        localStorage.displayDiffOptionType = type
        updateUiState { it.copy(displayDiffOptionType = type) }
    }

    fun onRoundingAmountMainPageToggled(enabled: Boolean) {
        localStorage.isRoundingAmountMainPage = enabled
        updateUiState { it.copy(isRoundingAmountMainPage = enabled) }
    }

    fun onShowNftCollectionsToggled(enabled: Boolean) {
        localStorage.showNftCollections = enabled
    }

    /** Null for an account that cannot hold GRAM at all. */
    private fun nftSection(versions: AccountVersions?, wallets: List<Wallet>, show: Boolean): NftDisplaySection? {
        val (account, eligible) = versions ?: return null
        if (eligible.isNullOrEmpty()) return null
        val added = gramHints.addedVersions(wallets.filter { it.account.id == account.id })
        return NftDisplaySection(show = show, hasGram = added.isNotEmpty())
    }

    private inline fun updateUiState(update: (DisplayOptionsUiState) -> DisplayOptionsUiState) {
        _uiState.value = update(_uiState.value)
    }
}

internal data class DisplayOptionsUiState(
    val isCoinManagerEnabled : Boolean,
    val isRoundingAmountMainPage: Boolean,
    val bitcoinUnit: BitcoinUnit = BitcoinUnit.Btc,
    val pricePeriod: DisplayPricePeriod = DisplayPricePeriod.ONE_DAY,
    val displayDiffOptionType: DisplayDiffOptionType = DisplayDiffOptionType.BOTH,
    val nftSection: NftDisplaySection? = null,
)

internal data class NftDisplaySection(val show: Boolean, val hasGram: Boolean)
