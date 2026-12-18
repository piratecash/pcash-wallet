package cash.p.terminal.shared.desktop.vault

import io.horizontalsystems.sqlcipher.SqlCipherDriver
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ClosingAwareDriverTest {
    private val connectionClosed = IllegalStateException("SQLCipher connection is closed")
    private val statementClosed = IllegalStateException("SQLCipher statement is closed")
    private val driver = ClosingAwareDriver(
        mockk<SqlCipherDriver> {
            every { open(any()) } returns mockk {
                every { inTransaction() } throws connectionClosed
                every { prepare(any()) } returns mockk {
                    every { step() } throws statementClosed
                    every { reset() } throws statementClosed
                }
            }
        },
    )
    private val connection = driver.open(FILE)

    @Test
    fun inTransaction_closedConnectionNotClosing_keepsTheDriverError() {
        val error = assertFailsWith<IllegalStateException> { connection.inTransaction() }

        assertSame(connectionClosed, error)
    }

    @Test
    fun inTransaction_closedConnectionWhileClosing_isCancellation() {
        driver.startClosing()

        val error = assertFailsWith<CancellationException> { connection.inTransaction() }

        assertSame(connectionClosed, error.cause)
    }

    @Test
    fun step_closedStatementNotClosing_keepsTheDriverError() {
        val statement = connection.prepare(SQL)

        val error = assertFailsWith<IllegalStateException> { statement.step() }

        assertSame(statementClosed, error)
    }

    @Test
    fun step_closedStatementWhileClosing_isCancellation() {
        val statement = connection.prepare(SQL)
        driver.startClosing()

        val error = assertFailsWith<CancellationException> { statement.step() }

        assertSame(statementClosed, error.cause)
    }

    @Test
    fun reset_closedStatementWhileClosing_isCancellation() {
        val statement = connection.prepare(SQL)
        driver.startClosing()

        val error = assertFailsWith<CancellationException> { statement.reset() }

        assertSame(statementClosed, error.cause)
    }

    private companion object {
        const val FILE = "account.db"
        const val SQL = "SELECT 1"
    }
}
