package cash.p.terminal.modules.displayoptions

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.amount.BitcoinUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DisplayOptionsScreenDesktopTest {

    private val pickedUnits = mutableListOf<BitcoinUnit>()
    private val pickedPeriods = mutableListOf<DisplayPricePeriod>()
    private val pickedDiffTypes = mutableListOf<DisplayDiffOptionType>()

    private fun show(assertions: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest {
        setContent {
            ComposeAppTheme {
                DisplayOptionsScreen(
                    navigation = HSNavigation(NavBackStack()),
                    uiState = DisplayOptionsUiState(isCoinManagerEnabled = false, isRoundingAmountMainPage = true),
                    onBitcoinUnitChange = pickedUnits::add,
                    onPricePeriodChanged = pickedPeriods::add,
                    onDiffOptionTypeChange = pickedDiffTypes::add,
                    onRoundingAmountMainPageToggled = {},
                    onShowNftCollectionsToggle = {},
                )
            }
        }
        assertions()
    }

    @Test
    fun bitcoinUnitRow_satsPickedInMenu_reportsSatsAndCloses() = show {
        onNodeWithText("Bitcoin Unit").performClick()
        onNode(hasText("BTC") and isSelected()).assertExists()
        onNodeWithText("sats").performClick()

        assertEquals(listOf(BitcoinUnit.Sats), pickedUnits)
        onNodeWithText("sats").assertDoesNotExist()
    }

    @Test
    fun pricePeriodRow_weekPickedInMenu_reportsWeekAndCloses() = show {
        onNodeWithText("Price Period").performClick()
        onNodeWithText("1 Week").performClick()

        assertEquals(listOf(DisplayPricePeriod.ONE_WEEK), pickedPeriods)
        onNodeWithText("1 Week").assertDoesNotExist()
    }

    @Test
    fun bitcoinUnitMenu_wideWindow_opensUnderTheEndOfTheRow() = show {
        val screenEnd = onRoot().getBoundsInRoot().right
        val row = onNodeWithText("Bitcoin Unit").performClick().getBoundsInRoot()
        val option = onNodeWithText("sats").getBoundsInRoot()

        assertTrue(option.top > row.bottom)
        assertEquals(screenEnd - 16.dp, option.right)
    }

    @Test
    fun changeSwitches_turnedOffFromBoth_keepTheOtherOne() = show {
        val switches = onAllNodes(isToggleable())
        switches[0].performClick()
        switches[1].performClick()

        assertEquals(
            listOf(DisplayDiffOptionType.PRICE_CHANGE, DisplayDiffOptionType.PERCENT_CHANGE),
            pickedDiffTypes,
        )
    }
}
