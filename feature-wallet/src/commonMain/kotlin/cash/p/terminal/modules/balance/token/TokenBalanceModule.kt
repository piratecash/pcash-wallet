package cash.p.terminal.modules.balance.token

import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.managers.HistoryRescanState
import cash.p.terminal.core.managers.SaplingPauseWarning
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.modules.balance.BalanceViewItem
import cash.p.terminal.modules.balance.DefaultBalanceXRateRepository
import cash.p.terminal.modules.balance.monero.MoneroAwaitingInfo
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.modules.transactions.Filter
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.TransactionPeriodUiState
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.typical_fee
import cash.p.terminal.resources.zcash_shield_post_quantum_fee_hint
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import org.jetbrains.compose.resources.StringResource
import org.koin.core.scope.Scope

/** Post-quantum coins are shielded one by one, each paying its own fee. */
val Wallet.shieldFeeHint: StringResource
    get() = if (token.type == TokenType.AddressSpecTyped(TokenType.AddressSpecType.PostQuantum)) {
        Res.string.zcash_shield_post_quantum_fee_hint
    } else {
        Res.string.typical_fee
    }

fun Scope.tokenBalanceViewModel(wallet: Wallet) = TokenBalanceViewModel(
    totalBalance = get(),
    wallet = wallet,
    balanceService = TokenBalanceService(
        wallet = wallet,
        xRateRepository = DefaultBalanceXRateRepository("wallet", get(), get()),
        balanceAdapterRepository = get(),
    ),
    balanceViewItemFactory = get(),
    transactionsService = TokenTransactionsService(
        wallet = wallet,
        rateRepository = get(),
        transactionSyncStateRepository = get(),
        transactionAdapterManager = get(),
        spamManager = get(),
        dispatcherProvider = get(),
    ),
    transactionViewItem2Factory = get(),
    balanceHiddenManager = get(),
    connectivityManager = get(),
    accountManager = get(),
    transactionHiddenManager = get(),
    premiumSettings = get(),
    amlStatusManager = get(),
    marketFavoritesManager = get(),
    stackingManager = get(),
    priceManager = get(),
    balanceSettings = get(),
    transactionSettings = get(),
    networkSettings = get(),
    numberFormatter = get(),
    contactsRepository = get(),
    offlineModeManager = get(),
    historyRescanManager = get(),
    excludedFromTotalWalletStorage = get(),
    walletManager = get(),
    dispatcherProvider = get(),
)

class TokenBalanceModule {

    data class NetworkFeeWarningBannerData(
        val title: String,
        val body: String,
        val formattedBalance: String,
    )

    enum class StakingStatus { ACTIVE, INACTIVE }

    sealed interface Event {
        data class OpenSend(val wallet: Wallet) : Event
    }

    enum class HistoryRescanRowState { Available, Running, AwaitingSync, Offline }

    sealed interface HistoryRescanCardState {
        data object Running : HistoryRescanCardState
        data class Failed(val retryEnabled: Boolean) : HistoryRescanCardState
    }

    data class HistoryRescanUiState(
        val row: HistoryRescanRowState,
        val card: HistoryRescanCardState?,
        /** True until the success is shown once. */
        val completed: Boolean,
    ) {
        companion object {
            fun from(
                state: HistoryRescanState?,
                ready: Boolean,
                offline: Boolean,
            ): HistoryRescanUiState {
                val row = when {
                    state is HistoryRescanState.Running -> HistoryRescanRowState.Running
                    offline -> HistoryRescanRowState.Offline
                    !ready -> HistoryRescanRowState.AwaitingSync
                    else -> HistoryRescanRowState.Available
                }
                val card = when (state) {
                    is HistoryRescanState.Running -> HistoryRescanCardState.Running
                    HistoryRescanState.Failed -> HistoryRescanCardState.Failed(row == HistoryRescanRowState.Available)
                    HistoryRescanState.Completed, null -> null
                }
                return HistoryRescanUiState(row, card, completed = state == HistoryRescanState.Completed)
            }
        }
    }

    data class TokenBalanceUiState(
        val title: String,
        val coinCode: String = "",
        val badge: String? = null,
        val balanceViewItem: BalanceViewItem?,
        val transactions: Map<String, List<TransactionViewItem>>?,
        val hasHiddenTransactions: Boolean,
        val showAmlPromo: Boolean = false,
        val amlCheckEnabled: Boolean = false,
        val isFavorite: Boolean = false,
        val stakingStatus: StakingStatus? = null,
        val stackingType: StackingType? = null,
        val stakingUnpaid: String? = null,
        val hoursUntilNextAccrual: Int? = null,
        val isCustomToken: Boolean = false,
        val displayDiffPricePeriod: DisplayPricePeriod = DisplayPricePeriod.ONE_DAY,
        val displayDiffOptionType: DisplayDiffOptionType = DisplayDiffOptionType.BOTH,
        val isRoundingAmount: Boolean = false,
        val isShowShieldFunds: Boolean = false,
        val zcashMigrationRequiredAmount: String? = null,
        val networkFeeWarning: NetworkFeeWarningBannerData? = null,
        val syncing: Boolean = true,
        val transactionsLoadFailed: Boolean = false,
        val transactionFiltersEnabled: Boolean = false,
        val transactionFilterTypes: List<Filter<FilterTransactionType>> = emptyList(),
        val searchActive: Boolean = false,
        val searchQuery: String = "",
        val searchScanning: Boolean = false,
        val searchPausedCount: String? = null,
        val searchEmptyResult: Boolean = false,
        val period: TransactionPeriodUiState = TransactionPeriodUiState(),
        val transactionsHidden: Boolean = false,
        val offlineSince: Long? = null,
        val moneroHardwareWallet: Boolean = false,
        val moneroLedgerWallet: Boolean = false,
        val moneroSpendReadiness: MoneroSpendReadiness? = null,
        val moneroAwaiting: MoneroAwaitingInfo? = null,
        val moneroKeyImageSyncInProgress: Boolean = false,
        val moneroKeyImageSyncError: StringResource? = null,
        val moneroFullWalletRecoveryAvailable: Boolean = false,
        val backupRequired: Boolean = false,
        /** Null hides the rescan row and card: this network cannot rescan its history. */
        val historyRescan: HistoryRescanUiState? = null,
        val excludedFromTotal: Boolean = false,
        val isWalletActive: Boolean = true,
        val saplingPauseWarning: SaplingPauseWarning? = null,
    ) {
        val moneroKeyImageSyncRequired: Boolean
            get() =
                moneroHardwareWallet &&
                    (moneroSpendReadiness == MoneroSpendReadiness.NeedsKeyImageSync ||
                        moneroSpendReadiness == MoneroSpendReadiness.ReconciliationFailed)

        val sendEntryEnabled: Boolean
            get() = balanceViewItem?.sendAvailability?.clickable == true || moneroKeyImageSyncRequired
    }
}
