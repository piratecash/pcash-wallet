package cash.p.terminal.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.modules.multiswap.FixedRateOffer
import cash.p.terminal.modules.multiswap.FixedRateRowState
import cash.p.terminal.modules.multiswap.FixedRateSheetState
import cash.p.terminal.modules.multiswap.PriceImpactLevel
import cash.p.terminal.modules.multiswap.SwapConfirmUiState
import cash.p.terminal.modules.multiswap.SwapFixedRateUnavailable
import cash.p.terminal.modules.multiswap.SwapProviderQuote
import cash.p.terminal.modules.multiswap.SwapScreenSnapshot
import cash.p.terminal.modules.multiswap.SwapUiState
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.ProviderRiskType
import cash.p.terminal.modules.multiswap.support.SwapProviderSupport
import cash.p.terminal.modules.multiswap.support.SwapProviderSupportRow
import cash.p.terminal.modules.transactionInfo.TransactionInfoSection
import cash.p.terminal.modules.transactionInfo.TransactionInfoViewItem
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TransactionInfo_Price
import cash.p.terminal.resources.ic_change_now
import cash.p.terminal.resources.pancake
import cash.p.terminal.resources.swap_fixed_rate_delayed_notice
import cash.p.terminal.resources.swap_rate_type
import cash.p.terminal.resources.swap_rate_type_fixed
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.mockk.every
import io.mockk.mockk
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.stringResource
import org.junit.Test
import org.robolectric.annotation.Config
import java.math.BigDecimal

/** The fixed-rate frames; recorded and named like [SwapRedesignScreenshotTest]. */
abstract class BaseFixedRateScreenshotTest(fileSuffix: String) : SwapScreenshotFixture(fileSuffix) {
    private val changeNow = provider("ChangeNow", Res.drawable.ic_change_now, ProviderRiskType.PreCheck)
    private val pancakeSwap = provider("PancakeSwap", Res.drawable.pancake, ProviderRiskType.Auto)
    private val available = FixedRateOffer.Available(BigDecimal("1.8"))
    private val support =
        SwapProviderSupport("ChangeNow", "support@changenow.io", "changenow.io", "a8f3c1d07b5e4f2a9d27e")
    private val navigation get() = HSNavigation(NavBackStack<HSPage>())

    @Test fun form_off() = form("FixedRateOff", formState(checked = false, available))

    @Test fun form_notInProvider() =
        form(
            "FixedRateNotInProvider",
            formState(checked = false, FixedRateOffer.NotInProvider("PancakeSwap"), pancakeSwap),
        )

    @Test fun form_notForPair() = form("FixedRateNotForPair", formState(checked = false, FixedRateOffer.NotForPair))

    @Test fun form_on() = form("FixedRateOn", formState(checked = true, available))

    @Test fun form_quoteFailed() = form(
        "FixedRateQuoteFailed",
        usdtBase.copy(
            error = SwapFixedRateUnavailable(),
            fixedRateRow = FixedRateRowState(checked = true, FixedRateOffer.None),
            bottomInput = side(unavailable = true),
        ),
    )

    @Test fun risks_empty() = capture("FixedRateRisks") { FormWithRisks() }

    @Test fun risks_accepted() = capture(
        "FixedRateRisksAccepted",
        prepare = {
            val terms = composeRule.onAllNodesWithText("Я понимаю", substring = true)
            repeat(TERMS) { terms[it].performClick() }
        },
    ) { FormWithRisks() }

    @Test fun review_active() = fixedReview("FixedRateReview") { it }

    @Test fun review_expired() = fixedReview("FixedRateReviewExpired") { it.copy(expired = true, expiresIn = 0) }

    @Test fun details_delayed() = capture("FixedRateDetails") {
        Details(
            listOf(
                TransactionInfoViewItem.PriceWithToggle(
                    stringResource(Res.string.TransactionInfo_Price),
                    "USDT = 0.00002085 BTC",
                    "BTC = 47958 USDT",
                ),
                TransactionInfoViewItem.PriceDeviation(BigDecimal("-0.37")),
                TransactionInfoViewItem.GuaranteedAmount("0.00250217 BTC", "$119.45"),
                TransactionInfoViewItem.Provider("ChangeNow", Res.drawable.ic_change_now),
                TransactionInfoViewItem.Value(
                    stringResource(Res.string.swap_rate_type),
                    stringResource(Res.string.swap_rate_type_fixed),
                ),
            ),
            listOf(TransactionInfoViewItem.ProviderSupport(support)),
            listOf(
                TransactionInfoViewItem.WarningMessage(
                    stringResource(Res.string.swap_fixed_rate_delayed_notice, "ChangeNow")
                )
            ),
        )
    }

    @Test fun support_sheet() = supportSheet("FixedRateSupport", support)

    @Test fun support_sheetWithoutId() =
        supportSheet(
            "FixedRateSupportWithoutId",
            SwapProviderSupport("Changelly", "support@changelly.com", "changelly.com", exchangeId = null),
        )

    private fun supportSheet(name: String, support: SwapProviderSupport) = capture(
        name,
        prepare = {
            composeRule.onAllNodesWithText(support.providerTitle, substring = true)[0].performClick()
            composeRule.mainClock.advanceTimeBy(SHEET_OPENING_MS)
        },
    ) {
        CompositionLocalProvider(LocalUrlOpener provides mockk(relaxed = true)) { SwapProviderSupportRow(support) }
    }

    @Composable
    private fun FormWithRisks() = SwapScreenSnapshot(
        formState(checked = false, available)
            .copy(fixedRateSheet = FixedRateSheetState("ChangeNow", BigDecimal("1.8"))),
        navigation,
    )

    @Composable
    private fun Details(vararg sections: List<TransactionInfoViewItem>) = Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ComposeAppTheme.colors.backgroundBase)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        sections.forEach { section ->
            TransactionInfoSection(
                section = section,
                navigation = navigation,
                onSensitiveValueClick = {},
                getRawTransaction = { null },
                hideSensitiveInfo = false,
            )
        }
    }

    private fun fixedReview(name: String, customize: (SwapConfirmUiState) -> SwapConfirmUiState) = review(
        name,
        ReviewCase(
            usdt, btc, "120", "0.00250217", "119.93", "119.45", "242", "1.52", ethFee("0.0004", "0.59"),
        ),
        swapProvider = changeNow,
    ) {
        customize(
            it.copy(
                expiresIn = 580,
                fixedRate = true,
                amountOutMin = it.amountOut,
                fiatAmountOutMin = it.fiatAmountOut,
                priceImpact = BigDecimal("-0.4"),
                priceImpactLevel = PriceImpactLevel.Normal,
                support = support,
            )
        )
    }

    private fun provider(title: String, icon: DrawableResource, riskType: ProviderRiskType) =
        mockk<IMultiSwapProvider>(relaxed = true).also {
            every { it.title } returns title
            every { it.icon } returns icon
            every { it.iconUrl } returns null
            every { it.riskType } returns riskType
        }

    private fun formState(
        checked: Boolean,
        offer: FixedRateOffer,
        provider: IMultiSwapProvider = changeNow,
    ): SwapUiState {
        val quote = SwapProviderQuote(
            provider = provider,
            swapQuote = FakeQuote(usdt, btc, BigDecimal("120"), BigDecimal("0.00250217"), null, checked),
        )
        return quotedUsdt().copy(
            quote = quote,
            quotes = listOf(quote),
            priceImpact = null,
            fixedRateRow = FixedRateRowState(checked, offer),
        )
    }

    private companion object {
        const val TERMS = 3
        const val SHEET_OPENING_MS = 1_000L
    }
}

@Config(qualifiers = "ru-w393dp-h1000dp-xxhdpi")
class FixedRateScreenshotTest : BaseFixedRateScreenshotTest("")

@Config(qualifiers = "ru-w320dp-h1000dp-xxhdpi")
class NarrowFixedRateScreenshotTest : BaseFixedRateScreenshotTest("_w320")
