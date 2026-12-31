package cash.p.terminal.modules.transactionInfo

import cash.p.terminal.resources.fee_rate
import cash.p.terminal.wallet.TestBitcoinUnitProvider
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.zcash.MissingDetails
import io.horizontalsystems.bitcoincore.models.FeeRate
import org.jetbrains.compose.resources.StringResource
import cash.p.terminal.core.TestCoreApp
import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.TransactionDeliveryInfo.Stage
import cash.p.beam.BeamTransactionDirection
import cash.p.beam.BeamTransactionStatus
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.SwapDuration
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.core.managers.TonHelper
import cash.p.terminal.modules.swapprogress.SupportContact
import cash.p.terminal.modules.swapprogress.SwapProgressSummary
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.modules.transactions.beamHistoryRecord
import cash.p.terminal.modules.transactions.beamInteractiveHistoryRecord
import io.horizontalsystems.core.Translator
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.AddressMetadataManager
import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.entities.transactionrecords.LiquidityOperation
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.monero.MoneroTransactionRecord
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import io.horizontalsystems.tonkit.models.Event
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.TransferEvent
import cash.p.terminal.entities.TransactionMemo
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.thorchain.ThorchainTransactionRecord
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.CoreApp
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.models.AccountDelegation
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.Transaction as EvmKitTransaction
import io.horizontalsystems.thorchainkit.models.Transaction
import io.mockk.every
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import cash.p.terminal.modules.transactions.toUniversalStatus
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Swap_ErrorInsufficientBalance
import cash.p.terminal.resources.Swap_PriceImpact
import cash.p.terminal.resources.ic_change_now
import cash.p.terminal.resources.ic_changelly
import cash.p.terminal.resources.ic_unstoppable_pegasus
import cash.p.terminal.resources.Swap_SwapProvider_Title
import cash.p.terminal.resources.TransactionInfo_ExecutedRate
import cash.p.terminal.resources.TransactionInfo_Fee
import cash.p.terminal.resources.TransactionInfo_From
import cash.p.terminal.resources.TransactionInfo_Price
import cash.p.terminal.resources.TransactionInfo_Status
import cash.p.terminal.resources.TransactionInfo_To
import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.resources.Transactions_Completed
import cash.p.terminal.resources.Transactions_Failed
import cash.p.terminal.resources.Transactions_Pending
import cash.p.terminal.resources.beam_cancel_description
import cash.p.terminal.resources.beam_history_address_expired
import cash.p.terminal.resources.beam_history_canceled
import cash.p.terminal.resources.beam_history_expired
import cash.p.terminal.resources.beam_history_failure_reason
import cash.p.terminal.resources.beam_history_in_progress
import cash.p.terminal.resources.beam_history_kernel_id
import cash.p.terminal.resources.beam_history_registering
import cash.p.terminal.resources.beam_history_waiting_for_receiver
import cash.p.terminal.resources.beam_history_waiting_for_sender
import cash.p.terminal.resources.duration_short_hours
import cash.p.terminal.resources.duration_short_minutes
import cash.p.terminal.resources.duration_short_seconds
import cash.p.terminal.resources.ic_support_24
import cash.p.terminal.resources.icon_24_nft_placeholder
import cash.p.terminal.resources.swap_duration
import cash.p.terminal.resources.swap_duration_approximate
import cash.p.terminal.resources.swap_rate_type
import cash.p.terminal.resources.transaction_info_delegation_contract
import cash.p.terminal.resources.transaction_info_delegation_warning
import cash.p.terminal.resources.transaction_info_executed_amount
import cash.p.terminal.resources.transaction_info_initiator
import cash.p.terminal.resources.transaction_info_replaced_by_transaction
import cash.p.terminal.resources.transaction_info_replaces_transaction
import cash.p.terminal.resources.transaction_swap_status_confirming
import cash.p.terminal.resources.transaction_swap_status_unknown
import cash.p.terminal.resources.transactions_account_delegation_revoke
import cash.p.terminal.resources.transactions_liquidity_removed

@RunWith(RobolectricTestRunner::class)
@Config(application = TestCoreApp::class)
class TransactionInfoViewItemFactoryTest {

    init {
        // CryptoUtils.sha3 needs ETH-KECCAK-256 from BouncyCastle, registered at runtime
        // by EthereumKit; delegation records compute Address.eip55 via it.
        EthereumKit.init()
    }

    private val addressLabelManager = mockk<AddressLabelManager>(relaxed = true)
    private val contactsRepository = mockk<ContactsRepository>(relaxed = true)
    private val numberFormatter = mockk<IAppNumberFormatter>(relaxed = true)
    private val unitProvider = TestBitcoinUnitProvider()
    private val beamWallet = mockk<Wallet>(relaxed = true)

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(any()) } answers { "string:${firstArg<StringResource>().key}" }
        every { Translator.getString(any(), *anyVararg()) } answers {
            "string:${firstArg<StringResource>().key}:${secondArg<Array<Any>>().joinToString()}"
        }
        stopKoin()
        CoreApp.instance = RuntimeEnvironment.getApplication() as CoreApp
        startKoin {
            modules(
                module {
                    single { numberFormatter }
                    single { CoinAmountFormatter(numberFormatter, unitProvider) }
                    single { contactsRepository }
                    single { addressLabelManager }
                    single {
                        AddressMetadataManager(
                            contactsRepository = contactsRepository,
                            addressLabelManager = addressLabelManager,
                        )
                    }
                }
            )
        }
        every { numberFormatter.formatCoinFull(any(), any(), any()) } answers {
            plainCoinAmount(firstArg(), secondArg())
        }
        every { numberFormatter.formatCoinNotRounded(any(), any(), any()) } answers {
            plainCoinAmount(firstArg(), secondArg())
        }
    }

    private fun plainCoinAmount(value: BigDecimal, code: String?) =
        "${value.stripTrailingZeros().toPlainString()} $code"

    // Both methods go to the real formatter, so a call site that rounds fails the assertion.
    private fun useRealCoinFormatter() {
        val formatter = NumberFormatter(mockk { every { currentLocale } returns Locale.US })
        every { numberFormatter.formatCoinFull(any(), any(), any()) } answers {
            formatter.formatCoinFull(firstArg(), secondArg(), thirdArg())
        }
        every { numberFormatter.formatCoinNotRounded(any(), any(), any()) } answers {
            formatter.formatCoinNotRounded(firstArg(), secondArg(), thirdArg())
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkAll()
    }

    @Test
    fun getViewItemSections_offlineRawWithoutMetadata_showsPlaceholders() {
        val record = pendingRecord(toAddress = "")
        val item = transactionInfoItem(
            record = record,
            offlineStatus = ColoredValue("Sent", ColorName.Remus),
        )

        val sections = TransactionInfoViewItemFactory(
            offlineOperationGate = mockk<OfflineOperationGate>(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.Bitcoin,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(item)

        val amount = sections.first().first() as TransactionInfoViewItem.Amount
        val recipient = sections.first()[1] as TransactionInfoViewItem.Value
        assertEquals("---", amount.coinValue.value)
        assertEquals("---", amount.fiatValue.value)
        assertEquals("---", recipient.value)
    }

    @Test
    fun getViewItemSections_offlineBlankRecipientKnownAmount_showsAmountWithUnknownRecipient() {
        val record = pendingRecord(toAddress = "", amount = BigDecimal.ONE)
        val item = transactionInfoItem(
            record = record,
            offlineStatus = ColoredValue("Sent", ColorName.Remus),
        )

        val sections = TransactionInfoViewItemFactory(
            offlineOperationGate = mockk<OfflineOperationGate>(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.Bitcoin,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(item)

        val amount = sections.first().first() as TransactionInfoViewItem.Amount
        // The recipient keeps the address row's place, right after the amount and before the rate.
        val recipient = sections.first()[1] as TransactionInfoViewItem.Value
        assertEquals("-1 BTC", amount.coinValue.value)
        assertEquals(Translator.getString(Res.string.TransactionInfo_To), recipient.title)
        assertEquals("---", recipient.value)
    }

    @Test
    fun getSendSectionItems_satsChosen_onlyBitcoinChainAmountIsInSats() {
        useRealCoinFormatter()
        unitProvider.bitcoinUnitFlow.value = BitcoinUnit.Sats

        assertEquals("-384,304 sats", sentAmount(BlockchainType.Bitcoin))
        assertEquals("-0.00384304 BTC", sentAmount(BlockchainType.Thorchain))
    }

    private fun sentAmount(blockchainType: BlockchainType): String {
        val token = pendingRecord("to").token.copy(blockchain = Blockchain(blockchainType, blockchainType.uid, null))
        return TransactionViewItemFactoryHelper.getSendSectionItems(
            value = TransactionValue.CoinValue(token, BigDecimal("-0.00384304")),
            toAddress = null,
            coinPrice = null,
            hideAmount = false,
            blockchainType = blockchainType,
        ).filterIsInstance<TransactionInfoViewItem.Amount>().single().coinValue.value
    }

    @Test
    fun getSwapProviderAmountSectionItems_satsChosen_amountsInSatsAndRateInBtc() {
        useRealCoinFormatter()
        unitProvider.bitcoinUnitFlow.value = BitcoinUnit.Sats

        assertEquals(
            listOf("1,000,000 sats", "900,000 sats", "1 ETH = 0.0045 BTC"),
            swapAmountValues(BlockchainType.Bitcoin),
        )
        assertEquals(
            listOf("0.01 BTC", "0.009 BTC", "1 ETH = 0.0045 BTC"),
            swapAmountValues(BlockchainType.Thorchain),
        )
    }

    private fun swapAmountValues(blockchainTypeOut: BlockchainType) =
        TransactionViewItemFactoryHelper.getSwapProviderAmountSectionItems(
            amountOut = BigDecimal("0.01"),
            amountOutReal = BigDecimal("0.009"),
            amountIn = BigDecimal("2"),
            coinCodeOut = "BTC",
            coinCodeIn = "ETH",
            blockchainTypeOut = blockchainTypeOut,
            hideAmount = false,
        ).map {
            when (it) {
                is TransactionInfoViewItem.ValueClickable -> it.value
                is TransactionInfoViewItem.ValueColored -> it.value
                is TransactionInfoViewItem.Value -> it.value
                else -> error("Unexpected row $it")
            }
        }

    @Test
    fun getViewItemSections_pendingWithoutRecipient_hasNoAddressRow() {
        val sections = TransactionInfoViewItemFactory(
            offlineOperationGate = mockk<OfflineOperationGate>(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.Thorchain,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(transactionInfoItem(pendingRecord(toAddress = "", amount = BigDecimal.ONE)))

        assertTrue(sections.flatten().none { it is TransactionInfoViewItem.Address })
    }

    @Test
    fun getReceiveSectionItems_knownAddress_showsLabelInTitleAndKeepsFullAddress() {
        every {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        } returns "Token Bridge"

        val items = TransactionViewItemFactoryHelper.getReceiveSectionItems(
            value = tokenValue(),
            fromAddress = BRIDGE_ADDRESS,
            toAddress = null,
            coinPrice = null,
            hideAmount = false,
            blockchainType = BlockchainType.BinanceSmartChain,
        )

        val address = items.filterIsInstance<TransactionInfoViewItem.Address>().single()
        assertEquals(BRIDGE_ADDRESS, address.value)
        assertEquals(false, address.showAdd)
        assertEquals(true, address.title.endsWith(" · Token Bridge"))
        assertEquals(true, address.collapseAddress)
    }

    @Test
    fun getSendSectionItems_knownAddress_showsLabelInTitleAndKeepsFullAddress() {
        every {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        } returns "Token Bridge"

        val items = TransactionViewItemFactoryHelper.getSendSectionItems(
            value = tokenValue(),
            toAddress = listOf(BRIDGE_ADDRESS),
            coinPrice = null,
            hideAmount = false,
            blockchainType = BlockchainType.BinanceSmartChain,
        )

        val address = items.filterIsInstance<TransactionInfoViewItem.Address>().single()
        assertEquals(BRIDGE_ADDRESS, address.value)
        assertEquals(false, address.showAdd)
        assertEquals(true, address.title.endsWith(" · Token Bridge"))
    }

    @Test
    fun getReceiveSectionItems_solanaNftWithoutName_showsMintWithPlaceholder() {
        val amount = solanaNftAmount(tokenName = null)

        assertEquals("#NFT_MINT", amount.nftName)
        assertNull(amount.iconUrl)
        assertEquals(Res.drawable.icon_24_nft_placeholder, amount.iconPlaceholder)
    }

    @Test
    fun getReceiveSectionItems_solanaNftWithName_showsName() {
        assertEquals("Mad Lad", solanaNftAmount(tokenName = "Mad Lad").nftName)
    }

    @Test
    fun getApproveSectionItems_knownSpender_showsLabelInTitle() {
        every {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        } returns "Token Bridge"

        val items = TransactionViewItemFactoryHelper.getApproveSectionItems(
            value = tokenValue(),
            coinPrice = null,
            spenderAddress = BRIDGE_ADDRESS,
            hideAmount = false,
            blockchainType = BlockchainType.BinanceSmartChain,
        )

        val address = items.filterIsInstance<TransactionInfoViewItem.Address>().single()
        assertEquals(true, address.title.endsWith(" · Token Bridge"))
        assertEquals(false, address.showAdd)
    }

    @Test
    fun getSendSectionItems_moneroAmountWithSixDecimals_showsExactAmount() {
        useRealCoinFormatter()

        val items = TransactionViewItemFactoryHelper.getSendSectionItems(
            value = TransactionValue.CoinValue(moneroToken, BigDecimal("-0.044909")),
            toAddress = null,
            coinPrice = null,
            hideAmount = false,
            blockchainType = BlockchainType.Monero,
        )

        val amount = items.filterIsInstance<TransactionInfoViewItem.Amount>().single()
        assertEquals("-0.044909 XMR", amount.coinValue.value)
    }

    @Test
    fun getApproveSectionItems_finiteAmountWithSixDecimals_showsExactAmount() {
        useRealCoinFormatter()

        val items = TransactionViewItemFactoryHelper.getApproveSectionItems(
            value = tokenValue(value = BigDecimal("12.345678")),
            coinPrice = null,
            spenderAddress = BRIDGE_ADDRESS,
            hideAmount = false,
            blockchainType = BlockchainType.BinanceSmartChain,
        )

        val amount = items.filterIsInstance<TransactionInfoViewItem.Amount>().single()
        assertEquals("12.345678 COSA", amount.coinValue.value)
    }

    @Test
    fun getSendSectionItems_contactAndLabelExist_keepsContactPriority() {
        val contact = mockk<Contact>(relaxed = true)
        every {
            contactsRepository.getContactsFiltered(
                BlockchainType.BinanceSmartChain,
                addressQuery = BRIDGE_ADDRESS,
            )
        } returns listOf(contact)

        val items = TransactionViewItemFactoryHelper.getSendSectionItems(
            value = tokenValue(),
            toAddress = listOf(BRIDGE_ADDRESS),
            coinPrice = null,
            hideAmount = false,
            blockchainType = BlockchainType.BinanceSmartChain,
        )

        val address = items.filterIsInstance<TransactionInfoViewItem.Address>().single()
        assertEquals(false, address.title.contains("Token Bridge"))
        assertEquals(false, address.showAdd)
        assertEquals(false, address.collapseAddress)
        assertEquals(
            contact,
            items.filterIsInstance<TransactionInfoViewItem.ContactItem>().single().contact,
        )
        verify(exactly = 0) {
            addressLabelManager.label(BlockchainType.BinanceSmartChain, BRIDGE_ADDRESS)
        }
    }

    @Test
    fun getSwapDetailsSectionItems_completeValues_preservesBothPriceDirections() {
        val items = TransactionViewItemFactoryHelper.getSwapDetailsSectionItems(
            rates = emptyMap(),
            exchangeAddress = BRIDGE_ADDRESS,
            valueOut = tokenValue(code = "OUT", value = BigDecimal.TEN),
            valueIn = tokenValue(code = "IN", value = BigDecimal("20")),
            blockchainType = BlockchainType.BinanceSmartChain,
            providerName = "Provider",
        )

        val prices = items.filterIsInstance<TransactionInfoViewItem.PriceWithToggle>().single()
        assertEquals("OUT = 2 IN", prices.valueOne)
        assertEquals("IN = 0.5 OUT", prices.valueTwo)
    }

    @Test
    fun getStatusSectionItems_thorchainOutgoingWithFee_showsFeeRow() {
        val values = thorchainStatusItems(TransactionValue.CoinValue(runeToken, BigDecimal("0.02")))
            .filterIsInstance<TransactionInfoViewItem.Value>()

        assertEquals(2, values.size)
        assertEquals("0.02 RUNE", values.last().value)
    }

    @Test
    fun getStatusSectionItems_thorchainWithoutFee_hasNoFeeRow() {
        val values = thorchainStatusItems(fee = null).filterIsInstance<TransactionInfoViewItem.Value>()

        // only the date row
        assertEquals(1, values.size)
    }

    @Test
    fun getStatusSectionItems_foreignEvmRecord_showsInitiatorAddress() {
        val items = evmStatusItems(foreignEvmRecord(foreign = true, initiator = RELAYER_ADDRESS))

        val initiator = items.filterIsInstance<TransactionInfoViewItem.Address>().single {
            it.title == Translator.getString(Res.string.transaction_info_initiator)
        }
        assertEquals(RELAYER_ADDRESS, initiator.value)
        assertTrue(initiator.collapseAddress)
        assertEquals(
            false,
            items.filterIsInstance<TransactionInfoViewItem.Value>()
                .any { it.title == Translator.getString(Res.string.TransactionInfo_Fee) }
        )
    }

    @Test
    fun getStatusSectionItems_ownEvmRecord_hasNoInitiatorRow() {
        val items = evmStatusItems(foreignEvmRecord(foreign = false, initiator = null))

        assertEquals(
            false,
            items.filterIsInstance<TransactionInfoViewItem.Address>()
                .any { it.title == Translator.getString(Res.string.transaction_info_initiator) }
        )
    }

    @Test
    fun getViewItemSections_delegationActive_showsWarningSectionAndCollapsedContractRow() {
        val sections = evmViewItemSectionList(
            delegationRecord(delegate = DELEGATE_ADDRESS, isActive = true)
        )

        // The page draws a WarningMessage only when it is the sole item of its section.
        val warning = sections.single { it.any { item -> item is TransactionInfoViewItem.WarningMessage } }
        assertEquals(
            Translator.getString(Res.string.transaction_info_delegation_warning),
            (warning.single() as TransactionInfoViewItem.WarningMessage).message,
        )
        val contractRow = sections.flatten().filterIsInstance<TransactionInfoViewItem.Address>().single {
            it.title == Translator.getString(Res.string.transaction_info_delegation_contract)
        }
        assertEquals(Address(DELEGATE_ADDRESS).eip55, contractRow.value)
        assertTrue(contractRow.collapseAddress)
    }

    @Test
    fun getViewItemSections_delegationNotActive_showsContractRowWithoutWarning() {
        val items = evmViewItemSections(
            delegationRecord(delegate = DELEGATE_ADDRESS, isActive = false)
        )

        assertEquals(emptyList<Any>(), items.filterIsInstance<TransactionInfoViewItem.WarningMessage>())
        assertEquals(
            1,
            items.filterIsInstance<TransactionInfoViewItem.Address>()
                .count { it.title == Translator.getString(Res.string.transaction_info_delegation_contract) }
        )
    }

    @Test
    fun getViewItemSections_delegationRevoked_showsDescriptionOnly() {
        val items = evmViewItemSections(
            delegationRecord(delegate = ZERO_ADDRESS, isActive = false)
        )

        assertEquals(emptyList<Any>(), items.filterIsInstance<TransactionInfoViewItem.WarningMessage>())
        assertEquals(emptyList<Any>(), items.filterIsInstance<TransactionInfoViewItem.Address>())
        assertEquals(
            Translator.getString(Res.string.transactions_account_delegation_revoke),
            items.filterIsInstance<TransactionInfoViewItem.Description>().single().text,
        )
    }

    @Test
    fun getViewItemSections_sponsoredCallWithDelegation_showsTransferAndDelegationSections() {
        val items = evmViewItemSections(
            sponsoredCallRecordWithDelegation(delegate = DELEGATE_ADDRESS, isActive = true)
        )

        assertEquals(
            1,
            items.filterIsInstance<TransactionInfoViewItem.Amount>().size
        )
        assertEquals(
            1,
            items.filterIsInstance<TransactionInfoViewItem.WarningMessage>().size
        )
        assertEquals(
            1,
            items.filterIsInstance<TransactionInfoViewItem.Address>()
                .count { it.title == Translator.getString(Res.string.transaction_info_delegation_contract) }
        )
    }

    @Test
    fun getViewItemSections_evmLiquidityOperation_showsLiquidityTitleAsOperationType() {
        val items = evmViewItemSections(liquidityContractCall())

        val transactionItem = items.filterIsInstance<TransactionInfoViewItem.Transaction>().single()
        assertEquals(Translator.getString(Res.string.transactions_liquidity_removed), transactionItem.leftValue)
    }

    @Test
    fun getViewItemSections_tonLiquidityOperation_prependsTitleSectionWithProtocol() {
        val sections = TransactionInfoViewItemFactory(
            offlineOperationGate = mockk(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.Ton,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(transactionInfoItem(tonLiquidityRecord()))

        val first = sections.first().single() as TransactionInfoViewItem.Transaction
        assertEquals(Translator.getString(Res.string.transactions_liquidity_removed), first.leftValue)
        assertEquals("", first.rightValue)
    }

    private fun tonLiquidityRecord() =
        tonRecord(liquidityOperation = LiquidityOperation(LiquidityOperation.Direction.Remove, failed = false))

    private fun tonRecord(
        actions: List<TonTransactionRecord.Action> = emptyList(),
        liquidityOperation: LiquidityOperation? = null,
    ) = TonTransactionRecord(
        source = mockk<TransactionSource>(relaxed = true) {
            every { blockchain } returns mockk(relaxed = true) { every { type } returns BlockchainType.Ton }
        },
        event = Event("ton-event", 1L, 1_000L, false, false, 0L, emptyList()),
        token = mockk<Token>(relaxed = true),
        actions = actions,
        liquidityOperation = liquidityOperation,
    )

    private fun liquidityContractCall(): EvmTransactionRecord {
        every { addressLabelManager.label(BlockchainType.BinanceSmartChain, any()) } returns null
        return EvmTransactionRecord(
            transaction = mockk<EvmKitTransaction>(relaxed = true) {
                every { hashString } returns "0xliquidity"
                every { timestamp } returns 1_000L
                every { isFailed } returns false
            },
            token = mockk<Token>(relaxed = true),
            source = mockk<TransactionSource>(relaxed = true) {
                every { blockchain } returns mockk(relaxed = true) {
                    every { type } returns BlockchainType.BinanceSmartChain
                }
            },
            protected = false,
            transactionRecordType = TransactionRecordType.EVM_CONTRACT_CALL,
            contractAddress = BRIDGE_ADDRESS,
            method = "Multicall",
            incomingEvents = emptyList(),
            outgoingEvents = emptyList(),
            liquidityOperation = LiquidityOperation(LiquidityOperation.Direction.Remove, failed = false),
        )
    }

    private fun evmViewItemSections(record: EvmTransactionRecord): List<TransactionInfoViewItem> =
        evmViewItemSectionList(record).flatten()

    private fun evmViewItemSectionList(record: EvmTransactionRecord): List<List<TransactionInfoViewItem>> =
        TransactionInfoViewItemFactory(
            offlineOperationGate = mockk(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.BinanceSmartChain,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(transactionInfoItem(record))

    private fun delegationRecord(delegate: String, isActive: Boolean): EvmTransactionRecord {
        every { addressLabelManager.label(BlockchainType.BinanceSmartChain, Address(delegate).eip55) } returns null
        return EvmTransactionRecord(
            transaction = mockk<EvmKitTransaction>(relaxed = true) {
                every { hashString } returns "0xdelegation-$delegate-$isActive"
                every { timestamp } returns 1_000L
                every { isFailed } returns false
                every { accountDelegation } returns AccountDelegation(Address(delegate), isActive)
            },
            token = mockk<Token>(relaxed = true),
            source = mockk<TransactionSource>(relaxed = true) {
                every { blockchain } returns mockk(relaxed = true) {
                    every { type } returns BlockchainType.BinanceSmartChain
                }
            },
            protected = false,
            transactionRecordType = TransactionRecordType.EVM_ACCOUNT_DELEGATION,
        )
    }

    private fun sponsoredCallRecordWithDelegation(delegate: String, isActive: Boolean): EvmTransactionRecord {
        every { addressLabelManager.label(BlockchainType.BinanceSmartChain, Address(delegate).eip55) } returns null
        return EvmTransactionRecord(
            transaction = mockk<EvmKitTransaction>(relaxed = true) {
                every { hashString } returns "0xsponsored-$delegate-$isActive"
                every { timestamp } returns 1_000L
                every { isFailed } returns false
                every { accountDelegation } returns AccountDelegation(Address(delegate), isActive)
            },
            token = mockk<Token>(relaxed = true),
            source = mockk<TransactionSource>(relaxed = true) {
                every { blockchain } returns mockk(relaxed = true) {
                    every { type } returns BlockchainType.BinanceSmartChain
                }
            },
            protected = false,
            transactionRecordType = TransactionRecordType.EVM_EXTERNAL_CONTRACT_CALL,
            incomingEvents = emptyList(),
            outgoingEvents = listOf(
                TransferEvent(
                    address = BRIDGE_ADDRESS,
                    addressForIncomingAddress = null,
                    value = TransactionValue.TokenValue(
                        tokenName = "Cosanta",
                        tokenCode = "COSA",
                        tokenDecimals = 8,
                        value = BigDecimal("-1"),
                    ),
                )
            ),
        )
    }

    private fun evmStatusItems(record: EvmTransactionRecord) =
        TransactionViewItemFactoryHelper.getStatusSectionItems(
            transaction = record,
            status = TransactionStatus.Completed,
            rates = emptyMap(),
            blockchainType = BlockchainType.BinanceSmartChain,
            hideSensitiveInfo = false,
        )

    private fun foreignEvmRecord(foreign: Boolean, initiator: String?): EvmTransactionRecord {
        every { addressLabelManager.label(BlockchainType.BinanceSmartChain, RELAYER_ADDRESS) } returns null
        return EvmTransactionRecord(
            transaction = mockk<EvmKitTransaction>(relaxed = true) {
                every { hashString } returns "0xabc"
                every { transactionIndex } returns 1
                every { blockNumber } returns 100L
                every { timestamp } returns 1_000L
                every { isFailed } returns false
            },
            token = mockk<Token>(relaxed = true),
            source = mockk<TransactionSource>(relaxed = true) {
                every { blockchain } returns mockk(relaxed = true) {
                    every { type } returns BlockchainType.BinanceSmartChain
                }
            },
            protected = false,
            transactionRecordType = TransactionRecordType.EVM_EXTERNAL_CONTRACT_CALL,
            incomingEvents = emptyList(),
            outgoingEvents = emptyList(),
            foreignTransaction = foreign,
            initiator = initiator,
        )
    }

    private fun thorchainStatusItems(fee: TransactionValue?) =
        TransactionViewItemFactoryHelper.getStatusSectionItems(
            transaction = ThorchainTransactionRecord(
                uid = "HASH-rune",
                transaction = Transaction("HASH", 1, 1_000L, "send", "success", null, emptyList(), emptyList()),
                spam = false,
                source = TransactionSource(runeToken.blockchain, mockk<Account>(relaxed = true), null),
                token = runeToken,
                type = ThorchainTransactionRecord.Type.Outgoing(
                    TransactionValue.CoinValue(runeToken, BigDecimal.ONE.negate()),
                    to = null,
                    sentToSelf = false,
                ),
                fee = fee,
            ),
            status = TransactionStatus.Completed,
            rates = emptyMap(),
            blockchainType = BlockchainType.Thorchain,
            hideSensitiveInfo = false,
        )

    @Test
    fun getViewItemSections_beamDirections_preservesSignAndPrivacy() {
        BeamTransactionDirection.entries.forEach { direction ->
            val items = beamItems(beamHistoryRecord(direction = direction))
            // The BEAM-specific direction header is gone; the shared amount row carries the title.
            assertEquals(false, items.any { it is TransactionInfoViewItem.Transaction })
            val amount = items.filterIsInstance<TransactionInfoViewItem.Amount>().single()
            // Self goes through the shared send builder with sentToSelf, which renders unsigned.
            val expectedAmount = when (direction) {
                BeamTransactionDirection.Incoming -> "+1 BEAM"
                BeamTransactionDirection.Outgoing -> "-1 BEAM"
                BeamTransactionDirection.Self -> "1 BEAM"
            }
            assertEquals(expectedAmount, amount.coinValue.value)
            // No counterparty in this fixture, so no address row is fabricated.
            assertEquals(false, items.any { it is TransactionInfoViewItem.Address })
            assertEquals(false, items.any { it is TransactionInfoViewItem.Explorer })
            assertEquals("transaction-id",
                items.filterIsInstance<TransactionInfoViewItem.TransactionHash>().single().transactionHash)
            val values = items.filterIsInstance<TransactionInfoViewItem.Value>()
            // "Unknown" must no longer be rendered as a counterparty anywhere in the section.
            assertEquals(false, values.any {
                it.value == Translator.getString(Res.string.transaction_swap_status_unknown)
            })
            // The fee row is the sender's cost, so it is present for everything but Incoming.
            assertEquals(direction != BeamTransactionDirection.Incoming,
                values.any { it.value == "0.000001 BEAM" })
            assertEquals(true, values.any { it.value == "kernel-id" })
        }
    }

    @Test
    fun getViewItemSections_beamCounterparty_rendersAddressRowOrOmitsIt() {
        val endpoint = "3ZkVRpXZ7dJqQFHRzWq2SbWUzB1xJz9Mk6uQnD4Yc7Tt"
        val token = "6xfHF7nkBSTHkLYGCcCFHhUgbDzoBXTGevBgHzHRSXjcPbPSAJU"
        // The relaxed mock answers "" rather than null, which reads as "a label exists" and would
        // append it to the title; these addresses are deliberately unlabelled.
        every { addressLabelManager.label(any(), any()) } returns null

        val incoming = beamItems(beamHistoryRecord(
            direction = BeamTransactionDirection.Incoming, counterparty = endpoint))
        val fromRow = incoming.filterIsInstance<TransactionInfoViewItem.Address>().single()
        assertEquals(Translator.getString(Res.string.TransactionInfo_From), fromRow.title)
        assertEquals(endpoint, fromRow.value)

        val outgoing = beamItems(beamHistoryRecord(
            direction = BeamTransactionDirection.Outgoing, counterparty = token))
        val toRow = outgoing.filterIsInstance<TransactionInfoViewItem.Address>().single()
        assertEquals(Translator.getString(Res.string.TransactionInfo_To), toRow.title)
        assertEquals(token, toRow.value)

        // An anonymous sender is protocol-sanctioned: omit the row rather than invent a placeholder.
        val anonymous = beamItems(beamHistoryRecord(
            direction = BeamTransactionDirection.Incoming, counterparty = null))
        assertEquals(false, anonymous.any { it is TransactionInfoViewItem.Address })
        assertEquals(false, anonymous.filterIsInstance<TransactionInfoViewItem.Value>().any {
            it.value == Translator.getString(Res.string.transaction_swap_status_unknown)
        })
    }

    @Test
    fun getViewItemSections_beamAddressRow_isCollapsedWhileOtherChainsAreNot() {
        // Without this the relaxed mock reports a label for every address, which collapses them all
        // and would make the non-BEAM half of this test pass for the wrong reason.
        every { addressLabelManager.label(any(), any()) } returns null
        val beamRow = beamItems(beamHistoryRecord(
            direction = BeamTransactionDirection.Outgoing,
            counterparty = "6xfHF7nkBSTHkLYGCcCFHhUgbDzoBXTGevBgHzHRSXjcPbPSAJU",
        )).filterIsInstance<TransactionInfoViewItem.Address>().single()
        // A BEAM Offline token runs to ~3200 characters, so it must never render in full.
        assertEquals(true, beamRow.collapseAddress)

        // Regression guard: an unlabelled address on another chain keeps the shared default.
        val otherChain = TransactionViewItemFactoryHelper.getSendSectionItems(
            value = tokenValue(code = "ETH", value = BigDecimal.ONE),
            toAddress = listOf(BRIDGE_ADDRESS),
            coinPrice = null,
            hideAmount = false,
            sentToSelf = false,
            blockchainType = BlockchainType.Ethereum,
        ).filterIsInstance<TransactionInfoViewItem.Address>().single()
        assertEquals(false, otherChain.collapseAddress)
    }

    @Test
    fun getViewItemSections_beamIncoming_omitsTheFeeRow() {
        val feeTitle = Translator.getString(Res.string.TransactionInfo_Fee)
        val feeRows = { direction: BeamTransactionDirection ->
            beamItems(beamHistoryRecord(direction = direction))
                .filterIsInstance<TransactionInfoViewItem.Value>()
                .count { it.title == feeTitle }
        }

        // The receiving wallet does not pay this fee, so the row must not appear in its own section.
        assertEquals(0, feeRows(BeamTransactionDirection.Incoming))
        assertEquals(1, feeRows(BeamTransactionDirection.Outgoing))
        assertEquals(1, feeRows(BeamTransactionDirection.Self))
    }

    @Test
    fun beamInFlightStatuses_haveStrictlyIncreasingProgress() {
        val progress = { status: BeamTransactionStatus ->
            val mapped = beamHistoryRecord(status = status).status(null)
            assertEquals(true, mapped is TransactionStatus.Processing)
            (mapped as TransactionStatus.Processing).progress
        }

        val inProgress = progress(BeamTransactionStatus.InProgress)
        val registering = progress(BeamTransactionStatus.Registering)
        val confirming = progress(BeamTransactionStatus.Confirming)

        // Strict inequality is what makes this bite: a single shared value would satisfy <=.
        assertEquals(true, inProgress < registering)
        assertEquals(true, registering < confirming)
        assertEquals(true, confirming < 1f)
    }

    @Test
    fun getViewItemSections_beamStatusesWithOldProofHeight_preservesSdkState() {
        // Default direction is Outgoing; InProgress for Outgoing is covered separately below.
        val titles = mapOf(
            BeamTransactionStatus.Pending to Res.string.Transactions_Pending,
            BeamTransactionStatus.InProgress to Res.string.beam_history_waiting_for_receiver,
            BeamTransactionStatus.Registering to Res.string.beam_history_registering,
            BeamTransactionStatus.Confirming to Res.string.transaction_swap_status_confirming,
            BeamTransactionStatus.Completed to Res.string.Transactions_Completed,
            BeamTransactionStatus.Failed to Res.string.Transactions_Failed,
            BeamTransactionStatus.Canceled to Res.string.beam_history_canceled,
            BeamTransactionStatus.Unknown to Res.string.transaction_swap_status_unknown,
        )
        assertEquals(BeamTransactionStatus.entries.toSet(), titles.keys)
        titles.forEach { (status, title) ->
            val items = beamItems(beamHistoryRecord(status = status))
            val statusItem = items.filterIsInstance<TransactionInfoViewItem.Value>().single {
                it.title == Translator.getString(Res.string.TransactionInfo_Status)
            }
            assertEquals(Translator.getString(title), statusItem.value)
            assertEquals(false, items.any { it is TransactionInfoViewItem.Status })
        }
    }

    @Test
    fun getViewItemSections_beamInProgressByDirection_showsWaitingForCounterparty() {
        val titles = mapOf(
            BeamTransactionDirection.Outgoing to Res.string.beam_history_waiting_for_receiver,
            BeamTransactionDirection.Incoming to Res.string.beam_history_waiting_for_sender,
            BeamTransactionDirection.Self to Res.string.beam_history_in_progress,
        )
        titles.forEach { (direction, title) ->
            val items = beamItems(beamHistoryRecord(direction = direction, status = BeamTransactionStatus.InProgress))
            val statusItem = items.filterIsInstance<TransactionInfoViewItem.Value>().single {
                it.title == Translator.getString(Res.string.TransactionInfo_Status)
            }
            assertEquals(Translator.getString(title), statusItem.value)
        }
    }

    @Test
    fun getViewItemSections_beamFailedWithTransactionExpired_showsExpiredStatusAndReason() {
        val items = beamItems(beamHistoryRecord(
            status = BeamTransactionStatus.Failed, failureReason = "TransactionExpired"
        )).filterIsInstance<TransactionInfoViewItem.Value>()
        val statusItem = items.single { it.title == Translator.getString(Res.string.TransactionInfo_Status) }
        assertEquals(Translator.getString(Res.string.beam_history_expired), statusItem.value)
        assertEquals(Translator.getString(Res.string.beam_history_expired), items.single {
            it.title == Translator.getString(Res.string.beam_history_failure_reason)
        }.value)
    }

    @Test
    fun getViewItemSections_beamFailedWithKnownReasons_mapsReasonToFriendlyText() {
        val reasons = mapOf(
            "Canceled" to Res.string.beam_history_canceled,
            "ExpiredAddressProvided" to Res.string.beam_history_address_expired,
            "NoInputs" to Res.string.Swap_ErrorInsufficientBalance,
        )
        reasons.forEach { (failureReason, title) ->
            val items = beamItems(beamHistoryRecord(
                status = BeamTransactionStatus.Failed, failureReason = failureReason
            )).filterIsInstance<TransactionInfoViewItem.Value>()
            assertEquals(Translator.getString(title), items.single {
                it.title == Translator.getString(Res.string.beam_history_failure_reason)
            }.value)
        }
    }

    @Test
    fun getViewItemSections_beamFailedWithoutKernel_showsReasonAndOmitsKernel() {
        val items = beamItems(beamHistoryRecord(
            status = BeamTransactionStatus.Failed, kernelId = null, failureReason = "Transaction expired"
        )).filterIsInstance<TransactionInfoViewItem.Value>()
        assertEquals("Transaction expired", items.single {
            it.title == Translator.getString(Res.string.beam_history_failure_reason)
        }.value)
        assertEquals(false, items.any { it.title == Translator.getString(Res.string.beam_history_kernel_id) })
    }

    @Test
    fun getViewItemSections_beamHidden_masksAmountsAndIdentifiersButKeepsCopyableHash() {
        val items = beamItems(beamHistoryRecord(failureReason = "Transaction expired"), hideAmount = true)
        assertEquals("*****", items.filterIsInstance<TransactionInfoViewItem.Amount>().single().coinValue.value)
        // The hash row masks itself on screen, but copy and share need the real value.
        assertEquals("transaction-id",
            items.filterIsInstance<TransactionInfoViewItem.TransactionHash>().single().transactionHash)
        val sensitiveTitles = listOf(
            Res.string.TransactionInfo_Fee, Res.string.beam_history_kernel_id, Res.string.beam_history_failure_reason
        ).map { Translator.getString(it) }
        val sensitiveValues = items.filterIsInstance<TransactionInfoViewItem.Value>().filter {
            it.title in sensitiveTitles
        }
        assertEquals(3, sensitiveValues.size)
        assertEquals(true, sensitiveValues.all { it.value == "*****" })
    }

    @Test
    fun getViewItemSections_beamOwnWaitingTransfer_offersCancelWithItsDescription() {
        val statuses = listOf(BeamTransactionStatus.Pending, BeamTransactionStatus.InProgress)
        statuses.forEach { status ->
            val items = beamCancellableItems(beamHistoryRecord(status = status))
            val cancel = items.filterIsInstance<TransactionInfoViewItem.BeamCancel>().single()
            assertEquals("transaction-id", cancel.transactionHash)
            assertEquals(OperationAvailability.Available, cancel.availability)
            assertEquals(beamWallet, cancel.wallet)
            assertEquals(
                Translator.getString(Res.string.beam_cancel_description),
                items.filterIsInstance<TransactionInfoViewItem.Description>().single().text,
            )
        }
    }

    @Test
    fun getViewItemSections_beamTransferCoreCannotCancel_omitsTheCancelRow() {
        val records = listOf(
            beamHistoryRecord(direction = BeamTransactionDirection.Incoming, status = BeamTransactionStatus.InProgress),
            beamHistoryRecord(status = BeamTransactionStatus.Registering),
            beamHistoryRecord(status = BeamTransactionStatus.Confirming),
            beamHistoryRecord(status = BeamTransactionStatus.Completed),
            beamHistoryRecord(status = BeamTransactionStatus.Canceled),
        )
        records.forEach { record ->
            assertEquals(
                emptyList<TransactionInfoViewItem.BeamCancel>(),
                beamCancellableItems(record).filterIsInstance<TransactionInfoViewItem.BeamCancel>(),
            )
        }
    }

    // Offline mode keeps the row clickable: the tap opens the recovery sheet instead of cancelling.
    @Test
    fun getViewItemSections_beamWaitingTransferOffline_keepsTheCancelRowBlocked() {
        val items = beamCancellableItems(
            beamInteractiveHistoryRecord(), operationAvailability = OperationAvailability.BlockedOffline
        )
        assertEquals(
            OperationAvailability.BlockedOffline,
            items.filterIsInstance<TransactionInfoViewItem.BeamCancel>().single().availability,
        )
    }

    @Test
    fun getViewItemSections_beamWaitingTransferWithoutWallet_omitsTheCancelRow() {
        val items = beamItems(beamInteractiveHistoryRecord())
        assertEquals(
            emptyList<TransactionInfoViewItem.BeamCancel>(),
            items.filterIsInstance<TransactionInfoViewItem.BeamCancel>(),
        )
    }

    @Test
    fun getViewItemSections_speedUpUnavailable_hasNoSpeedUp() {
        val items = speedUpItems(pendingEvmRecord(), speedUpWallet = null)

        assertTrue(items.none { it is TransactionInfoViewItem.SpeedUpCancel })
    }

    @Test
    fun getViewItemSections_speedUpOfBitcoinTransaction_hasNoDescription() {
        val record = bitcoinRecord(recordType = TransactionRecordType.BITCOIN_OUTGOING)

        val items = speedUpItems(record, speedUpWallet = beamWallet)

        assertEquals(1, items.count { it is TransactionInfoViewItem.SpeedUpCancel })
        assertEquals(0, items.count { it is TransactionInfoViewItem.Description })
    }

    @Test
    fun getViewItemSections_bitcoinFeeRate_isShownOnlyForOutgoingBitcoinAndLitecoin() {
        every { numberFormatter.format(any(), any(), any(), any(), any()) } answers { "${firstArg<Number>()}" }
        fun rateRows(type: TransactionRecordType, network: BlockchainType = BlockchainType.Bitcoin) =
            bitcoinSections(bitcoinRecord(recordType = type, feeRate = FeeRate(837), network = network)).flatten()
                .filterIsInstance<TransactionInfoViewItem.Value>()
                .filter { it.title == Translator.getString(Res.string.fee_rate) }

        assertTrue(rateRows(TransactionRecordType.BITCOIN_OUTGOING).single().value.contains("0.837"))
        assertEquals(1, rateRows(TransactionRecordType.BITCOIN_OUTGOING, BlockchainType.Litecoin).size)
        assertEquals(0, rateRows(TransactionRecordType.BITCOIN_INCOMING).size)
        assertEquals(0, rateRows(TransactionRecordType.BITCOIN_OUTGOING, BlockchainType.Dogecoin).size)
    }

    @Test
    fun getViewItemSections_speedUpOfEvmTransaction_isFollowedByDescription() {
        val record = pendingEvmRecord()

        val items = speedUpItems(record, speedUpWallet = beamWallet)

        val speedUp = items.filterIsInstance<TransactionInfoViewItem.SpeedUpCancel>().single()
        assertSame(record, speedUp.record)
        assertSame(beamWallet, speedUp.wallet)
        assertTrue(items[items.indexOf(speedUp) + 1] is TransactionInfoViewItem.Description)
    }

    @Test
    fun getViewItemSections_swapWithExactDuration_showsRoundedDuration() {
        stubDurationPatterns()

        assertEquals("1h 2m 3s", swapDurationRow(SwapDuration(3_722_600L, approximate = false))?.value)
    }

    @Test
    fun getViewItemSections_swapWithApproximateDuration_showsTildePrefix() {
        stubDurationPatterns()
        stubPattern(Res.string.swap_duration_approximate, "~%1\$s")

        assertEquals("~1m 5s", swapDurationRow(SwapDuration(65_000L, approximate = true))?.value)
    }

    @Test
    fun getViewItemSections_swapWithoutDuration_hasNoSwapDurationRow() {
        assertNull(swapDurationRow(null))
    }

    @Test
    fun getViewItemSections_swapInProgressWithoutRealAmount_showsAwaitingRows() {
        val items = swapItems(externalStatus = TransactionStatus.Processing(0.5f))

        val awaitingTitles = items.filterIsInstance<TransactionInfoViewItem.AwaitingSwapResult>().map { it.title }
        assertEquals(
            listOf(
                Res.string.transaction_info_executed_amount,
                Res.string.TransactionInfo_ExecutedRate,
                Res.string.TransactionInfo_Price,
                Res.string.Swap_PriceImpact,
            ).map { Translator.getString(it) },
            awaitingTitles
        )
        assertTrue(awaitingTitles.none { title -> items.hasRealRow(title) })
    }

    @Test
    fun getViewItemSections_swapFinishedWithoutRealAmount_hidesResultRows() {
        val items = swapItems(externalStatus = TransactionStatus.Completed)

        assertTrue(items.filterIsInstance<TransactionInfoViewItem.AwaitingSwapResult>().isEmpty())
        assertTrue(items.none { it is TransactionInfoViewItem.PriceDeviation })
        assertTrue(items.none { it is TransactionInfoViewItem.PriceWithToggle })
    }

    @Test
    fun getViewItemSections_swapInProgressWithRealAmount_showsRealRows() {
        val items = swapItems(externalStatus = TransactionStatus.Pending, amountOutReal = BigDecimal("9"))

        assertTrue(items.filterIsInstance<TransactionInfoViewItem.AwaitingSwapResult>().isEmpty())
        assertTrue(items.any { it is TransactionInfoViewItem.PriceWithToggle })
    }

    @Test
    fun getViewItemSections_finishedFixedRateSwap_showsDetailsInOrder() {
        val section = swapDetailsSection(
            providerSwapItem.copy(
                fixedRate = true,
                swapAmountOutReal = BigDecimal.TEN,
                swapTransactionStatus = TransactionStatusEnum.FINISHED,
                externalStatus = TransactionStatus.Completed,
                swapDuration = SwapDuration(65_000L, approximate = false),
            )
        )

        assertEquals(
            listOf(
                "price", "deviation", "guaranteed", providerRow, rateRow,
                Translator.getString(Res.string.swap_duration),
            ),
            section.rowNames(),
        )
    }

    @Test
    fun getViewItemSections_fixedRateSwapInProgress_showsPlaceholdersAndGuaranteedAmount() {
        val section = swapDetailsSection(providerSwapItem.copy(fixedRate = true))

        assertEquals(
            listOf(
                "awaiting " + Translator.getString(Res.string.TransactionInfo_Price),
                "awaiting " + Translator.getString(Res.string.Swap_PriceImpact),
                "guaranteed",
                providerRow,
                rateRow,
            ),
            section.rowNames(),
        )
    }

    @Test
    fun getViewItemSections_floatingSwap_hasNoGuaranteedAmountAndNoRateType() {
        val section = swapDetailsSection(
            providerSwapItem.copy(swapAmountOutReal = BigDecimal.TEN, externalStatus = TransactionStatus.Completed)
        )

        assertEquals(listOf("price", "deviation", providerRow), section.rowNames())
    }

    @Test
    fun getViewItemSections_receivedLessThanMarketPrice_showsDeviationFromTheMarketNotFromTheOffer() {
        // 1 BTC of 1000 against 9 ETH of 100; the provider had announced 10 ETH, then 9.
        val section = swapDetailsSection(
            providerSwapItem.copy(swapAmountOut = BigDecimal("9"), swapAmountOutReal = BigDecimal("9"))
        )

        val deviation = section.filterIsInstance<TransactionInfoViewItem.PriceDeviation>().single()
        assertEquals(0, BigDecimal("-10").compareTo(deviation.percent))
    }

    @Test
    fun getViewItemSections_marketRateUnknown_hidesDeviation() {
        val section = swapDetailsSection(
            providerSwapItem.copy(swapAmountOutReal = BigDecimal.TEN, rates = marketRates - "ethereum")
        )

        assertEquals(listOf("price", providerRow), section.rowNames())
    }

    @Test
    fun getViewItemSections_fixedRateSwap_guaranteesTheStoredAmountUnlessHidden() {
        every { numberFormatter.formatFiatFull(any(), any()) } answers { "$${firstArg<BigDecimal>().toPlainString()}" }
        fun guaranteed(hidden: Boolean) =
            swapDetailsSection(providerSwapItem.copy(fixedRate = true, hideAmount = hidden))
                .filterIsInstance<TransactionInfoViewItem.GuaranteedAmount>().single()

        val shown = guaranteed(hidden = false)
        val masked = guaranteed(hidden = true)

        assertEquals("10 ETH" to "$1000", shown.value to shown.fiatValue)
        assertEquals("*****" to "*****", masked.value to masked.fiatValue)
    }

    @Test
    fun getViewItemSections_fixedRateSwapToBitcoinInSats_guaranteesTheAmountInSats() {
        unitProvider.bitcoinUnitFlow.value = BitcoinUnit.Sats

        val guaranteed = swapDetailsSection(
            providerSwapItem.copy(
                fixedRate = true,
                swapAmountOut = BigDecimal("0.5"),
                swapCoinCodeOut = "BTC",
                swapBlockchainTypeOut = BlockchainType.Bitcoin,
            )
        ).filterIsInstance<TransactionInfoViewItem.GuaranteedAmount>().single()

        assertEquals("50000000 sats", guaranteed.value)
    }

    @Test
    fun getViewItemSections_marketRateZero_hidesDeviation() {
        val unpriced = CurrencyValue(marketRates.getValue("ethereum").currency, BigDecimal("0.00"))
        val section = swapDetailsSection(
            providerSwapItem.copy(
                swapAmountOutReal = BigDecimal.TEN,
                rates = marketRates + ("ethereum" to unpriced),
            )
        )

        assertTrue(section.none { it is TransactionInfoViewItem.PriceDeviation })
    }

    @Test
    fun getViewItemSections_evmDexSwap_showsPriceDeviationAndProvider() {
        val section = evmSwapDetails(EvmTransactionRecord.Amount.Exact(tokenValue("ETH", BigDecimal.TEN, "ethereum")))

        assertEquals(listOf("price", "deviation", providerRow), section.rowNames())
    }

    @Test
    fun getViewItemSections_evmDexSwapWithMinimumOnly_hidesDeviation() {
        val minimum = EvmTransactionRecord.Amount.Extremum(tokenValue("ETH", BigDecimal.TEN, "ethereum"))

        val section = evmSwapDetails(minimum)

        assertEquals(listOf("price", providerRow), section.rowNames())
    }

    @Test
    fun getViewItemSections_tonDexSwap_showsPriceDeviationAndRouter() {
        val section = tonSwapDetails(valueOut = BigDecimal.TEN)

        assertEquals(listOf("price", "deviation", providerRow), section.rowNames())
        assertEquals("STON.fi", section.filterIsInstance<TransactionInfoViewItem.Value>().single().value)
    }

    @Test
    fun getViewItemSections_tonDexSwapWithUnknownOutput_hidesDeviation() {
        val section = tonSwapDetails(valueOut = BigDecimal.ZERO)

        assertTrue(section.none { it is TransactionInfoViewItem.PriceDeviation })
    }

    private fun tonSwapDetails(valueOut: BigDecimal): List<TransactionInfoViewItem> {
        val action = TonTransactionRecord.Action(
            TonTransactionRecord.Action.Type.Swap(
                routerName = "STON.fi",
                routerAddress = "router",
                valueIn = tokenValue("BTC", BigDecimal("-1"), "bitcoin"),
                valueOut = tokenValue("ETH", valueOut, "ethereum"),
            ),
            TransactionStatus.Completed,
        )
        val item = transactionInfoItem(tonRecord(actions = listOf(action))).copy(rates = marketRates)
        return swapDetailsSection(item, BlockchainType.Ton)
    }

    @Test
    fun getViewItemSections_floatingSwapOfAnExchangeService_offersItsSupport() {
        val sections = sectionsOf(providerSwapItem.copy(swapTransactionId = "order-1"))

        val row = sections.flatten().filterIsInstance<TransactionInfoViewItem.ProviderSupport>().single()
        assertEquals("order-1", row.support.exchangeId)
    }

    @Test
    fun getViewItemSections_fixedRateSwapOlderThanHalfAnHour_endsWithDelayWarning() {
        // UNKNOWN is a status our app does not know: the swap is not over.
        listOf(TransactionStatusEnum.WAITING, TransactionStatusEnum.EXCHANGING, TransactionStatusEnum.UNKNOWN).forEach {
            val lastSection = sectionsOf(fixedRateSwap(age = 31.minutes, status = it)).last()

            val warning = lastSection.single() as TransactionInfoViewItem.WarningMessage
            assertEquals("string:swap_fixed_rate_delayed_notice:${SwapProvider.CHANGENOW.title}", warning.message)
        }
    }

    @Test
    fun getViewItemSections_fixedRateSwapYoungerThanHalfAnHour_hasNoDelayWarning() {
        assertNoDelayWarning(fixedRateSwap(age = 29.minutes, status = TransactionStatusEnum.WAITING))
    }

    @Test
    fun getViewItemSections_finishedFixedRateSwap_hasNoDelayWarning() {
        listOf(
            TransactionStatusEnum.FINISHED, TransactionStatusEnum.FAILED, TransactionStatusEnum.REFUNDED,
        ).forEach { assertNoDelayWarning(fixedRateSwap(age = 31.minutes, status = it)) }
    }

    @Test
    fun getViewItemSections_oldFloatingSwap_hasNoDelayWarning() {
        assertNoDelayWarning(
            fixedRateSwap(age = 31.minutes, status = TransactionStatusEnum.WAITING).copy(fixedRate = false)
        )
    }

    @Test
    fun getViewItemSections_providerSwap_showsIconOfActualProvider() {
        fun iconOf(provider: SwapProvider, subProviderId: String?) =
            sectionsOf(providerSwapItem.copy(swapProvider = provider, swapSubProviderId = subProviderId)).flatten()
                .filterIsInstance<TransactionInfoViewItem.Provider>().singleOrNull()?.icon

        assertEquals(Res.drawable.ic_change_now, iconOf(SwapProvider.CHANGENOW, null))
        assertEquals(Res.drawable.ic_changelly, iconOf(SwapProvider.PCASH_BACKEND, "changelly"))
        assertEquals(Res.drawable.ic_unstoppable_pegasus, iconOf(SwapProvider.UNSTOPPABLE, "PEGASUS"))
        assertNull(iconOf(SwapProvider.UNSTOPPABLE, "removed"))
    }

    private val providerRow get() = Translator.getString(Res.string.Swap_SwapProvider_Title)
    private val rateRow get() = Translator.getString(Res.string.swap_rate_type)

    private val marketRates = mapOf(
        "bitcoin" to CurrencyValue(Currency("USD", "$", 2), BigDecimal(1000)),
        "ethereum" to CurrencyValue(Currency("USD", "$", 2), BigDecimal(100)),
    )

    private val providerSwapItem
        get() = transactionInfoItem(pendingRecord(toAddress = "")).copy(
            rates = marketRates,
            swapAmountOut = BigDecimal.TEN,
            swapAmountIn = BigDecimal.ONE,
            swapCoinCodeOut = "ETH",
            swapCoinCodeIn = "BTC",
            swapCoinUidOut = "ethereum",
            swapCoinUidIn = "bitcoin",
            swapProvider = SwapProvider.CHANGENOW,
            externalStatus = TransactionStatus.Pending,
        )

    private fun fixedRateSwap(age: Duration, status: TransactionStatusEnum) = providerSwapItem.copy(
        fixedRate = true,
        swapDate = (Clock.System.now() - age).toEpochMilliseconds(),
        swapTransactionStatus = status,
        externalStatus = status.toUniversalStatus(),
    )

    private fun sectionsOf(item: TransactionInfoItem, blockchainType: BlockchainType = BlockchainType.Bitcoin) =
        TransactionInfoViewItemFactory(
            offlineOperationGate = mockk(relaxed = true),
            wallet = null,
            blockchainType = blockchainType,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(item)

    private fun assertNoDelayWarning(item: TransactionInfoItem) {
        assertTrue(sectionsOf(item).flatten().none { it is TransactionInfoViewItem.WarningMessage })
    }

    private fun swapDetailsSection(
        item: TransactionInfoItem,
        blockchainType: BlockchainType = BlockchainType.Bitcoin,
    ) = sectionsOf(item, blockchainType).single { providerRow in it.rowNames() }

    private fun evmSwapDetails(amountOut: EvmTransactionRecord.Amount): List<TransactionInfoViewItem> {
        val record = EvmTransactionRecord(
            transaction = mockk<EvmKitTransaction>(relaxed = true) { every { hashString } returns "0xabc" },
            token = mockk<Token>(relaxed = true),
            source = mockk<TransactionSource>(relaxed = true) {
                every { blockchain } returns mockk(relaxed = true) {
                    every { type } returns BlockchainType.BinanceSmartChain
                }
            },
            protected = false,
            transactionRecordType = TransactionRecordType.EVM_SWAP,
            exchangeAddress = BRIDGE_ADDRESS,
            amountIn = EvmTransactionRecord.Amount.Exact(tokenValue("BTC", BigDecimal("-1"), "bitcoin")),
            amountOut = amountOut,
        )
        return swapDetailsSection(
            transactionInfoItem(record).copy(rates = marketRates),
            BlockchainType.BinanceSmartChain,
        )
    }

    private fun List<TransactionInfoViewItem>.rowNames() = mapNotNull {
        when (it) {
            is TransactionInfoViewItem.PriceWithToggle -> "price"
            is TransactionInfoViewItem.PriceDeviation -> "deviation"
            is TransactionInfoViewItem.GuaranteedAmount -> "guaranteed"
            is TransactionInfoViewItem.AwaitingSwapResult -> "awaiting ${it.title}"
            is TransactionInfoViewItem.Provider -> providerRow
            is TransactionInfoViewItem.Value -> it.title
            else -> null
        }
    }

    private fun List<TransactionInfoViewItem>.hasRealRow(title: String) = any {
        (it is TransactionInfoViewItem.Value && it.title == title) ||
            (it is TransactionInfoViewItem.ValueClickable && it.title == title) ||
            (it is TransactionInfoViewItem.ValueColored && it.title == title) ||
            (it is TransactionInfoViewItem.PriceWithToggle && it.title == title)
    }

    @Test
    fun getViewItemSections_unstoppableSwapWithProgress_showsStepOfRow() {
        val row = unstoppableItems(swapProgress = SwapProgressSummary(2, 3, allCompleted = false))
            .filterIsInstance<TransactionInfoViewItem.SwapProgress>().single()

        assertEquals("string:swap_progress_step_of:2, 3", row.value)
        assertEquals(1000L, row.swapDate)
    }

    @Test
    fun getViewItemSections_unstoppableSwap_progressRowCarriesRecordAndWalletUid() {
        val row = unstoppableItems().filterIsInstance<TransactionInfoViewItem.SwapProgress>().single()

        assertEquals("offline-signed:hash", row.transactionUid)
        assertEquals("wallet-1", row.walletUid)
    }

    @Test
    fun getViewItemSections_unstoppableSwapAllCompleted_showsCompletedText() {
        val row = unstoppableItems(swapProgress = SwapProgressSummary(3, 3, allCompleted = true))
            .filterIsInstance<TransactionInfoViewItem.SwapProgress>().single()

        assertEquals(Translator.getString(Res.string.Transactions_Completed), row.value)
    }

    @Test
    fun getViewItemSections_unstoppableSwapWithoutProgress_showsStoredSwapStatus() {
        val row = unstoppableItems(swapProgress = null, swapStatus = TransactionStatusEnum.FINISHED)
            .filterIsInstance<TransactionInfoViewItem.SwapProgress>().single()

        assertEquals(Translator.getString(Res.string.Transactions_Completed), row.value)
    }

    @Test
    fun getViewItemSections_unstoppableSwapWithoutProgressOrStatus_showsRowWithoutValue() {
        val row = unstoppableItems(swapProgress = null)
            .filterIsInstance<TransactionInfoViewItem.SwapProgress>().single()

        assertNull(row.value)
    }

    @Test
    fun getViewItemSections_unstoppableSwapWithContacts_showsTelegramAndEmailRows() {
        val items = unstoppableItems(
            contacts = listOf(SupportContact.Telegram("https://t.me/pegasus"), SupportContact.Email("a@b.io")),
        )

        val telegram = items.filterIsInstance<TransactionInfoViewItem.Explorer>().single()
        assertEquals("https://t.me/pegasus", telegram.url)
        assertEquals(Res.drawable.ic_support_24, telegram.iconResId)
        assertEquals("a@b.io", items.filterIsInstance<TransactionInfoViewItem.SupportEmail>().single().email)
    }

    @Test
    fun getViewItemSections_unstoppableSwapWithoutContacts_hasNoSupportRows() {
        val items = unstoppableItems(contacts = emptyList())

        assertEquals(emptyList<TransactionInfoViewItem.SupportEmail>(), items.filterIsInstance<TransactionInfoViewItem.SupportEmail>())
        assertEquals(emptyList<TransactionInfoViewItem.Explorer>(), items.filterIsInstance<TransactionInfoViewItem.Explorer>())
    }

    @Test
    fun getViewItemSections_changeNowSwapWithProgressAndContacts_hasNeither() {
        val items = unstoppableItems(
            provider = SwapProvider.CHANGENOW,
            swapProgress = SwapProgressSummary(1, 2, allCompleted = false),
            contacts = listOf(SupportContact.Email("a@b.io")),
        )

        assertEquals(emptyList<TransactionInfoViewItem.SwapProgress>(), items.filterIsInstance<TransactionInfoViewItem.SwapProgress>())
        assertEquals(emptyList<TransactionInfoViewItem.SupportEmail>(), items.filterIsInstance<TransactionInfoViewItem.SupportEmail>())
    }

    private fun unstoppableItems(
        provider: SwapProvider = SwapProvider.UNSTOPPABLE,
        swapProgress: SwapProgressSummary? = null,
        contacts: List<SupportContact> = emptyList(),
        swapStatus: TransactionStatusEnum? = null,
    ): List<TransactionInfoViewItem> =
        TransactionInfoViewItemFactory(
            offlineOperationGate = mockk(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.Bitcoin,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true) { every { title(any()) } returns "Pegasus" },
            walletUid = "wallet-1",
        ).getViewItemSections(
            transactionInfoItem(pendingRecord(toAddress = "")).copy(
                swapAmountOut = BigDecimal.TEN,
                swapAmountIn = BigDecimal.ONE,
                swapCoinCodeOut = "ETH",
                swapCoinCodeIn = "BTC",
                swapProvider = provider,
                swapSubProviderId = "PEGASUS",
                swapDate = 1000L,
                swapProgress = swapProgress,
                swapSupportContacts = contacts,
                swapTransactionStatus = swapStatus,
            )
        ).flatten()

    @Test
    fun getViewItemSections_rescanStateWithExplorerLink_addsRescanRowLastInExplorerSection() {
        TransactionRescanState.entries.forEach { state ->
            val section = rescanSections(state, explorerUrl = "https://explorer/tx").single { section ->
                section.any { it is TransactionInfoViewItem.Explorer }
            }

            assertEquals(2, section.size)
            assertEquals(state, (section.last() as TransactionInfoViewItem.Rescan).state)
        }
    }

    @Test
    fun getViewItemSections_rescanStateWithoutExplorerLink_addsRescanRowAsOwnSection() {
        TransactionRescanState.entries.forEach { state ->
            val section = rescanSections(state, explorerUrl = null).last()

            assertEquals(state, (section.single() as TransactionInfoViewItem.Rescan).state)
        }
    }

    @Test
    fun getViewItemSections_noRescanState_hasNoRescanRow() {
        val items = rescanSections(state = null, explorerUrl = "https://explorer/tx").flatten()

        assertEquals(false, items.any { it is TransactionInfoViewItem.Rescan })
    }

    private fun rescanSections(state: TransactionRescanState?, explorerUrl: String?) =
        TransactionInfoViewItemFactory(
            offlineOperationGate = mockk(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.Bitcoin,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(
            transactionInfoItem(pendingRecord(toAddress = "")).copy(
                explorerData = listOf(TransactionInfoModule.ExplorerData("Explorer", explorerUrl)),
                rescanState = state,
            )
        )

    private fun stubDurationPatterns() {
        stubPattern(Res.string.duration_short_hours, "%1\$dh")
        stubPattern(Res.string.duration_short_minutes, "%1\$dm")
        stubPattern(Res.string.duration_short_seconds, "%1\$ds")
    }

    private fun stubPattern(res: StringResource, pattern: String) {
        every { Translator.getString(res, *anyVararg()) } answers { pattern.format(*secondArg<Array<Any>>()) }
    }

    private fun swapDurationRow(swapDuration: SwapDuration?): TransactionInfoViewItem.Value? =
        swapItems(swapDuration)
            .filterIsInstance<TransactionInfoViewItem.Value>()
            .singleOrNull { it.title == Translator.getString(Res.string.swap_duration) }

    private fun swapItems(
        swapDuration: SwapDuration? = null,
        externalStatus: TransactionStatus? = null,
        amountOutReal: BigDecimal? = null,
    ): List<TransactionInfoViewItem> =
        TransactionInfoViewItemFactory(
            offlineOperationGate = mockk(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.Bitcoin,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(
            transactionInfoItem(pendingRecord(toAddress = "")).copy(
                swapAmountOut = BigDecimal.TEN,
                swapAmountIn = BigDecimal.ONE,
                swapCoinCodeOut = "ETH",
                swapCoinCodeIn = "BTC",
                swapProvider = SwapProvider.CHANGENOW,
                swapDuration = swapDuration,
                externalStatus = externalStatus,
                swapAmountOutReal = amountOutReal,
            )
        ).flatten()

    private fun speedUpItems(record: TransactionRecord, speedUpWallet: Wallet?): List<TransactionInfoViewItem> =
        TransactionInfoViewItemFactory(
            offlineOperationGate = mockk(relaxed = true) {
                every { availability(beamWallet, any()) } returns OperationAvailability.Available
            },
            wallet = beamWallet,
            blockchainType = record.blockchainType,
            speedUpAvailability = mockk { every { walletFor(record, any()) } returns speedUpWallet },
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(transactionInfoItem(record)).flatten()

    private fun pendingEvmRecord() = EvmTransactionRecord(
        transaction = mockk<EvmKitTransaction>(relaxed = true) {
            every { hashString } returns "0xabc"
            every { blockNumber } returns null
            every { isFailed } returns false
        },
        token = mockk<Token>(relaxed = true),
        source = mockk<TransactionSource>(relaxed = true) {
            every { blockchain } returns mockk(relaxed = true) {
                every { type } returns BlockchainType.BinanceSmartChain
            }
        },
        protected = false,
        transactionRecordType = TransactionRecordType.EVM_OUTGOING,
        value = tokenValue(value = BigDecimal("-1")),
        to = "0x2222222222222222222222222222222222222222",
    )

    private fun beamCancellableItems(
        record: TransactionRecord,
        operationAvailability: OperationAvailability = OperationAvailability.Available,
    ): List<TransactionInfoViewItem> = beamItems(
        record = record,
        wallet = beamWallet,
        offlineOperationGate = mockk {
            every { availability(beamWallet, true) } returns operationAvailability
        },
    )

    private fun beamItems(
        record: TransactionRecord,
        hideAmount: Boolean = false,
        wallet: Wallet? = null,
        offlineOperationGate: OfflineOperationGate = mockk(relaxed = true),
    ): List<TransactionInfoViewItem> = TransactionInfoViewItemFactory(
        offlineOperationGate = offlineOperationGate,
        wallet = wallet,
        blockchainType = BlockchainType.Beam,
        speedUpAvailability = noSpeedUp(),
        unstoppableProviderTitles = mockk(relaxed = true),
    ).getViewItemSections(transactionInfoItem(record).copy(
        lastBlockInfo = LastBlockInfo(height = 1_000), hideAmount = hideAmount,
    )).flatten()

    @Test
    fun getBitcoinSectionItems_supersededRecord_showsReplacedByRowWithoutDoubleSpend() {
        val items = bitcoinSectionItems(bitcoinRecord(replacedByHash = "winner", conflictingHash = "winner", ownReplacementConflict = true))

        val hash = items.filterIsInstance<TransactionInfoViewItem.TransactionHash>().single()
        assertEquals("winner", hash.transactionHash)
        assertSame(Res.string.transaction_info_replaced_by_transaction, hash.title)
        assertEquals(false, items.any { it is TransactionInfoViewItem.DoubleSpend })
    }

    @Test
    fun getBitcoinSectionItems_winnerRecord_showsReplacesRowWithoutDoubleSpend() {
        val items = bitcoinSectionItems(bitcoinRecord(replacesHash = "root", conflictingHash = "root", ownReplacementConflict = true))

        val hash = items.filterIsInstance<TransactionInfoViewItem.TransactionHash>().single()
        assertEquals("root", hash.transactionHash)
        assertSame(Res.string.transaction_info_replaces_transaction, hash.title)
        assertEquals(false, items.any { it is TransactionInfoViewItem.DoubleSpend })
    }

    @Test
    fun getBitcoinSectionItems_winnerWithForeignConflict_showsReplacesRowAndDoubleSpend() {
        val items = bitcoinSectionItems(bitcoinRecord(replacesHash = "root", conflictingHash = "foreign"))

        assertEquals("root", items.filterIsInstance<TransactionInfoViewItem.TransactionHash>().single().transactionHash)
        assertEquals("foreign", items.filterIsInstance<TransactionInfoViewItem.DoubleSpend>().single().conflictingHash)
    }

    @Test
    fun getBitcoinSectionItems_plainConflictWithoutChain_showsDoubleSpendOnly() {
        val items = bitcoinSectionItems(bitcoinRecord(conflictingHash = "other"))

        assertEquals("other", items.filterIsInstance<TransactionInfoViewItem.DoubleSpend>().single().conflictingHash)
        assertEquals(false, items.any { it is TransactionInfoViewItem.TransactionHash })
    }

    @Test
    fun getViewItemSections_zcashMemo_showsDecryptedMemo() {
        assertEquals(TransactionMemo.Decrypted("hi"), memoOf(BlockchainType.Zcash, bitcoinRecord(memo = "hi")))
    }

    @Test
    fun getViewItemSections_bitcoinMemo_showsPlainMemo() {
        assertEquals(TransactionMemo.Plain("hi"), memoOf(BlockchainType.Bitcoin, bitcoinRecord(memo = "hi")))
    }

    @Test
    fun getViewItemsForAction_tonUndecryptableMemo_keepsMemoState() {
        val value = TransactionValue.CoinValue(pendingRecord("to").token, BigDecimal.ONE)
        val action = TonTransactionRecord.Action(
            TonTransactionRecord.Action.Type.Send(
                value = value,
                to = "to",
                sentToSelf = false,
                memo = TransactionMemo.Undecryptable,
            ),
            TransactionStatus.Completed,
        )

        val items = TonHelper.getViewItemsForAction(action, emptyMap(), BlockchainType.Ton, hideAmount = false)

        val memo = items.filterIsInstance<TransactionInfoViewItem.Memo>().single().memo
        assertEquals(TransactionMemo.Undecryptable, memo)
    }

    @Test
    fun getViewItemsForAction_tonContractCall_showsOperationAmountAndAddress() {
        val value = TransactionValue.CoinValue(pendingRecord("to").token, BigDecimal.ONE)
        val action = TonTransactionRecord.Action(
            TonTransactionRecord.Action.Type.ContractCall("contract", value, "JettonNotify"),
            TransactionStatus.Completed,
        )

        val items = TonHelper.getViewItemsForAction(action, emptyMap(), BlockchainType.Ton, hideAmount = false)

        assertEquals("JettonNotify", items.filterIsInstance<TransactionInfoViewItem.Transaction>().single().rightValue)
        assertEquals(1, items.filterIsInstance<TransactionInfoViewItem.Amount>().size)
        assertEquals("contract", items.filterIsInstance<TransactionInfoViewItem.Address>().single().value)
    }

    @Test
    fun getViewItemSections_ownNewTransaction_offersOfflineSendAndRebroadcast() {
        val items = deliveryItems(ownBitcoinRecord(), Stage.Pending)

        assertTrue(items.any { it is TransactionInfoViewItem.OfflineSend })
        assertEquals(OperationAvailability.Available, items.rebroadcast().availability)
    }

    @Test
    fun getViewItemSections_ownInvalidTransaction_offersOfflineSendOnly() {
        val items = deliveryItems(ownBitcoinRecord(), Stage.Invalid)

        assertTrue(items.any { it is TransactionInfoViewItem.OfflineSend })
        assertTrue(items.none { it is TransactionInfoViewItem.Rebroadcast })
    }

    @Test
    fun getViewItemSections_incomingInvalidTransaction_offersOfflineSendOnly() {
        val record = bitcoinRecord(
            recordType = TransactionRecordType.BITCOIN_INCOMING,
            showRawTransaction = true,
            hasDeliveryStatus = true,
        )

        val items = deliveryItems(record, Stage.Invalid)

        assertTrue(items.any { it is TransactionInfoViewItem.OfflineSend })
        assertTrue(items.none { it is TransactionInfoViewItem.Rebroadcast })
    }

    @Test
    fun getViewItemSections_transactionAlreadyInNetworkOrMined_offersNoDeliveryAction() {
        listOf(Stage.InNetwork, Stage.Confirmed).forEach { stage ->
            assertNoDeliveryAction(deliveryItems(ownBitcoinRecord(), stage))
        }
    }

    @Test
    fun getViewItemSections_incomingPendingTransaction_offersNoDeliveryAction() {
        val record = bitcoinRecord(recordType = TransactionRecordType.BITCOIN_INCOMING, hasDeliveryStatus = true)

        assertNoDeliveryAction(deliveryItems(record, Stage.Pending))
    }

    @Test
    fun getViewItemSections_recordWithoutDeliveryStatus_offersNoDeliveryAction() {
        assertNoDeliveryAction(deliveryItems(bitcoinRecord(), delivery = null))
    }

    @Test
    fun getViewItemSections_transactionRemovedFromWallet_showsWarningInsteadOfActions() {
        val sections = deliverySections(ownBitcoinRecord(), Stage.NotFound)

        assertNoDeliveryAction(sections.flatten())
        assertTrue(sections.any { section -> section.singleOrNull() is TransactionInfoViewItem.WarningMessage })
    }

    @Test
    fun getViewItemSections_offlineModeBlocksNetwork_rebroadcastIsBlockedOffline() {
        val items = deliveryItems(ownBitcoinRecord(), Stage.Pending, OperationAvailability.BlockedOffline)

        assertEquals(OperationAvailability.BlockedOffline, items.rebroadcast().availability)
        assertTrue(items.any { it is TransactionInfoViewItem.OfflineSend })
    }

    @Test
    fun getViewItemSections_pendingBitcoinRecord_statusCarriesDelivery() {
        val delivery = TransactionDeliveryInfo(Stage.Pending, connectedPeers = 2, readyPeers = 1)

        val status = deliveryItems(ownBitcoinRecord(), delivery = delivery)
            .filterIsInstance<TransactionInfoViewItem.Status>().single()

        assertSame(delivery, status.delivery)
    }

    @Test
    fun getViewItemSections_originalSupersededBySpeedUp_offersNoDeliveryAction() {
        val delivery = TransactionDeliveryInfo(Stage.Pending, connectedPeers = 1, readyPeers = 1, replaced = true)

        assertNoDeliveryAction(deliveryItems(ownBitcoinRecord(), delivery = delivery))
    }

    @Test
    fun getViewItemSections_minedBitcoinRecord_statusKeepsDeliveryForOpenSheet() {
        val delivery = TransactionDeliveryInfo(Stage.Confirmed, connectedPeers = 2, readyPeers = 2)

        val status = deliveryItems(bitcoinRecord(hasDeliveryStatus = true, blockHeight = 100), delivery = delivery)
            .filterIsInstance<TransactionInfoViewItem.Status>().single()

        assertTrue(status.status != TransactionStatus.Pending)
        assertSame(delivery, status.delivery)
    }

    private fun ownBitcoinRecord() = bitcoinRecord(
        showRawTransaction = true,
        canRebroadcast = true,
        hasDeliveryStatus = true,
    )

    private fun List<TransactionInfoViewItem>.rebroadcast() =
        filterIsInstance<TransactionInfoViewItem.Rebroadcast>().single()

    private fun assertNoDeliveryAction(items: List<TransactionInfoViewItem>) {
        assertTrue(
            items.none { it is TransactionInfoViewItem.OfflineSend || it is TransactionInfoViewItem.Rebroadcast }
        )
    }

    private fun deliveryItems(
        record: BitcoinTransactionRecord,
        stage: Stage,
        availability: OperationAvailability = OperationAvailability.Available,
    ) = deliveryItems(record, TransactionDeliveryInfo(stage, connectedPeers = 1, readyPeers = 1), availability)

    private fun deliveryItems(
        record: BitcoinTransactionRecord,
        delivery: TransactionDeliveryInfo?,
        availability: OperationAvailability = OperationAvailability.Available,
    ) = deliverySections(record, delivery, availability).flatten()

    private fun deliverySections(
        record: BitcoinTransactionRecord,
        stage: Stage,
    ) = deliverySections(record, TransactionDeliveryInfo(stage, connectedPeers = 1, readyPeers = 1))

    private fun deliverySections(
        record: BitcoinTransactionRecord,
        delivery: TransactionDeliveryInfo?,
        availability: OperationAvailability = OperationAvailability.Available,
    ): List<List<TransactionInfoViewItem>> {
        val gate = mockk<OfflineOperationGate>(relaxed = true) {
            every { availability(beamWallet, any(), any()) } returns availability
        }
        return TransactionInfoViewItemFactory(
            offlineOperationGate = gate,
            wallet = beamWallet,
            blockchainType = BlockchainType.Bitcoin,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(transactionInfoItem(record, delivery = delivery))
    }

    private fun memoOf(blockchainType: BlockchainType, record: TransactionRecord) = TransactionInfoViewItemFactory(
        offlineOperationGate = mockk(relaxed = true),
        wallet = null,
        blockchainType = blockchainType,
        speedUpAvailability = noSpeedUp(),
        unstoppableProviderTitles = mockk(relaxed = true),
    ).getViewItemSections(transactionInfoItem(record)).flatten()
        .filterIsInstance<TransactionInfoViewItem.Memo>().single().memo

    private fun bitcoinSectionItems(record: BitcoinTransactionRecord) =
        TransactionViewItemFactoryHelper.getBitcoinSectionItems(record, lastBlockInfo = null)

    @Test
    fun getViewItemSections_bitcoinIncoming_inputsCardFollowsStatusInsteadOfFromRow() {
        val inputs = listOf("A", null, "C")

        val sections = bitcoinSections(
            bitcoinRecord(recordType = TransactionRecordType.BITCOIN_INCOMING, inputAddresses = inputs)
        )

        val statusIndex = sections.indexOfFirst { section -> section.any { it is TransactionInfoViewItem.Status } }
        val inputsItem = sections[statusIndex + 1].single() as TransactionInfoViewItem.Inputs
        assertEquals(inputs, inputsItem.addresses)
        assertFalse(inputsItem.showCopyWarning)
        assertTrue(sections.flatten().none { it is TransactionInfoViewItem.Address && it.value == "from" })
        assertTrue(sections.flatten().none { it is TransactionInfoViewItem.ContactItem })
    }

    @Test
    fun getViewItemSections_suspiciousBitcoinIncoming_inputsCarryCopyWarning() {
        val sections = bitcoinSections(
            bitcoinRecord(recordType = TransactionRecordType.BITCOIN_INCOMING, inputAddresses = listOf("A")),
            PoisonStatus.SUSPICIOUS,
        )

        assertTrue(sections.flatten().filterIsInstance<TransactionInfoViewItem.Inputs>().single().showCopyWarning)
    }

    @Test
    fun getViewItemSections_bitcoinRecordWithoutInputAddresses_hasNoInputsCard() {
        listOf(TransactionRecordType.BITCOIN_INCOMING, TransactionRecordType.BITCOIN_OUTGOING).forEach { type ->
            val items = bitcoinSections(bitcoinRecord(recordType = type)).flatten()

            assertTrue(items.none { it is TransactionInfoViewItem.Inputs })
        }
    }

    @Test
    fun getViewItemSections_privateDetailsMissing_cardStandsBetweenTheAmountAndTheStatus() {
        listOf(TransactionRecordType.BITCOIN_INCOMING, TransactionRecordType.BITCOIN_OUTGOING).forEach { type ->
            val record = bitcoinRecord(recordType = type, missingDetails = MissingDetails.PUBLIC_ONLY)
            val sections = bitcoinSections(record)

            val card = sections.indexOfFirst { it.singleOrNull() is TransactionInfoViewItem.PrivateDetailsMissing }
            assertTrue("$type", sections[card - 1].any { it is TransactionInfoViewItem.Amount })
            assertTrue("$type", sections[card + 1].any { it is TransactionInfoViewItem.Status })
        }
    }

    @Test
    fun getViewItemSections_allDetailsKnown_hasNoCard() {
        val items = bitcoinSections(bitcoinRecord()).flatten()

        assertTrue(items.none { it is TransactionInfoViewItem.PrivateDetailsMissing })
    }

    @Test
    fun getViewItemSections_privateDetailsMissingOffline_buttonLeadsToTheOfflineSheet() {
        val card = deliveryItems(
            record = bitcoinRecord(missingDetails = MissingDetails.FAILED),
            delivery = null,
            availability = OperationAvailability.BlockedOffline,
        ).filterIsInstance<TransactionInfoViewItem.PrivateDetailsMissing>().single()

        assertEquals(OperationAvailability.BlockedOffline, card.availability)
        assertEquals(MissingDetails.FAILED, card.missing)
    }

    private fun bitcoinSections(
        record: BitcoinTransactionRecord,
        poisonStatus: PoisonStatus = PoisonStatus.BLOCKCHAIN,
    ) = TransactionInfoViewItemFactory(
        offlineOperationGate = mockk(relaxed = true),
        wallet = null,
        blockchainType = BlockchainType.Bitcoin,
        speedUpAvailability = noSpeedUp(),
        unstoppableProviderTitles = mockk(relaxed = true),
    ).getViewItemSections(transactionInfoItem(record).copy(poisonStatus = poisonStatus))

    private fun bitcoinRecord(
        conflictingHash: String? = null,
        replacedByHash: String? = null,
        replacesHash: String? = null,
        ownReplacementConflict: Boolean = false,
        memo: String? = null,
        recordType: TransactionRecordType = TransactionRecordType.BITCOIN_OUTGOING,
        showRawTransaction: Boolean = false,
        canRebroadcast: Boolean = false,
        hasDeliveryStatus: Boolean = false,
        blockHeight: Int? = null,
        inputAddresses: List<String?> = emptyList(),
        feeRate: FeeRate? = null,
        network: BlockchainType = BlockchainType.Bitcoin,
        missingDetails: MissingDetails? = null,
    ): BitcoinTransactionRecord {
        val token = pendingRecord("to").token
        return BitcoinTransactionRecord(
            token = token,
            amount = BigDecimal.ONE,
            to = listOf("to"),
            from = "from",
            changeAddresses = null,
            uid = "uid",
            transactionHash = "hash",
            transactionIndex = 0,
            blockHeight = blockHeight,
            confirmationsThreshold = 1,
            timestamp = 1_000L,
            failed = false,
            memo = memo,
            source = TransactionSource(Blockchain(network, network.uid, null), mockk<Account>(relaxed = true), null),
            transactionRecordType = recordType,
            fee = null,
            lockInfo = null,
            conflictingHash = conflictingHash,
            showRawTransaction = showRawTransaction,
            replacedByHash = replacedByHash,
            replacesHash = replacesHash,
            ownReplacementConflict = ownReplacementConflict,
            canRebroadcast = canRebroadcast,
            hasDeliveryStatus = hasDeliveryStatus,
            feeRate = feeRate,
        ).also {
            it.inputAddresses = inputAddresses
            it.missingDetails = missingDetails
        }
    }

    private fun transactionInfoItem(
        record: TransactionRecord,
        offlineStatus: ColoredValue? = null,
        delivery: TransactionDeliveryInfo? = null,
        lastBlockHeight: Int? = null,
    ) = TransactionInfoItem(
        record = record,
        externalStatus = null,
        lastBlockInfo = lastBlockHeight?.let { LastBlockInfo(it) },
        explorerData = emptyList(),
        rates = emptyMap(),
        hideAmount = false,
        offlineStatus = offlineStatus,
        delivery = delivery,
    )

    private fun solanaNftAmount(tokenName: String?): TransactionInfoViewItem.NftAmount =
        TransactionViewItemFactoryHelper.getReceiveSectionItems(
            value = TransactionValue.NftValue(
                mintAddress = "NFT_MINT",
                value = BigDecimal.ONE,
                tokenName = tokenName,
                tokenSymbol = null,
            ),
            fromAddress = "SENDER_ADDRESS",
            toAddress = null,
            coinPrice = null,
            hideAmount = false,
            blockchainType = BlockchainType.Solana,
        ).filterIsInstance<TransactionInfoViewItem.NftAmount>().single()

    private fun tokenValue(
        code: String = "COSA",
        value: BigDecimal = BigDecimal.ONE,
        coinUid: String = "",
    ) = TransactionValue.TokenValue(
        tokenName = "COSA",
        tokenCode = code,
        tokenDecimals = 18,
        value = value,
        coinUid = coinUid,
    )

    private fun pendingRecord(toAddress: String, amount: BigDecimal = BigDecimal.ZERO): PendingTransactionRecord {
        val token = Token(
            coin = Coin(uid = "bitcoin", name = "Bitcoin", code = "BTC"),
            blockchain = Blockchain(BlockchainType.Bitcoin, "Bitcoin", null),
            type = TokenType.Derived(TokenType.Derivation.Bip84),
            decimals = 8,
        )
        return PendingTransactionRecord(
            uid = "offline-signed:hash",
            transactionHash = "hash",
            timestamp = 1_000L,
            source = TransactionSource(
                blockchain = token.blockchain,
                account = mockk<Account>(relaxed = true),
                meta = null,
            ),
            token = token,
            amount = amount,
            toAddress = toAddress,
            fromAddress = "",
            expiresAt = Long.MAX_VALUE,
            memo = null,
        )
    }

    @Test
    fun getViewItemSections_moneroBelowThreshold_showsBrandConfirmationsRowAndHint() {
        val sections = moneroSections(moneroRecord(TransactionRecordType.MONERO_INCOMING, stored = 3), height = 1_004)

        val row = sections.flatten().filterIsInstance<TransactionInfoViewItem.ValueColored>().single()
        assertEquals("string:monero_confirmations_of:4, 10", row.value)
        assertEquals(ColorName.Brand, row.color)
        val hint = sections.flatten().filterIsInstance<TransactionInfoViewItem.MoneroConfirmationHint>().single()
        assertTrue(hint.incoming)
        assertEquals(12, hint.minutesLeft)
    }

    @Test
    fun getViewItemSections_moneroConfirmationsRow_followsStatusRow() {
        val statusSection = moneroSections(moneroRecord(TransactionRecordType.MONERO_INCOMING, stored = 3), 1_004)
            .single { section -> section.any { it is TransactionInfoViewItem.Status } }

        val statusIndex = statusSection.indexOfFirst { it is TransactionInfoViewItem.Status }
        assertTrue(statusSection[statusIndex + 1] is TransactionInfoViewItem.ValueColored)
    }

    @Test
    fun getViewItemSections_moneroOutgoingBelowThreshold_hintIsOutgoing() {
        val sections = moneroSections(moneroRecord(TransactionRecordType.MONERO_OUTGOING, stored = 8), 1_008)

        val hint = sections.flatten().filterIsInstance<TransactionInfoViewItem.MoneroConfirmationHint>().single()
        assertEquals(false, hint.incoming)
        assertEquals(4, hint.minutesLeft)
    }

    @Test
    fun getViewItemSections_moneroConfirmed_showsPlainCountAndNoHint() {
        val sections = moneroSections(moneroRecord(TransactionRecordType.MONERO_INCOMING, stored = 10), 1_024)

        val row = sections.flatten().filterIsInstance<TransactionInfoViewItem.Value>()
            .single { it.title.startsWith("string:monero_confirmations") }
        assertEquals("24", row.value)
        assertTrue(sections.flatten().none { it is TransactionInfoViewItem.MoneroConfirmationHint })
    }

    @Test
    fun getViewItemSections_moneroFailed_hasNoConfirmationsRow() {
        val sections = moneroSections(
            moneroRecord(TransactionRecordType.MONERO_OUTGOING, stored = 0, failed = true), 1_004
        ).flatten()

        assertTrue(sections.none { it is TransactionInfoViewItem.MoneroConfirmationHint })
        assertTrue(sections.none { it is TransactionInfoViewItem.ValueColored })
    }

    @Test
    fun getViewItemSections_moneroWithoutChainHeight_keepsStoredConfirmationsWithoutHint() {
        val sections = moneroSections(moneroRecord(TransactionRecordType.MONERO_INCOMING, stored = 3), height = null)

        val row = sections.flatten().filterIsInstance<TransactionInfoViewItem.ValueColored>().single()
        assertEquals("string:monero_confirmations_of:3, 10", row.value)
        assertTrue(sections.flatten().none { it is TransactionInfoViewItem.MoneroConfirmationHint })
    }

    @Test
    fun getViewItemSections_nonMoneroPending_hasNoConfirmationsRow() {
        val sections = TransactionInfoViewItemFactory(
            offlineOperationGate = mockk<OfflineOperationGate>(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.Bitcoin,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(transactionInfoItem(pendingRecord(toAddress = "to")))

        assertTrue(sections.flatten().none { it is TransactionInfoViewItem.MoneroConfirmationHint })
    }

    private fun moneroSections(record: MoneroTransactionRecord, height: Int?) =
        TransactionInfoViewItemFactory(
            offlineOperationGate = mockk<OfflineOperationGate>(relaxed = true),
            wallet = null,
            blockchainType = BlockchainType.Monero,
            speedUpAvailability = noSpeedUp(),
            unstoppableProviderTitles = mockk(relaxed = true),
        ).getViewItemSections(transactionInfoItem(record, lastBlockHeight = height))

    private fun moneroRecord(type: TransactionRecordType, stored: Long, failed: Boolean = false) =
        MoneroTransactionRecord(
            uid = "xmr",
            transactionHash = "xmrhash",
            blockHeight = 1_000,
            confirmationsThreshold = 10,
            timestamp = 1_000L,
            failed = failed,
            source = TransactionSource(moneroToken.blockchain, mockk<Account>(relaxed = true), null),
            transactionRecordType = type,
            token = moneroToken,
            to = "to",
            from = "from",
            amount = BigDecimal.ONE,
            fee = TransactionValue.CoinValue(moneroToken, BigDecimal("0.0001")),
            subaddressLabel = null,
            isPending = false,
            confirmations = stored,
        )

    private val runeToken = Token(
        coin = Coin(uid = "thorchain", name = "THORChain", code = "RUNE"),
        blockchain = Blockchain(BlockchainType.Thorchain, "THORChain", null),
        type = TokenType.Native,
        decimals = 8,
    )

    private val moneroToken = Token(
        coin = Coin(uid = "monero", name = "Monero", code = "XMR"),
        blockchain = Blockchain(BlockchainType.Monero, "Monero", null),
        type = TokenType.Native,
        decimals = 12,
    )

    private companion object {
        const val RELAYER_ADDRESS = "0x1111111111111111111111111111111111111111"
        const val BRIDGE_ADDRESS = "0x579fedB9253ccA1b3114d5e2fA44F8158d61e436"
        const val DELEGATE_ADDRESS = "0x64fc23203fcc4bcf09fc4b30669131333ba7936b"
        val ZERO_ADDRESS = "0x" + "0".repeat(40)
    }
}
