package cash.p.terminal.core.adapters

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.entities.TransactionMemo
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TonWalletVersion
import cash.p.terminal.wallet.meta
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.Address
import io.horizontalsystems.tonkit.core.TonKit
import io.horizontalsystems.tonkit.models.AccountAddress
import io.horizontalsystems.tonkit.models.Action
import io.horizontalsystems.tonkit.models.EncryptedComment
import io.horizontalsystems.tonkit.models.Event
import io.horizontalsystems.tonkit.models.Jetton
import io.horizontalsystems.tonkit.models.JettonTransfer
import io.horizontalsystems.tonkit.models.JettonVerificationType
import io.horizontalsystems.tonkit.models.NftTransfer
import io.horizontalsystems.tonkit.models.TonTransfer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertIs

class TonTransactionConverterMemoTest {

    private val ownAddress = Address.parse("0:1111111111111111111111111111111111111111111111111111111111111111")
    private val otherAddress = Address.parse("0:2222222222222222222222222222222222222222222222222222222222222222")
    private val own = AccountAddress(ownAddress, name = null, isScam = false, isWallet = true)
    private val other = AccountAddress(otherAddress, name = null, isScam = false, isWallet = true)
    private val cipher = EncryptedComment("simple", "00ff")

    @Test
    fun createTransactionRecord_incomingEncryptedComment_decryptsWithSenderAddress() {
        val kit = tonKitMock(ownAddress, canDecrypt = true)
        every { kit.decryptComment(cipher, otherAddress) } returns "secret"

        val type = kit.actionType(tonTransfer(from = other, to = own))

        assertEquals(TransactionMemo.Decrypted("secret"), assertIs<TonTransactionRecord.Action.Type.Receive>(type).memo)
    }

    @Test
    fun createTransactionRecord_outgoingEncryptedComment_decryptsWithOwnAddress() {
        val kit = tonKitMock(ownAddress, canDecrypt = true)
        every { kit.decryptComment(cipher, ownAddress) } returns "secret"

        val type = kit.actionType(tonTransfer(from = own, to = other))

        assertEquals(TransactionMemo.Decrypted("secret"), assertIs<TonTransactionRecord.Action.Type.Send>(type).memo)
    }

    @Test
    fun createTransactionRecord_incomingEncryptedJettonComment_decryptsWithSenderAddress() {
        val kit = tonKitMock(ownAddress, canDecrypt = true)
        every { kit.decryptComment(cipher, otherAddress) } returns "secret"
        val jetton = Jetton(otherAddress, "Tether", "USDT", 6, null, JettonVerificationType.NONE)
        val transfer = JettonTransfer(other, own, otherAddress, ownAddress, BigInteger.TEN, null, jetton, cipher)

        val type = kit.actionType(action(Action.Type.JettonTransfer, jettonTransfer = transfer))

        assertEquals(TransactionMemo.Decrypted("secret"), assertIs<TonTransactionRecord.Action.Type.Receive>(type).memo)
    }

    @Test
    fun createTransactionRecord_outgoingEncryptedNftComment_decryptsWithOwnAddress() {
        val kit = tonKitMock(ownAddress, canDecrypt = true)
        every { kit.decryptComment(cipher, ownAddress) } returns "secret"
        val transfer = NftTransfer(otherAddress, own, other, comment = null, encryptedComment = cipher)

        val type = kit.actionType(action(Action.Type.NftTransfer, nftTransfer = transfer))

        assertEquals(TransactionMemo.Decrypted("secret"), assertIs<TonTransactionRecord.Action.Type.Send>(type).memo)
    }

    @Test
    fun createTransactionRecord_encryptedCommentFailsToDecrypt_marksUndecryptable() {
        val kit = tonKitMock(ownAddress, canDecrypt = true)
        every { kit.decryptComment(any(), any()) } throws IllegalArgumentException("Hash mismatch")

        val type = kit.actionType(tonTransfer(from = other, to = own))

        assertEquals(TransactionMemo.Undecryptable, assertIs<TonTransactionRecord.Action.Type.Receive>(type).memo)
    }

    @Test
    fun createTransactionRecord_encryptedCommentWithoutKey_marksEncryptedWithoutDecrypting() {
        val kit = tonKitMock(ownAddress, canDecrypt = false)

        val type = kit.actionType(tonTransfer(from = other, to = own))

        assertEquals(TransactionMemo.Encrypted, assertIs<TonTransactionRecord.Action.Type.Receive>(type).memo)
        verify(exactly = 0) { kit.decryptComment(any(), any()) }
    }

    @Test
    fun createTransactionRecord_plainComment_keepsPlainWithoutDecrypting() {
        val kit = tonKitMock(ownAddress, canDecrypt = true)

        val type = kit.actionType(tonTransfer(from = other, to = own, comment = "hello"))

        assertEquals(TransactionMemo.Plain("hello"), assertIs<TonTransactionRecord.Action.Type.Receive>(type).memo)
        verify(exactly = 0) { kit.decryptComment(any(), any()) }
    }

    private fun TonKit.actionType(action: Action): TonTransactionRecord.Action.Type {
        val account = mockk<Account>(relaxed = true)
        val event = Event("event", 1L, 1_715_000_000L, false, false, 0L, listOf(action))
        return tonTransactionConverter(this, account).createTransactionRecord(event).actions.single().type
    }

    private fun tonTransfer(from: AccountAddress, to: AccountAddress, comment: String? = null) = action(
        Action.Type.TonTransfer,
        tonTransfer = TonTransfer(from, to, BigInteger.ONE, comment, cipher),
    )

    private fun action(
        type: Action.Type,
        tonTransfer: TonTransfer? = null,
        jettonTransfer: JettonTransfer? = null,
        nftTransfer: NftTransfer? = null,
    ) = Action(
        type, Action.Status.OK, tonTransfer, jettonTransfer, null, null, null, null, null,
        nftTransfer = nftTransfer,
    )
}

internal fun tonKitMock(address: Address, canDecrypt: Boolean = false): TonKit = mockk(relaxed = true) {
    every { receiveAddress } returns address
    every { canUseEncryptedComments } returns canDecrypt
}

internal fun tonTransactionConverter(
    tonKit: TonKit,
    account: Account,
    tokenType: TokenType = TokenType.Native,
    version: TonWalletVersion = TonWalletVersion.V4R2,
    coinManager: ICoinManager = mockk(relaxed = true),
): TonTransactionConverter {
    val token = Token(
        coin = Coin(uid = "toncoin", name = "Toncoin", code = "TON"),
        blockchain = Blockchain(BlockchainType.Ton, "The Open Network", null),
        type = tokenType,
        decimals = 9,
    )
    return TonTransactionConverter(
        tonKit = tonKit,
        coinManager = coinManager,
        source = TransactionSource(token.blockchain, account, tokenType.meta),
        baseToken = token,
        walletVersion = version,
    )
}
