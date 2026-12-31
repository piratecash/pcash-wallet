package cash.p.terminal.core.managers

import co.touchlab.kermit.Logger
import cash.p.terminal.modules.blockchainstatus.logTag
import io.horizontalsystems.bitcoincore.network.BitcoinNetworkError
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.extractCertificateChainInfo
import io.horizontalsystems.core.logger.AppLogger
import io.horizontalsystems.solanakit.network.SolanaNetworkError
import java.util.concurrent.ConcurrentHashMap

private val logger = Logger.withTag("NetworkError")

/**
 * Blockchain-agnostic normalized network error. Kit-specific error types
 * (BitcoinNetworkError, SolanaNetworkError, …) map onto this at the app boundary.
 * `method` is an opaque operation label (HTTP verb for Bitcoin, RPC method for Solana).
 */
data class NetworkErrorInfo(
    val source: String,
    val method: String,
    val url: String,
    val host: String,
    val resolvedIps: List<String>,
    val throwable: Throwable
)

/**
 * Shared store for the most recent network (SSL/HTTP) error per blockchain+account.
 * Feeds AppStatus (via adapter statusInfo) and the "Report a problem" diagnostics.
 * Generalization of the former Solana-only handling in SolanaKitManager.
 */
class NetworkErrorTracker {

    private val recentByKey = ConcurrentHashMap<String, Map<String, String>>()
    private val creditsByKey = ConcurrentHashMap<String, String>()
    private val lastAppLogWriteByKey = ConcurrentHashMap<String, AppLogWrite>()

    fun record(blockchainType: BlockchainType, accountId: String, error: NetworkErrorInfo) {
        val info = buildInfo(error)
        val key = key(blockchainType, accountId)
        recentByKey[key] = info

        // Same error repeating during a quota outage (up to 3 calls x 6 retry attempts per sync)
        // would otherwise write a fresh AppLog row every few seconds; recentByKey above still keeps
        // the status screen current, only the AppLog/logger write below is deduplicated.
        val now = System.currentTimeMillis()
        val signature = "${error.host}:${error.throwable.javaClass.simpleName}:${error.throwable.message.orEmpty()}"
        if (isRepeatOfLastAppLogWrite(key, signature, now)) return

        lastAppLogWriteByKey[key] = AppLogWrite(signature, now)

        val message = info.entries.joinToString(separator = "\n") { (key, value) -> "$key: $value" }
        // Use logTag (not uid): the blockchain status screen filters its APP LOG by
        // BlockchainType.logTag (e.g. "BTC"/"LTC"), so logging under uid would hide the entry there.
        // Sanitize the stack trace too: its first line (throwable.message) and nested causes can embed
        // the request URL with an API key, and the app log is surfaced/shared via AppStatus. The raw
        // throwable still reaches the logger — device-local, not shared.
        // Persist a BOUNDED trace only: the full throwable would bypass AppLog's 5-frame limit and,
        // during prolonged connectivity failures, bloat the 90-day-retained app log with multi-KB rows.
        AppLogger(blockchainType.logTag).getScoped("network").warningSanitized(message, error.throwable, "\n")
        logger.e(error.throwable) { message }
    }

    private fun isRepeatOfLastAppLogWrite(key: String, signature: String, now: Long): Boolean {
        val lastWrite = lastAppLogWriteByKey[key] ?: return false

        return lastWrite.signature == signature &&
                now - lastWrite.timestampMs < APP_LOG_DEDUP_WINDOW_MS
    }

    fun recordExplorerCredits(blockchainType: BlockchainType, accountId: String, credits: String) {
        creditsByKey[key(blockchainType, accountId)] = credits
    }

    fun errorInfo(blockchainType: BlockchainType, accountId: String): Map<String, String>? =
        recentByKey[key(blockchainType, accountId)]

    fun creditsInfo(blockchainType: BlockchainType, accountId: String): String? =
        creditsByKey[key(blockchainType, accountId)]

    private fun buildInfo(error: NetworkErrorInfo): Map<String, String> {
        val info = linkedMapOf(
            "Recent Network Error Source" to sanitizeDiagnosticText(error.source),
            "Recent Network Error Method" to error.method,
            "Recent Network Error URL" to sanitizeDiagnosticText(error.url),
            "Recent Network Error Host" to error.host,
            "Recent Network Error Type" to error.throwable.javaClass.simpleName,
            "Recent Network Error Message" to sanitizeDiagnosticText(error.throwable.message.orEmpty()),
        ).filterValues(String::isNotBlank).toMutableMap()

        if (error.resolvedIps.isNotEmpty()) {
            info["Recent Network Error Resolved IPs"] = error.resolvedIps.joinToString(", ")
        }

        info += error.throwable.extractCertificateChainInfo()
        return info
    }

    private fun key(blockchainType: BlockchainType, accountId: String) = "${blockchainType.uid}:$accountId"

    private data class AppLogWrite(val signature: String, val timestampMs: Long)
}

const val APP_LOG_DEDUP_WINDOW_MS = 5 * 60 * 1000L

/**
 * Merges the tracker's most recent network error (if any) and, for explorer hosts (e.g.
 * Blockscout's `x-credits-remaining`), the last known quota into [base]. Use when a status map is
 * already guaranteed to exist (e.g. the kit is running).
 */
fun NetworkErrorTracker.appendNetworkErrors(
    base: Map<String, Any>,
    blockchainType: BlockchainType,
    accountId: String,
): Map<String, Any> {
    var result = base
    errorInfo(blockchainType, accountId)?.let { errors -> result += errors }
    creditsInfo(blockchainType, accountId)?.let { credits -> result += ("Explorer credits remaining" to credits) }
    return result
}

/**
 * Nullable variant of [appendNetworkErrors] for managers whose status map (or account) may not
 * exist yet, e.g. before the underlying kit has been created.
 */
fun NetworkErrorTracker.mergedStatusInfo(
    base: Map<String, Any>?,
    blockchainType: BlockchainType,
    accountId: String?,
): Map<String, Any>? {
    if (base == null || accountId == null) return base
    return appendNetworkErrors(base, blockchainType, accountId)
}

fun SolanaNetworkError.toNetworkErrorInfo() =
    NetworkErrorInfo(source, method, url, host, resolvedIps, throwable)

fun BitcoinNetworkError.toNetworkErrorInfo() =
    NetworkErrorInfo(source, method, url, host, resolvedIps, throwable)

internal const val MAX_TRACE_FRAMES_PER_CAUSE = 8
internal const val MAX_TRACE_CAUSE_DEPTH = 3

/**
 * A size-bounded stack trace for persistence: top [MAX_TRACE_FRAMES_PER_CAUSE] frames per level and at
 * most [MAX_TRACE_CAUSE_DEPTH] cause levels. Keeps the diagnostically important head plus the cause
 * chain (e.g. SSLHandshakeException / UnknownHostException) without persisting the full unbounded
 * trace — the complete throwable still reaches the logger.
 */
internal fun Throwable.boundedStackTraceToString(): String {
    val sb = StringBuilder()
    var current: Throwable? = this
    var parent: Throwable? = null
    var depth = 0
    while (depth < MAX_TRACE_CAUSE_DEPTH) {
        val t = current ?: break
        sb.appendLine(
            when {
                depth == 0 -> t.toString()
                t.message != null && t.message == parent?.message -> "Caused by: ${t.javaClass.name}: (same message)"
                else -> "Caused by: $t"
            }
        )
        t.stackTrace.take(MAX_TRACE_FRAMES_PER_CAUSE).forEach { sb.appendLine("\tat $it") }
        val hidden = t.stackTrace.size - MAX_TRACE_FRAMES_PER_CAUSE
        if (hidden > 0) sb.appendLine("\t... $hidden more")
        parent = t
        current = t.cause
        depth++
    }
    if (current != null) sb.appendLine("\t... causes truncated")
    return sb.toString()
}

private const val REDACTED = "redacted"
private val URL_USERINFO = Regex("://[^/@\\s]*@")

// Providers name the key freely (`auth`, `dkey`, `api-key`), so a part of the name is enough; `tokenId` is no secret.
private val SECRET_QUERY_PARAM = Regex(
    "([?&][^=&#?\\s]*(?:key|token|secret|jwt|signature|auth[^=&#?\\s]*|pass[^=&#?\\s]*)=)[^&#\\s]*",
    RegexOption.IGNORE_CASE
)

// A long value with a digit is a key under any name or without one; RPC method names have no digits.
private val OPAQUE_QUERY_VALUE = Regex("([?&](?:[^=&#?\\s]*+=(?=[^=&#\\s]))?+)(?=[^&#\\s]*\\d)[^&#\\s]{20,}")

// A long opaque path segment (e.g. Infura/Alchemy key in the path) — redact it, together with the rest of a
// comma-separated batch: transaction hashes or addresses, which may carry a scheme (`bitcoincash:`).
private val SECRET_PATH_SEGMENT =
    Regex("/(?:[a-z]+:)?[A-Za-z0-9_%-]{20,}(?:,(?:[a-z]+:)?[A-Za-z0-9_%-]+)*")

// The segment following a version prefix (`/v2/<key>`, `/v3/<key>`) is redacted regardless of
// length — short custom-RPC keys would slip past the long-token rule otherwise.
private val VERSION_PREFIXED_SEGMENT = Regex("/(v\\d+)/[^/?#\\s]+", RegexOption.IGNORE_CASE)

// Raw TON account address (`0:<64 hex>`, `-1:<64 hex>`), e.g. in TonAPI paths.
private val TON_RAW_ADDRESS = Regex("(?<!\\w)-?\\d+:[0-9a-fA-F]{64}(?!\\w)")

private val ZCASH_KEY_TOKEN =
    Regex("(?:uview|zxview|zview|zxsk|secret-extended-key-)[0-9a-z]+", RegexOption.IGNORE_CASE)

private fun String.redactZcashKeys(): String = replace(ZCASH_KEY_TOKEN, "[redacted]")

/** Diagnostic text that reaches reports: URL credentials and Zcash key tokens redacted. */
fun sanitizeDiagnosticText(text: String): String = sanitizeNetworkUrl(text).redactZcashKeys()

/** The App Log is exported in reports, so the throwable text is redacted like a URL before it is persisted. */
fun AppLogger.warningSanitized(message: String, error: Throwable, separator: String = ": ") =
    warning(message + separator + sanitizeDiagnosticText(error.boundedStackTraceToString()))

/**
 * Redacts credentials that can appear in network URLs before they are stored/logged/reported:
 * userinfo (`user:pass@`), secret query params (apikey/token/…), long opaque query values and path segments, and the
 * segment after a version prefix (Infura `/v3/<key>`, Alchemy `/v2/<key>`, including short keys), and
 * raw TON account addresses (`0:<hex>`).
 * String-based (no parse) so a malformed URL never leaks.
 */
fun sanitizeNetworkUrl(url: String): String =
    url
        .replace(URL_USERINFO, "://")
        .replace(TON_RAW_ADDRESS, REDACTED)
        .replace(OPAQUE_QUERY_VALUE) { "${it.groupValues[1]}$REDACTED" }
        .replace(SECRET_QUERY_PARAM) { "${it.groupValues[1]}$REDACTED" }
        .replace(SECRET_PATH_SEGMENT, "/$REDACTED")
        .replace(VERSION_PREFIXED_SEGMENT) { "/${it.groupValues[1]}/$REDACTED" }
