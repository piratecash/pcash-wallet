package cash.p.terminal.screenshots

import cash.p.terminal.modules.market.finance.FinanceActions
import cash.p.terminal.modules.market.finance.FinanceSamples
import cash.p.terminal.modules.market.finance.FinanceScreen
import cash.p.terminal.modules.market.finance.FinanceState
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * Local-only design check of the finance sheet. Run with:
 * `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*FinanceScreenshotTest"`.
 */
abstract class BaseFinanceScreenshotTest(
    suffix: String = "",
    dumpFull: Boolean? = null,
) : MarketScreenshotSupport("Finance", suffix, dumpFull = dumpFull) {
    protected val samples = FinanceSamples

    protected fun finance(name: String, state: FinanceState) = sheet(name) { FinanceScreen(state, FinanceActions()) }
}

@Config(qualifiers = "ru-w360dp-h800dp-xxhdpi")
class FinanceScreenshotTest : BaseFinanceScreenshotTest(dumpFull = false) {
    @Test fun staking() = finance("08-finance-staking", samples.stakingTab)

    @Test fun stakingInvalid() = finance("x-finance-staking-invalid", samples.stakingInvalid)

    @Test fun stakingError() = finance("x-finance-staking-error", samples.stakingError)

    @Test fun portfolio() = finance("09-finance-portfolio", samples.portfolioTab)

    @Test fun pcash() = finance("10-finance-pcash", samples.pcashTab)

    @Test fun hiddenBalance() = finance("x-finance-hidden", samples.hiddenBalance)

    @Test fun noCoins() = finance("x-finance-empty", samples.noCoins)

    @Test fun noAccount() = finance("x-finance-no-account", samples.noAccount)

    @Test fun loadingPortfolio() = finance("x-finance-loading", samples.loadingPortfolio)

    @Test fun loadingEcosystem() = finance("x-finance-pcash-loading", samples.loadingEcosystem)

    @Test fun marketError() = finance("x-finance-error", samples.portfolioMarketError)

    @Test fun ecosystemError() = finance("x-finance-pcash-error", samples.ecosystemError)

    @Test fun longAmount() = finance("x-finance-long", samples.longAmount)
}

@Config(qualifiers = "ru-w360dp-h2600dp-xxhdpi")
class FullFinanceScreenshotTest : BaseFinanceScreenshotTest(suffix = "_tall", dumpFull = true) {
    @Test fun staking() = finance("08-finance-staking-full", samples.stakingTab)

    @Test fun portfolio() = finance("09-finance-portfolio-full", samples.portfolioTab)

    @Test fun pcash() = finance("10-finance-pcash-full", samples.pcashTab)
}

@Config(qualifiers = "ru-w320dp-h800dp-xxhdpi")
class NarrowFinanceScreenshotTest : BaseFinanceScreenshotTest(suffix = "_w320") {
    @Test fun staking() = finance("08-finance-staking", samples.stakingTab)

    @Test fun portfolio() = finance("09-finance-portfolio", samples.portfolioTab)

    @Test fun pcash() = finance("10-finance-pcash", samples.pcashTab)

    @Test fun longAmount() = finance("x-finance-long", samples.longAmount)
}

@Config(qualifiers = "ru-w400dp-h800dp-xxhdpi")
class WideFinanceScreenshotTest : BaseFinanceScreenshotTest(suffix = "_w400") {
    @Test fun staking() = finance("08-finance-staking", samples.stakingTab)

    @Test fun portfolio() = finance("09-finance-portfolio", samples.portfolioTab)

    @Test fun pcash() = finance("10-finance-pcash", samples.pcashTab)
}
