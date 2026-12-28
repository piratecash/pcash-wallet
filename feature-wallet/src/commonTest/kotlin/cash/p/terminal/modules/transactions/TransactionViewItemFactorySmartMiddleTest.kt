package cash.p.terminal.modules.transactions

import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.AddressMetadataManager
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.core.utils.SwapTransactionMatcher
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.contacts.model.ContactAddress
import cash.p.terminal.modules.multiswap.providers.AndroidUnstoppableProviderTitles
import cash.p.terminal.modules.transactionInfo.noSpeedUp
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Transactions_From
import cash.p.terminal.resources.Transactions_Send
import cash.p.terminal.resources.Transactions_To
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.MarketKitWrapper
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
import io.horizontalsystems.ethereumkit.models.Transaction
import io.horizontalsystems.tonkit.models.Event
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

class TransactionViewItemFactorySmartMiddleTest {

    private val addressLabelManager = mockk<AddressLabelManager>()
    private val contactsRepository = mockk<ContactsRepository>()
    private val balanceHiddenManager = mockk<BalanceHiddenManager>()
    private val swapProviderTransactionsStorage = mockk<SwapProviderTransactionsStorage>(relaxed = true)
    private val swapTransactionMatcher = mockk<SwapTransactionMatcher>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val localStorage = mockk<TransactionSettingsStorage>()
    private val poisonAddressManager = mockk<PoisonAddressManager>()
    private val appNumberFormatter = mockk<IAppNumberFormatter>()
    private val smartMiddleFlow = MutableStateFlow(true)

    private val evmBlockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
    private val evmToken = Token(
        coin = Coin("ethereum", "Ethereum", "ETH"),
        blockchain = evmBlockchain,
        type = TokenType.Native,
        decimals = 18,
    )
    private val evmSource = TransactionSource(evmBlockchain, mockk<Account>(relaxed = true), null)

    private lateinit var factory: TransactionViewItemFactory

    @Before
    fun setUp() {
        mockkObject(DateHelper)
        mockkObject(Translator)

        every { DateHelper.getOnlyTime(any()) } returns "12:00"
        every { DateHelper.shortDate(any(), any(), any()) } returns "Apr 6"
        every { appNumberFormatter.formatCoinShort(any(), any(), any()) } returns "1 ETH"
        every { appNumberFormatter.formatFiatShort(any(), any(), any()) } returns "$10"

        every { addressLabelManager.label(any(), any()) } returns null
        every { contactsRepository.getContactsFiltered(any(), addressQuery = any()) } returns emptyList()
        every { balanceHiddenManager.balanceHidden } returns false
        every { balanceHiddenManager.isTransactionInfoHidden(any()) } returns false
        every { balanceHiddenManager.isTransactionInfoHiddenForWallet(any(), any()) } returns false
        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.COMPACT
        every { localStorage.smartMiddleEnabled } answers { smartMiddleFlow.value }
        every { localStorage.smartMiddleEnabledFlow } returns smartMiddleFlow
        every { swapTransactionMatcher.findMatchingSwap(any()) } returns null
        every { swapProviderTransactionsStorage.getByOutgoingRecordUid(any()) } returns null
        every { swapProviderTransactionsStorage.getByTokenIn(any(), any(), any()) } returns null
        coEvery { poisonAddressManager.getPoisonStatus(any<TransactionRecord>()) } returns PoisonStatus.BLOCKCHAIN

        every { Translator.getString(any()) } answers { firstArg<StringResource>().key }
        every { Translator.getString(Res.string.Transactions_Send) } returns "Sent"
        every { Translator.getString(Res.string.Transactions_To, *anyVararg()) } answers {
            "to ${secondArg<Array<Any>>().first()}"
        }
        every { Translator.getString(Res.string.Transactions_From, *anyVararg()) } answers {
            "${secondArg<Array<Any>>().first()} kişisinden"
        }

        factory = TransactionViewItemFactory(
            addressMetadataManager = AddressMetadataManager(contactsRepository, addressLabelManager),
            balanceHiddenManager = balanceHiddenManager,
            swapProviderRecordResolver = SwapProviderRecordResolver(
                swapProviderTransactionsStorage,
                swapTransactionMatcher,
            ),
            coinAmountFormatter = testCoinAmountFormatter(appNumberFormatter),
            marketKit = marketKit,
            localStorage = localStorage,
            poisonAddressManager = poisonAddressManager,
            unstoppableProviderTitles = AndroidUnstoppableProviderTitles(),
            speedUpAvailability = noSpeedUp(),
        )
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun rawAddressTransaction_populatesSubtitleAddressWithLocalizedPrefixAndSuffix() = runTest {
        val outgoingViewItem = factory.convertToViewItemCached(
            item(evmOutgoingRecord(uid = "evm-out", to = EVM_COFFEE_ADDRESS))
        )
        val incomingViewItem = factory.convertToViewItemCached(
            item(evmIncomingRecord(uid = "evm-in", from = EVM_COFFEE_ADDRESS))
        )

        assertEquals(
            TransactionAddressSubtitle(rawAddress = EVM_COFFEE_ADDRESS, prefix = "to ", suffix = ""),
            outgoingViewItem.subtitleAddress,
        )
        assertEquals(
            TransactionAddressSubtitle(rawAddress = EVM_COFFEE_ADDRESS, prefix = "", suffix = " kişisinden"),
            incomingViewItem.subtitleAddress,
        )
    }

    @Test
    fun contactAndLabelMatch_leaveSubtitleAddressNull() = runTest {
        every {
            contactsRepository.getContactsFiltered(evmBlockchain.type, addressQuery = EVM_COFFEE_ADDRESS)
        } returns listOf(
            Contact(
                uid = "c-1",
                name = "Alice",
                addresses = listOf(ContactAddress(evmBlockchain, EVM_COFFEE_ADDRESS)),
            )
        )

        val contactItem = factory.convertToViewItemCached(
            item(evmOutgoingRecord(uid = "evm-contact", to = EVM_COFFEE_ADDRESS))
        )
        assertNull(contactItem.subtitleAddress)
        assertEquals("to Alice", contactItem.subtitle)

        every {
            contactsRepository.getContactsFiltered(evmBlockchain.type, addressQuery = any())
        } returns emptyList()
        every { addressLabelManager.label(BlockchainType.Ethereum, EVM_COFFEE_ADDRESS) } returns "Binance Hot"

        val labelItem = factory.convertToViewItemCached(
            item(evmOutgoingRecord(uid = "evm-label", to = EVM_COFFEE_ADDRESS))
        )
        assertNull(labelItem.subtitleAddress)
        assertEquals("to Binance Hot", labelItem.subtitle)
    }

    @Test
    fun swaps_includingUnlabelledEvmAndTonRouters_leaveSubtitleAddressNull() = runTest {
        val evmSwapItem = factory.convertToViewItemCached(item(evmSwapRecord()))
        assertTrue(evmSwapItem.isSwap)
        assertNull(evmSwapItem.subtitleAddress)

        val tonBlockchain = Blockchain(BlockchainType.Ton, "TON", null)
        val tonToken = Token(Coin("ton", "Toncoin", "TON"), tonBlockchain, TokenType.Native, 9)
        val tonSource = TransactionSource(tonBlockchain, mockk<Account>(relaxed = true), null)
        val tonSwapRecord = TonTransactionRecord(
            source = tonSource,
            event = Event("ton-swap-event", 1L, 1_700_000_000L, false, false, 0L, emptyList()),
            token = tonToken,
            actions = listOf(
                TonTransactionRecord.Action(
                    type = TonTransactionRecord.Action.Type.Swap(
                        routerName = null,
                        routerAddress = "UQCYTBH7n8OnQ6BgOfdkNRWF7socLJb9U-JMRcoz3UpL_0V6",
                        valueIn = TransactionValue.CoinValue(tonToken, BigDecimal("-1")),
                        valueOut = TransactionValue.CoinValue(tonToken, BigDecimal("2")),
                    ),
                    status = TransactionStatus.Completed,
                )
            ),
        )

        val tonSwapItem = factory.convertToViewItemCached(item(tonSwapRecord))
        assertTrue(tonSwapItem.isSwap)
        assertNull(tonSwapItem.subtitleAddress)
    }

    @Test
    fun pendingTonRawAndZcashRev2Addresses_preserveOriginalRawAddress() = runTest {
        val tonBlockchain = Blockchain(BlockchainType.Ton, "TON", null)
        val tonToken = Token(Coin("ton", "Toncoin", "TON"), tonBlockchain, TokenType.Native, 9)
        val zcashBlockchain = Blockchain(BlockchainType.Zcash, "Zcash", null)
        val zcashToken = Token(
            coin = Coin("zcash", "Zcash", "ZEC"),
            blockchain = zcashBlockchain,
            type = TokenType.AddressSpecTyped(TokenType.AddressSpecType.Unified),
            decimals = 8,
        )

        val tonPendingItem = factory.convertToViewItemCached(
            item(pendingRecord(uid = "pending-ton", token = tonToken, toAddress = TON_RAW_ADDRESS))
        )
        val zcashPendingItem = factory.convertToViewItemCached(
            item(pendingRecord(uid = "pending-zec", token = zcashToken, toAddress = ZCASH_REV2_ADDRESS))
        )

        assertEquals(TON_RAW_ADDRESS, tonPendingItem.subtitleAddress?.rawAddress)
        assertEquals(ZCASH_REV2_ADDRESS, zcashPendingItem.subtitleAddress?.rawAddress)
    }

    @Test
    fun disabledSetting_appliesOnBothCacheMissAndCacheHit_andReEnableUpdatesCache() = runTest {
        val cachedRecord = evmOutgoingRecord(uid = "cached-tx", to = EVM_COFFEE_ADDRESS)
        val initialHit = factory.convertToViewItemCached(item(cachedRecord))
        assertTrue(initialHit.smartMiddleEnabled)

        smartMiddleFlow.value = false
        factory.updateCache()

        val cacheHitDisabled = factory.convertToViewItemCached(item(cachedRecord))
        val cacheMissDisabled = factory.convertToViewItemCached(
            item(evmOutgoingRecord(uid = "new-tx", to = EVM_COFFEE_ADDRESS))
        )
        assertFalse(cacheHitDisabled.smartMiddleEnabled)
        assertFalse(cacheMissDisabled.smartMiddleEnabled)

        smartMiddleFlow.value = true
        factory.updateCache()

        val reEnabledHit = factory.convertToViewItemCached(item(cachedRecord))
        assertTrue(reEnabledHit.smartMiddleEnabled)
    }

    @Test
    fun targetedCacheUpdates_preserveUnrelatedDisplaySettings() = runTest {
        var currentMode = AddressPoisoningViewMode.STANDARD
        var hidden = false
        every { localStorage.addressPoisoningViewMode } answers { currentMode }
        every { balanceHiddenManager.balanceHidden } answers { hidden }
        every { balanceHiddenManager.isTransactionInfoHidden(any()) } answers { hidden }
        every { balanceHiddenManager.isTransactionInfoHiddenForWallet(any(), any()) } answers { hidden }

        val targetedFactory = TransactionViewItemFactory(
            addressMetadataManager = AddressMetadataManager(contactsRepository, addressLabelManager),
            balanceHiddenManager = balanceHiddenManager,
            swapProviderRecordResolver = SwapProviderRecordResolver(
                swapProviderTransactionsStorage,
                swapTransactionMatcher,
            ),
            coinAmountFormatter = testCoinAmountFormatter(appNumberFormatter),
            marketKit = marketKit,
            localStorage = localStorage,
            poisonAddressManager = poisonAddressManager,
            unstoppableProviderTitles = AndroidUnstoppableProviderTitles(),
            speedUpAvailability = noSpeedUp(),
        )

        val record = evmOutgoingRecord(uid = "tx-1", to = EVM_COFFEE_ADDRESS)
        val initial = targetedFactory.convertToViewItemCached(item(record))
        assertEquals(AddressPoisoningViewMode.STANDARD, initial.addressPoisoningViewMode)
        assertTrue(initial.smartMiddleEnabled)
        assertTrue(initial.showAmount)

        currentMode = AddressPoisoningViewMode.COMPACT
        smartMiddleFlow.value = false
        targetedFactory.updateSmartMiddle()

        val afterSmartMiddle = targetedFactory.convertToViewItemCached(item(record))
        assertEquals(AddressPoisoningViewMode.STANDARD, afterSmartMiddle.addressPoisoningViewMode)
        assertFalse(afterSmartMiddle.smartMiddleEnabled)
        assertTrue(targetedFactory.hasStaleDisplaySettings())

        hidden = true
        targetedFactory.updateBalanceHidden()

        val afterHidden = targetedFactory.convertToViewItemCached(item(record))
        assertEquals(AddressPoisoningViewMode.STANDARD, afterHidden.addressPoisoningViewMode)
        assertFalse(afterHidden.smartMiddleEnabled)
        assertFalse(afterHidden.showAmount)
        assertTrue(targetedFactory.hasStaleDisplaySettings())

        targetedFactory.updateCache()
        val afterFullSync = targetedFactory.convertToViewItemCached(item(record))
        assertEquals(AddressPoisoningViewMode.COMPACT, afterFullSync.addressPoisoningViewMode)
        assertFalse(afterFullSync.smartMiddleEnabled)
        assertFalse(afterFullSync.showAmount)
        assertFalse(targetedFactory.hasStaleDisplaySettings())
    }

    @Test
    fun convertToViewItemCached_settingsChangeWhilePoisonLookupSuspended_usesLatestSetting() = runTest {
        val lookupStarted = CompletableDeferred<Unit>()
        val releaseLookup = CompletableDeferred<PoisonStatus>()
        coEvery { poisonAddressManager.getPoisonStatus(any<TransactionRecord>()) } coAnswers {
            lookupStarted.complete(Unit)
            releaseLookup.await()
        }

        val record = evmOutgoingRecord(uid = "inflight-tx", to = EVM_COFFEE_ADDRESS)
        val deferred = async { factory.convertToViewItemCached(item(record)) }
        lookupStarted.await()

        smartMiddleFlow.value = false
        factory.updateSmartMiddle()
        releaseLookup.complete(PoisonStatus.BLOCKCHAIN)

        val converted = deferred.await()
        assertFalse(converted.smartMiddleEnabled)

        val cached = factory.convertToViewItemCached(item(record))
        assertFalse(cached.smartMiddleEnabled)
    }

    private fun evmOutgoingRecord(uid: String, to: String) = EvmTransactionRecord(
        transaction = mockk<Transaction>(relaxed = true) {
            every { hashString } returns "hash-$uid"
            every { timestamp } returns 1_700_000_000L
            every { isFailed } returns false
        },
        token = evmToken,
        source = evmSource,
        protected = false,
        transactionRecordType = TransactionRecordType.EVM_OUTGOING,
        to = to,
        value = TransactionValue.CoinValue(evmToken, BigDecimal("-1")),
        sentToSelf = false,
    )

    private fun evmIncomingRecord(uid: String, from: String) = EvmTransactionRecord(
        transaction = mockk<Transaction>(relaxed = true) {
            every { hashString } returns "hash-$uid"
            every { timestamp } returns 1_700_000_000L
            every { isFailed } returns false
        },
        token = evmToken,
        source = evmSource,
        protected = false,
        transactionRecordType = TransactionRecordType.EVM_INCOMING,
        from = from,
        value = TransactionValue.CoinValue(evmToken, BigDecimal("1")),
    )

    private fun evmSwapRecord() = EvmTransactionRecord(
        transaction = mockk<Transaction>(relaxed = true) {
            every { hashString } returns "hash-swap"
            every { timestamp } returns 1_700_000_000L
            every { isFailed } returns false
        },
        token = evmToken,
        source = evmSource,
        protected = false,
        transactionRecordType = TransactionRecordType.EVM_SWAP,
        exchangeAddress = EVM_COFFEE_ADDRESS,
        valueIn = TransactionValue.CoinValue(evmToken, BigDecimal("-1")),
        valueOut = TransactionValue.CoinValue(evmToken, BigDecimal("2")),
        recipient = null,
    )

    private fun pendingRecord(uid: String, token: Token, toAddress: String) = PendingTransactionRecord(
        uid = uid,
        transactionHash = "hash-$uid",
        timestamp = 1_700_000_000L,
        source = TransactionSource(token.blockchain, mockk<Account>(relaxed = true), null),
        token = token,
        amount = BigDecimal("1"),
        toAddress = toAddress,
        fromAddress = "from-address",
        expiresAt = Long.MAX_VALUE,
        memo = null,
    )

    private fun item(record: TransactionRecord) = TransactionItem(
        record = record,
        currencyValue = null,
        lastBlockInfo = null,
    )

    private companion object {
        const val EVM_COFFEE_ADDRESS = "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0"
        const val TON_RAW_ADDRESS = "0:1234567890abcdef77771234567890abcdef1234567890abcdef1234567890ab"
        const val ZCASH_REV2_ADDRESS =
            "tu1tj66y9z7g24j6n7777q4g5v0h3x2c8m5n7p9q2r4t6v8w0x2y4z6a8c0e2g4j6l8n0p2q4r6s8t0u2w4y6z8a0c2e4g6"
    }
}
