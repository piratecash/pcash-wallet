package cash.p.terminal.modules.receive.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.amountUnit
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.ILanguageManager
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AmountInputDialogDesktopTest {
    private val btc = amountUnit(BlockchainType.Bitcoin, "BTC", 8, BitcoinUnit.Btc)
    private val sats = amountUnit(BlockchainType.Bitcoin, "BTC", 8, BitcoinUnit.Sats)
    private val confirmed = mutableListOf<BigDecimal?>()

    @BeforeTest
    fun setUp() {
        val languageManager = mockk<ILanguageManager> { every { currentLocale } returns Locale.US }
        startKoin { modules(module { single<IAppNumberFormatter> { NumberFormatter(languageManager) } }) }
    }

    @AfterTest
    fun tearDown() = stopKoin()

    @Test
    fun confirm_satsTyped_returnsBtc() = showDialog(sats) {
        onNodeWithText("0 sats").assertExists()
        type("50")
        confirm()

        assertEquals(listOf<BigDecimal?>(BigDecimal("0.0000005")), confirmed)
    }

    @Test
    fun open_amountAlreadySet_shownInUnit() = listOf(btc to "0.0000005", sats to "50").forEach { (unit, text) ->
        showDialog(unit, BigDecimal("0.0000005")) { assertEquals(text, rawText()) }
    }

    @Test
    fun typing_notAnAmountInUnit_oldTextStays() =
        listOf(sats to "1,000", sats to "0.005", btc to "abc", btc to "1e3").forEach { (unit, text) ->
            showDialog(unit) {
                type("7")
                type(text)

                assertEquals("7", rawText(), text)
            }
        }

    @Test
    fun confirm_btcWithComma_returnsAmount() = showDialog(btc) {
        type("0,5")
        confirm()

        assertEquals(listOf<BigDecimal?>(BigDecimal("0.5")), confirmed)
    }

    @Test
    fun typing_separatorFirst_becomesFraction() = listOf(".", ",").forEach { separator ->
        confirmed.clear()
        showDialog(btc) {
            type(separator)
            type(rawText() + "5")
            confirm()

            assertEquals(listOf<BigDecimal?>(BigDecimal("0.5")), confirmed, separator)
        }
    }

    @Test
    fun typing_groupedSats_lastDigitCanBeErased() = showDialog(sats) {
        type("1 240 000")
        type(rawText().orEmpty().dropLast(1))

        assertEquals("124000", rawText())
    }

    private fun ComposeUiTest.type(text: String) {
        onNode(hasSetTextAction()).performTextReplacement(text)
        waitForIdle()
    }

    private fun ComposeUiTest.confirm() {
        onNodeWithText("CONFIRM").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.rawText(): String? = onNode(hasSetTextAction()).fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.InputText)?.text

    private fun showDialog(unit: AmountUnit, initialAmount: BigDecimal? = null, block: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest {
            setContent {
                ComposeAppTheme {
                    AmountInputDialog(
                        unit = unit,
                        initialAmount = initialAmount,
                        onDismissRequest = {},
                        onAmountConfirm = { confirmed += it },
                    )
                }
            }
            waitForIdle()
            block()
        }
}
