package cash.p.terminal.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import cash.p.terminal.modules.premium.PremiumAmountHintPreviewContent
import cash.p.terminal.modules.premium.PremiumConditionsPreviewContent
import cash.p.terminal.modules.premium.PremiumFunctionsPreviewContent
import cash.p.terminal.modules.premium.PremiumLossSheetPreviewContent
import cash.p.terminal.modules.premium.PremiumPreviewContent
import cash.p.terminal.modules.premium.PremiumPreviewStates
import cash.p.terminal.modules.premium.PremiumReservePreviewContent
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Local-only design check against the lead's mockup. Run with:
 * `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*PremiumScreensScreenshotTest"`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h2600dp-port-xxhdpi")
class PremiumScreensScreenshotTest {

    private fun snap(name: String, content: @Composable (Boolean) -> Unit) {
        listOf(true to "dark", false to "light").forEach { (dark, suffix) ->
            captureRoboImage(filePath = "build/outputs/roborazzi/premium/${name}_$suffix.png") { content(dark) }
        }
    }

    @Test
    fun snapshot_pages_renderEveryState() = with(PremiumPreviewStates) {
        mapOf(
            "promoNone" to promoNone, "promoTrial" to promoTrial, "promoTrialUsed" to promoTrialUsed,
            "promoPriceNotLoaded" to promoPriceNotLoaded, "earlyPirateOnly" to earlyPirateOnly,
            "earlyCosaOnly" to earlyCosaOnly, "earlyBoth" to earlyBoth, "topUp" to topUp,
            "topUpEarlyTermsLost" to topUpEarlyTermsLost, "topUpTrial" to topUpTrial,
            "topUpPriceNotLoaded" to topUpPriceNotLoaded, "newTermsActive" to newTermsActive,
            "newTermsActiveFromAnotherWallet" to newTermsActiveFromAnotherWallet, "earlyBothPromo" to earlyBothPromo,
        ).forEach { (name, state) -> snap("page_$name") { PremiumPreviewContent(state, it) } }
    }

    @Test
    fun snapshot_subPages_renderEveryState() = with(PremiumPreviewStates) {
        snap("reserve") { PremiumReservePreviewContent(reserve, it) }
        snap("reserveNoPrice") { PremiumReservePreviewContent(reserveNoPrice, it) }
        snap("conditionsPromo") { PremiumConditionsPreviewContent(conditionsPromo, it) }
        snap("conditionsAfterPromo") { PremiumConditionsPreviewContent(conditionsAfterPromo, it) }
        snap("functionsWithoutPremium") { PremiumFunctionsPreviewContent(functionsWithoutPremium, it) }
        snap("functionsActive") { PremiumFunctionsPreviewContent(functionsActive, it) }
    }

    @Test
    fun snapshot_sheetsAndHint_renderEveryState() = with(PremiumPreviewStates) {
        mapOf(
            "lossPremiumOffSend" to lossPremiumOffSend, "lossPremiumOffSwap" to lossPremiumOffSwap,
            "lossLegacyGoneSend" to lossLegacyGoneSend, "lossLegacyGoneSwap" to lossLegacyGoneSwap,
            "lossPromoOff" to lossPromoOff, "lossSnapshotAtRisk" to lossSnapshotAtRisk,
            "lossUnknownPrice" to lossUnknownPrice,
            "lossUnverified" to lossUnverified,
        ).forEach { (name, state) -> snap("sheet_$name") { PremiumLossSheetPreviewContent(state, it) } }
        snap("hintExceeds") { PremiumAmountHintPreviewContent(hintExceeds, it) }
        snap("hintWithin") { PremiumAmountHintPreviewContent(hintWithin, it) }
    }
}
