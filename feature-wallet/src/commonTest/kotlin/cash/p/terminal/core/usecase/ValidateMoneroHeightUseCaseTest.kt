package cash.p.terminal.core.usecase

import org.junit.Test
import kotlin.test.assertEquals

class ValidateMoneroHeightUseCaseTest {

    private val useCase = ValidateMoneroHeightUseCase()

    @Test
    fun invoke_negativeHeight_returnsInvalid() {
        assertEquals(-1L, useCase("-2"))
    }

    @Test
    fun invoke_plainHeight_returnsHeight() {
        assertEquals(3_000_000L, useCase("3000000"))
    }
}
