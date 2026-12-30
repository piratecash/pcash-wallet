package cash.p.terminal.core

/** The last good answer of the server, persisted by the platform. */
interface FeatureFlagsStorage {
    var featureFlags: String?
    var featureFlagsUpdatedAt: Long
}
