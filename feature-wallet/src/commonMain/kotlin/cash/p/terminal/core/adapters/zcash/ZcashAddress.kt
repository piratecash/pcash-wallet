package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.core.tryOrNull
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SwapSettings_Error_InvalidAddress
import cash.p.terminal.resources.send_sms_same_wallet_error
import cash.p.terminal.resources.send_sms_transparent_address_not_allowed
import cash.p.terminal.resources.send_zcash_pq_not_supported
import cash.p.zcash.AddressReceivers
import cash.p.zcash.Addresses
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashNetwork
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import cash.p.zcash.addressReceivers
import cash.p.zcash.orchardOnlyAddress
import cash.p.zcash.saplingOnlyAddress
import org.jetbrains.compose.resources.StringResource

/** Single source of truth for recognizing a foreign ZEC address; `null` means it is not one. */
fun zcashAddressKind(address: String): ZcashAddressKind? {
    val trimmed = address.trim()
    if (trimmed.isEmpty()) return null
    return ZcashSdk.addressKind(trimmed, ZcashNetwork.MAIN)
}

fun isValidZcashAddress(address: String): Boolean =
    zcashAddressKind(address).let { it != null && it != ZcashAddressKind.POST_QUANTUM }

private val revision2UnifiedPrefixes = listOf("tu1", "tutest1", "zu1", "zutest1")

/** Revision-2 UAs (`tu1`/`tutest1`/`zu1`/`zutest1`): memo requires an active Unified receiver. */
fun revision2ZcashMemoAllowedOrNull(address: String): Boolean? {
    val lower = address.trim().lowercase()
    if (revision2UnifiedPrefixes.none(lower::startsWith)) return null
    return zcashAddressKind(address) == ZcashAddressKind.UNIFIED
}

/** TEX counts: it is a transparent receiver that refuses shielded inputs (ZIP 320) and carries no memo. */
fun isTransparentZcashAddress(address: String): Boolean =
    zcashAddressKind(address).let { it == ZcashAddressKind.TRANSPARENT || it == ZcashAddressKind.TEX }

fun zcashDuressRecipientErrorRes(
    trimmedAddress: String,
    ownAddresses: Addresses?,
): StringResource? {
    val kind = zcashAddressKind(trimmedAddress)
        ?: return Res.string.SwapSettings_Error_InvalidAddress
    return when {
        kind == ZcashAddressKind.POST_QUANTUM -> Res.string.send_zcash_pq_not_supported
        kind == ZcashAddressKind.TRANSPARENT || kind == ZcashAddressKind.TEX ->
            Res.string.send_sms_transparent_address_not_allowed

        ownAddresses?.isOwnRecipient(trimmedAddress) == true ->
            Res.string.send_sms_same_wallet_error

        else -> null
    }
}

fun zcashAddressReceivers(address: String): AddressReceivers? {
    val trimmed = address.trim()
    if (trimmed.isEmpty()) return null
    return tryOrNull { ZcashSdk.addressReceivers(trimmed, ZcashNetwork.MAIN) }
}

fun isSaplingOnlyZcashRecipient(address: String): Boolean {
    val trimmed = address.trim()
    return when (zcashAddressKind(trimmed)) {
        ZcashAddressKind.SAPLING -> true
        ZcashAddressKind.UNIFIED -> zcashAddressReceivers(trimmed)
            ?.let { it.hasSapling && !it.hasOrchard }
            ?: (tryOrNull { ZcashSdk.saplingOnlyAddress(trimmed, ZcashNetwork.MAIN) } != null &&
                tryOrNull { ZcashSdk.orchardOnlyAddress(trimmed, ZcashNetwork.MAIN) } == null)

        else -> false
    }
}
