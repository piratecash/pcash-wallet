package cash.p.terminal.entities

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import java.math.BigDecimal

/** Kept in the store of the destination [accountId]: it must outlive the source account. */
@Entity(indices = [Index("accountId"), Index("sourceAccountId")])
data class EmergencyTransfer(
    @PrimaryKey val id: String,
    val accountId: String,
    val sourceAccountId: String,
    val createdAt: Long,
    val feeLevel: String,
    val engineFinished: Boolean,
    val dismissedAt: Long?,
)

/**
 * [destinationTokenQueryId] is the destination wallet the address belongs to; it may differ from the source token.
 * [plannedAt] is the start of the last run that planned a send of the asset, null when that run skipped it.
 */
@Entity(primaryKeys = ["transferId", "tokenQueryId"])
data class EmergencyTransferAsset(
    val transferId: String,
    val tokenQueryId: String,
    val destinationAddress: String?,
    val sourceAddress: String?,
    val skipReason: String?,
    val destinationTokenQueryId: String? = null,
    val plannedAt: Long? = null,
)

/** One send of one asset; a retry adds the next [attempt] instead of overwriting. */
@Entity(indices = [Index(value = ["transferId", "tokenQueryId", "attempt"], unique = true)])
data class EmergencyTransferAttempt(
    @PrimaryKey val id: String,
    val transferId: String,
    val tokenQueryId: String,
    val attempt: Int,
    val txHashes: List<String>,
    val amount: BigDecimal?,
    val fee: BigDecimal?,
    val feeTokenQueryId: String?,
    val feeFiat: BigDecimal?,
    val state: String,
    val reason: String?,
    val startedAt: Long,
)

data class EmergencyTransferWithDetails(
    @Embedded val transfer: EmergencyTransfer,
    @Relation(parentColumn = "id", entityColumn = "transferId")
    val assets: List<EmergencyTransferAsset>,
    @Relation(parentColumn = "id", entityColumn = "transferId")
    val attempts: List<EmergencyTransferAttempt>,
)
