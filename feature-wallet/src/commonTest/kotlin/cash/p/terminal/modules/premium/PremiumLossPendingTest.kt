package cash.p.terminal.modules.premium

import java.math.BigDecimal
import kotlin.test.assertEquals
import org.junit.Test

class PremiumLossPendingTest {
    private var sent = 0
    private val filled = mutableListOf<BigDecimal>()
    private val pending = PremiumLossPending(free = BigDecimal(18)) { sent++ }

    @Test
    fun answer_sendAnyway_sends() {
        pending.answer(PremiumLossSheet.Result.SEND_ANYWAY, filled::add)

        assertEquals(1, sent)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun answer_sendFree_fillsFreeAmountWithoutSending() {
        pending.answer(PremiumLossSheet.Result.SEND_FREE, filled::add)

        assertEquals(0, sent)
        assertEquals(listOf(BigDecimal(18)), filled)
    }

    @Test
    fun answer_changeAmount_neitherSendsNorFills() {
        pending.answer(PremiumLossSheet.Result.CHANGE_AMOUNT, filled::add)

        assertEquals(0, sent)
        assertEquals(emptyList(), filled)
    }
}
