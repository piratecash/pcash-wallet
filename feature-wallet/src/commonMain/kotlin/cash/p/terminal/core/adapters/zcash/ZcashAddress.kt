package cash.p.terminal.core.adapters.zcash

import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashNetwork
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind

/** Single source of truth for recognizing a foreign ZEC address; `null` means it is not one. */
fun zcashAddressKind(address: String): ZcashAddressKind? =
    ZcashSdk.addressKind(address, ZcashNetwork.MAIN)

fun isValidZcashAddress(address: String): Boolean = zcashAddressKind(address) != null

/** TEX counts: it is a transparent receiver that refuses shielded inputs (ZIP 320) and carries no memo. */
fun isTransparentZcashAddress(address: String): Boolean =
    zcashAddressKind(address).let { it == ZcashAddressKind.TRANSPARENT || it == ZcashAddressKind.TEX }
