package cash.p.terminal.modules.market.data

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import co.touchlab.kermit.StaticConfig
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AttemptTest {

    private class Written : LogWriter() {
        val texts = mutableListOf<String>()

        override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
            texts += listOfNotNull(message, throwable?.stackTraceToString())
        }
    }

    @Test
    fun attempt_failureMessageCarriesTheRequestUrl_logsNeitherTheUrlNorItsAmount() {
        val written = Written()
        val logger = Logger(StaticConfig(logWriterList = listOf(written)), "test")

        val result = logger.attempt("Request failed") { error("https://x/calc?amount=123.45") }

        assertTrue(result.isFailure && written.texts.isNotEmpty())
        assertFalse(written.texts.any { "123.45" in it || "calc" in it })
    }
}
