package cash.p.terminal.modules.transactionInfo

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.feature.wallet.R
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewScreen
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewUiState
import cash.p.terminal.modules.transactions.TransactionAddressSubtitle
import cash.p.terminal.modules.transactions.TransactionCell
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.modules.transactions.poison_status.SmartMiddleAddressText
import cash.p.terminal.modules.transactions.poison_status.SmartMiddleInfoSheet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.address_poisoning_view_created_by_wallet
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.smart_middle_info_title
import cash.p.terminal.strings.helpers.SmartMiddleFinder
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.ui.compose.components.SectionTitleCell
import cash.p.terminal.ui.compose.components.TransactionInfoAddressCell
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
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
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SmartMiddleUiTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val clipboard = mockk<IClipboardManager>(relaxed = true)

    @Before
    fun startKoinWithClipboard() {
        stopKoin()
        startKoin { modules(module { single { clipboard } }) }
    }

    @After
    fun stopKoinAfterTest() = stopKoin()

    @Test
    fun transactionCell_standardMode_pillTapOpensSheetWithoutParentClick_andOutsideTapInvokesParent() {
        verifyTransactionCellPillIsolation(AddressPoisoningViewMode.STANDARD)
    }

    @Test
    fun transactionCell_compactMode_pillTapOpensSheetWithoutParentClick_andOutsideTapInvokesParent() {
        verifyTransactionCellPillIsolation(AddressPoisoningViewMode.COMPACT)
    }

    @Test
    fun transactionCell_previewMode_pillAndInfoTapsInvokeOnClickAndOpenNoSheets() {
        var cardClicks = 0
        var sheetTitle = ""
        var createdStatusLabel = ""

        setContentWithTheme {
            sheetTitle = stringResource(Res.string.smart_middle_info_title)
            createdStatusLabel = stringResource(Res.string.address_poisoning_view_created_by_wallet)
            TransactionCell(
                item = sampleTransactionItem(mode = AddressPoisoningViewMode.COMPACT),
                position = SectionItemPosition.Single,
                onValueClick = {},
                onClick = { cardClicks++ },
                previewMode = true,
            )
        }

        composeTestRule.onNodeWithText("c0ffee").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, cardClicks)
        composeTestRule.onNodeWithText(sheetTitle).assertDoesNotExist()

        val infoButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        composeTestRule.onNode(infoButton).performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, cardClicks)
        composeTestRule.onNodeWithText(sheetTitle).assertDoesNotExist()
        composeTestRule.onNodeWithText(createdStatusLabel, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun transactionCell_hiddenSuspiciousDisabledOrDelegation_hidesPill() {
        val itemState = mutableStateOf(
            sampleTransactionItem(mode = AddressPoisoningViewMode.COMPACT, showAmount = false)
        )
        setContentWithTheme {
            TransactionCell(
                item = itemState.value,
                position = SectionItemPosition.Single,
                onValueClick = {},
                onClick = {},
            )
        }
        composeTestRule.onNodeWithText("c0ffee").assertDoesNotExist()

        itemState.value = sampleTransactionItem(
            mode = AddressPoisoningViewMode.COMPACT,
            poisonStatus = PoisonStatus.SUSPICIOUS,
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("c0ffee").assertDoesNotExist()

        itemState.value = sampleTransactionItem(
            mode = AddressPoisoningViewMode.COMPACT,
            smartMiddleEnabled = false,
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("c0ffee").assertDoesNotExist()

        val delegationWarning = "Delegation active warning"
        itemState.value = sampleTransactionItem(
            mode = AddressPoisoningViewMode.COMPACT,
            statusValue = ColoredValue(delegationWarning, ColorName.Lucian),
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(delegationWarning).assertIsDisplayed()
        composeTestRule.onNodeWithText("c0ffee").assertDoesNotExist()
    }

    @Test
    fun compactNarrow320dp_longPrefixesAndZeroPadded_preservesHeadPillAndTail() {
        val cases = listOf(
            NarrowCompactCase(
                address = "bitcoincash:qp497gfxadp7777zxp7kltcq9c2jn57z34q5xuclrhf",
                prefix = "",
                suffix = " kişisinden",
                head = "qp49…",
                pill = "7777",
                tail = "…lrhf",
            ),
            NarrowCompactCase(
                address = "ltcmweb1qq2nlqazx9r7777v8k4m3n2p5q7r9t0v2w4x6y8z0a2c4e6g8j0l2n4p6",
                prefix = "to ",
                suffix = "",
                head = "qq2n…",
                pill = "7777",
                tail = "…n4p6",
            ),
            NarrowCompactCase(
                address = "0x4200000000000000000000000000000000000006",
                prefix = "to ",
                suffix = "",
                head = "0x4200…",
                pill = "000000",
                tail = "…0006",
            ),
        )
        var currentCase by mutableStateOf(cases.first())
        var maxCardRightPx = 0f
        setContentWithTheme {
            maxCardRightPx = with(LocalDensity.current) { (320.dp - 16.dp).toPx() }
            Box(modifier = Modifier.width(320.dp).padding(horizontal = 16.dp)) {
                TransactionCell(
                    item = sampleTransactionItem(
                        mode = AddressPoisoningViewMode.COMPACT,
                        rawAddress = currentCase.address,
                        prefix = currentCase.prefix,
                        suffix = currentCase.suffix,
                    ),
                    position = SectionItemPosition.Single,
                    onValueClick = {},
                    onClick = {},
                )
            }
        }

        cases.forEach { case ->
            currentCase = case
            composeTestRule.waitForIdle()
            assertSegmentVisibleWithoutOverflow(case.head, maxCardRightPx)
            assertSegmentVisibleWithoutOverflow(case.pill, maxCardRightPx)
            assertSegmentVisibleWithoutOverflow(case.tail, maxCardRightPx)
        }
    }

    @Test
    fun settingsPreview320dp_compactCard_showsHeadPillAndTailWithoutClipping() {
        var maxWidthPx = 0f
        setContentWithTheme {
            maxWidthPx = with(LocalDensity.current) { 320.dp.toPx() }
            val standardItem = sampleTransactionItem(mode = AddressPoisoningViewMode.STANDARD)
            val compactItem = sampleTransactionItem(mode = AddressPoisoningViewMode.COMPACT)
            Box(modifier = Modifier.width(320.dp)) {
                AddressPoisoningViewScreen(
                    uiState = AddressPoisoningViewUiState(
                        selectedMode = AddressPoisoningViewMode.COMPACT,
                        smartMiddleEnabled = true,
                        standardItem = standardItem,
                        compactItem = compactItem,
                    ),
                    onSelect = {},
                    onToggleSmartMiddle = {},
                    onClose = {},
                )
            }
        }

        composeTestRule.onNodeWithText("0x7a3B…").performScrollTo()
        composeTestRule.waitForIdle()
        assertSegmentVisibleWithoutOverflow("0x7a3B…", maxWidthPx)
        val compactPillBounds = composeTestRule.onAllNodesWithText("c0ffee")[1].fetchSemanticsNode().boundsInRoot
        assertTrue(compactPillBounds.width > 0f)
        assertTrue(compactPillBounds.right <= maxWidthPx + 1f)
        assertSegmentVisibleWithoutOverflow("…d9A0", maxWidthPx)
    }

    @Test
    fun compactPersianRtl_ordersAddressSegmentsLeftToRight() {
        setContentWithTheme {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(modifier = Modifier.width(320.dp)) {
                    SmartMiddleAddressText(
                        parts = SmartMiddleFinder.formatShortened(
                            address = COFFEE_ADDRESS,
                            smartMiddleEnabled = true,
                            compact = true,
                        ),
                        style = ComposeAppTheme.typography.subhead2,
                        color = ComposeAppTheme.colors.textSecondary,
                        prefix = "به ",
                        compact = true,
                    )
                }
            }
        }

        val headBounds = composeTestRule.onNodeWithText("0x7a3B…").fetchSemanticsNode().boundsInRoot
        val pillBounds = composeTestRule.onNodeWithText("c0ffee").fetchSemanticsNode().boundsInRoot
        val tailBounds = composeTestRule.onNodeWithText("…d9A0").fetchSemanticsNode().boundsInRoot

        assertTrue(headBounds.left < pillBounds.left)
        assertTrue(pillBounds.left < tailBounds.left)
    }

    @Test
    fun sectionTitleCell_320dpRussianLiquidityFailure_rendersPillAndTailWithoutOverflow() {
        var maxWidthPx = 0f
        setContentWithTheme {
            maxWidthPx = with(LocalDensity.current) { 320.dp.toPx() }
            Box(modifier = Modifier.width(320.dp)) {
                SectionTitleCell(
                    title = "Не удалось добавить в ликвидность",
                    value = "0x4c1D9e2F...e0C2a1",
                    iconResId = Res.drawable.ic_attention_24,
                    rawAddress = SEVENS_ADDRESS,
                    smartMiddleEnabled = true,
                    onSmartMiddleClick = {},
                )
            }
        }

        assertSegmentVisibleWithoutOverflow("7777", maxWidthPx)
        assertSegmentVisibleWithoutOverflow("…C2a1", maxWidthPx)
    }

    @Test
    fun transactionInfoAddressCell_320dpRussianDelegation_collapsesThenExpandsAndTapPillDoesNotCollapse() {
        var smartMiddleClicks = 0
        setContentWithTheme {
            Box(modifier = Modifier.width(320.dp)) {
                CellUniversalLawrenceSection {
                    TransactionInfoAddressCell(
                        title = "Контракт делегирования",
                        value = SEVENS_ADDRESS,
                        showAdd = true,
                        blockchainType = BlockchainType.Ethereum,
                        collapseAddress = true,
                        smartMiddleEnabled = true,
                        onSmartMiddleClick = { smartMiddleClicks++ },
                    )
                }
            }
        }

        val collapsedAddressNode = composeTestRule.onNodeWithText(SEVENS_ADDRESS)
        assertTrue(collapsedAddressNode.fetchSemanticsNode().boundsInRoot.width > 0f)
        composeTestRule.onNodeWithText("7777").assertDoesNotExist()

        collapsedAddressNode.performClick()
        composeTestRule.waitForIdle()

        val pillNode = composeTestRule.onNodeWithText("7777")
        pillNode.assertExists()
        assertTrue(pillNode.fetchSemanticsNode().boundsInRoot.width > 0f)

        pillNode.performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, smartMiddleClicks)
        composeTestRule.onNodeWithText("7777").assertExists()
    }

    @Test
    fun transactionInfoAddressCell_nonCollapsible_pillTapOpensSheet() {
        var sheetTitle = ""
        setContentWithTheme {
            sheetTitle = stringResource(Res.string.smart_middle_info_title)
            var showSheet by remember { mutableStateOf(false) }
            Box(modifier = Modifier.width(320.dp).padding(horizontal = 16.dp)) {
                CellUniversalLawrenceSection {
                    TransactionInfoAddressCell(
                        title = "To",
                        value = SEVENS_ADDRESS,
                        showAdd = false,
                        blockchainType = BlockchainType.Ethereum,
                        collapseAddress = false,
                        smartMiddleEnabled = true,
                        onSmartMiddleClick = { showSheet = true },
                    )
                }
            }
            if (showSheet) {
                SmartMiddleInfoSheet(onDismiss = { showSheet = false })
            }
        }

        composeTestRule.onNodeWithText("7777").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(sheetTitle).assertIsDisplayed()
    }

    @Test
    fun transactionCell_noMatchFallback_invokesParentOnClick() {
        var parentClicks = 0
        var sheetTitle = ""
        setContentWithTheme {
            sheetTitle = stringResource(Res.string.smart_middle_info_title)
            Box(modifier = Modifier.width(320.dp).padding(horizontal = 16.dp)) {
                TransactionCell(
                    item = sampleTransactionItem(
                        mode = AddressPoisoningViewMode.COMPACT,
                        rawAddress = NOISE_ADDRESS,
                    ),
                    position = SectionItemPosition.Single,
                    onValueClick = {},
                    onClick = { parentClicks++ },
                )
            }
        }

        composeTestRule.onNodeWithText("0x1a2b…8b9c…").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, parentClicks)
        composeTestRule.onNodeWithText(sheetTitle).assertDoesNotExist()
    }

    @Test
    fun transactionInfoAddressCell_hidden_doesNotShowPill() {
        setContentWithTheme {
            Column {
                TransactionInfoAddressCell(
                    title = "To",
                    value = SEVENS_ADDRESS,
                    showAdd = false,
                    blockchainType = BlockchainType.Ethereum,
                    collapseAddress = false,
                    hidden = true,
                    smartMiddleEnabled = true,
                    onSmartMiddleClick = {},
                )
                SectionTitleCell(
                    title = "Contract Call",
                    value = "0x7a3B9c41...4E7c2d9A0",
                    iconResId = null,
                    rawAddress = COFFEE_ADDRESS,
                    smartMiddleEnabled = false,
                    onSmartMiddleClick = null,
                    hidden = true,
                )
            }
        }

        composeTestRule.onNodeWithText("7777").assertDoesNotExist()
        composeTestRule.onNodeWithText("c0ffee").assertDoesNotExist()
        composeTestRule.onNodeWithText("0x7a3B9c41...4E7c2d9A0").assertDoesNotExist()
        assertEquals(2, composeTestRule.onAllNodesWithText("*****").fetchSemanticsNodes().size)
    }

    private fun verifyTransactionCellPillIsolation(mode: AddressPoisoningViewMode) {
        var parentClicks = 0
        var sheetTitle = ""

        setContentWithTheme {
            sheetTitle = stringResource(Res.string.smart_middle_info_title)
            TransactionCell(
                item = sampleTransactionItem(mode = mode),
                position = SectionItemPosition.Single,
                onValueClick = {},
                onClick = { parentClicks++ },
            )
        }

        composeTestRule.onNodeWithText("c0ffee").performClick()
        composeTestRule.waitForIdle()

        assertEquals(0, parentClicks)
        composeTestRule.onNodeWithText(sheetTitle).assertIsDisplayed()

        val buttonMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        composeTestRule.onAllNodes(buttonMatcher).onLast().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(sheetTitle).assertDoesNotExist()

        composeTestRule.onNodeWithText("Sent").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, parentClicks)
    }

    private fun assertSegmentVisibleWithoutOverflow(text: String, maxWidthPx: Float) {
        val node = composeTestRule.onNodeWithText(text)
        node.assertIsDisplayed()
        val bounds = node.fetchSemanticsNode().boundsInRoot
        assertTrue("Expected positive width for '$text', got ${bounds.width}", bounds.width > 0f)
        assertTrue("Expected '$text' right (${bounds.right}) <= $maxWidthPx", bounds.right <= maxWidthPx + 1f)
    }

    private fun setContentWithTheme(content: @Composable () -> Unit) {
        composeTestRule.activity.setTheme(R.style.Theme_AppCompat)
        composeTestRule.setContent {
            ComposeAppTheme(content = content)
        }
    }

    private data class NarrowCompactCase(
        val address: String,
        val prefix: String,
        val suffix: String,
        val head: String,
        val pill: String,
        val tail: String,
    )
}

private const val COFFEE_ADDRESS = "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0"
private const val SEVENS_ADDRESS = "0x4c1D9e2Fa07777b89c3d4e5f6a1b2c3dBb39e0C2a1"
private const val NOISE_ADDRESS = "0x1a2b3c4d5e6fjsgd7a8b9c0d1e2f3a4b5c6d7e8f"

private fun sampleTransactionItem(
    mode: AddressPoisoningViewMode,
    rawAddress: String = COFFEE_ADDRESS,
    prefix: String = "to ",
    suffix: String = "",
    showAmount: Boolean = true,
    poisonStatus: PoisonStatus = PoisonStatus.CREATED,
    smartMiddleEnabled: Boolean = true,
    statusValue: ColoredValue? = null,
) = TransactionViewItem(
    uid = "tx-${mode.name}",
    progress = null,
    title = "Sent",
    subtitle = "$prefix${rawAddress}$suffix",
    primaryValue = ColoredValue("-1 ETH", ColorName.Lucian),
    secondaryValue = ColoredValue("$3,198", ColorName.Secondary),
    showAmount = showAmount,
    date = Date(),
    formattedTime = "14:30",
    icon = TransactionViewItem.Icon.Failed,
    poisonStatus = poisonStatus,
    addressPoisoningViewMode = mode,
    subtitleAddress = TransactionAddressSubtitle(
        rawAddress = rawAddress,
        prefix = prefix,
        suffix = suffix,
    ),
    smartMiddleEnabled = smartMiddleEnabled,
    statusValue = statusValue,
)
