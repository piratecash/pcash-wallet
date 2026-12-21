package cash.p.terminal.tangem.domain

import cash.p.terminal.wallet.entities.HardwarePublicKey
import com.tangem.common.card.Card
import com.tangem.common.extensions.toHexString

object TangemCardOwnershipMatcher {

    fun extractWalletPublicKeys(card: Card): Set<String> =
        card.wallets.map { it.publicKey.toHexString().lowercase() }.toSet()

    fun canonicalStoredKeys(storedKeys: List<HardwarePublicKey>): Set<String> {
        val defaultKeys = TangemConfig.getDefaultTokens.mapNotNull { query ->
            storedKeys
                .filter { it.blockchainType == query.blockchainType.uid && it.tokenType == query.tokenType }
                .minByOrNull { it.id }
                ?.publicKey
                ?.toHexString()
                ?.lowercase()
        }.toSet()
        if (defaultKeys.isNotEmpty()) return defaultKeys

        val minId = storedKeys.minOfOrNull { it.id } ?: return emptySet()
        return storedKeys
            .filter { it.id == minId }
            .map { it.publicKey.toHexString().lowercase() }
            .toSet()
    }

    fun matchesCanonical(
        card: Card,
        cardId: String,
        cardPublicKeyHex: String?,
        storedKeys: List<HardwarePublicKey>,
        pinnedWalletKeys: Set<String> = emptySet(),
    ): Boolean {
        val scanned = extractWalletPublicKeys(card)
        if (scanned.isEmpty()) return false

        if (pinnedWalletKeys.isNotEmpty()) {
            return matchesScanned(scanned, pinnedWalletKeys)
        }

        val canonical = canonicalStoredKeys(storedKeys)
        if (canonical.isNotEmpty()) {
            return matchesScanned(scanned, canonical)
        }

        return card.cardId == cardId ||
            (!cardPublicKeyHex.isNullOrEmpty() &&
                card.cardPublicKey.toHexString().equals(cardPublicKeyHex, ignoreCase = true))
    }

    fun matchesPinned(card: Card, pinnedWalletKeys: Set<String>): Boolean {
        val scanned = extractWalletPublicKeys(card)
        return scanned.isNotEmpty() && pinnedWalletKeys.isNotEmpty() && matchesScanned(scanned, pinnedWalletKeys)
    }

    private fun matchesScanned(scanned: Set<String>, expected: Set<String>): Boolean =
        expected.any { it.lowercase() in scanned }
}
