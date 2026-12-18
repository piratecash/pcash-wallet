package cash.p.terminal.core.managers

import cash.p.terminal.premium.data.config.PremiumConfig
import cash.p.terminal.wallet.Account
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.erc20kit.decorations.ApproveEip20Decoration
import io.horizontalsystems.erc20kit.decorations.OutgoingEip20Decoration
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.decorations.TransactionDecoration
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.FullTransaction
import io.horizontalsystems.ethereumkit.models.Transaction
import io.reactivex.Single
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KitPremiumPendingTransactionsTest {

    companion object {
        init {
            EthereumKit.init()
        }

        private const val ACCOUNT_ID = "account-1"
        private const val OTHER_ACCOUNT_ID = "account-2"
        private const val SENDER_HEX = "0x00000000000000000000000000000000000000aa"
        private const val OTHER_HEX = "0x00000000000000000000000000000000000000bb"
        private const val ROUTER_HEX = "0x00000000000000000000000000000000000000cc"
        private val PIRATE_CONTRACT = Address(PremiumConfig.PIRATE_CONTRACT_ADDRESS)
        private val SENDER = Address(SENDER_HEX)
        private val OTHER = Address(OTHER_HEX)
        private val ROUTER = Address(ROUTER_HEX)
    }

    private val evmKit = mockk<EthereumKit>()
    private val kitWrapper = mockk<EvmKitWrapper> {
        every { evmKit } returns this@KitPremiumPendingTransactionsTest.evmKit
    }
    private val account = mockk<Account> {
        every { id } returns ACCOUNT_ID
    }
    private val kitManager = mockk<EvmKitManager> {
        every { currentAccount } returns account
        every { evmKitWrapper } returns kitWrapper
    }
    private val blockchainManager = mockk<EvmBlockchainManager> {
        every { getEvmKitManager(BlockchainType.BinanceSmartChain) } returns kitManager
    }
    private val subject = KitPremiumPendingTransactions(blockchainManager)

    @Test
    fun hasUnminedSpend_pendingEip20Approve_returnsFalse() = runTest {
        coEvery { evmKit.getPendingFullTransactions(emptyList()) } returns listOf(
            tx(from = SENDER, decoration = approveDecoration()),
        )

        assertFalse(subject.hasUnminedSpend(ACCOUNT_ID, SENDER_HEX))
    }

    @Test
    fun hasUnminedSpend_failedUnconfirmedTransaction_returnsFalse() = runTest {
        coEvery { evmKit.getPendingFullTransactions(emptyList()) } returns listOf(
            tx(from = SENDER, isFailed = true, decoration = outgoingPirateTransfer()),
        )

        assertFalse(subject.hasUnminedSpend(ACCOUNT_ID, SENDER_HEX))
    }

    @Test
    fun hasUnminedSpend_replacedPendingTransaction_returnsFalse() = runTest {
        coEvery { evmKit.getPendingFullTransactions(emptyList()) } returns listOf(
            tx(from = SENDER, replacedWith = ByteArray(32) { 9 }, decoration = outgoingPirateTransfer()),
        )

        assertFalse(subject.hasUnminedSpend(ACCOUNT_ID, SENDER_HEX))
    }

    @Test
    fun hasUnminedSpend_pendingOutgoingTokenTransferFromAddressIgnoreCase_returnsTrue() = runTest {
        coEvery { evmKit.getPendingFullTransactions(emptyList()) } returns listOf(
            tx(from = SENDER, decoration = outgoingPirateTransfer()),
        )

        assertTrue(subject.hasUnminedSpend(ACCOUNT_ID, SENDER_HEX.uppercase()))
    }

    @Test
    fun hasUnminedSpend_pendingTransactionFromDifferentAddress_returnsFalse() = runTest {
        coEvery { evmKit.getPendingFullTransactions(emptyList()) } returns listOf(
            tx(from = OTHER, decoration = outgoingPirateTransfer(to = ROUTER)),
        )

        assertFalse(subject.hasUnminedSpend(ACCOUNT_ID, SENDER_HEX))
    }

    @Test
    fun hasUnminedSpend_pendingTransactionFromSameSenderOnDifferentAccount_returnsFalse() = runTest {
        coEvery { evmKit.getPendingFullTransactions(emptyList()) } returns listOf(
            tx(from = SENDER, decoration = outgoingPirateTransfer(to = ROUTER)),
        )

        assertFalse(subject.hasUnminedSpend(OTHER_ACCOUNT_ID, SENDER_HEX))
    }

    @Test
    fun approveTxHashes_pendingAndConfirmedApprovesInRange_groupsHashesByNonce() = runTest {
        val pendingApprove = tx(from = SENDER, decoration = approveDecoration(), nonce = 5L, hashByte = 1)
        val extraPendingSameNonce = tx(from = SENDER, decoration = approveDecoration(), nonce = 5L, hashByte = 2)
        val confirmedApprove = tx(
            from = SENDER,
            decoration = approveDecoration(),
            nonce = 6L,
            blockNumber = 140_000_000L,
            hashByte = 3,
        )
        coEvery { evmKit.getPendingFullTransactions(emptyList()) } returns
            listOf(pendingApprove, extraPendingSameNonce)
        every { evmKit.getFullTransactionsAsync(emptyList(), limit = 20) } returns Single.just(listOf(confirmedApprove))

        val hashes = subject.approveTxHashes(ACCOUNT_ID, SENDER_HEX.uppercase(), 5L..6L)

        assertEquals(
            mapOf(
                5L to setOf(pendingApprove.transaction.hashString, extraPendingSameNonce.transaction.hashString),
                6L to setOf(confirmedApprove.transaction.hashString),
            ),
            hashes,
        )
    }

    @Test
    fun approveTxHashes_excludesNonApproveFailedReplacedNullNonceAndOutOfRange() = runTest {
        coEvery { evmKit.getPendingFullTransactions(emptyList()) } returns listOf(
            tx(from = SENDER, decoration = approveDecoration(), nonce = 5L, isFailed = true, hashByte = 1),
            tx(
                from = SENDER,
                decoration = approveDecoration(),
                nonce = 5L,
                replacedWith = ByteArray(32) { 9 },
                hashByte = 2,
            ),
            tx(from = SENDER, decoration = outgoingPirateTransfer(), nonce = 5L, hashByte = 3),
            tx(from = SENDER, decoration = approveDecoration(), nonce = null, hashByte = 4),
            tx(from = OTHER, decoration = approveDecoration(), nonce = 5L, hashByte = 5),
        )
        every { evmKit.getFullTransactionsAsync(emptyList(), limit = 20) } returns Single.just(
            listOf(tx(from = SENDER, decoration = approveDecoration(), nonce = 8L, blockNumber = 100L, hashByte = 6)),
        )

        val hashes = subject.approveTxHashes(ACCOUNT_ID, SENDER_HEX, 5L..6L)

        assertEquals(emptyMap(), hashes)
    }

    @Test
    fun approveTxHashes_emptyRange_returnsEmptyWithoutQueryingKit() = runTest {
        val hashes = subject.approveTxHashes(ACCOUNT_ID, SENDER_HEX, 5L until 5L)

        assertEquals(emptyMap(), hashes)
        coVerify(exactly = 0) { evmKit.getPendingFullTransactions(any()) }
    }

    private fun approveDecoration() = ApproveEip20Decoration(
        contractAddress = PIRATE_CONTRACT,
        spender = ROUTER,
        value = BigInteger.valueOf(400_00000000L),
    )

    private fun outgoingPirateTransfer(to: Address = OTHER) = OutgoingEip20Decoration(
        contractAddress = PIRATE_CONTRACT,
        to = to,
        value = BigInteger.valueOf(400_00000000L),
        sentToSelf = false,
        tokenInfo = null,
    )

    private fun tx(
        from: Address,
        decoration: TransactionDecoration,
        isFailed: Boolean = false,
        nonce: Long? = null,
        replacedWith: ByteArray? = null,
        blockNumber: Long? = null,
        hashByte: Byte = 1,
    ) = FullTransaction(
        transaction = Transaction(
            hash = ByteArray(32) { hashByte },
            timestamp = 1_700_000_000L,
            isFailed = isFailed,
            blockNumber = blockNumber,
            from = from,
            to = PIRATE_CONTRACT,
            nonce = nonce,
            replacedWith = replacedWith,
        ),
        decoration = decoration,
        extra = emptyMap(),
    )
}
