package cash.p.terminal.modules.transactions

import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.beam.BeamTransactionDirection
import cash.p.beam.BeamTransactionStatus
import cash.p.terminal.core.adapters.BaseEvmAdapter
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.AddressMetadataManager
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.core.utils.IncomingTransaction
import cash.p.terminal.core.utils.SwapTransactionMatcher
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.TransferEvent
import cash.p.terminal.entities.transactionrecords.monero.MoneroTransactionRecord
import cash.p.terminal.entities.transactionrecords.solana.SolanaTransactionRecord
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.transactionInfo.noSpeedUp
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.wallet.TestBitcoinUnitProvider
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.core.Translator
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.strings.helpers.shorten
import cash.p.terminal.wallet.Account
import cash.p.terminal.modules.multiswap.providers.AndroidUnstoppableProviderTitles
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import com.m2049r.xmrwallet.model.TransactionInfo
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.helpers.DateHelper
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.models.AccountDelegation
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.Transaction
import io.horizontalsystems.solanakit.models.Transaction as SolanaKitTransaction
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Transactions_From
import cash.p.terminal.resources.Transactions_Multiple
import cash.p.terminal.resources.Transactions_Receive
import cash.p.terminal.resources.Transactions_Send
import cash.p.terminal.resources.Transactions_To
import cash.p.terminal.resources.ic_migrate_24
import cash.p.terminal.resources.transaction_swap_status_confirming
import cash.p.terminal.resources.transactions_account_delegated_to
import cash.p.terminal.resources.transactions_account_delegation
import cash.p.terminal.resources.transactions_account_delegation_revoke
import cash.p.terminal.resources.transactions_account_delegation_warning_short
import cash.p.terminal.resources.transactions_migrate_to_ironwood
import cash.p.terminal.resources.transactions_to_self

class TransactionViewItemFactoryCacheTest {

    private companion object {
        init {
            // CryptoUtils.sha3 needs ETH-KECCAK-256 from BouncyCastle, registered at runtime
            // by EthereumKit; delegation records compute Address.eip55 via it.
            EthereumKit.init()
        }

        const val PENDING_UID = "4392cdda-870d-46d7-8cc8-c06ac0be4bd3"
        const val TX_HASH = "0e850ae3cb3963672d2880a4940172732ccab477f0ea3fc93a8914e912c670ad"
        const val PENDING_TIMESTAMP = 1_779_766_789L
        const val BRIDGE_ADDRESS = "0x579fedB9253ccA1b3114d5e2fA44F8158d61e436"
        const val RECIPIENT_ADDRESS = "t1Js8mMvZzCY2gUpTpKcNetJrMihqaPbSXF"
        const val MIGRATION_SUBTITLE = "To Ironwood pool"
        const val TO_SELF_SUBTITLE = "to self"

        val ZEC_AMOUNT: BigDecimal = BigDecimal("0.01285429")
        val DELEGATE_ADDRESS = Address("0x64fc23203fcc4bcf09fc4b30669131333ba7936b")
        val ZERO_ADDRESS = Address("0x" + "0".repeat(40))
    }

    private val addressLabelManager = mockk<AddressLabelManager>()
    private val contactsRepository = mockk<ContactsRepository>()
    private val balanceHiddenManager = mockk<BalanceHiddenManager>()
    private val swapProviderTransactionsStorage = mockk<SwapProviderTransactionsStorage>(relaxed = true)
    private val swapTransactionMatcher = mockk<SwapTransactionMatcher>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val localStorage = mockk<TransactionSettingsStorage>()
    private val poisonAddressManager = mockk<PoisonAddressManager>()
    private val appNumberFormatter = mockk<IAppNumberFormatter>()
    private val bitcoinUnitProvider = TestBitcoinUnitProvider()

    private val speedUpAvailability = noSpeedUp()
    private lateinit var factory: TransactionViewItemFactory

    @Before
    fun setUp() {
        mockkObject(DateHelper)
        mockkObject(Translator)

        every { DateHelper.getOnlyTime(any()) } returns "12:00"
        every { DateHelper.shortDate(any(), any(), any()) } returns "Apr 6"
        every { appNumberFormatter.formatCoinShort(any(), any(), any()) } answers {
            val value = firstArg<BigDecimal>().stripTrailingZeros().toPlainString()
            val code = secondArg<String?>().orEmpty()
            "$code:$value"
        }
        every { appNumberFormatter.formatFiatShort(any(), any(), any()) } returns "$0"

        every { addressLabelManager.label(any(), any()) } returns null
        every { contactsRepository.getContactsFiltered(any(), addressQuery = any()) } returns emptyList()
        every { balanceHiddenManager.balanceHidden } returns false
        every { balanceHiddenManager.isTransactionInfoHidden(any()) } returns false
        every { balanceHiddenManager.isTransactionInfoHiddenForWallet(any(), any()) } returns false
        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.COMPACT
        every { localStorage.smartMiddleEnabled } returns true
        every { localStorage.smartMiddleEnabledFlow } returns MutableStateFlow(true)
        every { swapTransactionMatcher.findMatchingSwap(any()) } returns null
        coEvery { poisonAddressManager.getPoisonStatus(any<TransactionRecord>()) } returns PoisonStatus.BLOCKCHAIN

        factory = TransactionViewItemFactory(
            addressMetadataManager = AddressMetadataManager(
                contactsRepository = contactsRepository,
                addressLabelManager = addressLabelManager,
            ),
            balanceHiddenManager = balanceHiddenManager,
            swapProviderRecordResolver = SwapProviderRecordResolver(
                swapProviderTransactionsStorage,
                swapTransactionMatcher,
            ),
            coinAmountFormatter = CoinAmountFormatter(appNumberFormatter, bitcoinUnitProvider),
            marketKit = marketKit,
            localStorage = localStorage,
            poisonAddressManager = poisonAddressManager,
            unstoppableProviderTitles = AndroidUnstoppableProviderTitles(),
            speedUpAvailability = speedUpAvailability,
        )
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun convertToViewItemCached_updatedListData_rebuildsCachedItem() = runTest {
        val initialRecord = createUnknownSwapRecord(
            uid = "swap-uid",
            valueOut = null,
        )
        val updatedRecord = createUnknownSwapRecord(
            uid = "swap-uid",
            valueOut = TransactionValue.TokenValue(
                tokenName = "USDT",
                tokenCode = "USDT",
                tokenDecimals = 6,
                value = BigDecimal("42"),
            ),
        )

        val initialItem = TransactionItem(
            record = initialRecord,
            currencyValue = null,
            lastBlockInfo = null,
        )
        val updatedItem = initialItem.withUpdatedListData(
            record = updatedRecord,
        )

        val initialViewItem = factory.convertToViewItemCached(initialItem)
        val updatedViewItem = factory.convertToViewItemCached(updatedItem)

        assertNotEquals(initialItem.cacheVersion, updatedItem.cacheVersion)
        assertNull(initialViewItem.primaryValue)
        assertEquals("+USDT:42", updatedViewItem.primaryValue?.value)
    }

    @Test
    fun convertToViewItemCached_detailsOnlyCopy_reusesCachedItem() = runTest {
        val record = createUnknownSwapRecord(
            uid = "swap-uid",
            valueOut = null,
        )
        val initialItem = TransactionItem(
            record = record,
            currencyValue = null,
            lastBlockInfo = null,
        )
        val detailsItem = initialItem.copy(
            changeNowTransactionId = "tx-id",
        )

        val initialViewItem = factory.convertToViewItemCached(initialItem)
        val detailsViewItem = factory.convertToViewItemCached(detailsItem)

        assertEquals(initialItem.cacheVersion, detailsItem.cacheVersion)
        assertSame(initialViewItem, detailsViewItem)
    }

    @Test
    fun convertToViewItemCached_unitChanges_bitcoinRowIsRebuiltInFullSats() = runTest {
        stubNoSwapMatch()
        stubFullFormatter()
        val item = createTransactionItem(createCoinRecord(BlockchainType.Bitcoin))

        assertEquals("-BTC:0.00384304", factory.convertToViewItemCached(item).primaryValue?.value)
        bitcoinUnitProvider.bitcoinUnitFlow.value = BitcoinUnit.Sats

        assertEquals("-384304 sats", factory.convertToViewItemCached(item).primaryValue?.value)
    }

    @Test
    fun convertToViewItemCached_newBlockConfirmsRecord_dropsSpeedUp() = runTest {
        stubNoSwapMatch()
        stubFullFormatter()
        val wallet = mockk<Wallet>()
        val item = createTransactionItem(createCoinRecord(BlockchainType.Bitcoin))
        every { speedUpAvailability.walletFor(item.record, null) } returns wallet

        assertSame(wallet, factory.convertToViewItemCached(item).speedUpWallet)
        assertNull(
            factory.convertToViewItemCached(item.withUpdatedListData(lastBlockInfo = LastBlockInfo(100))).speedUpWallet
        )
    }

    @Test
    fun convertToViewItemCached_satsAndThorchainBitcoin_rowStaysShortInBtc() = runTest {
        stubNoSwapMatch()
        bitcoinUnitProvider.bitcoinUnitFlow.value = BitcoinUnit.Sats
        val item = createTransactionItem(createCoinRecord(BlockchainType.Thorchain))

        assertEquals("-BTC:0.00384304", factory.convertToViewItemCached(item).primaryValue?.value)
    }

    @Test
    fun convertToViewItemCached_satsAndStoredSwap_unitFollowsStoredBlockchain() = runTest {
        stubFullFormatter()
        bitcoinUnitProvider.bitcoinUnitFlow.value = BitcoinUnit.Sats
        every { marketKit.coin("bitcoin") } returns Coin("bitcoin", "Bitcoin", "BTC")

        assertEquals("+ 1000000 sats", swapRowAmountOut(BlockchainType.Bitcoin))
        assertEquals("+ BTC:0.01", swapRowAmountOut(BlockchainType.Thorchain))
    }

    private suspend fun swapRowAmountOut(blockchainTypeOut: BlockchainType): String? {
        val swap = createSwapProviderTransaction(PENDING_UID)
            .copy(coinUidOut = "bitcoin", blockchainTypeOut = blockchainTypeOut.uid)
        val item = createTransactionItem(createPendingRecord(TX_HASH))
        return factory.convertToViewItemCached(item, matchedSwap = swap).secondaryValue?.value
    }

    private fun stubFullFormatter() {
        every { appNumberFormatter.formatCoinFull(any(), any(), any()) } answers {
            "${firstArg<BigDecimal>().stripTrailingZeros().toPlainString()} ${secondArg<String?>()}"
        }
    }

    private fun createCoinRecord(blockchainType: BlockchainType): PendingTransactionRecord {
        val blockchain = Blockchain(blockchainType, blockchainType.uid, null)
        return PendingTransactionRecord(
            uid = PENDING_UID,
            transactionHash = TX_HASH,
            timestamp = PENDING_TIMESTAMP,
            source = TransactionSource(blockchain, mockk<Account>(relaxed = true), null),
            token = Token(Coin("bitcoin", "Bitcoin", "BTC"), blockchain, TokenType.Native, 8),
            amount = BigDecimal("0.00384304"),
            toAddress = RECIPIENT_ADDRESS,
            fromAddress = "from-address",
            expiresAt = Long.MAX_VALUE,
            memo = null,
        )
    }

    @Test
    fun convertToViewItemCached_evmSwap_marksAsSwap() = runTest {
        val record = createUnknownSwapRecord(
            uid = "pancake-swap-uid",
            valueOut = null,
            transactionRecordType = TransactionRecordType.EVM_SWAP,
        )

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertTrue(viewItem.isSwap)
    }

    @Test
    fun convertToViewItemCached_finishedProviderWithUnconfirmedMoneroIncoming_preservesOnChainProgress() = runTest {
        val record = createMoneroIncomingRecord(
            confirmations = 7,
            confirmationsThreshold = TransactionInfo.CONFIRMATION,
        )
        val swap = createSwapProviderTransaction(outgoingRecordUid = null).copy(
            status = "finished",
            provider = SwapProvider.EXOLIX,
            coinUidOut = "monero",
            blockchainTypeOut = BlockchainType.Monero.uid,
            amountOut = BigDecimal("0.01226"),
        )

        val viewItem = factory.convertToViewItemCached(
            transactionItem = createTransactionItem(record),
            matchedSwap = swap,
        )

        assertEquals(
            Translator.getString(Res.string.transaction_swap_status_confirming),
            viewItem.title,
        )
        assertEquals(
            7f / TransactionInfo.CONFIRMATION,
            viewItem.progress ?: 0f,
            0.0001f,
        )
    }

    @Test
    fun convertToViewItemCached_finishedProviderWithUnconfirmedEvmIncoming_usesEvmConfirmationThreshold() = runTest {
        val record = createEvmTransferRecord(
            address = BRIDGE_ADDRESS,
            transactionRecordType = TransactionRecordType.EVM_INCOMING,
            blockNumber = 100L,
        )
        val swap = createSwapProviderTransaction(outgoingRecordUid = null).copy(
            status = "finished",
            provider = SwapProvider.EXOLIX,
            coinUidOut = "cosanta",
            blockchainTypeOut = BlockchainType.BinanceSmartChain.uid,
            amountOut = BigDecimal.ONE,
        )

        val viewItem = factory.convertToViewItemCached(
            transactionItem = createTransactionItem(
                record = record,
                lastBlockInfo = LastBlockInfo(height = 106),
            ),
            matchedSwap = swap,
        )

        assertEquals(
            7f / BaseEvmAdapter.confirmationsThreshold,
            viewItem.progress ?: 0f,
            0.0001f,
        )
    }

    @Test
    fun convertToViewItemCached_incomingLinkedSwapWithoutReceivedAt_syncsReceivedAt() = runTest {
        val swap = createSwapProviderTransaction(outgoingRecordUid = null)

        factory.convertToViewItemCached(
            transactionItem = createTransactionItem(createMoneroIncomingRecord(7, TransactionInfo.CONFIRMATION)),
            matchedSwap = swap,
        )

        verify(exactly = 1) {
            swapProviderTransactionsStorage.syncReceivedAt(swap.date, TX_HASH, PENDING_TIMESTAMP * 1_000)
        }
    }

    @Test
    fun convertToViewItemCached_incomingSwapReceivedAtUpToDate_doesNotSync() = runTest {
        val swap = createSwapProviderTransaction(outgoingRecordUid = null)
            .copy(receivedAt = PENDING_TIMESTAMP * 1_000)

        factory.convertToViewItemCached(
            transactionItem = createTransactionItem(createMoneroIncomingRecord(7, TransactionInfo.CONFIRMATION)),
            matchedSwap = swap,
        )

        verify(exactly = 0) { swapProviderTransactionsStorage.syncReceivedAt(any(), any(), any()) }
    }

    @Test
    fun convertToViewItemCached_outgoingSwap_doesNotSync() = runTest {
        val swap = createSwapProviderTransaction(outgoingRecordUid = TX_HASH)
        every { swapProviderTransactionsStorage.getByOutgoingRecordUid(TX_HASH) } returns swap

        val viewItem = factory.convertToViewItemCached(createTransactionItem(createPendingRecord(TX_HASH)))

        assertEquals(swap.transactionId, viewItem.changeNowTransactionId)
        verify(exactly = 0) { swapProviderTransactionsStorage.syncReceivedAt(any(), any(), any()) }
    }

    @Test
    fun convertToViewItemCached_externalContractCallIncomingOnly_syncsReceivedAt() = runTest {
        val record = createExternalContractCallIncomingRecord()
        val swap = createSwapProviderTransaction(outgoingRecordUid = null)

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record), matchedSwap = swap)

        assertEquals(swap.transactionId, viewItem.changeNowTransactionId)
        verify(exactly = 1) {
            swapProviderTransactionsStorage.syncReceivedAt(swap.date, record.uid, record.timestamp * 1_000)
        }
    }

    @Test
    fun convertToViewItemCached_externalCallOutgoingOnlySingleRecipient_showsSendToRecipient() = runTest {
        stubSendStrings()
        val record = createExternalContractCallOutgoingRecord(BigDecimal("280"))

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals("Send", viewItem.title)
        assertEquals("to ${BRIDGE_ADDRESS.shorten()}", viewItem.subtitle)
    }

    @Test
    fun convertToViewItemCached_externalCallOutgoingOnlyMultipleRecipients_showsSendMultiple() = runTest {
        stubSendStrings()
        val record = createExternalContractCallOutgoingRecord(BigDecimal("280"), BigDecimal("0.01842"))

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals("Send", viewItem.title)
        assertEquals("Multiple", viewItem.subtitle)
        assertEquals("-COSA:280.01842", viewItem.primaryValue?.value)
    }

    @Test
    fun convertToViewItemCached_accountDelegationActive_showsWarningStatus() = runTest {
        stubDelegationStrings()
        val record = createDelegationRecord(delegate = DELEGATE_ADDRESS, isActive = true)

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals("Account delegation", viewItem.title)
        assertEquals("to ${DELEGATE_ADDRESS.eip55.shorten()}", viewItem.subtitle)
        assertNull(viewItem.primaryValue)
        assertEquals("Account controlled by a contract", viewItem.statusValue?.value)
        assertEquals(ColorName.Warning, viewItem.statusValue?.color)
    }

    @Test
    fun convertToViewItemCached_accountDelegationNotActive_hasNoStatus() = runTest {
        stubDelegationStrings()
        val record = createDelegationRecord(delegate = DELEGATE_ADDRESS, isActive = false)

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals("Account delegation", viewItem.title)
        assertNull(viewItem.statusValue)
    }

    @Test
    fun convertToViewItemCached_accountDelegationRevoked_showsRevokeRowWithoutStatus() = runTest {
        stubDelegationStrings()
        val record = createDelegationRecord(delegate = ZERO_ADDRESS, isActive = false)

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals("Delegation revoke", viewItem.title)
        assertEquals("---", viewItem.subtitle)
        assertNull(viewItem.statusValue)
    }

    @Test
    fun convertToViewItemCached_sameTxDifferentDelegationActive_recomputesStatus() = runTest {
        stubDelegationStrings()
        val initialRecord = createDelegationRecord(delegate = DELEGATE_ADDRESS, isActive = false)
        val updatedRecord = createDelegationRecord(delegate = DELEGATE_ADDRESS, isActive = true)
        val initialItem = createTransactionItem(initialRecord)
        val updatedItem = initialItem.withUpdatedListData(record = updatedRecord)

        val initialViewItem = factory.convertToViewItemCached(initialItem)
        val updatedViewItem = factory.convertToViewItemCached(updatedItem)

        assertNull(initialViewItem.statusValue)
        assertEquals("Account controlled by a contract", updatedViewItem.statusValue?.value)
    }

    @Test
    fun convertToViewItemCached_solanaIncomingSplTransfer_matchesSwapByReceivedToken() = runTest {
        val record = createSolanaIncomingSplRecord()
        val incomingTransactionSlot = slot<IncomingTransaction>()
        every { swapTransactionMatcher.findMatchingSwap(capture(incomingTransactionSlot)) } returns null

        factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals("usd-coin", incomingTransactionSlot.captured.token.coin.uid)
    }

    @Test
    fun convertToViewItemCached_evmIncoming_usesAddressLabel() = runTest {
        every {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        } returns "Token Bridge"
        stubAddressTranslation("Token Bridge")
        val record = createEvmTransferRecord(
            address = BRIDGE_ADDRESS,
            transactionRecordType = TransactionRecordType.EVM_INCOMING,
        )

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertTrue(viewItem.subtitle.contains("Token Bridge"))
        verify(exactly = 1) {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        }
    }

    @Test
    fun convertToViewItemCached_evmOutgoing_usesAddressLabel() = runTest {
        every {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        } returns "Token Bridge"
        stubAddressTranslation("Token Bridge")
        val record = createEvmTransferRecord(
            address = BRIDGE_ADDRESS,
            transactionRecordType = TransactionRecordType.EVM_OUTGOING,
        )

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertTrue(viewItem.subtitle.contains("Token Bridge"))
        verify(exactly = 1) {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        }
    }

    @Test
    fun convertToViewItemCached_evmAddressMatchesContact_usesContactName() = runTest {
        val contact = mockk<Contact> {
            every { name } returns "Bridge Contact"
        }
        every {
            contactsRepository.getContactsFiltered(
                BlockchainType.BinanceSmartChain,
                addressQuery = BRIDGE_ADDRESS,
            )
        } returns listOf(contact)
        stubAddressTranslation("Bridge Contact")
        val record = createEvmTransferRecord(
            address = BRIDGE_ADDRESS,
            transactionRecordType = TransactionRecordType.EVM_INCOMING,
        )

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertTrue(viewItem.subtitle.contains("Bridge Contact"))
        verify(exactly = 0) {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        }
    }

    @Test
    fun convertToViewItemCached_cacheClearedAfterLabelChange_usesUpdatedLabel() = runTest {
        every {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        } returnsMany listOf("Old Bridge", "Token Bridge")
        stubAddressTranslation("Old Bridge")
        stubAddressTranslation("Token Bridge")
        val record = createEvmTransferRecord(
            address = BRIDGE_ADDRESS,
            transactionRecordType = TransactionRecordType.EVM_INCOMING,
        )
        val transactionItem = createTransactionItem(record)

        val initialViewItem = factory.convertToViewItemCached(transactionItem)
        factory.clearCache()
        val updatedViewItem = factory.convertToViewItemCached(transactionItem)

        assertTrue(initialViewItem.subtitle.contains("Old Bridge"))
        assertTrue(updatedViewItem.subtitle.contains("Token Bridge"))
        verify(exactly = 2) {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        }
    }

    @Test
    fun convertToViewItemCached_pendingOutgoingFallbackWithHash_persistsTransactionHash() = runTest {
        val record = createPendingRecord(
            transactionHash = TX_HASH,
        )
        val swap = createSwapProviderTransaction(outgoingRecordUid = null)

        every { swapProviderTransactionsStorage.getByOutgoingRecordUid(TX_HASH) } returns null
        stubOutgoingFallback(swap)

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals(swap.transactionId, viewItem.changeNowTransactionId)
        assertTrue(viewItem.isSwap)
        verify {
            swapProviderTransactionsStorage.setOutgoingRecordUid(
                date = swap.date,
                outgoingRecordUid = TX_HASH,
            )
        }
        verify(exactly = 0) {
            swapProviderTransactionsStorage.setOutgoingRecordUid(
                date = swap.date,
                outgoingRecordUid = record.uid,
            )
        }
    }

    @Test
    fun convertToViewItemCached_pendingOutgoingMatchedByHash_doesNotPersistPendingUid() = runTest {
        val record = createPendingRecord(
            transactionHash = TX_HASH,
        )
        val swap = createSwapProviderTransaction(outgoingRecordUid = TX_HASH)

        every { swapProviderTransactionsStorage.getByOutgoingRecordUid(TX_HASH) } returns swap
        stubOutgoingFallback(swap)

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals(swap.transactionId, viewItem.changeNowTransactionId)
        verify(exactly = 0) {
            swapProviderTransactionsStorage.setOutgoingRecordUid(
                date = any(),
                outgoingRecordUid = any(),
            )
        }
    }

    @Test
    fun convertToViewItemCached_pendingOutgoingFallbackWithoutHash_doesNotPersistPendingUid() = runTest {
        val record = createPendingRecord(
            transactionHash = "",
        )
        val swap = createSwapProviderTransaction(outgoingRecordUid = null)

        every { swapProviderTransactionsStorage.getByOutgoingRecordUid(record.uid) } returns null
        stubOutgoingFallback(swap)

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals(swap.transactionId, viewItem.changeNowTransactionId)
        verify(exactly = 0) {
            swapProviderTransactionsStorage.setOutgoingRecordUid(
                date = any(),
                outgoingRecordUid = any(),
            )
        }
    }

    @Test
    fun convertToViewItemCached_pendingMigration_looksLikeAMigrationNotAnOutgoingTransfer() =
        runTest {
            stubNoSwapMatch()
            every {
                Translator.getString(Res.string.transactions_migrate_to_ironwood)
            } returns MIGRATION_SUBTITLE
            val record = createPendingRecord(transactionHash = TX_HASH, isIronwoodMigration = true)

            val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

            assertEquals(MIGRATION_SUBTITLE, viewItem.subtitle)
            assertEquals(
                TransactionViewItem.Icon.ImageResource(Res.drawable.ic_migrate_24),
                viewItem.icon,
            )
            assertEquals("ZEC:0.01285429", viewItem.primaryValue?.value)
            assertEquals(ColorName.Primary, viewItem.primaryValue?.color)
            assertTrue(viewItem.sentToSelf)
        }

    @Test
    fun convertToViewItemCached_pendingOutgoing_showsTheSpentAmountAndTheRecipient() = runTest {
        stubNoSwapMatch()
        stubAddressTranslation(RECIPIENT_ADDRESS)
        val record = createPendingRecord(transactionHash = TX_HASH)

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertNotEquals(MIGRATION_SUBTITLE, viewItem.subtitle)
        assertEquals("-ZEC:0.01285429", viewItem.primaryValue?.value)
        assertEquals(ColorName.Lucian, viewItem.primaryValue?.color)
    }

    @Test
    fun convertToViewItemCached_pendingWithoutRecipient_showsPlaceholderSubtitle() = runTest {
        val record = createPendingRecord(transactionHash = TX_HASH, toAddress = "")
        every { swapProviderTransactionsStorage.getByOutgoingRecordUid(any()) } returns null
        every { swapProviderTransactionsStorage.getByTokenIn(any(), any(), any()) } returns null

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals("---", viewItem.subtitle)
    }

    @Test
    fun convertToViewItemCached_sentToSelfWithoutRecipient_showsToSelfSubtitle() = runTest {
        stubNoSwapMatch()
        every { Translator.getString(Res.string.transactions_to_self) } returns TO_SELF_SUBTITLE
        val token = createZcashToken()
        val record = BitcoinTransactionRecord(
            token = token,
            amount = ZEC_AMOUNT.negate(),
            to = null,
            from = null,
            changeAddresses = null,
            uid = PENDING_UID,
            transactionHash = TX_HASH,
            transactionIndex = 0,
            blockHeight = 3_612_000,
            confirmationsThreshold = 1,
            timestamp = PENDING_TIMESTAMP,
            failed = false,
            memo = null,
            source = TransactionSource(token.blockchain, mockk<Account>(relaxed = true), null),
            sentToSelf = true,
            transactionRecordType = TransactionRecordType.BITCOIN_OUTGOING,
            fee = null,
            lockInfo = null,
            conflictingHash = null,
            showRawTransaction = false,
        )

        val viewItem = factory.convertToViewItemCached(createTransactionItem(record))

        assertEquals(TO_SELF_SUBTITLE, viewItem.subtitle)
    }

    @Test
    fun convertToViewItemCached_bitcoinIncoming_hidesSubtitle() = runTest {
        stubNoSwapMatch()
        val token = createZcashToken().run {
            copy(blockchain = blockchain.copy(type = BlockchainType.Bitcoin))
        }

        val viewItem = factory.convertToViewItemCached(createTransactionItem(incomingRecord(token, from = "sender")))

        assertTrue(viewItem.subtitleHidden)
        assertEquals("", viewItem.subtitle)
        assertNull(viewItem.subtitleAddress)
    }

    @Test
    fun convertToViewItemCached_zcashIncoming_keepsPlaceholderSubtitle() = runTest {
        stubNoSwapMatch()

        val viewItem = factory.convertToViewItemCached(
            createTransactionItem(incomingRecord(createZcashToken(), from = null))
        )

        assertEquals(false, viewItem.subtitleHidden)
        assertEquals("---", viewItem.subtitle)
    }

    private fun incomingRecord(token: Token, from: String?) = BitcoinTransactionRecord(
        token = token,
        amount = ZEC_AMOUNT,
        to = null,
        from = from,
        changeAddresses = null,
        uid = PENDING_UID,
        transactionHash = TX_HASH,
        transactionIndex = 0,
        blockHeight = 3_612_000,
        confirmationsThreshold = 1,
        timestamp = PENDING_TIMESTAMP,
        failed = false,
        memo = null,
        source = TransactionSource(token.blockchain, mockk<Account>(relaxed = true), null),
        transactionRecordType = TransactionRecordType.BITCOIN_INCOMING,
        fee = null,
        lockInfo = null,
        conflictingHash = null,
        showRawTransaction = false,
    )

    @Test
    fun convertToViewItemCached_beamDirections_showsSignedAmountAndCounterparty() = runTest {
        val titles = listOf(
            Res.string.Transactions_Receive, Res.string.Transactions_Send, Res.string.Transactions_Send
        )
        val counterparty = "6xfHF7nkBSTHkLYGCcCFHhUgbDzoBXTGevBgHzHRSXjcPbPSAJU"
        BeamTransactionDirection.entries.zip(titles).forEach { (direction, title) ->
            val record = beamHistoryRecord(direction = direction, counterparty = counterparty)
            every { Translator.getString(title) } returns direction.name
            // The stub echoes its argument: a stub returning a constant would still pass if the
            // production code stopped calling mapped() and rendered the raw token.
            every { Translator.getString(Res.string.Transactions_From, any()) } answers
                { "from ${arg<Array<*>>(1).single()}" }
            every { Translator.getString(Res.string.Transactions_To, any()) } answers
                { "to ${arg<Array<*>>(1).single()}" }

            val item = factory.convertToViewItemCached(createTransactionItem(record))

            assertEquals(direction.name, item.title)
            // Self takes the "to" branch, exactly as Monero's outgoing rows do.
            val prefix = if (direction == BeamTransactionDirection.Incoming) "from" else "to"
            assertEquals("$prefix ${counterparty.shorten()}", item.subtitle)
            // The raw token must never reach a list row.
            assertEquals(false, item.subtitle.contains(counterparty))
            // The status no longer appears: the progress ring already carries it.
            assertEquals(false, item.subtitle.contains("·"))
            // The same pairing every other chain uses: a transfer to our own wallet leaves the
            // balance untouched, so it is rendered unsigned and in the neutral colour.
            val expectedAmount = when (direction) {
                BeamTransactionDirection.Incoming -> "+BEAM:1"
                BeamTransactionDirection.Outgoing -> "-BEAM:1"
                BeamTransactionDirection.Self -> "BEAM:1"
            }
            val expectedColor = when (direction) {
                BeamTransactionDirection.Incoming -> ColorName.Remus
                BeamTransactionDirection.Outgoing -> ColorName.Lucian
                BeamTransactionDirection.Self -> ColorName.Primary
            }
            assertEquals(expectedAmount, item.primaryValue?.value)
            assertEquals(expectedColor, item.primaryValue?.color)
            assertEquals(direction == BeamTransactionDirection.Self, item.sentToSelf)
        }
    }

    @Test
    fun convertToViewItemCached_beamWithoutCounterparty_fallsBackToPlaceholder() = runTest {
        val record = beamHistoryRecord(direction = BeamTransactionDirection.Incoming, counterparty = null)
        every { Translator.getString(Res.string.Transactions_Receive) } returns "Received"

        val item = factory.convertToViewItemCached(createTransactionItem(record))

        // No counterparty to name, and nothing invented in its place.
        assertEquals("---", item.subtitle)
    }

    @Test
    fun convertToViewItemCached_beamReorgAndFailure_updatesProgressAndIcon() = runTest {
        val completed = createTransactionItem(beamHistoryRecord(), LastBlockInfo(height = 1_000))
        val original = factory.convertToViewItemCached(completed)
        assertNull(original.progress)

        val reverted = completed.withUpdatedListData(
            record = beamHistoryRecord(status = BeamTransactionStatus.Confirming)
        )
        val confirming = factory.convertToViewItemCached(reverted)
        assertEquals(0.8f, confirming.progress)
        assertEquals(original.uid, confirming.uid)

        listOf(BeamTransactionStatus.Failed, BeamTransactionStatus.Canceled).forEach { status ->
            val failed = reverted.withUpdatedListData(record = beamHistoryRecord(status = status))
            val item = factory.convertToViewItemCached(failed)
            assertSame(TransactionViewItem.Icon.Failed, item.icon)
            assertNull(item.progress)
        }
    }

    @Test
    fun matches_beamIdentifiersAndFailure_searchesWithoutInventedAddresses() {
        val record = beamHistoryRecord(failureReason = "Transaction expired")
        val matcher = testSearchMatcher()
        listOf("transaction-id", "KERNEL-ID", "expired", "BEAM").forEach {
            assertTrue(matcher.matches(record, matcher.prepare(it)))
        }
        assertEquals(false, matcher.matches(record, matcher.prepare("recipient-address")))
        assertEquals(emptyList<String>(), record.getSenderAddresses())
    }

    private fun createUnknownSwapRecord(
        uid: String,
        valueOut: TransactionValue?,
        transactionRecordType: TransactionRecordType = TransactionRecordType.EVM_UNKNOWN_SWAP,
    ): EvmTransactionRecord {
        return EvmTransactionRecord(
            transaction = createEvmTransaction(uid),
            token = mockk<Token>(relaxed = true),
            source = createBscSource(),
            protected = false,
            transactionRecordType = transactionRecordType,
            exchangeAddress = "0xpancakeswap_router",
            valueIn = TransactionValue.TokenValue(
                tokenName = "BNB",
                tokenCode = "BNB",
                tokenDecimals = 18,
                value = BigDecimal("-1"),
            ),
            valueOut = valueOut,
        )
    }

    private fun createEvmTransferRecord(
        address: String,
        transactionRecordType: TransactionRecordType,
        blockNumber: Long? = null,
    ): EvmTransactionRecord {
        val incoming = transactionRecordType == TransactionRecordType.EVM_INCOMING

        return EvmTransactionRecord(
            from = address.takeIf { incoming },
            to = address.takeUnless { incoming },
            transaction = createEvmTransaction(
                uid = "evm-transfer-$transactionRecordType",
                blockNumber = blockNumber,
            ),
            token = mockk(relaxed = true),
            source = createBscSource(),
            protected = false,
            transactionRecordType = transactionRecordType,
            value = TransactionValue.TokenValue(
                tokenName = "Cosanta",
                tokenCode = "COSA",
                tokenDecimals = 8,
                value = if (incoming) BigDecimal.ONE else BigDecimal.ONE.negate(),
            ),
        )
    }

    private fun createExternalContractCallIncomingRecord() = EvmTransactionRecord(
        transaction = createEvmTransaction("evm-external-contract-call"),
        token = mockk(relaxed = true),
        source = createBscSource(),
        protected = false,
        transactionRecordType = TransactionRecordType.EVM_EXTERNAL_CONTRACT_CALL,
        incomingEvents = listOf(
            TransferEvent(
                address = BRIDGE_ADDRESS,
                addressForIncomingAddress = RECIPIENT_ADDRESS,
                value = TransactionValue.TokenValue(
                    tokenName = "Cosanta",
                    tokenCode = "COSA",
                    tokenDecimals = 8,
                    value = BigDecimal.ONE,
                ),
            )
        ),
        outgoingEvents = emptyList(),
    )

    private fun stubSendStrings() {
        every { Translator.getString(Res.string.Transactions_Send) } returns "Send"
        every { Translator.getString(Res.string.Transactions_Multiple) } returns "Multiple"
        every { Translator.getString(Res.string.Transactions_To, any()) } answers
            { "to ${arg<Array<*>>(1).single()}" }
    }

    private fun createExternalContractCallOutgoingRecord(vararg amounts: BigDecimal) = EvmTransactionRecord(
        transaction = createEvmTransaction("evm-external-contract-call-outgoing"),
        token = mockk(relaxed = true),
        source = createBscSource(),
        protected = false,
        transactionRecordType = TransactionRecordType.EVM_EXTERNAL_CONTRACT_CALL,
        incomingEvents = emptyList(),
        outgoingEvents = amounts.mapIndexed { index, amount ->
            TransferEvent(
                address = if (index == 0) BRIDGE_ADDRESS else RECIPIENT_ADDRESS,
                addressForIncomingAddress = null,
                value = TransactionValue.TokenValue(
                    tokenName = "Cosanta",
                    tokenCode = "COSA",
                    tokenDecimals = 8,
                    value = amount.negate(),
                ),
            )
        },
    )

    private fun createEvmTransaction(
        uid: String,
        blockNumber: Long? = null,
        accountDelegation: AccountDelegation? = null,
    ) = mockk<Transaction>(relaxed = true) {
        every { hashString } returns uid
        every { transactionIndex } returns 0
        every { this@mockk.blockNumber } returns blockNumber
        every { timestamp } returns 1_000L
        every { isFailed } returns false
        every { this@mockk.accountDelegation } returns accountDelegation
    }

    private fun stubDelegationStrings() {
        every { Translator.getString(Res.string.transactions_account_delegation) } returns "Account delegation"
        every {
            Translator.getString(Res.string.transactions_account_delegation_revoke)
        } returns "Delegation revoke"
        every {
            Translator.getString(Res.string.transactions_account_delegation_warning_short)
        } returns "Account controlled by a contract"
        every { Translator.getString(Res.string.transactions_account_delegated_to, any()) } answers
            { "to ${arg<Array<*>>(1).single()}" }
    }

    private fun createDelegationRecord(delegate: Address, isActive: Boolean) = EvmTransactionRecord(
        transaction = createEvmTransaction(
            uid = "evm-delegation-$delegate",
            accountDelegation = AccountDelegation(delegate = delegate, isActive = isActive),
        ),
        token = mockk(relaxed = true),
        source = createBscSource(),
        protected = false,
        transactionRecordType = TransactionRecordType.EVM_ACCOUNT_DELEGATION,
    )

    private fun createMoneroIncomingRecord(
        confirmations: Long,
        confirmationsThreshold: Int,
    ): MoneroTransactionRecord {
        val token = Token(
            coin = Coin(uid = "monero", name = "Monero", code = "XMR"),
            blockchain = Blockchain(BlockchainType.Monero, "Monero", null),
            type = TokenType.Native,
            decimals = 12,
        )
        return MoneroTransactionRecord(
            uid = TX_HASH,
            transactionHash = TX_HASH,
            blockHeight = 1,
            confirmationsThreshold = confirmationsThreshold,
            timestamp = PENDING_TIMESTAMP,
            source = TransactionSource(
                blockchain = token.blockchain,
                account = mockk<Account>(relaxed = true),
                meta = null,
            ),
            transactionRecordType = TransactionRecordType.MONERO_INCOMING,
            token = token,
            to = "monero-address",
            amount = BigDecimal("0.01226"),
            fee = TransactionValue.CoinValue(token, BigDecimal.ZERO),
            subaddressLabel = null,
            isPending = false,
            confirmations = confirmations,
        )
    }

    private fun createSolanaIncomingSplRecord(): SolanaTransactionRecord {
        val solanaBlockchain = Blockchain(BlockchainType.Solana, "Solana", null)
        val solToken = Token(
            coin = Coin(uid = "solana", name = "Solana", code = "SOL"),
            blockchain = solanaBlockchain,
            type = TokenType.Native,
            decimals = 9,
        )
        val usdcToken = Token(
            coin = Coin(uid = "usd-coin", name = "USD Coin", code = "USDC"),
            blockchain = solanaBlockchain,
            type = TokenType.Spl("USDC_MINT"),
            decimals = 6,
        )
        return SolanaTransactionRecord(
            to = "USER_ADDRESS",
            from = "SENDER_ADDRESS",
            token = solToken,
            source = TransactionSource(
                blockchain = solanaBlockchain,
                account = mockk<Account>(relaxed = true),
                meta = null,
            ),
            transactionRecordType = TransactionRecordType.SOLANA_INCOMING,
            transaction = mockk<SolanaKitTransaction>(relaxed = true) {
                every { hash } returns "solana-incoming-spl-hash"
                every { timestamp } returns 1_700_000_000L
                every { pending } returns false
                every { error } returns null
            },
            mainValue = TransactionValue.CoinValue(usdcToken, BigDecimal("49.075306")),
        )
    }

    private fun createBscSource() = mockk<TransactionSource>(relaxed = true) {
        every { blockchain } returns mockk(relaxed = true) {
            every { type } returns BlockchainType.BinanceSmartChain
        }
    }

    private fun createPendingRecord(
        transactionHash: String,
        isIronwoodMigration: Boolean = false,
        toAddress: String = RECIPIENT_ADDRESS,
    ): PendingTransactionRecord {
        val token = createZcashToken()

        return PendingTransactionRecord(
            uid = PENDING_UID,
            transactionHash = transactionHash,
            timestamp = PENDING_TIMESTAMP,
            source = TransactionSource(
                blockchain = token.blockchain,
                account = mockk<Account>(relaxed = true),
                meta = null,
            ),
            token = token,
            amount = ZEC_AMOUNT,
            toAddress = toAddress,
            fromAddress = "from-address",
            expiresAt = Long.MAX_VALUE,
            memo = null,
            isIronwoodMigration = isIronwoodMigration,
        )
    }

    private fun createZcashToken() = Token(
        coin = Coin(
            uid = "zcash",
            name = "Zcash",
            code = "ZEC",
        ),
        blockchain = Blockchain(
            type = BlockchainType.Zcash,
            name = "Zcash",
            eip3091url = null,
        ),
        type = TokenType.AddressSpecTyped(TokenType.AddressSpecType.Transparent),
        decimals = 8,
    )

    private fun createSwapProviderTransaction(
        outgoingRecordUid: String?,
    ) = SwapProviderTransaction(
        date = 1_000L,
        outgoingRecordUid = outgoingRecordUid,
        transactionId = "b0dd9ce8a57c7e",
        status = "new",
        provider = SwapProvider.CHANGENOW,
        coinUidIn = "zcash",
        blockchainTypeIn = BlockchainType.Zcash.uid,
        amountIn = ZEC_AMOUNT,
        addressIn = "t1Js8mMvZzCY2gUpTpKcNetJrMihqaPbSXF",
        coinUidOut = "binancecoin",
        blockchainTypeOut = BlockchainType.BinanceSmartChain.uid,
        amountOut = BigDecimal("0.01"),
        addressOut = "0xRecipient",
        accountId = "test-account",
    )

    private fun stubOutgoingFallback(swap: SwapProviderTransaction) {
        every {
            swapProviderTransactionsStorage.getByTokenIn(
                token = match { it.coin.uid == "zcash" && it.blockchainType == BlockchainType.Zcash },
                amountIn = ZEC_AMOUNT,
                timestamp = PENDING_TIMESTAMP * 1_000,
            )
        } returns swap
    }

    private fun stubNoSwapMatch() {
        every { swapProviderTransactionsStorage.getByOutgoingRecordUid(any()) } returns null
        every {
            swapProviderTransactionsStorage.getByTokenIn(any(), any(), any())
        } returns null
    }

    private fun stubAddressTranslation(value: String) {
        every { Translator.getString(any(), value) } returns value
    }

    private fun createTransactionItem(
        record: TransactionRecord,
        lastBlockInfo: LastBlockInfo? = null,
    ) = TransactionItem(
        record = record,
        currencyValue = null,
        lastBlockInfo = lastBlockInfo,
    )
}
