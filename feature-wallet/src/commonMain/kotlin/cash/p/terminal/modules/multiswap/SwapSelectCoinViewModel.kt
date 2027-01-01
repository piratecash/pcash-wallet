package cash.p.terminal.modules.multiswap

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.defaultTokenQuery
import cash.p.terminal.core.eligibleTokens
import cash.p.terminal.core.nativeTokenQueries
import cash.p.terminal.core.order
import cash.p.terminal.core.supported
import cash.p.terminal.core.supports
import cash.p.terminal.modules.receive.FullCoinsProvider
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.entities.TokenQuery
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.managers.IBalanceHiddenManager

class SwapSelectCoinViewModel(
    private val otherSelectedToken: Token?,
    private val activeAccount: Account,
    private val dispatcherProvider: DispatcherProvider,
    private val balanceHiddenManager: IBalanceHiddenManager,
) : ViewModel() {
    private val coinsProvider = FullCoinsProvider(
        getKoinInstance<MarketKitWrapper>(),
        activeAccount,
        dispatcherProvider
    )
    private val adapterManager = getKoinInstance<IAdapterManager>()
    private val currencyManager = getKoinInstance<CurrencyManager>()
    private val marketKit = getKoinInstance<MarketKitWrapper>()
    private val numberFormatter = getKoinInstance<IAppNumberFormatter>()
    private val coinAmountFormatter = getKoinInstance<CoinAmountFormatter>()
    private var reloadJob: Job? = null

    private var coinBalanceItems = listOf<CoinBalanceItem>()

    // Lets an amount revealed here re-hide on the next tap even when global visibility is on.
    private val balanceToggledHere = mutableSetOf<String>()

    var uiState by mutableStateOf(
        SwapSelectCoinUiState(
            coinBalanceItems = coinBalanceItems,
            balanceHidden = balanceHiddenManager.balanceHidden,
            loading = true
        )
    )

    init {
        coinsProvider.setActiveWallets(getKoinInstance<IWalletManager>().activeWallets)
        reloadItems()
        viewModelScope.launch {
            balanceHiddenManager.anyWalletVisibilityChangedFlow.collect {
                emitState(loading = uiState.loading)
            }
        }
    }

    fun toggleBalanceHidden() {
        balanceToggledHere.clear()
        balanceHiddenManager.toggleBalanceHidden()
    }

    fun toggleItemBalanceHidden(item: CoinBalanceItem) {
        val id = item.token.tokenQuery.id
        balanceToggledHere += id
        balanceHiddenManager.toggleWalletBalanceHidden(id)
    }

    fun setQuery(q: String) = reloadItems(q, SEARCH_DEBOUNCE_MS)

    private fun reloadItems(query: String = "", delayMs: Long = 0) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            delay(delayMs)
            coinsProvider.setQuery(query)
            coinBalanceItems = loadItems(query)
            emitState()
        }
    }

    private suspend fun loadItems(query: String): List<CoinBalanceItem> = withContext(dispatcherProvider.io) {
        val activeWallets = getKoinInstance<IWalletManager>().activeWallets
        if (query.isNotEmpty()) return@withContext searchItems(activeWallets)

        val walletItems = walletItems(activeWallets)
        val listedItems = walletItems + suggestedItems(walletItems)
        listedItems + featuredItems(listedItems)
    }

    private fun walletItems(activeWallets: List<Wallet>): List<CoinBalanceItem> =
        activeWallets.map { wallet ->
            val balance = adapterManager.getBalanceAdapterForWallet(wallet)?.balanceData?.total
            CoinBalanceItem(wallet.token, balance, getFiatValue(wallet.token, balance))
        }.sortedWith(
            if (otherSelectedToken != null) {
                compareBy<CoinBalanceItem> { it.token.blockchainType != otherSelectedToken.blockchainType }
                    .thenByDescending { it.fiatBalanceValue?.value }
            } else {
                compareByDescending { it.fiatBalanceValue?.value }
            }
                .thenBy { it.token.coin.code }
                .thenBy { it.token.blockchainType.order }
                .thenBy { it.token.badge }
        )

    private suspend fun suggestedItems(listedItems: List<CoinBalanceItem>): List<CoinBalanceItem> {
        val otherToken = otherSelectedToken ?: return emptyList()
        return marketKit.fullCoins("", limit = 100)
            .flatMap { it.eligibleTokens(activeAccount.type) }
            .filter { token ->
                token.blockchainType == otherToken.blockchainType && listedItems.none { it.token == token }
            }
            .sortedWith(
                compareBy<Token> { it.coin.marketCapRank }
                    .thenBy { it.blockchainType.order }
                    .thenBy { it.badge }
            )
            .map { CoinBalanceItem(it, null, null) }
    }

    private fun featuredItems(listedItems: List<CoinBalanceItem>): List<CoinBalanceItem> {
        val tokenQueries: List<TokenQuery> = when (activeAccount.type) {
            is AccountType.HdExtendedKey -> BlockchainType.supported.flatMap { it.nativeTokenQueries }
            else -> BlockchainType.supported.map { it.defaultTokenQuery }
        }
        return marketKit.tokens(tokenQueries)
            .filter { token ->
                token.blockchainType.supports(activeAccount.type) &&
                    token.supports(activeAccount.type) &&
                    listedItems.none { it.token == token }
            }
            .sortedWith(
                compareBy<Token> { it.blockchainType.order }
                    .thenBy { it.badge }
            )
            .map { CoinBalanceItem(it, null, null) }
    }

    private suspend fun searchItems(activeWallets: List<Wallet>): List<CoinBalanceItem> =
        coinsProvider.getItems()
            .flatMap { it.eligibleTokens(activeAccount.type) }
            .map { token ->
                val balance = activeWallets.firstOrNull { wallet ->
                    wallet.coin.uid == token.coin.uid &&
                        wallet.token.blockchainType == token.blockchainType &&
                        wallet.token.type == token.type
                }?.let { wallet ->
                    adapterManager.getBalanceAdapterForWallet(wallet)?.balanceData?.total
                }
                CoinBalanceItem(token, balance, getFiatValue(token, balance))
            }
            .sortedWith(compareByDescending { it.balance })

    private fun emitState(loading: Boolean = false) {
        uiState = SwapSelectCoinUiState(
            coinBalanceItems = coinBalanceItems.map(::withBalanceVisibility),
            balanceHidden = balanceHiddenManager.balanceHidden,
            loading = loading
        )
    }

    private fun withBalanceVisibility(item: CoinBalanceItem): CoinBalanceItem {
        val balance = item.balance ?: return item
        val id = item.token.tokenQuery.id
        val hidden = balanceHiddenManager.isWalletBalanceHidden(id)
        return item.copy(
            balanceText = coinAmountFormatter.short(
                balance,
                coinAmountFormatter.unit(item.token.blockchainType, item.token.coin.code, 8),
            ),
            fiatBalanceText = item.fiatBalanceValue?.let {
                numberFormatter.formatFiatShort(it.value, it.currency.symbol, 2)
            },
            balanceHidden = hidden,
            balanceClickToggles = hidden || id in balanceToggledHere
        )
    }

    private fun getFiatValue(token: Token, balance: BigDecimal?): CurrencyValue? {
        return balance?.let {
            getXRate(token)?.multiply(it)
        }?.let { fiatBalance ->
            CurrencyValue(currencyManager.baseCurrency, fiatBalance)
        }
    }

    private fun getXRate(token: Token): BigDecimal? {
        val currency = currencyManager.baseCurrency
        return marketKit.coinPrice(token.coin.uid, currency.code)?.value
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
    }
}

data class SwapSelectCoinUiState(
    val coinBalanceItems: List<CoinBalanceItem>,
    val balanceHidden: Boolean,
    val loading: Boolean = true
)
