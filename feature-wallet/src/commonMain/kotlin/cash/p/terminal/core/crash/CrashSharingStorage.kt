package cash.p.terminal.core.crash

interface CrashSharingStorage {
    /** `null` until the user has answered. */
    val sharingChoice: Boolean?

    /** What no answer means in this build. */
    val sharedByDefault: Boolean

    /** Random number that lets the server count affected installations; created on first use, erased with the settings. */
    val installationId: String

    val isSharing: Boolean
        get() = sharingChoice ?: sharedByDefault

    /** Throws when it could not be stored. */
    fun saveChoice(enabled: Boolean)
}
