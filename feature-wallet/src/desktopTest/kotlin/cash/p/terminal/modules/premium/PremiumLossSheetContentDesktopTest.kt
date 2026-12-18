package cash.p.terminal.modules.premium

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontWeight
import cash.p.terminal.modules.send.evm.SendEvmScaffold
import cash.p.terminal.modules.send.evm.SendEvmScaffoldActions
import cash.p.terminal.navigation.ResultLauncher
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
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
    fun hint_amountExceedsFree_showsErrorLine() = runComposeUiTest {
        setContent { PremiumAmountHintPreviewContent(PremiumPreviewStates.hintExceeds) }

        onNodeWithText("Premium will turn off", substring = true).assertExists()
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

    @Test
    fun lossButtons_sendAndSwapClicks_invokeExpectedCallbacks() = runComposeUiTest {
        var sendFreeClicks = 0
        var changeAmountClicks = 0
        var sendAnywayClicks = 0
        var closeClicks = 0
        setContent {
            ComposeAppTheme {
                PremiumLossSheetContent(
                    state = PremiumPreviewStates.lossPremiumOffSend,
                    onSendFree = { sendFreeClicks++ },
                    onChangeAmount = { changeAmountClicks++ },
                    onSendAnyway = { sendAnywayClicks++ },
                    onClose = { closeClicks++ },
                    formatter = previewPremiumFormatter(),
                )
            }
        }

        onNodeWithText("Send the free", substring = true).performClick()
        onNodeWithText("Change amount").performClick()
        onNodeWithText("anyway", substring = true).performClick()
        onAllNodes(hasClickAction()).onFirst().performClick()

        assertEquals(1, sendFreeClicks)
        assertEquals(1, changeAmountClicks)
        assertEquals(1, sendAnywayClicks)
        assertEquals(1, closeClicks)
    }

    @Test
    fun lossButtons_swapOperation_showsSwapCopy() = runComposeUiTest {
        setContent { PremiumLossSheetPreviewContent(PremiumPreviewStates.lossPremiumOffSwap) }

        onNodeWithText("Swap the free", substring = true).assertExists()
        onNodeWithText("Swap 7,500 anyway", substring = true).assertExists()
    }

    @Test
    fun lossButtons_unverifiedUnknownPriceNullAndZeroFree_hideFreeButton() = runComposeUiTest {
        val states = listOf(
            PremiumPreviewStates.lossUnverified.copy(free = BigDecimal(100)),
            PremiumPreviewStates.lossUnknownPrice.copy(free = BigDecimal(100)),
            PremiumPreviewStates.lossPremiumOffSend.copy(free = null),
            PremiumPreviewStates.lossPremiumOffSend.copy(free = BigDecimal.ZERO),
        )
        for (state in states) {
            setContent { PremiumLossSheetPreviewContent(state) }
            onNodeWithText("free", substring = true, ignoreCase = true).assertDoesNotExist()
        }
    }

    @Test
    fun lossButtons_canChangeAmountFalse_hidesChangeAmountButton() = runComposeUiTest {
        setContent {
            PremiumLossSheetPreviewContent(PremiumPreviewStates.lossPremiumOffSwap.copy(canChangeAmount = false))
        }

        onNodeWithText("Change amount").assertDoesNotExist()
        onNodeWithText("Swap the free", substring = true).assertExists()
        onNodeWithText("anyway", substring = true).assertExists()
    }

    @Test
    fun legacyGoneUnverifiedAndUnknownPrice_showRespectiveCopy() = runComposeUiTest {
        setContent { PremiumLossSheetPreviewContent(PremiumPreviewStates.lossLegacyGoneSend) }
        onNodeWithText("also below the threshold", substring = true).assertExists()

        setContent { PremiumLossSheetPreviewContent(PremiumPreviewStates.lossUnverified) }
        onNodeWithText("Could not check the Premium status", substring = true).assertExists()

        setContent { PremiumLossSheetPreviewContent(PremiumPreviewStates.lossUnknownPrice) }
        onNodeWithText("Could not check the rate", substring = true).assertExists()
    }

    @Test
    fun premiumOff_otherBalanceHiddenOnly_masksOnlyOtherRebuy() = runComposeUiTest {
        val formatter = previewPremiumFormatter()
        val otherRebuy = CoinAmount(PremiumCoin.COSA, BigDecimal(40))
        val state = PremiumPreviewStates.lossPremiumOffSend.copy(
            remaining = BigDecimal(1_500),
            otherCoinSufficient = false,
            otherRebuy = otherRebuy,
            balanceHidden = false,
            otherBalanceHidden = true,
        )

        setContent { PremiumLossSheetPreviewContent(state) }

        val pirateRebuyText = formatter.coin(checkNotNull(state.rebuy))
        onNodeWithText("≈ $pirateRebuyText + *****", substring = true).assertExists()
        onNodeWithText(formatter.coin(otherRebuy), substring = true).assertDoesNotExist()
    }

    @Test
    fun sendEvmScaffold_whilePremiumCheckInFlight_disablesTopProceedOfflineSignAndBottomProceed() = runComposeUiTest {
        val gate = CompletableDeferred<PremiumLossSheetState?>()
        var proceedClicks = 0
        var offlineClicks = 0
        lateinit var check: PremiumLossCheck
        setContent {
            val scope = rememberCoroutineScope()
            check = remember(scope) {
                PremiumLossCheck(scope, mockk<ResultLauncher<PremiumLossPending>>(relaxed = true), true)
            }
            ComposeAppTheme {
                SendEvmScaffold(
                    title = "Send PIRATE",
                    proceedEnabled = true,
                    checking = check.checking,
                    offlineSignSupported = true,
                    actions = SendEvmScaffoldActions(
                        onClose = {},
                        onProceed = {
                            check.run(
                                lossSheet = { gate.await() },
                                balanceHidden = false,
                                proceed = { proceedClicks++ },
                            )
                        },
                        onOfflineSign = { offlineClicks++ },
                    ),
                ) {}
            }
        }

        val proceedNodes = onAllNodesWithText("Next", ignoreCase = true)
        proceedNodes.assertCountEquals(2)
        proceedNodes[0].assertIsEnabled()
        proceedNodes[1].assertIsEnabled()
        onNodeWithText("Sign offline").assertIsEnabled()

        // Tap top AppBar proceed to start the in-flight Premium check.
        proceedNodes[0].performClick()
        waitForIdle()

        proceedNodes[0].assertIsNotEnabled()
        onNodeWithText("Sign offline").assertIsNotEnabled()
        proceedNodes[1].assertIsNotEnabled()
        proceedNodes[0].performClick()
        onNodeWithText("Sign offline").performClick()
        assertEquals(0, proceedClicks)
        assertEquals(0, offlineClicks)

        gate.complete(null)
        waitForIdle()

        assertEquals(1, proceedClicks)
        proceedNodes[0].assertIsEnabled()
        onNodeWithText("Sign offline").assertIsEnabled()
        proceedNodes[1].assertIsEnabled()
    }
}
