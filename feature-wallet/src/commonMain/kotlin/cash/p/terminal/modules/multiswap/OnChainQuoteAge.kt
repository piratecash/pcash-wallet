package cash.p.terminal.modules.multiswap

import cash.p.terminal.modules.pin.core.UptimeProvider

/** Counted from the request: the countdown on screen starts only with the fee, which may come much later. */
internal class OnChainQuoteAge(private val uptimeProvider: UptimeProvider) {
    private val requestedAt = uptimeProvider.uptime

    val isOutdated: Boolean
        get() = uptimeProvider.uptime - requestedAt >= LIFETIME_MS

    private companion object {
        /** Maya and THORChain promise a quoted vault for 15 minutes. */
        const val LIFETIME_MS = 10 * 60 * 1000L
    }
}
