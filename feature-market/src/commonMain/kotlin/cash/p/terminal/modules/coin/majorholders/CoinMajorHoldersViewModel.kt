package cash.p.terminal.modules.coin.majorholders

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.userMessage
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ViewModelUiState
import cash.p.terminal.core.brandColor
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.modules.coin.CoinViewFactory
import cash.p.terminal.modules.coin.MajorHolderItem
import cash.p.terminal.modules.coin.majorholders.CoinMajorHoldersModule.UiState
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui.compose.components.StackBarSlice
import io.horizontalsystems.core.entities.Blockchain
import cash.p.terminal.wallet.models.TokenHolders
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.withContext
import java.net.UnknownHostException

class CoinMajorHoldersViewModel(
    private val coinUid: String,
    private val blockchain: Blockchain,
    private val marketKit: MarketKitWrapper,
    private val factory: CoinViewFactory,
    private val dispatcherProvider: DispatcherProvider
) : ViewModelUiState<UiState>() {

    private var viewState: ViewState = ViewState.Loading
    private var top10Share: String = ""
    private var totalHoldersCount: String = ""
    private var seeAllUrl: String? = null
    private var chartData: List<StackBarSlice> = emptyList()
    private var topHolders: List<MajorHolderItem> = emptyList()
    private var error: TranslatableString? = null

    init {
        fetch()
    }

    override fun createState() = UiState(
        viewState = viewState,
        top10Share = top10Share,
        totalHoldersCount = totalHoldersCount,
        seeAllUrl = seeAllUrl,
        chartData = chartData,
        topHolders = topHolders,
        error = error
    )

    fun onErrorClick() {
        viewState = ViewState.Loading
        error = null
        emitState()
        fetch()
    }

    fun errorShown() {
        error = null
        emitState()
    }

    private fun fetch() {
        viewModelScope.launch {
            delay(200)
            try {
                val result = getTokenHolders(coinUid, blockchain.uid)
                val top10ShareNumber = result.topHolders.sumOf { it.percentage }
                seeAllUrl = result.holdersUrl
                top10Share = factory.getTop10Share(top10ShareNumber)
                totalHoldersCount = factory.getHoldersCount(result.count)
                viewState = ViewState.Success
                chartData = getChartData(top10ShareNumber.toFloat(), blockchain)
                topHolders = factory.getCoinMajorHolders(result)
                error = null
            } catch (e: Throwable) {
                viewState = ViewState.Error(e)
                error = errorText(e)
            }
            emitState()
        }
    }

    private suspend fun getTokenHolders(coinUid: String, blockchainUid: String): TokenHolders =
        withContext(dispatcherProvider.io) {
            marketKit.tokenHoldersSingle(coinUid, blockchainUid).await()
        }

    private fun getChartData(top10ShareFloat: Float, blockchain: Blockchain): List<StackBarSlice> {
        val remaining = 100f - top10ShareFloat
        val color = blockchain.type.brandColor
        return listOf(
            StackBarSlice(value = top10ShareFloat, color = color),
            StackBarSlice(value = remaining, color = color?.copy(alpha = 0.5f), dimmed = true),
        )
    }

    private fun errorText(error: Throwable): TranslatableString {
        return when (error) {
            is UnknownHostException -> TranslatableString.ResString(Res.string.Hud_Text_NoInternet)
            else -> TranslatableString.PlainString(error.userMessage)
        }
    }
}
