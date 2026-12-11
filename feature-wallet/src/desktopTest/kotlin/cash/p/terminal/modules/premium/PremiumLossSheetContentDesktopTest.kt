package cash.p.terminal.modules.premium

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontWeight
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.rule.PremiumCoin
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PremiumLossSheetContentDesktopTest {

    @Test
    fun premiumOff_amountsUnknown_showsTheGenericText() = runComposeUiTest {
        val state = PremiumLossSheetState(
            kind = PremiumLossKind.PREMIUM_OFF,
            operation = PremiumLossOperation.SEND,
            coin = PremiumCoin.PIRATE,
            amount = BigDecimal(6_000),
            free = null,
        )

        setContent { PremiumLossSheetPreviewContent(state) }

        onNodeWithText("Could not check the rate", substring = true).assertExists()
        onNodeWithText("minimum of", substring = true).assertDoesNotExist()
    }

    @Test
    fun hint_balanceHidden_masksFreeAndReserve() = runComposeUiTest {
        val formatter = previewPremiumFormatter()

        setContent { PremiumAmountHintPreviewContent(PremiumPreviewStates.hintWithin, balanceHidden = true) }

        onNodeWithText("*****", substring = true).assertExists()
        onNodeWithText(formatter.number(BigDecimal(2_500)), substring = true).assertDoesNotExist()
        onNodeWithText(formatter.number(BigDecimal(5_000)), substring = true).assertDoesNotExist()
    }

    @Test
    fun lossSheet_balanceHidden_masksRemainingAndFree() = runComposeUiTest {
        val formatter = previewPremiumFormatter()
        val state = PremiumPreviewStates.lossSnapshotAtRisk.copy(balanceHidden = true)

        setContent { PremiumLossSheetPreviewContent(state) }

        // The body and the "send the free amount" button.
        onAllNodesWithText("*****", substring = true).assertCountEquals(2)
        onNodeWithText(formatter.coin(PremiumCoin.PIRATE, BigDecimal(7_600)), substring = true).assertDoesNotExist()
        onNodeWithText(formatter.coin(PremiumCoin.PIRATE, BigDecimal(2_400)), substring = true).assertDoesNotExist()
    }

    @Test
    fun promoOff_showsAndBoldsTheRebuy() = runComposeUiTest {
        val state = PremiumPreviewStates.lossPromoOff
        val rebuy = "≈ " + previewPremiumFormatter().coin(checkNotNull(state.rebuy))
        setContent { PremiumLossSheetPreviewContent(state) }
        val body = onNodeWithText(rebuy, substring = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].single()
        val bold = body.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }
            .map { body.text.substring(it.start, it.end) }
        assertEquals(listOf(rebuy), bold)
    }

    @Test
    fun premiumOff_otherCoinShort_boldsTheRebuy() = runComposeUiTest {
        val rebuy = previewPremiumFormatter().coin(checkNotNull(PremiumPreviewStates.lossPremiumOffSend.rebuy))
        val state = PremiumPreviewStates.lossPremiumOffSend.copy(otherCoinSufficient = false)

        setContent { PremiumLossSheetPreviewContent(state) }

        val body = onNodeWithText(rebuy, substring = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].single()
        val bold = body.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }
            .map { body.text.substring(it.start, it.end) }
        assertEquals(listOf("≈ $rebuy"), bold)
    }
}
