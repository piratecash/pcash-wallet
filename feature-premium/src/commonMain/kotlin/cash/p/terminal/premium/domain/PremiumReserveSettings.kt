package cash.p.terminal.premium.domain

/** The two switches of the Premium reserve, per user level; both are on by default. */
interface PremiumReserveSettings {
    /** "Max" and "100%" leave the Premium reserve on the balance. */
    var reserveEnabled: Boolean

    /** A send or swap that loses Premium asks first. */
    var warnEnabled: Boolean
}
