package cash.p.terminal.modules.tokenselect

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.modules.balance.DefaultBalanceService
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.modules.balance.BalanceSorter
import cash.p.terminal.modules.balance.BalanceViewItem2
import cash.p.terminal.modules.balance.BalanceViewItemFactory
import cash.p.terminal.modules.balance.BalanceViewTypeManager
import cash.p.terminal.modules.balance.ITotalBalance
import cash.p.terminal.modules.balance.TotalBalance
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.BlockchainType
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal

class TokenSelectViewModel(
    private val service: DefaultBalanceService,
    private val balanceViewItemFactory: BalanceViewItemFactory,
    private val balanceViewTypeManager: BalanceViewTypeManager,
    private val itemsFilter: ((BalanceItem) -> Boolean)?,
    private val balanceSorter: BalanceSorter,
    private val balanceHiddenManager: BalanceHiddenManager,
    private val blockchainTypes: List<BlockchainType>?,
    private val tokenTypes: List<TokenType>?,
    private val totalBalance: TotalBalance,
) : ViewModel(), ITotalBalance by totalBalance {

    private val dispatcherProvider: DispatcherProvider by inject(DispatcherProvider::class.java)
    private val adapterManager: IAdapterManager by inject(IAdapterManager::class.java)

    private var noItems = false
    private var recipientAddress: String? = null
    private var refusalText: String? = null
    private var walletsLoaded = false
    private var query: String? = null
    private var balanceViewItems = listOf<BalanceViewItem2>()
    private val itemsBalanceHidden by lazy { mutableMapOf<Wallet, Boolean>() }

    // Refreshes are launched from several triggers; serialized, the last one started is the one shown.
    private val refreshMutex = Mutex()

    var uiState by mutableStateOf(
        TokenSelectUiState(
            items = balanceViewItems,
            noItems = noItems,
            isLoading = true,
        )
    )
        private set

    init {
        service.start()
        addCloseable(service)

        viewModelScope.launch {
            service.awaitWalletsLoaded()
            walletsLoaded = true
            service.balanceItemsFlow.collect { items ->
                refreshViewItems(items)
            }
        }
    }

    /** Hides the ZEC wallets that would refuse to pay [address], so the user cannot pick a dead end. */
    fun setRecipientAddress(address: String?) {
        if (address == recipientAddress) return
        recipientAddress = address
        viewModelScope.launch {
            if (walletsLoaded) refreshViewItems(service.balanceItemsFlow.value)
        }
    }

    fun onBalanceClick(item: BalanceViewItem2, onToggled: () -> Unit) {
        if (balanceHidden) {
            onToggled()
            itemsBalanceHidden[item.wallet] = !itemsBalanceHidden.getOrDefault(item.wallet, true)
            viewModelScope.launch {
                refreshViewItems(service.balanceItemsFlow.value)
            }
        }
    }

    private suspend fun refreshViewItems(balanceItems: List<BalanceItem>?) = refreshMutex.withLock {
        withContext(dispatcherProvider.io) {
            if (balanceItems != null) {
                var itemsFiltered: List<BalanceItem> = balanceItems.filter { it.hasSelectableBalance() }
                blockchainTypes?.let { types ->
                    itemsFiltered = itemsFiltered.filter { item ->
                        types.contains(item.wallet.token.blockchainType)
                    }
                }
                tokenTypes?.let { types ->
                    itemsFiltered = itemsFiltered.filter { item ->
                        types.contains(item.wallet.token.type)
                    }
                }
                itemsFilter?.let {
                    itemsFiltered = itemsFiltered.filter(it)
                }
                val refusals = recipientRefusals(itemsFiltered)
                itemsFiltered = itemsFiltered.filter { it.wallet !in refusals }
                noItems = itemsFiltered.isEmpty()
                refusalText = refusals.values.firstOrNull()?.message?.takeIf { noItems }

                val tmpQuery = query
                if (!tmpQuery.isNullOrBlank()) {
                    itemsFiltered = itemsFiltered.filter {
                        val coin = it.wallet.coin
                        coin.code.contains(tmpQuery, true) || coin.name.contains(tmpQuery, true)
                    }
                }

                val itemsSorted = balanceSorter.sort(
                    items = itemsFiltered,
                    sortType = BalanceSortType.Value
                )
                balanceViewItems = itemsSorted.map { balanceItem ->
                    balanceViewItemFactory.viewItem2(
                        item = balanceItem,
                        currency = service.baseCurrency,
                        roundingAmount = false,
                        hideBalance = balanceHiddenManager.balanceHidden &&
                                itemsBalanceHidden.getOrDefault(balanceItem.wallet, true),
                        watchAccount = service.isWatchAccount,
                        isSwipeToDeleteEnabled = true,
                        balanceViewType = balanceViewTypeManager.balanceViewTypeFlow.value,
                        networkAvailable = service.networkAvailable,
                        showStackingUnpaid = false,
                        displayDiffOptionType = DisplayDiffOptionType.NONE
                    )
                }
            } else {
                balanceViewItems = listOf()
            }

            emitState()
        }
    }

    private fun recipientRefusals(items: List<BalanceItem>): Map<Wallet, ZcashAdapter.ZcashError> {
        val address = recipientAddress ?: return emptyMap()
        return items.mapNotNull { item ->
            val adapter = adapterManager.getAdapterForWallet<IAdapter>(item.wallet) as? ZcashAdapter
            // Not a Zcash address at all: the blockchain filter already decided which wallets fit it.
            adapter?.recipientRefusal(address, allowPublicOutput = true)
                ?.takeIf { it != ZcashAdapter.ZcashError.InvalidAddress }
                ?.let { item.wallet to it }
        }.toMap()
    }

    fun updateFilter(q: String) {
        viewModelScope.launch {
            query = q
            if (walletsLoaded) refreshViewItems(service.balanceItemsFlow.value)
        }
    }

    private fun emitState() {
        viewModelScope.launch {
            uiState = TokenSelectUiState(
                items = balanceViewItems,
                noItems = noItems,
                isLoading = false,
                refusalText = refusalText,
            )
        }
    }
}

data class TokenSelectUiState(
    val items: List<BalanceViewItem2>,
    val noItems: Boolean,
    val isLoading: Boolean,
    /** Why the matching wallets cannot pay the recipient; replaces the generic empty text. */
    val refusalText: String? = null,
)

internal fun BalanceItem.hasSelectableBalance(): Boolean =
    balanceData.total > BigDecimal.ZERO
