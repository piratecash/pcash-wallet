package cash.p.terminal.wallet

import kotlin.test.Test
import kotlin.test.assertEquals

class AccountTest {

    @Test
    fun hardwareCard_detailedDescription_isTangem() {
        val type = AccountType.HardwareCard(
            cardId = "card-id",
            backupCardsCount = 1,
            walletPublicKey = "pub-key",
            signedHashes = 0,
        )

        assertEquals("Tangem", type.detailedDescription)
    }
}
