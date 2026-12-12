package cash.p.terminal.premium.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Which account an address state belongs to: a hidden account's address cannot be derived without its seed. */
@Entity(tableName = "premium_address_owner")
internal data class PremiumAddressOwner(
    @PrimaryKey
    val accountId: String,
    /** Lowercase. */
    val address: String,
)
