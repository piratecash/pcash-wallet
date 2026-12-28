package cash.p.terminal.modules.fee

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.bitcoincore.models.FeeRate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BtcFeeRateInputTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var feeRate by mutableStateOf<FeeRate?>(FeeRate(837))

    @Test
    fun input_typedFraction_keepsTrailingZeroAndReportsRate() {
        setContent()

        type("1.0")
        assertField("1.0", FeeRate(1_000))
        type("1.05")
        assertField("1.05", FeeRate(1_050))
    }

    @Test
    fun input_moreThanThreeDecimals_isRefused() {
        setContent()

        type("0.8371")

        assertField("0.837", FeeRate(837))
    }

    @Test
    fun input_notANumber_isRefused() {
        setContent()

        type("1.2")
        type("1..2")
        assertField("1.2", FeeRate(1_200))
        type("-1")
        assertField("1.2", FeeRate(1_200))
        type(".")
        type(".5")
        assertField(".5", FeeRate(500))
    }

    @Test
    fun input_rateChangedOutside_replacesText() {
        setContent()

        feeRate = FeeRate(1_500)

        assertField("1.5", FeeRate(1_500))
    }

    private fun setContent() = composeTestRule.setContent {
        ComposeAppTheme {
            BtcFeeRateInput(
                feeRate = feeRate,
                caution = null,
                navigation = HSNavigation(NavBackStack()),
                onFeeRateChange = { feeRate = it },
            )
        }
    }

    private fun type(text: String) = composeTestRule.onNode(hasSetTextAction()).performTextReplacement(text)

    private fun assertField(text: String, rate: FeeRate) {
        composeTestRule.onNode(hasSetTextAction()).assertTextEquals(text)
        assertEquals(rate, feeRate)
    }
}
