package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.StakingChartDisplayMode
import cash.p.terminal.network.pirate.domain.enity.InvestmentData
import cash.p.terminal.network.pirate.domain.enity.MasternodeReserves
import cash.p.terminal.network.pirate.domain.enity.PricePoint
import cash.p.terminal.network.pirate.domain.enity.StakingRoi
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.Token
import java.math.BigDecimal

internal sealed interface Remote<out T> {
    data object Loading : Remote<Nothing>
    data object Failed : Remote<Nothing>
    data class Ready<T>(val value: T) : Remote<T>
}

internal fun <T> Remote<T>.valueOrNull(): T? = (this as? Remote.Ready)?.value

/** A failed reload must not wipe what is already on screen. */
internal fun <T> Remote<T>.afterReload(result: Result<T>): Remote<T> =
    result.fold(onSuccess = { Remote.Ready(it) }, onFailure = { if (this is Remote.Ready) this else Remote.Failed })

/** Only a failed value goes back to the loader; a loaded one stays while it is requested again. */
internal fun <T> Remote<T>.retrying(): Remote<T> = if (this is Remote.Failed) Remote.Loading else this

/** Raw, unformatted data of one coin; [StakingDisplayMapper] is the only reader that turns it into text. */
internal data class StakingRaw(
    val token: Token? = null,
    val isWatchAccount: Boolean = false,
    val noAddress: Boolean = false,
    val refreshing: Boolean = false,
    val adapterBalance: BigDecimal? = null,
    val adapterSynced: Boolean = false,
    val compact: Remote<InvestmentData> = Remote.Loading,
    val roi: Remote<StakingRoi> = Remote.Loading,
    val price: BigDecimal? = null,
    val history: Remote<StakingHistory> = Remote.Loading,
    val historyLoadingMore: Boolean = false,
    val historyMoreFailed: Boolean = false,
    val days: Remote<List<PricePoint>> = Remote.Loading,
    val usdRates: Remote<Map<Long, BigDecimal>> = Remote.Loading,
    val usdToBase: BigDecimal? = null,
    val reserves: Remote<MasternodeReserves> = Remote.Loading,
    val premiumType: PremiumType = PremiumType.NONE,
    val daysPremiumLeft: Int = 0,
    val chartWindow: StakingChartWindow = StakingChartWindow.DAY,
    val chartUnit: StakingChartDisplayMode = StakingChartDisplayMode.COINS,
)
