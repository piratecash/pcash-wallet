package cash.p.terminal.premium.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Single row: chain facts read once and kept. */
@Entity(tableName = "premium_chain_meta")
internal data class PremiumChainMeta(
    val snapshotTimestamp: Long,
    @PrimaryKey
    val id: Int = SINGLE_ROW_ID,
) {
    companion object {
        const val SINGLE_ROW_ID = 0
    }
}
