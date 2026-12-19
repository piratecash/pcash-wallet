package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.network.pirate.domain.enity.Masternode
import cash.p.terminal.network.pirate.domain.enity.MasternodeReserves
import cash.p.terminal.network.pirate.domain.enity.MasternodeStatus
import cash.p.terminal.network.pirate.domain.enity.MasternodeType
import io.horizontalsystems.core.ILanguageManager
import io.horizontalsystems.core.entities.Currency
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale

/** Runs on the app's own number formatter: a stub would hide its rounding. */
class StakingFormatTest {

    private val numberFormatter = NumberFormatter(
        mockk<ILanguageManager> { every { currentLocale } returns Locale.US },
    )
    private val currency = Currency("USD", "$", 2)

    @Test
    fun coins_largeAmountWithEightDecimals_keepsAllOfThem() {
        assertEquals("1,351.77061234 wDASH", format().coins(BigDecimal("1351.77061234")))
    }

    @Test
    fun fiat_fractionOfCent_isNotRoundedToCents() {
        assertEquals("$0.001234", format(price = "0.001").fiat(BigDecimal("1.234")))
    }

    @Test
    fun fiat_aboveDollar_hasCents() {
        assertEquals("$12.35", format(price = "1").fiat(BigDecimal("12.3456")))
    }

    @Test
    fun axisFiat_smallRange_endsDiffer() {
        assertEquals("$0.0012", labels().axisFiat(BigDecimal("0.0012")))
        assertEquals("$0.0031", labels().axisFiat(BigDecimal("0.0031")))
    }

    @Test
    fun axisCoins_belowThousandth_keepsSignificantDigits() {
        assertEquals("0.00012345", labels().axisCoins(BigDecimal("0.00012345")))
    }

    @Test
    fun poolUi_collateral_isFullNumberInDash() {
        val node = Masternode("1", "EVO #1", MasternodeType.EVO, MasternodeStatus.ENABLED, BigDecimal("4000"), null)
        val reserves = Remote.Ready(MasternodeReserves(listOf(node, node.copy(id = "2"))))

        val pool = reserves.poolUi(format(), StakingDateFormatter(), BigDecimal.ONE) as StakingPoolUi.Data

        assertEquals("8,000 DASH", pool.locked)
        assertEquals("4,000 DASH", pool.nodes.first().locked)
    }

    private fun format(price: String? = null) =
        StakingFormat(numberFormatter, false, "wDASH", 18, currency, price?.let(::BigDecimal))

    private fun labels() = StakingChartLabels(false, "wDASH", currency, numberFormatter, StakingDateFormatter())
}
