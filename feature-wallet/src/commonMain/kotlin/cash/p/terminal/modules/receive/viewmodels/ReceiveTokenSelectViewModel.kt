package cash.p.terminal.modules.receive.viewmodels

import cash.p.terminal.wallet.IAdapterManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.eligibleTokens
import cash.p.terminal.core.isDefault
import cash.p.terminal.core.utils.Utils
import cash.p.terminal.modules.receive.FullCoinsProvider
import cash.p.terminal.modules.send.catchingHardwareFailure
import cash.p.terminal.ui.compose.components.ErrorHudEvent
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.FullCoin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.isZcashAddressSpec
import cash.p.terminal.wallet.policy.PlatformChainSupport
import io.horizontalsystems.core.entities.BlockchainType
import cash.p.terminal.wallet.useCases.WalletUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.java.KoinJavaComponent.inject

class ReceiveTokenSelectViewModel(
    private val walletManager: IWalletManager,
    private val activeAccount: Account,
    private val fullCoinsProvider: FullCoinsProvider,
    private val adapterManager: IAdapterManager,
) : ViewModel() {
    var uiState by mutableStateOf(ReceiveTokenSelectUiState())
    var errorEvent by mutableStateOf<ErrorHudEvent?>(null)
        private set
    private val walletUseCase: WalletUseCase by inject(WalletUseCase::class.java)
    private val chainSupport: PlatformChainSupport by inject(PlatformChainSupport::class.java)

    private var query = ""
    private var limit = PAGE_SIZE
    private var loadJob: Job? = null

    init {
        fullCoinsProvider.setActiveWallets(walletManager.activeWallets)
        load()
    }

    fun updateFilter(q: String) {
        // The search bar re-reports a restored query when the page returns; that must not reset the depth.
        if (q == query) return

        query = q
        fullCoinsProvider.setQuery(q)
        limit = PAGE_SIZE
        uiState = uiState.copy(hasMore = false)
        load()
    }

    fun onBottomReached() {
        if (!uiState.hasMore || loadJob?.isActive == true) return

        limit += PAGE_SIZE
        load()
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val page = fullCoinsProvider.getPage(limit)
            uiState = ReceiveTokenSelectUiState(
                fullCoins = page.items,
                isLoading = false,
                hasMore = page.hasMore,
            )
        }
    }

    suspend fun getCoinForReceiveType(fullCoin: FullCoin): CoinForReceiveType? =
        catchingHardwareFailure(onError = { errorEvent = ErrorHudEvent(it) }) { receiveTypeOf(fullCoin) }

    fun onErrorShown() {
        errorEvent = null
    }

    private suspend fun receiveTypeOf(fullCoin: FullCoin): CoinForReceiveType? {
        val eligibleTokens = fullCoin.eligibleTokens(activeAccount.type)

        return when {
            eligibleTokens.isEmpty() -> null
            eligibleTokens.size == 1 -> single(eligibleTokens.first())

            eligibleTokens.all { it.type is TokenType.Derived } ||
                eligibleTokens.all { it.isLitecoinAddressVariant() } -> {
                receiveType(fullCoin, eligibleTokens, CoinForReceiveType.MultipleDerivations)
            }

            eligibleTokens.all { it.type is TokenType.AddressTyped } -> {
                receiveType(fullCoin, eligibleTokens, CoinForReceiveType.MultipleAddressTypes)
            }

            eligibleTokens.all { it.isZcashAddressSpec } -> {
                receiveType(fullCoin, eligibleTokens, CoinForReceiveType.MultipleAddressTypes)
            }

            else -> CoinForReceiveType.MultipleBlockchains
        }
    }

    private suspend fun receiveType(
        fullCoin: FullCoin,
        eligibleTokens: List<Token>,
        multipleType: CoinForReceiveType
    ): CoinForReceiveType? {
        val activeWallets = walletManager.activeWallets.filter { it.coin == fullCoin.coin }

        return when {
            activeWallets.isEmpty() -> {
                eligibleTokens.find { it.isDefault }?.let { single(it) }
            }

            activeWallets.size == 1 -> {
                CoinForReceiveType.Single(activeWallets.first())
            }

            else -> {
                multipleType
            }
        }
    }

    private fun Token.isLitecoinAddressVariant(): Boolean {
        return blockchainType == BlockchainType.Litecoin &&
            (type is TokenType.Derived || type == TokenType.Mweb)
    }

    // Checked before creation: a saved wallet of a chain the platform cannot run would stay in the balance.
    private suspend fun single(token: Token): CoinForReceiveType? {
        if (!chainSupport.isSupported(token, activeAccount)) return CoinForReceiveType.NotSupportedOnPlatform
        return getOrCreateWallet(token)?.let(CoinForReceiveType::Single)
    }

    private suspend fun getOrCreateWallet(token: Token): Wallet? {
        return walletUseCase.getWallet(token)
            ?: createWallet(token)
    }

    private suspend fun createWallet(token: Token): Wallet? {
        val wallet = walletUseCase.createWalletIfNotExists(token) ?: return null

        Utils.waitUntil(1000L, 100L) {
            adapterManager.getReceiveAdapterForWallet(wallet) != null
        }

        return wallet
    }

    private companion object {
        const val PAGE_SIZE = 200
    }
}

sealed interface CoinForReceiveType {
    data class Single(val wallet: Wallet) : CoinForReceiveType
    object MultipleDerivations : CoinForReceiveType
    object MultipleAddressTypes : CoinForReceiveType
    object MultipleBlockchains : CoinForReceiveType
    object NotSupportedOnPlatform : CoinForReceiveType
}

data class ReceiveTokenSelectUiState(
    val fullCoins: List<FullCoin> = emptyList(),
    val isLoading: Boolean = true,
    val hasMore: Boolean = false,
)
