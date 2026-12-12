package cash.p.terminal.premium.domain

/** Offline Mode of an account's BSC: while paused, Premium makes no network calls for it. */
interface PremiumNetworkGate {
    fun isBscPaused(accountId: String): Boolean
}
