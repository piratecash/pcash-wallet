package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.featureStacking.ui.StakingChartDisplayMode
import cash.p.terminal.featureStacking.ui.dailyRates
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.enity.StakePage
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.network.pirate.domain.enity.roiFor
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.tokenQueryId
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DEFAULT_TRIAL_DAYS = 15

/** One staking coin of the screen; every tab has its own instance, so a late response cannot reach another coin. */
internal class StackingCoinViewModel(
    private val type: StackingType,
    private val walletSource: StakingWalletSource,
    private val piratePlaceRepository: PiratePlaceRepository,
    private val priceProvider: StakingPriceProvider,
    private val currencyManager: CurrencyManager,
    private val balanceHiddenManager: IBalanceHiddenManager,
    private val checkPremiumUseCase: CheckPremiumUseCase,
    private val dispatcherProvider: DispatcherProvider,
    private val mapper: StakingDisplayMapper,
) : ViewModel() {

    private val logger = Logger.withTag("StackingCoinViewModel")

    private var raw = StakingRaw()
    private val boundWallet = MutableStateFlow<Wallet?>(null)
    private var address: String? = null
    private var globalHidden = balanceHiddenManager.balanceHiddenFlow.value
    private var walletHidden: Boolean? = null
    private var pricesCurrency: String? = null
    private var loadJob: Job? = null
    private var historyJob: Job? = null

    private val rowCache = StakingRowCache()
    private val _uiState = mutableStateOf(render())
    val uiState: State<StackingCoinUIState> get() = _uiState

    init {
        viewModelScope.launch {
            balanceHiddenManager.balanceHiddenFlow.collect {
                globalHidden = it
                publish()
            }
        }
        // Not tied to the load job: auto-hide on the desktop fires while the screen is paused.
        viewModelScope.launch { collectWalletHidden() }
        viewModelScope.launch {
            currencyManager.baseCurrencyUpdatedFlow.collectLatest { if (address != null) reloadPrices() }
        }
        if (type != StackingType.WDASH) loadPremium()
    }

    private fun loadPremium() {
        viewModelScope.launch {
            val premiumType = withContext(dispatcherProvider.io) { checkPremiumUseCase.update() }
            update { copy(premiumType = premiumType) }
        }
        viewModelScope.launch {
            val trial = checkPremiumUseCase.checkTrialPremiumStatus() as? TrialPremiumResult.DemoActive
            update { copy(daysPremiumLeft = trial?.daysLeft ?: DEFAULT_TRIAL_DAYS) }
        }
    }

    fun toggleBalanceVisibility() {
        boundWallet.value?.let { balanceHiddenManager.toggleWalletBalanceHidden(it.tokenQueryId) }
            ?: balanceHiddenManager.toggleBalanceHidden()
    }

    fun selectChartWindow(window: StakingChartWindow) = update { copy(chartWindow = window) }

    fun selectChartUnit(unit: StakingChartDisplayMode) = update { copy(chartUnit = unit) }

    /** Starts a load that replaces the previous one; its collectors are children of the returned job. */
    fun loadData(refreshing: Boolean = false): Job {
        loadJob?.cancel()
        historyJob?.cancel()
        update { copy(historyLoadingMore = false, historyMoreFailed = false) }
        return viewModelScope.launch {
            if (refreshing) update { copy(refreshing = true) }
            try {
                val wallet = walletSource.resolve(type)
                val address = wallet?.let { walletSource.awaitReceiveAddress(it) }
                if (wallet == null || address == null) {
                    update {
                        copy(
                            token = wallet?.token,
                            isWatchAccount = wallet?.account?.isWatchAccount == true,
                            noAddress = true,
                        )
                    }
                    return@launch
                }
                bind(wallet, address)
                launch { collectAdapterBalance(wallet) }
                loadRemote(address)
            } finally {
                if (refreshing) update { copy(refreshing = false) }
            }
        }.also { loadJob = it }
    }

    fun cancelLoad() {
        loadJob?.cancel()
    }

    fun refresh(): Job {
        boundWallet.value?.let(walletSource::refreshBalance)
        return loadData(refreshing = true)
    }

    /** Back to the loader, for a screen that showed an error. */
    fun retry(): Job {
        update {
            copy(
                noAddress = false, compact = Remote.Loading, history = Remote.Loading,
                days = Remote.Loading, usdRates = Remote.Loading, reserves = Remote.Loading, roi = Remote.Loading,
            )
        }
        return loadData()
    }

    /** Next page, or a whole reload after the first one failed: only [loadData] loads the first page. */
    fun loadMoreHistory() {
        if (raw.history is Remote.Failed) {
            update { copy(history = Remote.Loading) }
            loadData()
            return
        }
        val address = address ?: return
        val loaded = raw.history.valueOrNull() ?: return
        if (loaded.reachedEnd || raw.historyLoadingMore) return
        update { copy(historyLoadingMore = true, historyMoreFailed = false) }
        historyJob = viewModelScope.launch { fetchHistoryPage(address, loaded.nextPage) }
    }

    fun retryReserves() {
        update { copy(reserves = reserves.retrying()) }
        loadData()
    }

    /** The day window is drawn from the history, the others from the daily points: a reload covers both. */
    fun retryChart() {
        update { copy(days = days.retrying(), usdRates = usdRates.retrying(), history = history.retrying()) }
        loadData()
    }

    private fun bind(wallet: Wallet, address: String) {
        if (this.address != null && this.address != address) dropDataOfOtherAddress()
        boundWallet.value = wallet
        this.address = address
        update { copy(token = wallet.token, isWatchAccount = wallet.account.isWatchAccount, noAddress = false) }
        syncAdapterBalance(wallet)
    }

    private fun dropDataOfOtherAddress() {
        raw = StakingRaw(
            premiumType = raw.premiumType, daysPremiumLeft = raw.daysPremiumLeft,
            chartWindow = raw.chartWindow, chartUnit = raw.chartUnit,
        )
        pricesCurrency = null
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun collectWalletHidden() {
        boundWallet.filterNotNull()
            .flatMapLatest { balanceHiddenManager.walletBalanceHiddenFlow(it.tokenQueryId) }
            .collect {
                walletHidden = it
                publish()
            }
    }

    private suspend fun collectAdapterBalance(wallet: Wallet) {
        val adapter = walletSource.balanceAdapter(wallet) ?: return
        merge(adapter.balanceUpdatedFlow, adapter.balanceStateUpdatedFlow).collect { syncAdapterBalance(wallet) }
    }

    private fun syncAdapterBalance(wallet: Wallet) {
        val adapter = walletSource.balanceAdapter(wallet)
        update {
            copy(
                adapterBalance = adapter?.balanceData?.total,
                adapterSynced = adapter?.balanceState is AdapterState.Synced,
            )
        }
    }

    /** A failed request keeps the earlier price, but never one in another currency. */
    private fun dropPricesOfOtherCurrency() {
        val currency = currencyManager.baseCurrency.code
        if (currency != pricesCurrency) update { copy(price = null, usdToBase = null) }
        pricesCurrency = currency
    }

    private suspend fun loadRemote(address: String) = coroutineScope {
        launch { reloadPrices() }
        launch { loadCompact(address) }
        launch { loadFirstPage(address) }
        launch { loadRoi() }
        launch { loadDays(address) }
        if (type == StackingType.WDASH) launch { loadReserves() }
    }

    /** In the offline mode of the network the address must not reach the server. */
    private suspend fun <T> attemptWithAddress(request: suspend () -> T): Result<T> = attempt {
        check(boundWallet.value?.let(walletSource::isNetworkOffline) == false) { "Network is offline" }
        request()
    }

    private suspend fun loadCompact(address: String) {
        val result = attemptWithAddress {
            piratePlaceRepository.getInvestmentData(type.apiCode, address) ?: unseenAddressData()
        }
        // Only the class: the message of a network error carries the URL with the address.
        result.exceptionOrNull()?.let { logger.w { "Staking data request failed: ${it::class.simpleName}" } }
        update { copy(compact = compact.afterReload(result)) }
    }

    private suspend fun loadFirstPage(address: String) {
        val result = attemptWithAddress { fetchPage(address, 1) }
        update { copy(history = history.afterReload(result.map { page -> mergedFirstPage(page) })) }
    }

    private fun mergedFirstPage(page: StakePage): StakingHistory =
        (raw.history.valueOrNull() ?: StakingHistory()).refreshedWith(page)

    private suspend fun fetchPage(address: String, page: Int) =
        piratePlaceRepository.getStakeData(type.apiCode, address, page, HISTORY_PAGE_SIZE)

    private suspend fun fetchHistoryPage(address: String, page: Int) {
        val result = attemptWithAddress { fetchPage(address, page) }
        update {
            // A reload may have started the list over: the page would leave a gap in it.
            val current = history.valueOrNull()?.takeIf { it.nextPage == page }
            val merged = result.getOrNull()?.let { current?.withPage(it) }
            copy(
                history = merged?.let { Remote.Ready(it) } ?: history,
                historyLoadingMore = false,
                historyMoreFailed = current != null && result.isFailure,
            )
        }
    }

    private suspend fun loadRoi() {
        val result = attempt { piratePlaceRepository.getStakingRoi().roiFor(type.coinUid) }
        update { copy(roi = roi.afterReload(result)) }
    }

    private suspend fun reloadPrices() = coroutineScope {
        dropPricesOfOtherCurrency()
        launch { loadPrice() }
        launch { loadUsdRates() }
    }

    private suspend fun loadPrice() {
        val currency = currencyManager.baseCurrency.code
        val result = attempt { priceProvider.price(type, currency) }
        update { copy(price = result.getOrNull()?.takeIf { isBaseCurrency(currency) } ?: price) }
    }

    /** The currency may change during a request: its answer must not be shown with the new symbol. */
    private fun isBaseCurrency(code: String) = currencyManager.baseCurrency.code == code

    private suspend fun loadDays(address: String) {
        val result = attemptWithAddress {
            piratePlaceRepository.getInvestmentChart(type.apiCode, address, ChartPeriod.DAY).points
        }
        update { copy(days = days.afterReload(result)) }
    }

    private suspend fun loadRates() =
        dailyRates(piratePlaceRepository.getCoinPriceChart(type.coinUid, ChartPeriod.MAX))

    private suspend fun loadUsdRates() = coroutineScope {
        val currency = currencyManager.baseCurrency.code
        val rates = async { attempt { loadRates() } }
        val usdToBase = async { attempt { priceProvider.usdTo(currency) } }
        val ratesResult = rates.await()
        val usdToBaseResult = usdToBase.await()
        update {
            copy(
                usdRates = usdRates.afterReload(ratesResult),
                usdToBase = usdToBaseResult.getOrNull()?.takeIf { isBaseCurrency(currency) } ?: this.usdToBase,
            )
        }
    }

    private suspend fun loadReserves() {
        val result = attempt { piratePlaceRepository.getMasternodeReserves() }
        update { copy(reserves = reserves.afterReload(result)) }
    }

    private fun update(transform: StakingRaw.() -> StakingRaw) {
        raw = raw.transform()
        publish()
    }

    private fun publish() {
        _uiState.value = render()
    }

    private fun render(): StackingCoinUIState = mapper.map(
        type = type,
        raw = raw,
        hidden = walletHidden ?: globalHidden,
        currency = currencyManager.baseCurrency,
        rowCache = rowCache,
    )
}
