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
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.entities.TokenQuery
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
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
    private var query = ""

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
        viewModelScope.launch {
            reloadItems()
            emitState(loading = false)
        }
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

    fun setQuery(q: String) {
        query = q
        coinsProvider.setQuery(q)
        viewModelScope.launch {
            reloadItems()
            emitState()
        }
    }

    private suspend fun reloadItems() = withContext(dispatcherProvider.io) {
        val activeWallets = getKoinInstance<IWalletManager>().activeWallets
        val resultTokens = mutableListOf<CoinBalanceItem>()

        if (query.isEmpty()) {
            //Enabled Tokens
            activeWallets.map { wallet ->
                val balance =
                    adapterManager.getBalanceAdapterForWallet(wallet)?.balanceData?.total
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
                .let {
                    resultTokens.addAll(it)
                }

            // Suggested Tokens
            otherSelectedToken?.let { otherToken ->
                val topFullCoins = marketKit.fullCoins("", limit = 100)
                val tokens =
                    topFullCoins.flatMap { fullCoin ->
                        fullCoin.eligibleTokens(activeAccount.type)
                    }
                        .filter { it.blockchainType == otherToken.blockchainType }
                val suggestedTokens = tokens.filter { tokenToFilter ->
                    resultTokens.none { tokenToFilter == it.token }
                }

                suggestedTokens
                    .sortedWith(
                        compareBy<Token> { it.coin.marketCapRank }
                            .thenBy { it.blockchainType.order }
                            .thenBy { it.badge }
                    )
                    .map { CoinBalanceItem(it, null, null) }
                    .let {
                        resultTokens.addAll(it)
                    }
            }

            // Featured Tokens
            val tokenQueries: List<TokenQuery> = when (activeAccount.type) {
                is AccountType.HdExtendedKey -> {
                    BlockchainType.supported.map { it.nativeTokenQueries }.flatten()
                }

                else -> {
                    BlockchainType.supported.map { it.defaultTokenQuery }
                }
            }

            val supportedNativeTokens = marketKit.tokens(tokenQueries)
            supportedNativeTokens.filter { token ->
                token.blockchainType.supports(activeAccount.type) &&
                    token.supports(activeAccount.type) &&
                    resultTokens.none { it.token == token }
            }
                .sortedWith(
                    compareBy<Token> { it.blockchainType.order }
                        .thenBy { it.badge }
                ).map {
                    CoinBalanceItem(it, null, null)
                }.let {
                    resultTokens.addAll(it)
                }

            coinBalanceItems = resultTokens
            return@withContext
        }

        val searchResults =
            coinsProvider.getItems()
                .flatMap { it.eligibleTokens(activeAccount.type) }
                .map {
                    val balance: BigDecimal? =
                        activeWallets.firstOrNull { wallet ->
                            wallet.coin.uid == it.coin.uid &&
                                    wallet.token.blockchainType == it.blockchainType &&
                                    wallet.token.type == it.type
                        }
                            ?.let { wallet ->
                                adapterManager.getBalanceAdapterForWallet(wallet)?.balanceData?.total
                            }
                    CoinBalanceItem(it, balance, getFiatValue(it, balance))
                }
                .sortedWith(compareByDescending { it.balance })

        coinBalanceItems = searchResults
    }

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

}

data class SwapSelectCoinUiState(
    val coinBalanceItems: List<CoinBalanceItem>,
    val balanceHidden: Boolean,
    val loading: Boolean = true
)
