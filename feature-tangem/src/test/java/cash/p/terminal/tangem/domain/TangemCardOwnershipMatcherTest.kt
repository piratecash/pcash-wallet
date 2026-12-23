package cash.p.terminal.tangem.domain

import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.HardwarePublicKeyType
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.entities.TokenType
import com.tangem.common.card.Card
import com.tangem.common.card.CardWallet
import com.tangem.common.extensions.toHexString
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TangemCardOwnershipMatcherTest {

    private val primaryWalletKey = byteArrayOf(0x01, 0x0A, 0x0B)
    private val backupWalletKey = byteArrayOf(0x01, 0x0A, 0x0B)
    private val foreignWalletKey = byteArrayOf(0x09, 0x0F, 0x0E)
    private val enrollmentCardPublicKey = byteArrayOf(0xAA.toByte(), 0xBB.toByte())

    @Test
    fun matchesCanonical_primaryAndBackupCardsMatchStoredDefaultKeys() {
        val storedKeys = listOf(
            storedKey(
                id = 1,
                blockchainType = BlockchainType.Bitcoin,
                tokenType = TokenType.Derived(TokenType.Derivation.Bip84),
                publicKey = primaryWalletKey,
            ),
        )
        val primaryCard = mockCard(cardId = "CARD-1", walletKeys = listOf(primaryWalletKey))
        val backupCard = mockCard(cardId = "CARD-2", walletKeys = listOf(backupWalletKey))

        assertTrue(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = primaryCard,
                cardId = "CARD-1",
                cardPublicKeyHex = null,
                storedKeys = storedKeys,
            )
        )
        assertTrue(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = backupCard,
                cardId = "CARD-1",
                cardPublicKeyHex = null,
                storedKeys = storedKeys,
            )
        )
    }

    @Test
    fun matchesCanonical_foreignBip49RejectedWhenCanonicalBip84Exists() {
        val storedKeys = listOf(
            storedKey(
                id = 1,
                blockchainType = BlockchainType.Bitcoin,
                tokenType = TokenType.Derived(TokenType.Derivation.Bip84),
                publicKey = primaryWalletKey,
            ),
            storedKey(
                id = 2,
                blockchainType = BlockchainType.Bitcoin,
                tokenType = TokenType.Derived(TokenType.Derivation.Bip49),
                publicKey = foreignWalletKey,
            ),
        )
        val foreignCard = mockCard(cardId = "FOREIGN", walletKeys = listOf(foreignWalletKey))

        assertEquals(
            setOf(primaryWalletKey.toHexString().lowercase()),
            TangemCardOwnershipMatcher.canonicalStoredKeys(storedKeys),
        )
        assertFalse(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = foreignCard,
                cardId = "CARD-1",
                cardPublicKeyHex = null,
                storedKeys = storedKeys,
            )
        )
    }

    @Test
    fun matchesCanonical_noDefaultPairs_fallsBackToEarliestStoredRow() {
        val storedKeys = listOf(
            storedKey(
                id = 10,
                blockchainType = BlockchainType.Litecoin,
                tokenType = TokenType.Derived(TokenType.Derivation.Bip84),
                publicKey = primaryWalletKey,
            ),
            storedKey(
                id = 20,
                blockchainType = BlockchainType.Dash,
                tokenType = TokenType.Native,
                publicKey = foreignWalletKey,
            ),
        )
        val foreignCard = mockCard(cardId = "CARD-1", walletKeys = listOf(foreignWalletKey))
        val legitimateCard = mockCard(cardId = "CARD-2", walletKeys = listOf(primaryWalletKey))

        assertFalse(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = foreignCard,
                cardId = "CARD-1",
                cardPublicKeyHex = null,
                storedKeys = storedKeys,
            )
        )
        assertTrue(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = legitimateCard,
                cardId = "CARD-1",
                cardPublicKeyHex = null,
                storedKeys = storedKeys,
            )
        )
    }

    @Test
    fun matchesCanonical_emptyCardRejectedEvenOnZeroKeyAccount() {
        val emptyCard = mockCard(
            cardId = "CARD-1",
            cardPublicKey = enrollmentCardPublicKey,
            walletKeys = emptyList(),
        )

        assertFalse(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = emptyCard,
                cardId = "CARD-1",
                cardPublicKeyHex = enrollmentCardPublicKey.toHexString(),
                storedKeys = emptyList(),
            )
        )
    }

    @Test
    fun matchesCanonical_pinnedKeysTakePrecedenceWithZeroStoredKeys() {
        val pinned = setOf(primaryWalletKey.toHexString().uppercase())
        val backupCard = mockCard(cardId = "BACKUP-CARD", walletKeys = listOf(backupWalletKey))
        val reinitializedEnrollmentCard = mockCard(
            cardId = "CARD-1",
            cardPublicKey = enrollmentCardPublicKey,
            walletKeys = listOf(foreignWalletKey),
        )

        assertTrue(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = backupCard,
                cardId = "CARD-1",
                cardPublicKeyHex = enrollmentCardPublicKey.toHexString(),
                storedKeys = emptyList(),
                pinnedWalletKeys = pinned,
            )
        )
        assertFalse(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = reinitializedEnrollmentCard,
                cardId = "CARD-1",
                cardPublicKeyHex = enrollmentCardPublicKey.toHexString(),
                storedKeys = emptyList(),
                pinnedWalletKeys = pinned,
            )
        )
    }

    @Test
    fun matchesCanonical_zeroKeyFallbackMatchesCardIdOrCardPublicKey() {
        val matchingCardId = mockCard(
            cardId = "CARD-1",
            cardPublicKey = foreignWalletKey,
            walletKeys = listOf(primaryWalletKey),
        )
        val matchingCardPubKey = mockCard(
            cardId = "OTHER",
            cardPublicKey = enrollmentCardPublicKey,
            walletKeys = listOf(primaryWalletKey),
        )
        val mismatchCard = mockCard(
            cardId = "OTHER",
            cardPublicKey = foreignWalletKey,
            walletKeys = listOf(primaryWalletKey),
        )

        assertTrue(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = matchingCardId,
                cardId = "CARD-1",
                cardPublicKeyHex = enrollmentCardPublicKey.toHexString(),
                storedKeys = emptyList(),
            )
        )
        assertTrue(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = matchingCardPubKey,
                cardId = "CARD-1",
                cardPublicKeyHex = enrollmentCardPublicKey.toHexString().lowercase(),
                storedKeys = emptyList(),
            )
        )
        assertFalse(
            TangemCardOwnershipMatcher.matchesCanonical(
                card = mismatchCard,
                cardId = "CARD-1",
                cardPublicKeyHex = enrollmentCardPublicKey.toHexString(),
                storedKeys = emptyList(),
            )
        )
    }

    @Test
    fun matchesPinned_acceptsCaseInsensitiveMatchAndRejectsEmptyOrForeign() {
        val pinned = setOf(primaryWalletKey.toHexString().uppercase())

        assertTrue(
            TangemCardOwnershipMatcher.matchesPinned(mockCard("C2", walletKeys = listOf(backupWalletKey)), pinned)
        )
        assertFalse(
            TangemCardOwnershipMatcher.matchesPinned(mockCard("C3", walletKeys = listOf(foreignWalletKey)), pinned)
        )
        assertFalse(TangemCardOwnershipMatcher.matchesPinned(mockCard("C4", walletKeys = emptyList()), pinned))
        assertFalse(
            TangemCardOwnershipMatcher.matchesPinned(mockCard("C5", walletKeys = listOf(primaryWalletKey)), emptySet())
        )
    }

    private fun storedKey(
        id: Long,
        blockchainType: BlockchainType,
        tokenType: TokenType,
        publicKey: ByteArray,
    ) = HardwarePublicKey(
        id = id,
        accountId = "acc-1",
        blockchainType = blockchainType.uid,
        type = HardwarePublicKeyType.PUBLIC_KEY,
        tokenType = tokenType,
        key = SecretString("xpub"),
        derivationPath = "m/84'/0'/0'",
        publicKey = publicKey,
        derivedPublicKey = publicKey,
    )

    private fun mockCard(
        cardId: String,
        cardPublicKey: ByteArray = byteArrayOf(0x00),
        walletKeys: List<ByteArray>,
    ): Card {
        val cardWallets = walletKeys.map { keyBytes ->
            mockk<CardWallet> { every { publicKey } returns keyBytes }
        }
        return mockk {
            every { this@mockk.cardId } returns cardId
            every { this@mockk.cardPublicKey } returns cardPublicKey
            every { wallets } returns cardWallets
        }
    }
}
