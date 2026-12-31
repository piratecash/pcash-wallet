package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.zcash.Addresses
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashNetwork
import cash.p.zcash.ZcashSdk
import cash.p.zcash.deriveAddresses
import cash.p.zcash.deriveAddressesFromKey
import cash.p.zcash.orchardOnlyAddress
import cash.p.zcash.saplingOnlyAddress

/**
 * Single source of truth for which ZEC receiver an address spec maps to; `null` spec means Native.
 * A Ledger can show only its Orchard-only unified address, so its account hands out that one.
 */
fun AddressSpecType?.selectZcashReceiver(addresses: Addresses, accountType: AccountType): String? = when (this) {
    AddressSpecType.Shielded, null -> addresses.sapling
    AddressSpecType.Transparent -> addresses.transparent
    AddressSpecType.Unified -> if (accountType is AccountType.LedgerDevice) addresses.orchard else addresses.unified
    AddressSpecType.PostQuantum -> addresses.postQuantum
}

/** Whether [address] delivers into any receiver belonging to this account (used for Duress self-send blocking). */
fun Addresses.isOwnRecipient(address: String): Boolean {
    val trimmed = address.trim()
    if (trimmed.isEmpty()) return false
    if (matchesDirectAddress(trimmed)) return true
    if (zcashAddressKind(trimmed) != ZcashAddressKind.UNIFIED) return false
    return matchesCanonicalReceiver(trimmed)
}

private fun Addresses.matchesDirectAddress(trimmed: String): Boolean =
    listOfNotNull(unified, sapling, orchard).any { it.equals(trimmed, ignoreCase = true) } ||
        transparent == trimmed

private fun Addresses.matchesCanonicalReceiver(trimmed: String): Boolean {
    val matchesSapling = sapling != null &&
        ZcashSdk.saplingOnlyAddress(trimmed, ZcashNetwork.MAIN)
            ?.equals(sapling, ignoreCase = true) == true
    return matchesOrchardReceiver(trimmed) || matchesSapling
}

/** Whether the unified [address] pays this account's Orchard receiver, whatever else it carries. */
internal fun Addresses.matchesOrchardReceiver(address: String): Boolean =
    orchard != null &&
        ZcashSdk.orchardOnlyAddress(address, ZcashNetwork.MAIN)
            ?.equals(orchard, ignoreCase = true) == true

/**
 * Every address of an account without opening its database, so a receive address is available
 * before — and regardless of — the wallet session.
 */
class ZcashAddressDeriver {

    suspend fun addresses(key: ZcashKey): Addresses = when (key) {
        is ZcashKey.Phrase -> ZcashSdk.deriveAddresses(
            phrase = key.words.joinToString(" "),
            network = ZcashNetwork.MAIN,
            passphrase = key.passphrase,
        )

        is ZcashKey.Standalone -> ZcashSdk.deriveAddressesFromKey(key.key, ZcashNetwork.MAIN)
    }
}
