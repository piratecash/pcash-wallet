package cash.p.terminal.modules.transactionInfo

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.feature.wallet.R
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.transactions.TransactionCell
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.address_poisoning_view_created_by_wallet
import cash.p.terminal.resources.copy_warning_title
import cash.p.terminal.ui.compose.components.TransactionInfoInputsCell
import cash.p.terminal.ui_compose.entities.SectionItemPosition
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.mockk
import org.jetbrains.compose.resources.stringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Date

@RunWith(RobolectricTestRunner::class)
// Text has real widths only in native graphics.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w393dp-h851dp")
class TransactionInfoInputsCellTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private var addresses by mutableStateOf<List<String?>>(emptyList())
    private var width by mutableStateOf(393.dp)
    private var fontScale by mutableFloatStateOf(1f)
    private var hidden by mutableStateOf(false)
    private var showCopyWarning by mutableStateOf(false)

    @Before
    fun startKoinWithClipboard() {
        stopKoin()
        startKoin { modules(module { single<IClipboardManager> { mockk(relaxed = true) } }) }
    }

    @After
    fun stopKoinAfterTest() = stopKoin()

    @Test
    fun inputsCell_initially_showsOnlyHeaderWithCount() {
        showInputs(listOf(LEGACY_ADDRESS))

        composeTestRule.onNodeWithText("Inputs").assertExists()
        composeTestRule.onNodeWithText("1").assertExists()
        composeTestRule.onNodeWithText("#1").assertDoesNotExist()
    }

    @Test
    fun inputsCell_headerTap_expandsAndCollapses() {
        showInputs(listOf(LEGACY_ADDRESS, LEGACY_ADDRESS))

        tap("Inputs")
        assertTrue(top("#1") < top("#2"))

        tap("Inputs")
        composeTestRule.onNodeWithText("#1").assertDoesNotExist()
    }

    @Test
    fun inputsCell_sevenInputs_showsFiveUntilShowAllTapped() {
        showInputs(List(7) { LEGACY_ADDRESS })
        tap("Inputs")

        composeTestRule.onNodeWithText("#5").assertExists()
        composeTestRule.onNodeWithText("#6").assertDoesNotExist()

        tap("Show all 7")

        composeTestRule.onNodeWithText("#7").assertExists()
        composeTestRule.onNodeWithText("Show all 7").assertDoesNotExist()
    }

    @Test
    fun inputsCell_unknownAddress_hasNoCopyButton() {
        showInputs(listOf(null))
        tap("Inputs")

        composeTestRule.onNodeWithText("Address unknown").assertExists()
        composeTestRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertCountEquals(0)
    }

    @Test
    fun inputsCell_hidden_showsNoAddress() {
        hidden = true
        showInputs(listOf(SEGWIT_ADDRESS))
        tap("Inputs")

        composeTestRule.onNodeWithText("*****").assertExists()
        composeTestRule.onNodeWithText("summer").assertDoesNotExist()
    }

    @Test
    fun inputsCell_smartMiddleCollapsedRow_showsHighlightedFragment() {
        showInputs(listOf(LEGACY_ADDRESS))
        tap("Inputs")

        assertEquals(listOf("1Pzaqw98PeR…Egg…ycJRsENrE7", "Egg"), addressParts("#1").map { it.text })
    }

    @Test
    fun inputsCell_addressCorrectedUnderCopyWarning_closesWarning() {
        var warningTitle = ""
        showCopyWarning = true
        showInputs(listOf(LEGACY_ADDRESS)) {
            warningTitle = stringResource(Res.string.copy_warning_title)
        }
        tap("Inputs")
        composeTestRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
        composeTestRule.onNodeWithText(warningTitle).assertExists()

        addresses = listOf(SEGWIT_ADDRESS)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(warningTitle).assertDoesNotExist()
    }

    @Test
    fun inputsCell_longAddresses_everyPartFitsTheRow() {
        showInputs(emptyList())
        tap("Inputs")

        FITTING_CASES.forEach { (address, rowWidth, expectedParts) ->
            width = rowWidth
            addresses = List(24) { address }
            composeTestRule.waitForIdle()
            if (exists("Show all 24")) tap("Show all 24")

            val parts = addressParts("#24")
            assertEquals(expectedParts, parts.map { it.text })
            assertPartsFit(parts, rowWidth)
        }
    }

    @Test
    fun inputsCell_largeFontNarrowRow_addressKeepsItsEnd() {
        width = 320.dp
        fontScale = 2f
        showInputs(List(5) { SEGWIT_ADDRESS })
        tap("Inputs")

        val part = addressParts("#5").single()

        assertEquals(TextOverflow.MiddleEllipsis, part.textLayout.layoutInput.overflow)
        assertEquals(1, part.textLayout.lineCount)
    }

    @Test
    fun transactionCell_subtitleHidden_showsStatusLabelInBothModes() {
        var statusLabel = ""
        var mode by mutableStateOf(AddressPoisoningViewMode.STANDARD)
        setContentWithTheme {
            statusLabel = stringResource(Res.string.address_poisoning_view_created_by_wallet)
            TransactionCell(
                item = receivedItem(mode),
                position = SectionItemPosition.Single,
                onValueClick = {},
                onClick = {},
            )
        }

        AddressPoisoningViewMode.entries.forEach {
            mode = it
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(statusLabel).assertIsDisplayed()
            composeTestRule.onNodeWithText("---").assertDoesNotExist()
        }
    }

    private fun receivedItem(mode: AddressPoisoningViewMode) = TransactionViewItem(
        uid = "received",
        progress = null,
        title = "Received",
        subtitle = "---",
        subtitleHidden = true,
        primaryValue = null,
        secondaryValue = null,
        date = Date(),
        formattedTime = "14:30",
        icon = TransactionViewItem.Icon.Failed,
        poisonStatus = PoisonStatus.CREATED,
        addressPoisoningViewMode = mode,
    )

    private fun addressParts(number: String): List<SemanticsNode> {
        val row = composeTestRule.onNodeWithText(number, useUnmergedTree = true).fetchSemanticsNode()
        return composeTestRule
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .filter { it.id != row.id && it.bounds.center.y in row.bounds.top..row.bounds.bottom }
            .sortedBy { it.bounds.left }
    }

    private fun assertPartsFit(parts: List<SemanticsNode>, rowWidth: Dp) {
        val numberEnd = composeTestRule.onNodeWithText("#24").fetchSemanticsNode().bounds.right
        val copyStart = with(composeTestRule.density) { (rowWidth - 16.dp - 16.dp - 28.dp - 16.dp).toPx() }

        parts.forEach { part ->
            val description = "${part.text} at $rowWidth: ${part.bounds}, free $numberEnd..$copyStart"
            assertTrue(description, part.bounds.left >= numberEnd && part.bounds.right <= copyStart + 1f)
            assertTrue("$description is cut", part.text == BCH_SCHEME || part.textWidth <= part.size.width + 1f)
        }
    }

    private val SemanticsNode.textLayout: TextLayoutResult
        get() {
            val layouts = mutableListOf<TextLayoutResult>()
            config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            return layouts.single()
        }

    private val SemanticsNode.textWidth get() = textLayout.multiParagraph.maxIntrinsicWidth

    private val SemanticsNode.text get() = config[SemanticsProperties.Text].joinToString("")

    /** Unlike boundsInRoot, not cut by the screen edge: the list is longer than the test window. */
    private val SemanticsNode.bounds get() = Rect(positionInRoot, size.toSize())

    private fun showInputs(inputs: List<String?>, extraContent: @Composable () -> Unit = {}) {
        addresses = inputs
        setContentWithTheme {
            extraContent()
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(modifier = Modifier.width(width).verticalScroll(rememberScrollState())) {
                    TransactionInfoInputsCell(
                        addresses = addresses,
                        blockchainType = BlockchainType.BitcoinCash,
                        showCopyWarning = showCopyWarning,
                        hidden = hidden,
                        smartMiddleEnabled = !hidden,
                        onSmartMiddleClick = {},
                        onValueClick = null,
                    )
                }
            }
        }
    }

    private fun setContentWithTheme(content: @Composable () -> Unit) {
        composeTestRule.activity.setTheme(R.style.Theme_AppCompat)
        composeTestRule.setContent {
            ComposeAppTheme(content = content)
        }
    }

    private fun tap(text: String) {
        composeTestRule.onNodeWithText(text).performClick()
        composeTestRule.waitForIdle()
    }

    private fun exists(text: String) = composeTestRule.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.Text, listOf(AnnotatedString(text)))
    ).fetchSemanticsNodes().isNotEmpty()

    private fun top(text: String) = composeTestRule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    private companion object {
        const val LEGACY_ADDRESS = "1Pzaqw98PeRfyHypfqyEgg5yycJRsENrE7"
        const val BCH_ADDRESS = "bitcoincash:qp4926384summer1234567890abcdef1234567lrhf"
        const val SEGWIT_ADDRESS = "ltc1q9z5mxk4c7wsummer0d8f3h2j6k9l7p5n3v6jw5"
        const val BECH32_ADDRESS = "bc1qm34lsc65zpw79lxes69zkqmk6ee3ewf0j77s3h"

        /** The only part allowed to shrink: the scheme is the same for every address of the coin. */
        const val BCH_SCHEME = "bitcoincash:"

        val FITTING_CASES = listOf(
            Triple(BCH_ADDRESS, 393.dp, listOf(BCH_SCHEME, "qp49…", "def1", "…lrhf")),
            Triple(BCH_ADDRESS, 320.dp, listOf(BCH_SCHEME, "qp49…", "def1", "…lrhf")),
            Triple(SEGWIT_ADDRESS, 393.dp, listOf("ltc1q9z5m…", "summer", "…6jw5")),
            Triple(SEGWIT_ADDRESS, 320.dp, listOf("ltc1q9z5m…d8f3…6jw5")),
            Triple(BECH32_ADDRESS, 393.dp, listOf("bc1qm34lsc65...s69z...ewf0j77s3h")),
            Triple(BECH32_ADDRESS, 320.dp, listOf("bc1qm34l…69zk…", "7s3h")),
        )
    }
}
