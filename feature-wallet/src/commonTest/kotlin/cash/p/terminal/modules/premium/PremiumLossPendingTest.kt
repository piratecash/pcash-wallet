package cash.p.terminal.modules.premium

import cash.p.terminal.navigation.ResultLauncher
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.rule.PremiumCoin
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PremiumLossPendingTest {
    private var sent = 0
    private var changed = 0
    private val filled = mutableListOf<Pair<PremiumCoin, BigDecimal>>()
    private val pending = PremiumLossPending(PremiumCoin.PIRATE, free = BigDecimal(18)) { sent++ }

    @Test
    fun answer_sendAnyway_sends() {
        pending.answer(
            result = PremiumLossSheet.Result.SEND_ANYWAY,
            onSendFree = { coin, free -> filled += coin to free },
            onChangeAmount = { changed++ },
        )

        assertEquals(1, sent)
        assertEquals(0, changed)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun answer_sendFree_fillsCoinAndFreeAmountWithoutSending() {
        pending.answer(
            result = PremiumLossSheet.Result.SEND_FREE,
            onSendFree = { coin, free -> filled += coin to free },
            onChangeAmount = { changed++ },
        )

        assertEquals(0, sent)
        assertEquals(0, changed)
        assertEquals(listOf(PremiumCoin.PIRATE to BigDecimal(18)), filled)
    }

    @Test
    fun answer_changeAmount_invokesOnChangeAmountWithoutSendingOrFilling() {
        pending.answer(
            result = PremiumLossSheet.Result.CHANGE_AMOUNT,
            onSendFree = { coin, free -> filled += coin to free },
            onChangeAmount = { changed++ },
        )

        assertEquals(0, sent)
        assertEquals(1, changed)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun run_doubleTapWhileChecking_ignoresSecondTap() = runTest(StandardTestDispatcher()) {
        val launcher = mockk<ResultLauncher<PremiumLossPending>>(relaxed = true)
        val check = PremiumLossCheck(this, launcher, sendFreeSupported = true)
        val gate = CompletableDeferred<PremiumLossSheetState?>()
        var invocations = 0

        check.run(
            lossSheet = {
                invocations++
                gate.await()
            },
            balanceHidden = false,
            proceed = { sent++ },
        )
        runCurrent()
        assertTrue(check.checking)

        check.run(lossSheet = { null }, balanceHidden = false, proceed = { sent++ })
        assertEquals(1, invocations)

        gate.complete(null)
        advanceUntilIdle()
        assertFalse(check.checking)
        assertEquals(1, sent)
    }

    @Test
    fun run_sendFreeAndChangeAmountUnsupported_passesExpectedFlagsToSheet() = runTest(StandardTestDispatcher()) {
        val launcher = mockk<ResultLauncher<PremiumLossPending>>()
        val sheetSlot = slot<PremiumLossSheet>()
        val pendingSlot = slot<PremiumLossPending>()
        every { launcher.slideFromBottom(capture(sheetSlot), capture(pendingSlot)) } returns Unit
        val check = PremiumLossCheck(
            scope = TestScope(testScheduler),
            launcher = launcher,
            sendFreeSupported = false,
            changeAmountSupported = false,
        )

        check.run(
            lossSheet = { sampleSheet() },
            balanceHidden = false,
            otherBalanceHidden = true,
            proceed = { sent++ },
        )
        advanceUntilIdle()

        assertFalse(check.checking)
        assertNull(sheetSlot.captured.state.free)
        assertFalse(sheetSlot.captured.state.canChangeAmount)
        assertFalse(sheetSlot.captured.state.balanceHidden)
        assertTrue(sheetSlot.captured.state.otherBalanceHidden)
        assertNull(pendingSlot.captured.free)
        assertEquals(PremiumCoin.COSA, pendingSlot.captured.coin)
    }

    @Test
    fun run_lossSheetThrows_resetsCheckingInFinally() = runTest(StandardTestDispatcher()) {
        val launcher = mockk<ResultLauncher<PremiumLossPending>>(relaxed = true)
        val scope = CoroutineScope(
            StandardTestDispatcher(testScheduler) + SupervisorJob() + CoroutineExceptionHandler { _, _ -> }
        )
        val check = PremiumLossCheck(scope, launcher, sendFreeSupported = true)

        check.run(
            lossSheet = { error("boom") },
            balanceHidden = false,
            proceed = { sent++ },
        )
        advanceUntilIdle()

        assertFalse(check.checking)
        verify(exactly = 0) { launcher.slideFromBottom(any(), any()) }
        assertEquals(0, sent)
    }

    private fun sampleSheet() = PremiumLossSheetState(
        kind = PremiumLossKind.PREMIUM_OFF,
        operation = PremiumLossOperation.SWAP,
        coin = PremiumCoin.COSA,
        amount = BigDecimal(100),
        free = BigDecimal(18),
    )
}
