package cash.p.terminal.modules.transactions

import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.core.utils.SwapTransactionMatcher
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.monero.MoneroTransactionRecord
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.multiswap.providers.AndroidUnstoppableProviderTitles
import cash.p.terminal.modules.transactionInfo.noSpeedUp
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.testCoinAmountFormatter
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.helpers.DateHelper
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class TransactionViewItemFactoryMoneroTest {

    private val moneroToken = token(BlockchainType.Monero)
    private val source = TransactionSource(moneroToken.blockchain, mockk(relaxed = true), null)
    private lateinit var factory: TransactionViewItemFactory

    @Before
    fun setUp() {
        mockkObject(DateHelper)
        mockkObject(Translator)
        every { DateHelper.getOnlyTime(any()) } returns "12:00"
        every { DateHelper.shortDate(any(), any(), any()) } returns "Apr 6"
        every { Translator.getString(any(), *anyVararg()) } answers {
            val formatArgs = args.drop(1).flatMap { (it as? Array<*>)?.toList() ?: listOf(it) }
            (listOf(firstArg<StringResource>().key) + formatArgs).joinToString("|")
        }
        factory = TransactionViewItemFactory(
            addressMetadataManager = mockk(relaxed = true),
            balanceHiddenManager = mockk<BalanceHiddenManager>(relaxed = true) {
                every { balanceHidden } returns false
            },
            swapProviderRecordResolver = SwapProviderRecordResolver(
                mockk<SwapProviderTransactionsStorage>(relaxed = true),
                mockk<SwapTransactionMatcher> { every { findMatchingSwap(any()) } returns null },
            ),
            coinAmountFormatter = testCoinAmountFormatter(mockk<IAppNumberFormatter>(relaxed = true)),
            marketKit = mockk(relaxed = true),
            localStorage = mockk<TransactionSettingsStorage> {
                every { addressPoisoningViewMode } returns AddressPoisoningViewMode.COMPACT
                every { smartMiddleEnabled } returns true
            },
            poisonAddressManager = mockk<PoisonAddressManager> {
                coEvery { getPoisonStatus(any<TransactionRecord>()) } returns PoisonStatus.BLOCKCHAIN
            },
            unstoppableProviderTitles = AndroidUnstoppableProviderTitles(),
            speedUpAvailability = noSpeedUp(),
        )
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun convert_incomingWithThreeConfirmations_showsProgressLine() = runTest {
        val item = convert(monero(TransactionRecordType.MONERO_INCOMING, stored = 3))

        assertEquals(PROGRESS_KEY + "|3|10", item.statusValue?.value)
        assertEquals(ColorName.Brand, item.statusValue?.color)
    }

    @Test
    fun convert_incomingWithTenConfirmations_hasNoStatusLine() = runTest {
        assertNull(convert(monero(TransactionRecordType.MONERO_INCOMING, stored = 10)).statusValue)
    }

    @Test
    fun convert_outgoingWithTwoConfirmations_showsProgressLine() = runTest {
        val item = convert(monero(TransactionRecordType.MONERO_OUTGOING, stored = 2))

        assertEquals(PROGRESS_KEY + "|2|10", item.statusValue?.value)
    }

    @Test
    fun convert_chainHeightGrows_changesConfirmationCount() = runTest {
        val record = monero(TransactionRecordType.MONERO_INCOMING, stored = 3)

        assertEquals(PROGRESS_KEY + "|3|10", convert(record, chainHeight = 1_000).statusValue?.value)
        assertEquals(PROGRESS_KEY + "|6|10", convert(record, chainHeight = 1_006).statusValue?.value)
    }

    @Test
    fun convert_moneroSwapProviderRow_showsProgressLine() = runTest {
        val record = monero(TransactionRecordType.MONERO_INCOMING, stored = 4)

        val item = factory.convertToViewItemCached(
            TransactionItem(record, null, LastBlockInfo(1_000)),
            matchedSwap = providerSwap(),
        )

        assertEquals(PROGRESS_KEY + "|4|10", item.statusValue?.value)
    }

    @Test
    fun convert_broadcastMoneroPending_showsZeroOfTen() = runTest {
        assertEquals(PROGRESS_KEY + "|0|10", convert(pending(BlockchainType.Monero, hash = "hash")).statusValue?.value)
    }

    @Test
    fun convert_offlineSignedMoneroPending_hasNoStatusLine() = runTest {
        val item = factory.convertToViewItemCached(
            TransactionItem(
                record = pending(BlockchainType.Monero, hash = "hash"),
                currencyValue = null,
                lastBlockInfo = null,
                offlineStatus = ColoredValue("offline", ColorName.Warning),
            )
        )

        assertNull(item.statusValue)
    }

    @Test
    fun convert_moneroPendingDraftWithoutHash_hasNoStatusLine() = runTest {
        assertNull(convert(pending(BlockchainType.Monero, hash = "")).statusValue)
    }

    @Test
    fun convert_nonMoneroPending_hasNoStatusLine() = runTest {
        assertNull(convert(pending(BlockchainType.Bitcoin, hash = "hash")).statusValue)
    }

    @Test
    fun convert_failedMonero_hasNoStatusLine() = runTest {
        assertNull(convert(monero(TransactionRecordType.MONERO_OUTGOING, stored = 0, failed = true)).statusValue)
    }

    private suspend fun convert(record: TransactionRecord, chainHeight: Int? = 1_000): TransactionViewItem =
        factory.convertToViewItemCached(TransactionItem(record, null, chainHeight?.let { LastBlockInfo(it) })).also {
            assertNotNull(it)
        }

    private fun providerSwap() = SwapProviderTransaction(
        date = 1000L,
        outgoingRecordUid = "other-uid",
        transactionId = "swap-1",
        status = "finished",
        provider = SwapProvider.CHANGENOW,
        coinUidIn = "bitcoin",
        blockchainTypeIn = "bitcoin",
        amountIn = BigDecimal("0.1"),
        addressIn = "addr-in",
        coinUidOut = "monero",
        blockchainTypeOut = "monero",
        amountOut = BigDecimal("1.5"),
        addressOut = "addr-out",
        accountId = "account-1",
    )

    private fun token(type: BlockchainType) =
        Token(Coin(type.uid, type.uid, type.uid), Blockchain(type, type.uid, null), TokenType.Native, 8)

    private fun monero(type: TransactionRecordType, stored: Long, failed: Boolean = false) =
        MoneroTransactionRecord(
            uid = "xmr-$type",
            transactionHash = "xmrhash",
            blockHeight = 1_000,
            confirmationsThreshold = 10,
            timestamp = 1_700_000_000L,
            failed = failed,
            source = source,
            transactionRecordType = type,
            token = moneroToken,
            amount = BigDecimal.ONE,
            fee = TransactionValue.CoinValue(moneroToken, BigDecimal("0.0001")),
            subaddressLabel = null,
            isPending = false,
            confirmations = stored,
        )

    private fun pending(type: BlockchainType, hash: String): PendingTransactionRecord {
        val token = token(type)
        return PendingTransactionRecord(
            uid = "pending-$type",
            transactionHash = hash,
            timestamp = 1_700_000_000L,
            source = TransactionSource(token.blockchain, mockk(relaxed = true), null),
            token = token,
            amount = BigDecimal.ONE,
            toAddress = "to",
            fromAddress = "from",
            expiresAt = Long.MAX_VALUE,
            memo = null,
        )
    }

    private companion object {
        const val PROGRESS_KEY = "monero_awaiting_confirmations_progress"
    }
}
