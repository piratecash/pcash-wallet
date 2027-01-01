package cash.p.terminal.modules.amount

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.modules.address.AmountUnique
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.amountUnit
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.ILanguageManager
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import io.mockk.every
import io.mockk.mockk
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.math.BigDecimal
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class HSAmountInputDesktopTest {
    private val btc = amountUnit(BlockchainType.Bitcoin, "BTC", 8, BitcoinUnit.Btc)
    private val sats = amountUnit(BlockchainType.Bitcoin, "BTC", 8, BitcoinUnit.Sats)
    private val clipboard = mockk<IClipboardManager>()
    private val amounts = mutableListOf<BigDecimal?>()
    private var prefill by mutableStateOf<AmountUnique?>(null)
    private var percentage by mutableStateOf<AmountUnique?>(null)

    @BeforeTest
    fun setUp() {
        val numberFormatter = NumberFormatter(mockk<ILanguageManager> { every { currentLocale } returns Locale.US })
        startKoin {
            modules(
                module {
                    single { clipboard }
                    single<IAppNumberFormatter> { numberFormatter }
                    single { testCoinAmountFormatter(numberFormatter, BitcoinUnit.Sats) }
                    viewModel { params -> AmountInputViewModel2(params[0], params[1], params[2]) }
                }
            )
        }
    }

    @AfterTest
    fun tearDown() = stopKoin()

    @Test
    fun emptyField_sats_placeholderNamesUnit() = showInput(sats) {
        onNodeWithText("0 sats").assertExists()
    }

    @Test
    fun typing_sats_groupedOnScreenAndHandedOverInBtc() = showInput(sats) {
        type("1240000")

        assertField(raw = "1240000", shown = "1,240,000 sats")
        assertEquals(BigDecimal("0.0124"), amounts.last())
    }

    @Test
    fun typing_btc_shownAsTyped() = showInput(btc) {
        type("0.0124")

        assertField(raw = "0.0124", shown = "0.0124")
        assertEquals(BigDecimal("0.0124"), amounts.last())
    }

    @Test
    fun pasteAndTyping_wholeSats_handedOverInBtc() = listOf("1240000", "1 240 000").forEach { text ->
        bothPaths(text, sats) { assertEquals(BigDecimal("0.0124"), amounts.last(), text) }
    }

    @Test
    fun pasteButton_groupedSats_fieldHoldsPlainDigits() = showInput(sats) {
        paste("1 240 000")

        assertField(raw = "1240000", shown = "1,240,000 sats")
    }

    @Test
    fun typing_groupedAmount_lastDigitCanBeErased() = listOf(btc, sats).forEach { unit ->
        showInput(unit) {
            type("1 240 000")
            type(rawText().orEmpty().dropLast(1))

            assertEquals("124000", rawText(), unit.code)
        }
    }

    @Test
    fun pasteAndTyping_satsWithSeparator_oldTextAndAmountStay() = listOf("0.005", "1,000").forEach { text ->
        assertRefused(text, sats, AmountInputType.COIN)
    }

    @Test
    fun pasteAndTyping_notPlainNumber_refusedInEveryUnitAndInFiat() = listOf("+1", "1e3", "abc").forEach { text ->
        listOf(btc, sats).forEach { unit ->
            AmountInputType.entries.forEach { assertRefused(text, unit, it) }
        }
    }

    @Test
    fun pasteAndTyping_fiat_convertedCoinAmountHandedOverInBothUnits() =
        listOf("100" to "0.002", "12.50" to "0.00025").forEach { (text, coins) ->
            listOf(btc, sats).forEach { unit ->
                bothPaths(text, unit, AmountInputType.CURRENCY) {
                    assertField(raw = text, shown = text)
                    assertEquals(BigDecimal(coins), amounts.last(), "$text in ${unit.code}")
                }
            }
        }

    @Test
    fun pasteButton_blankClipboard_changesNothing() = showInput(sats) {
        type("7")
        val handedOver = amounts.size

        paste(" ")

        assertField(raw = "7", shown = "7 sats")
        assertEquals(handedOver, amounts.size)
    }

    @Test
    fun amountUnique_moreDecimalsThanCoin_sameAmountInBothUnits() =
        listOf(btc to "0.00001", sats to "1000").forEach { (unit, text) ->
            prefill = AmountUnique(BigDecimal("0.000010009"))
            showInput(unit) {
                waitForIdle()

                assertEquals(text, rawText())
                assertEquals(BigDecimal("0.00001"), amounts.last())
            }
        }

    @Test
    fun maxAndPercentage_sats_shownInSatsAndHandedOverInBtc() = showInput(sats) {
        onNodeWithText("Max").performClick()
        waitForIdle()
        assertField(raw = "100000000", shown = "100,000,000 sats")
        assertEquals(0, BigDecimal.ONE.compareTo(amounts.last()))

        percentage = AmountUnique(BigDecimal("0.25"))
        waitForIdle()
        assertField(raw = "25000000", shown = "25,000,000 sats")
        assertEquals(0, BigDecimal("0.25").compareTo(amounts.last()))
    }

    private fun assertRefused(text: String, unit: AmountUnit, inputType: AmountInputType) =
        bothPaths(text, unit, inputType, before = "7") {
            assertEquals("7", rawText(), "$text in ${unit.code}")
            assertEquals(1, amounts.size, "$text in ${unit.code}")
        }

    /** The system paste reaches the field the same way as typing does. */
    private fun bothPaths(
        text: String,
        unit: AmountUnit,
        inputType: AmountInputType = AmountInputType.COIN,
        before: String? = null,
        check: ComposeUiTest.() -> Unit,
    ) {
        val paths = listOf<ComposeUiTest.() -> Unit>({ type(text) }, { paste(text) })
        paths.forEach { enterText ->
            amounts.clear()
            showInput(unit, inputType) {
                before?.let { type(it) }
                enterText()
                check()
            }
        }
    }

    private fun ComposeUiTest.type(text: String) {
        onNode(hasSetTextAction()).performTextReplacement(text)
        waitForIdle()
    }

    private fun ComposeUiTest.paste(text: String) {
        every { clipboard.getCopiedText() } returns text
        onNodeWithText("Paste").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.rawText(): String? = onNode(hasSetTextAction()).fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.InputText)?.text

    private fun ComposeUiTest.assertField(raw: String, shown: String) {
        assertEquals(raw, rawText())
        val config = onNode(hasSetTextAction()).fetchSemanticsNode().config
        val unit = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }.filter { it == " sats" }
        assertEquals(shown, config.getOrNull(SemanticsProperties.EditableText)?.text + unit.joinToString(""))
    }

    private fun showInput(
        unit: AmountUnit,
        type: AmountInputType = AmountInputType.COIN,
        block: ComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest {
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                ComposeAppTheme {
                    HSAmountInput(
                        availableBalance = BigDecimal.ONE,
                        coinCode = "BTC",
                        coinDecimal = 8,
                        fiatDecimal = 2,
                        onClickHint = {},
                        onValueChange = { amounts += it },
                        inputType = type,
                        rate = CurrencyValue(Currency("USD", "$", 2), BigDecimal("50000")),
                        amountUnique = prefill,
                        percentageAmountUnique = percentage,
                        unit = unit,
                    )
                }
            }
        }
        waitForIdle()
        block()
    }
}
