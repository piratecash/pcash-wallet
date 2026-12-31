package cash.p.terminal.core.managers

import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.logger.AppLog
import io.horizontalsystems.core.logger.AppLogger
import io.horizontalsystems.solanakit.network.SolanaNetworkError
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.FileNotFoundException

class NetworkErrorTrackerTest {

    @Before
    fun setUp() {
        mockkObject(AppLog)
        every { AppLog.warning(any(), any<String>()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkObject(AppLog)
    }

    @Test
    fun record_sameErrorWithin5Minutes_writesAppLogOnce() {
        val tracker = NetworkErrorTracker()
        val accountId = "account-1"
        val error = NetworkErrorInfo(
            source = "api.blockscout.com",
            method = "GET",
            url = "https://api.blockscout.com/api",
            host = "api.blockscout.com",
            resolvedIps = emptyList(),
            throwable = HttpStatusException(402),
        )

        tracker.record(BlockchainType.Ethereum, accountId, error)
        tracker.record(BlockchainType.Ethereum, accountId, error)

        verify(exactly = 1) { AppLog.warning(any(), any<String>()) }
        // recentByKey (status screen) still reflects the latest occurrence despite the dedup.
        assertTrue(tracker.errorInfo(BlockchainType.Ethereum, accountId)?.isNotEmpty() == true)
    }

    @Test
    fun record_solanaAlchemyUrlWithKey_redactsKey() {
        val keyedUrl = "https://solana-mainnet.g.alchemy.com/v2/$SENTINEL_KEY"
        val appLogMessage = slot<String>()
        every { AppLog.warning(any(), capture(appLogMessage)) } returns Unit
        val error = SolanaNetworkError(
            source = "solana-mainnet.g.alchemy.com",
            method = "getSignaturesForAddress",
            url = keyedUrl,
            host = "solana-mainnet.g.alchemy.com",
            resolvedIps = emptyList(),
            throwable = FileNotFoundException(keyedUrl),
        ).toNetworkErrorInfo()

        val tracker = NetworkErrorTracker()

        tracker.record(BlockchainType.Solana, "account-1", error)

        val info = tracker.errorInfo(BlockchainType.Solana, "account-1").orEmpty()
        assertEquals("https://solana-mainnet.g.alchemy.com/v2/redacted", info["Recent Network Error URL"])
        assertFalse(info.values.any { it.contains(SENTINEL_KEY) })
        assertFalse(appLogMessage.captured.contains(SENTINEL_KEY))
    }

    @Test
    fun boundedStackTraceToString_deepStack_capsFramesAndShrinks() {
        val deep = deepException(40)

        val bounded = deep.boundedStackTraceToString()

        val frameLines = bounded.lines().count { it.startsWith("\tat ") }
        assertEquals(MAX_TRACE_FRAMES_PER_CAUSE, frameLines)
        assertTrue("dropped-frame marker expected", bounded.contains("more"))
        assertTrue(
            "bounded trace must be smaller than the full one",
            bounded.length < deep.stackTraceToString().length
        )
    }

    @Test
    fun boundedStackTraceToString_deepCauseChain_capsDepth() {
        val chain = RuntimeException(
            "l0",
            RuntimeException(
                "l1",
                RuntimeException(
                    "l2",
                    RuntimeException("l3", RuntimeException("l4"))
                )
            )
        )

        val bounded = chain.boundedStackTraceToString()

        // Primary header (l0) + at most MAX_TRACE_CAUSE_DEPTH-1 "Caused by" levels (l1, l2).
        val causedByLines = bounded.lines().count { it.startsWith("Caused by:") }
        assertEquals(MAX_TRACE_CAUSE_DEPTH - 1, causedByLines)
        assertTrue("cause-truncation marker expected", bounded.contains("truncated"))
        assertFalse("levels beyond the cap must be dropped", bounded.contains("l3"))
    }

    @Test
    fun boundedStackTraceToString_causesRepeatParentMessage_printsMessageOnce() {
        val chain = IllegalStateException("m", IllegalArgumentException("m", RuntimeException("m")))

        val bounded = chain.boundedStackTraceToString()

        assertEquals(1, bounded.lines().count { it.endsWith(": m") })
        assertTrue(bounded.contains("Caused by: java.lang.IllegalArgumentException: (same message)"))
        assertTrue(bounded.contains("Caused by: java.lang.RuntimeException: (same message)"))
    }

    private fun deepException(depth: Int): RuntimeException =
        try {
            recurse(depth)
        } catch (e: RuntimeException) {
            e
        }

    private fun recurse(depth: Int): Nothing {
        if (depth <= 0) error("boom")
        recurse(depth - 1)
    }

    @Test
    fun warningSanitized_messageWithZcashKeyToken_redactsToken() {
        val written = slot<String>()
        val logger = mockk<AppLogger>(relaxed = true)
        every { logger.warning(capture(written)) } returns Unit
        val error = IllegalStateException(
            "bad uview1qqqabc at https://user:pass@host.example/x",
            IllegalArgumentException("cause zxsk1deadbeef"),
        )

        logger.warningSanitized("sync failed", error)

        val text = written.captured
        assertFalse(text.contains("uview1qqqabc"))
        assertFalse(text.contains("zxsk1deadbeef"))
        assertFalse(text.contains("user:pass"))
        assertTrue(text.contains("[redacted]"))
        assertTrue(text.contains("bad") && text.contains("cause") && text.contains("host.example"))
    }

    @Test
    fun sanitizeNetworkUrl_percentEncodedNftAddress_masksWholeHash() {
        val hash = "a1b2c3d4".repeat(8)

        val sanitized = sanitizeNetworkUrl("https://tonapi.io/v2/nfts/0%3A$hash")

        assertEquals("https://tonapi.io/v2/redacted/redacted", sanitized)
    }

    @Test
    fun sanitizeNetworkUrl_commaSeparatedBatch_redactsEveryItem() {
        val hash = "a1b2c3d4".repeat(8)
        val address = "bitcoincash:qp4926384summer1234567890abcdef1234567lrhf"

        listOf("$hash,$hash,$hash", "$address,$address").forEach { batch ->
            val sanitized = sanitizeNetworkUrl("https://api.blockchair.com/dashboards/$batch?limit=10")

            assertEquals("https://api.blockchair.com/dashboards/redacted?limit=10", sanitized)
        }
    }

    @Test
    fun sanitizeNetworkUrl_secretQueryParam_redactsShortValueKeepsName() {
        val names = listOf("auth", "Authorization", "api-key", "dkey", "x-api-key", "authToken", "password", "apikey")
        names.forEach { name ->
            assertEquals(
                "wss://rpc.example/bsc?$name=redacted&block=850001",
                sanitizeNetworkUrl("wss://rpc.example/bsc?$name=abc12&block=850001"),
            )
        }
    }

    @Test
    fun sanitizeNetworkUrl_longKeyUnderAnyParamName_redactsValue() {
        listOf(OPAQUE_KEY, "ab1dEFGH/IjklMNop+Q=").forEach { key ->
            assertEquals(
                "https://rpc.example/?project=redacted&block=850001",
                sanitizeNetworkUrl("https://rpc.example/?project=$key&block=850001"),
            )
        }
    }

    @Test
    fun sanitizeNetworkUrl_keyWithoutParamName_redactsKey() {
        listOf(OPAQUE_KEY, "ab1dEFGH/IjklMNop+QrStUv==", "H2xR9mPaSs8cN4vL0kuwJgQ=").forEach { key ->
            assertEquals("https://rpc.example/?redacted", sanitizeNetworkUrl("https://rpc.example/?$key"))
        }
    }

    @Test
    fun sanitizeNetworkUrl_explorerQuery_keepsDiagnosticParams() {
        val url = "https://api.example/api?module=proxy&action=eth_getTransactionReceipt" +
            "&startblock=142329539&tokenId=42&sort=desc"

        assertEquals(url, sanitizeNetworkUrl(url))
    }

    @Test
    fun sanitizeNetworkUrl_shortBatch_keepsSegment() {
        val url = "https://example.com/blocks/850001,850002,850003"

        assertEquals(url, sanitizeNetworkUrl(url))
    }

    @Test
    fun sanitizeNetworkUrl_shortPercentEncodedSegment_keepsSegment() {
        val url = "https://example.com/assets/a%20b/logo.png"

        assertEquals(url, sanitizeNetworkUrl(url))
    }

    @Test
    fun sanitizeNetworkUrl_tonapiUrlWithRawAddress_redactsAddressKeepsPath() {
        val sanitized = sanitizeNetworkUrl("https://tonapi.io/v2/accounts/0:$TON_HEX/dns/expiring")

        assertEquals("https://tonapi.io/v2/redacted/redacted/dns/expiring", sanitized)
    }

    @Test
    fun sanitizeNetworkUrl_masterchainRawAddress_redactsAddress() {
        val sanitized = sanitizeNetworkUrl("https://toncenter.com/api/accounts/-1:$TON_HEX/state")

        assertEquals("https://toncenter.com/api/accounts/redacted/state", sanitized)
    }

    @Test
    fun sanitizeDiagnosticText_throwableTextWithRawAddress_redactsAddress() {
        val text = sanitizeDiagnosticText(IllegalStateException("No wallet 0:$TON_HEX: not found").toString())

        assertEquals("java.lang.IllegalStateException: No wallet redacted: not found", text)
    }

    @Test
    fun sanitizeNetworkUrl_notRawTonAddress_keepsText() {
        listOf(
            "account 0:${TON_HEX.drop(1)}",
            "account 0:${TON_HEX}a",
            "account 0:${"g".repeat(64)}",
        ).forEach { text -> assertEquals(text, sanitizeNetworkUrl(text)) }
    }

    @Test
    fun sanitizeDiagnosticText_keyTokenInsideUrlPath_redactsBoth() {
        val text = sanitizeDiagnosticText("GET https://user:pass@host.example/uview1qqqabc?x=1 failed")

        assertFalse(text.contains("uview1qqqabc"))
        assertFalse(text.contains("user:pass"))
        assertTrue(text.contains("failed"))
    }

    @Test
    fun record_messageWithZcashKeyToken_redactsInInfoAndAppLog() {
        val written = slot<String>()
        every { AppLog.warning(any(), capture(written)) } returns Unit
        val tracker = NetworkErrorTracker()
        val error = NetworkErrorInfo(
            source = "Zcash",
            method = "sync:TARGET",
            url = "https://zec.rocks:443",
            host = "zec.rocks",
            resolvedIps = emptyList(),
            throwable = IllegalStateException("connection failed uview1qqqabc"),
        )

        tracker.record(BlockchainType.Zcash, "account-1", error)

        val message = tracker.errorInfo(BlockchainType.Zcash, "account-1")
            ?.get("Recent Network Error Message").orEmpty()
        assertTrue(message.contains("[redacted]"))
        assertFalse(message.contains("uview1qqqabc"))
        assertFalse(written.captured.contains("uview1qqqabc"))
    }

    private companion object {
        const val SENTINEL_KEY = "SENTINEL_ALCHEMY_KEY"
        const val OPAQUE_KEY = "a1b2c3d4e5f6a7b8c9d0e1f2"
        const val TON_HEX = "83dfd552e63729b472fcbcc8c45ebcc6691702558b68ec7527e1ba403a0f31a8"
    }
}
