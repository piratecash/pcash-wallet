package cash.p.terminal.modules.market.home

import io.horizontalsystems.core.IAppNumberFormatter
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class MarketCellFactoryTest {

    private val formatter = mockk<IAppNumberFormatter> {
        every { formatValueAsDiff(any()) } returns "+999.99%"
        every { formatNumberShort(BigDecimal("52091"), any()) } returns "52.09K"
        every { formatNumberShort(BigDecimal("1000"), any()) } returns "1K"
    }
    private val cells = MarketCellFactory(formatter)

    @Test
    fun percent_fromAThousand_isShortenedAndKeepsItsSign() {
        assertEquals("+52.09K%", cells.percent(BigDecimal("52091")))
        assertEquals("-1K%", cells.percent(BigDecimal("-1000")))
        assertEquals("+999.99%", cells.percent(BigDecimal("999.99")))
    }
}
