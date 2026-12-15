package cash.p.terminal.premium.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlin.time.Clock

/** A row with [daysLeft] 0 is the "trial used" marker. */
@Entity(tableName = "demo_premium_users")
internal data class DemoPremiumUser(
    @PrimaryKey
    val address: String,
    val lastCheckDate: Long,
    val daysLeft: Int
) {
    val isExpiredMarker: Boolean get() = daysLeft == 0

    companion object {
        fun expired(address: String) =
            DemoPremiumUser(address, lastCheckDate = Clock.System.now().toEpochMilliseconds(), daysLeft = 0)
    }
}
