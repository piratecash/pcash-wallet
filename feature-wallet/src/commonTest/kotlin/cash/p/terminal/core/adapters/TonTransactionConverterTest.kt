package cash.p.terminal.core.adapters

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.AddressMetadataManager
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.entities.NftItemRecord
import cash.p.terminal.entities.NftTrust
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.entities.TransactionMemo
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.LiquidityOperation
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.tonconnect.TonConnectRequestPreview
import cash.p.terminal.modules.multiswap.providers.AndroidUnstoppableProviderTitles
import cash.p.terminal.modules.transactionInfo.noSpeedUp
import cash.p.terminal.modules.transactions.SwapProviderRecordResolver
import cash.p.terminal.modules.transactions.TransactionItem
import cash.p.terminal.modules.transactions.TransactionViewItemFactory
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.core.utils.SwapTransactionMatcher
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TonWalletVersion
import cash.p.terminal.wallet.testCoinAmountFormatter
import com.tonapps.wallet.data.core.entity.RawMessageEntity
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.helpers.DateHelper
import io.horizontalsystems.tonkit.Address
import io.horizontalsystems.tonkit.models.AccountAddress
import io.horizontalsystems.tonkit.models.Action
import io.horizontalsystems.tonkit.models.EmulationRisk
import io.horizontalsystems.tonkit.models.Event
import io.horizontalsystems.tonkit.models.Jetton
import io.horizontalsystems.tonkit.models.JettonBurn
import io.horizontalsystems.tonkit.models.JettonSwap
import io.horizontalsystems.tonkit.models.JettonTransfer
import io.horizontalsystems.tonkit.models.JettonVerificationType
import io.horizontalsystems.tonkit.models.LiquidityDeposit
import io.horizontalsystems.tonkit.models.NftTransfer
import io.horizontalsystems.tonkit.models.SmartContractExec
import io.horizontalsystems.tonkit.models.TonTransfer
import io.horizontalsystems.tonkit.models.TransactionDetails
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import cash.p.terminal.wallet.MnemonicScheme

private const val EVENT_ID = "ton-event-id"
private const val V4R2_RAW = "0:1111111111111111111111111111111111111111111111111111111111111111"
private const val USDT_RAW = "0:3333333333333333333333333333333333333333333333333333333333333333"
private const val VAULT_TON = "0:4444444444444444444444444444444444444444444444444444444444444444"
private const val VAULT_USDT = "0:5555555555555555555555555555555555555555555555555555555555555555"
private const val W5_RAW = "0:2222222222222222222222222222222222222222222222222222222222222222"
private const val THIRD_PARTY_RAW = "0:3333333333333333333333333333333333333333333333333333333333333333"
private const val NFT_RAW = "0:4444444444444444444444444444444444444444444444444444444444444444"
private const val RECIPIENT = "EQBvW8Z5huBkMJYdnfAEM5JqTNkuWX3diqYENkWsIL0XggGG"
private const val ITEM_RAW = "0:6666666666666666666666666666666666666666666666666666666666666666"
private const val OTHER_NFT_RAW = "0:7777777777777777777777777777777777777777777777777777777777777777"
private const val OTHER_JETTON_RAW = "0:8888888888888888888888888888888888888888888888888888888888888888"
private val ITEM_FRIENDLY: String = Address.parse(ITEM_RAW).toUserFriendly(bounceable = true)

private val own = AccountAddress(Address.parse(V4R2_RAW), name = null, isScam = false, isWallet = true)
private val other = AccountAddress(Address.parse(W5_RAW), name = null, isScam = false, isWallet = false)
private val item = AccountAddress(Address.parse(ITEM_RAW), name = null, isScam = false, isWallet = false)
private val usdt = Jetton(Address.parse(USDT_RAW), "Tether", "USDT", 6, null, JettonVerificationType.NONE)

class TonTransactionConverterTest {

    private val account = Account(
        id = "account-id",
        name = "Account",
        type = AccountType.Mnemonic(listOf("word"), "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
    )
    private val v4r2Address = Address.parse(V4R2_RAW)
    private val w5Address = Address.parse(W5_RAW)
    private val swapStorage = mockk<SwapProviderTransactionsStorage>(relaxed = true)
    private val swapMatcher = mockk<SwapTransactionMatcher>()

    @Test
    fun createTransactionRecord_ownTransferV4r2ToW5_recordsKeepSeparateUidsAndSameHash() {
        val event = transferEvent(from = v4r2Address, to = w5Address)

        val v4r2Record = converter(TokenType.Native, v4r2Address, TonWalletVersion.V4R2)
            .createTransactionRecord(event)
        val w5Record = converter(TokenType.TonW5Native, w5Address, TonWalletVersion.W5)
            .createTransactionRecord(event)

        assertEquals(EVENT_ID, v4r2Record.uid)
        assertNotEquals(v4r2Record.uid, w5Record.uid)
        assertEquals(EVENT_ID, v4r2Record.transactionHash)
        assertEquals(EVENT_ID, w5Record.transactionHash)
        assertIs<TonTransactionRecord.Action.Type.Send>(v4r2Record.actions.single().type)
        assertIs<TonTransactionRecord.Action.Type.Receive>(w5Record.actions.single().type)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun createTransactionRecord_outgoingNft_mapsToSendWithNftValue() {
        val type = nftActionType(sender = v4r2Address, recipient = w5Address, comment = null)

        assertEquals(
            TonTransactionRecord.Action.Type.Send(
                value = nftValue(BigDecimal("-1")),
                to = wallet(w5Address).address.toUserFriendly(bounceable = false),
                sentToSelf = false,
                memo = null,
            ),
            type,
        )
    }

    @Test
    fun createTransactionRecord_incomingNft_mapsToReceiveWithNftValue() {
        val type = nftActionType(sender = w5Address, recipient = v4r2Address, comment = null)

        assertEquals(
            TonTransactionRecord.Action.Type.Receive(
                value = nftValue(BigDecimal.ONE),
                from = wallet(w5Address).address.toUserFriendly(bounceable = false),
                to = wallet(v4r2Address).address.toUserFriendly(bounceable = false),
                memo = null,
            ),
            type,
        )
    }

    @Test
    fun createTransactionRecord_nftWithComment_keepsCommentOnBothDirections() {
        val sent = nftActionType(sender = v4r2Address, recipient = w5Address, comment = "for you")
        val received = nftActionType(sender = w5Address, recipient = v4r2Address, comment = "from me")

        assertEquals(TransactionMemo.Plain("for you"), assertIs<TonTransactionRecord.Action.Type.Send>(sent).memo)
        assertEquals(
            TransactionMemo.Plain("from me"),
            assertIs<TonTransactionRecord.Action.Type.Receive>(received).memo,
        )
    }

    @Test
    fun createTransactionRecord_nftSentToOwnAddress_marksSentToSelf() {
        val type = nftActionType(sender = v4r2Address, recipient = v4r2Address, comment = null)

        assertEquals(true, assertIs<TonTransactionRecord.Action.Type.Send>(type).sentToSelf)
    }

    @Test
    fun createTransactionRecord_nftWithoutSenderOrRecipient_staysUnsupported() {
        val minted = nftActionType(sender = null, recipient = v4r2Address, comment = null)
        val sold = nftActionType(sender = v4r2Address, recipient = null, comment = null)

        assertIs<TonTransactionRecord.Action.Type.Unsupported>(minted)
        assertIs<TonTransactionRecord.Action.Type.Unsupported>(sold)
    }

    @Test
    fun createTransactionRecord_nftBetweenOtherAccounts_staysUnsupported() {
        val thirdParty = Address.parse(THIRD_PARTY_RAW)

        val type = nftActionType(sender = thirdParty, recipient = w5Address, comment = null)

        assertIs<TonTransactionRecord.Action.Type.Unsupported>(type)
    }

    @Test
    fun convertToViewItemCached_tonNftSend_showsNftInRed() = runTest {
        val viewItem = viewItemFactory().convertToViewItemCached(nftItem(sender = v4r2Address, recipient = w5Address))

        assertEquals("NFT", viewItem.primaryValue?.value)
        assertEquals(ColorName.Lucian, viewItem.primaryValue?.color)
    }

    @Test
    fun convertToViewItemCached_tonNftReceive_showsNftInGreen() = runTest {
        val viewItem = viewItemFactory().convertToViewItemCached(nftItem(sender = w5Address, recipient = v4r2Address))

        assertEquals("NFT", viewItem.primaryValue?.value)
        assertEquals(ColorName.Remus, viewItem.primaryValue?.color)
    }

    @Test
    fun convertToViewItemCached_tonNftSendWithSwapOfSameAmount_staysNftAndLeavesSwapUnlinked() = runTest {
        val factory = viewItemFactory(providerSwap = mockk(relaxed = true))

        val viewItem = factory.convertToViewItemCached(nftItem(sender = v4r2Address, recipient = w5Address))

        assertEquals("NFT", viewItem.primaryValue?.value)
        verify(exactly = 0) { swapStorage.setOutgoingRecordUid(any(), any()) }
    }

    @Test
    fun convertToViewItemCached_tonNftReceiveWithSwapOfSameAmount_staysNft() = runTest {
        val factory = viewItemFactory(providerSwap = mockk(relaxed = true))

        val viewItem = factory.convertToViewItemCached(nftItem(sender = w5Address, recipient = v4r2Address))

        assertEquals("NFT", viewItem.primaryValue?.value)
    }

    @Test
    fun convertToViewItemCached_tonCoinSendWithSwapOfSameAmount_linksProviderSwap() = runTest {
        val factory = viewItemFactory(providerSwap = mockk(relaxed = true))
        val record = converter(TokenType.Native, v4r2Address, TonWalletVersion.V4R2)
            .createTransactionRecord(transferEvent(from = v4r2Address, to = w5Address))

        factory.convertToViewItemCached(TransactionItem(record, currencyValue = null, lastBlockInfo = null))

        verify(exactly = 1) { swapStorage.setOutgoingRecordUid(any(), record.uid) }
    }

    private fun nftActionType(sender: Address?, recipient: Address?, comment: String?) =
        converter(TokenType.Native, v4r2Address, TonWalletVersion.V4R2)
            .createTransactionRecord(nftEvent(sender, recipient, comment))
            .actions.single().type

    private fun nftValue(value: BigDecimal) = TransactionValue.NftValue(
        mintAddress = Address.parse(NFT_RAW).toUserFriendly(bounceable = true),
        value = value,
        tokenName = null,
        tokenSymbol = "NFT",
    )

    private fun nftItem(sender: Address, recipient: Address) = TransactionItem(
        record = converter(TokenType.Native, v4r2Address, TonWalletVersion.V4R2)
            .createTransactionRecord(nftEvent(sender, recipient, comment = null)),
        currencyValue = null,
        lastBlockInfo = null,
    )

    private fun wallet(address: Address) = AccountAddress(address, name = null, isScam = false, isWallet = true)

    private fun nftEvent(sender: Address?, recipient: Address?, comment: String?) = event(
        Action(
            type = Action.Type.NftTransfer,
            status = Action.Status.OK,
            tonTransfer = null,
            jettonTransfer = null,
            jettonBurn = null,
            jettonMint = null,
            contractDeploy = null,
            jettonSwap = null,
            smartContractExec = null,
            nftTransfer = NftTransfer(
                nft = Address.parse(NFT_RAW),
                sender = sender?.let(::wallet),
                recipient = recipient?.let(::wallet),
                comment = comment,
            ),
        )
    )

    private fun viewItemFactory(providerSwap: SwapProviderTransaction? = null): TransactionViewItemFactory {
        mockkObject(DateHelper)
        every { DateHelper.getOnlyTime(any()) } returns "12:00"
        every { DateHelper.shortDate(any(), any(), any()) } returns "Apr 6"
        val contactsRepository = mockk<ContactsRepository> {
            every { getContactsFiltered(any(), addressQuery = any()) } returns emptyList()
        }
        val addressLabelManager = mockk<AddressLabelManager> {
            every { label(any(), any()) } returns null
        }
        val balanceHiddenManager = mockk<BalanceHiddenManager> {
            every { balanceHidden } returns false
            every { isTransactionInfoHidden(any()) } returns false
            every { isTransactionInfoHiddenForWallet(any(), any()) } returns false
        }
        val localStorage = mockk<TransactionSettingsStorage> {
            every { addressPoisoningViewMode } returns AddressPoisoningViewMode.COMPACT
            every { smartMiddleEnabled } returns true
            every { smartMiddleEnabledFlow } returns MutableStateFlow(true)
        }
        val poisonAddressManager = mockk<PoisonAddressManager> {
            coEvery { getPoisonStatus(any<TransactionRecord>()) } returns PoisonStatus.BLOCKCHAIN
        }
        every { swapStorage.getByOutgoingRecordUid(any()) } returns null
        every { swapStorage.getByTokenIn(any(), any(), any()) } returns providerSwap
        every { swapMatcher.findMatchingSwap(any()) } returns providerSwap
        return TransactionViewItemFactory(
            addressMetadataManager = AddressMetadataManager(contactsRepository, addressLabelManager),
            balanceHiddenManager = balanceHiddenManager,
            swapProviderRecordResolver = SwapProviderRecordResolver(swapStorage, swapMatcher),
            coinAmountFormatter = testCoinAmountFormatter(mockk(relaxed = true)),
            marketKit = mockk(relaxed = true),
            localStorage = localStorage,
            poisonAddressManager = poisonAddressManager,
            unstoppableProviderTitles = AndroidUnstoppableProviderTitles(),
            speedUpAvailability = noSpeedUp(),
        )
    }

    @Test
    fun createTransactionRecord_stonfiV2Deposit_isAddWithBothDeposits() {
        val record = liquidityRecord(
            action(
                Action.Type.LiquidityDeposit,
                liquidityDeposit = LiquidityDeposit(
                    protocol = "stonfi",
                    from = own,
                    tokens = listOf(
                        LiquidityDeposit.Token(BigInteger.valueOf(2_000_000_000L), null, Address.parse(VAULT_TON)),
                        LiquidityDeposit.Token(BigInteger.valueOf(5_000_000L), usdt, Address.parse(VAULT_USDT)),
                    ),
                ),
            )
        )

        val type = assertIs<TonTransactionRecord.Action.Type.LiquidityDeposit>(record.actions.single().type)
        assertEquals(LiquidityOperation(LiquidityOperation.Direction.Add, failed = false), record.liquidityOperation)
        assertEquals("stonfi", type.protocol)
        assertEquals(2, type.deposits.size)
        assertIs<TransactionValue.JettonValue>(type.deposits[1].value)
    }

    @Test
    fun createTransactionRecord_failedStonfiV2Deposit_isFailedAdd() {
        val record = liquidityRecord(
            action(
                Action.Type.LiquidityDeposit,
                status = Action.Status.FAILED,
                liquidityDeposit = LiquidityDeposit(
                    "stonfi", own, listOf(LiquidityDeposit.Token(BigInteger.ONE, null, Address.parse(VAULT_TON)))
                ),
            )
        )

        assertEquals(LiquidityOperation(LiquidityOperation.Direction.Add, failed = true), record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_depositFromForeignAddress_staysUnsupported() {
        val record = liquidityRecord(
            action(
                Action.Type.LiquidityDeposit,
                liquidityDeposit = LiquidityDeposit(
                    "stonfi", other, listOf(LiquidityDeposit.Token(BigInteger.ONE, null, Address.parse(VAULT_TON)))
                ),
            )
        )

        assertIs<TonTransactionRecord.Action.Type.Unsupported>(record.actions.single().type)
        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_stonfiV1ProvideComment_isAdd() {
        val record = liquidityRecord(sendJetton(comment = "Call: StonfiProvideLiquidity"))

        assertEquals(LiquidityOperation(LiquidityOperation.Direction.Add, failed = false), record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_dedustDepositComment_isAdd() {
        val record = liquidityRecord(sendJetton(comment = "Call: DedustDepositLiquidity"))

        assertEquals(LiquidityOperation(LiquidityOperation.Direction.Add, failed = false), record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_failedDedustSmartContractDeposit_isFailedAdd() {
        val record = liquidityRecord(
            action(
                Action.Type.SmartContract,
                status = Action.Status.FAILED,
                smartContractExec = SmartContractExec(other, BigInteger.ONE, "DedustDepositLiquidity", null),
            )
        )

        assertEquals(LiquidityOperation(LiquidityOperation.Direction.Add, failed = true), record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_jettonTransferWithOtherComment_isNotLabelled() {
        val record = liquidityRecord(sendJetton(comment = "thanks"))

        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_burnAndIncomingTransfers_isRemove() {
        val record = liquidityRecord(
            burn(),
            receiveJetton(),
            receiveJetton(),
            tonTransfer(from = other, to = own),
        )

        assertEquals(
            LiquidityOperation(LiquidityOperation.Direction.Remove, failed = false),
            record.liquidityOperation
        )
    }

    @Test
    fun createTransactionRecord_burnWithoutIncomingTransfer_isNotLabelled() {
        val record = liquidityRecord(burn())

        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_lpSentToZeroAddress_isNotLabelled() {
        val record = liquidityRecord(sendJetton(comment = null), receiveJetton())

        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_incomingTransfersWithoutBurn_isNotLabelled() {
        val record = liquidityRecord(receiveJetton(), receiveJetton())

        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_burnWithZeroAmount_isNotLabelled() {
        val record = liquidityRecord(burn(amount = BigInteger.ZERO), receiveJetton())

        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_failedBurn_isNotLabelled() {
        val record = liquidityRecord(burn(status = Action.Status.FAILED), receiveJetton())

        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_twoBurns_isNotLabelled() {
        val record = liquidityRecord(burn(), burn(), receiveJetton())

        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_burnOfForeignWallet_isNotLabelled() {
        val record = liquidityRecord(burn(sender = other), receiveJetton())

        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_jettonSwap_isNotLabelled() {
        val record = liquidityRecord(swap())

        assertNull(record.liquidityOperation)
    }

    @Test
    fun createTransactionRecord_jettonSentWithReturn_showsOnlySendAndRealFee() {
        val record = historyRecord(-50_000_000L, sendJetton(null), refund(40_000_000L))

        assertIs<TonTransactionRecord.Action.Type.Send>(record.shownActions.single().type)
        assertFee("0.01", record)
    }

    @Test
    fun createTransactionRecord_return_staysInActionsUsedForMatching() {
        val record = historyRecord(-50_000_000L, sendJetton(null), refund(40_000_000L))

        assertEquals(2, record.actions.size)
        assertNull(record.mainValue)
    }

    @Test
    fun createTransactionRecord_swapWithReturn_showsOnlySwap() {
        val record = historyRecord(-50_000_000L, refund(40_000_000L), swap())

        assertIs<TonTransactionRecord.Action.Type.Swap>(record.shownActions.single().type)
        assertFee("0.01", record)
    }

    @Test
    fun createTransactionRecord_twoReturnsAboveFee_foldsOnlyFirst() {
        val record = historyRecord(-50_000_000L, sendJetton(null), refund(40_000_000L), refund(20_000_000L))

        val receive = assertIs<TonTransactionRecord.Action.Type.Receive>(record.shownActions.last().type)
        assertEquals(2, record.shownActions.size)
        assertEquals(0, BigDecimal("0.02").compareTo(receive.value.decimalValue))
        assertFee("0.01", record)
    }

    @Test
    fun createTransactionRecord_payoutLargerThanFee_staysShown() =
        assertNothingFolded(sendJetton(null), refund(50_000_001L))

    @Test
    fun createTransactionRecord_incomingFromContractOnly_staysShown() =
        assertNothingFolded(refund(40_000_000L))

    @Test
    fun createTransactionRecord_incomingFromWallet_staysShown() =
        assertNothingFolded(sendJetton(null), refund(40_000_000L, sender = item.copy(isWallet = true)))

    @Test
    fun createTransactionRecord_failedActionWithReturn_staysShown() =
        assertNothingFolded(sendJetton(null).copy(status = Action.Status.FAILED), refund(40_000_000L))

    @Test
    fun createTransactionRecord_failedCallWithReturn_keepsReturnAndRealFee() {
        val call = contractCall(326_843_971L).copy(status = Action.Status.FAILED)
        val record = historyRecord(-330_899_949L, call, refund(325_535_571L))

        assertEquals(record.actions, record.shownActions)
        assertFee("0.004055978", record)
    }

    @Test
    fun createTransactionRecord_successfulCall_keepsFee() =
        assertFee("0.003789901", historyRecord(-3_789_901L, contractCall(1_000_000L)))

    private fun assertNothingFolded(vararg actions: Action) {
        val record = historyRecord(-50_000_000L, *actions)

        assertEquals(record.actions, record.shownActions)
        assertFee("0.05", record)
    }

    private fun assertFee(expected: String, record: TonTransactionRecord) =
        assertEquals(0, record.fee?.decimalValue?.compareTo(BigDecimal(expected)))

    @Test
    fun liquidityValues_depositWithReturn_hasNoIncomingTon() {
        val record = historyRecord(-50_000_000L, sendJetton("Call: DedustDepositLiquidity"), refund(40_000_000L))

        val (incoming, outgoing) = record.liquidityValues()

        assertEquals(emptyList(), incoming)
        assertEquals(1, outgoing.size)
    }

    @Test
    fun liquidityValues_removeWithSmallTonPayout_keepsPayoutAndFee() {
        val record = historyRecord(-265_000_000L, burn(), refund(200_000_000L), receiveJetton())

        val (incoming, _) = record.liquidityValues()

        assertEquals(2, incoming.size)
        assertFee("0.265", record)
    }

    @Test
    fun liquidityValues_removeWithReturnFromLpMaster_hidesOnlyReturn() {
        val lpMaster = item.copy(address = usdt.address)
        val record = historyRecord(
            -265_000_000L,
            burn(),
            refund(200_000_000L, sender = lpMaster),
            receiveJetton(),
            refund(50_000_000L),
        )

        val (incoming, _) = record.liquidityValues()

        assertEquals(2, incoming.size)
        assertEquals(3, record.shownActions.size)
        assertFee("0.065", record)
    }

    @Test
    fun liquidityValues_removeWithTwoReceives_returnsBothAsIncomingWithoutLpBurn() {
        val record = liquidityRecord(burn(), receiveJetton(amount = 7), receiveJetton(amount = 3))

        val (incoming, outgoing) = record.liquidityValues()

        assertEquals(1, incoming.size)
        assertEquals(0, BigDecimal("0.00001").compareTo(incoming.single().decimalValue))
        assertEquals(emptyList(), outgoing)
    }

    @Test
    fun requestPreview_nftTransferWithExcessBack_hidesExcessAndChargesRealFee() {
        val preview = preview(
            event(-50_580_000L, nftTransfer(own, other), refund(49_660_000L)),
            listOf(message(50_000_000L, address = ITEM_FRIENDLY)),
        )

        assertIs<TonTransactionRecord.Action.Type.Send>(preview.record.actions.single().type)
        assertFee("0.00092", preview.record)
    }

    @Test
    fun requestPreview_refundOfContractCall_nettedAgainstCallAndFeeStaysGas() {
        val preview = preview(
            event(-10_000_000L, contractCall(1_000_000_000L), refund(990_000_000L)),
            listOf(message(1_000_000_000L, address = ITEM_FRIENDLY)),
        )

        val call = assertIs<TonTransactionRecord.Action.Type.ContractCall>(preview.record.actions.single().type)
        assertEquals(0, BigDecimal("-0.01").compareTo(call.value.decimalValue))
        assertFee("0.01", preview.record)
    }

    @Test
    fun requestPreview_returnLargerThanPaid_staysVisible() {
        val preview = preview(
            event(-10_000_000L, refund(1_500_000_000L)),
            listOf(message(1_000_000_000L, address = ITEM_FRIENDLY)),
        )

        assertIs<TonTransactionRecord.Action.Type.Receive>(preview.record.actions.single().type)
        assertFee("0.01", preview.record)
    }

    @Test
    fun requestPreview_returnsAboveWhatWasPaid_onlyFirstFolded() {
        val preview = preview(
            event(-1_010_000_000L, refund(750_000_000L), refund(750_000_000L)),
            listOf(message(1_000_000_000L, address = ITEM_FRIENDLY)),
        )

        val receive = assertIs<TonTransactionRecord.Action.Type.Receive>(preview.record.actions.single().type)
        assertEquals(0, BigDecimal("0.75").compareTo(receive.value.decimalValue))
        assertFee("0.26", preview.record)
    }

    @Test
    fun requestPreview_tonSentToSelf_staysSendAndFeeUnchanged() {
        val preview = preview(
            event(-10_000_000L, tonTransfer(own, own)),
            listOf(message(1_000_000_000L, address = v4r2Address.toUserFriendly(bounceable = false))),
        )

        val send = assertIs<TonTransactionRecord.Action.Type.Send>(preview.record.actions.single().type)
        assertEquals(true, send.sentToSelf)
        assertFee("0.01", preview.record)
    }

    @Test
    fun requestPreview_riskAlreadyShownByActions_keepsOnlyUnshownAssets() {
        val renamedUsdt = usdt.copy(name = "Tether USD", symbol = "USD₮")
        val unknownJetton = usdt.copy(address = Address.parse(OTHER_JETTON_RAW), symbol = "SCAM")
        val deposit = action(
            Action.Type.LiquidityDeposit,
            liquidityDeposit = LiquidityDeposit(
                protocol = "stonfi",
                from = own,
                tokens = listOf(LiquidityDeposit.Token(BigInteger.valueOf(7), renamedUsdt, Address.parse(VAULT_USDT))),
            ),
        )
        val risk = EmulationRisk(
            jettons = listOf(
                EmulationRisk.JettonAmount(usdt, BigInteger.TEN),
                EmulationRisk.JettonAmount(usdt, BigInteger.valueOf(7)),
                EmulationRisk.JettonAmount(unknownJetton, BigInteger.valueOf(2_000_000L)),
            ),
            nfts = listOf(Address.parse(NFT_RAW), Address.parse(OTHER_NFT_RAW)),
        )

        val preview = preview(
            event(0L, sendJetton(comment = null), deposit, nftTransfer(own, other)),
            messages = emptyList(),
            risk = risk,
        )

        assertEquals(2, preview.riskValues.size)
        val jetton = assertIs<TransactionValue.JettonValue>(preview.riskValues[0])
        assertEquals("SCAM", jetton.coinCode)
        assertEquals(0, BigDecimal("-2").compareTo(jetton.decimalValue))
        val nft = assertIs<TransactionValue.NftValue>(preview.riskValues[1])
        assertEquals(Address.parse(OTHER_NFT_RAW).toUserFriendly(bounceable = true), nft.mintAddress)
    }

    @Test
    fun requestPreview_messagesToAddressOfRecognizedAction_keepsAllInOrder() {
        val unsupported = action(Action.Type.Unknown)
        val preview = preview(
            event(0L, contractCall(1L), unsupported),
            listOf(message(1_000_000_000L, address = ITEM_FRIENDLY), message(2_500_000_000L, address = ITEM_FRIENDLY)),
        )

        assertEquals(listOf(ITEM_FRIENDLY, ITEM_FRIENDLY), preview.requestMessages.map { it.address })
        assertEquals(
            listOf(BigDecimal("-1"), BigDecimal("-2.5")),
            preview.requestMessages.map { it.value.decimalValue?.stripTrailingZeros() },
        )
    }

    @Test
    fun requestPreview_nftInLocalDb_showsItsNameAndImage() {
        val nftAddress = Address.parse(NFT_RAW).toUserFriendly(bounceable = true)
        val risk = EmulationRisk(jettons = emptyList(), nfts = listOf(Address.parse(OTHER_NFT_RAW)))

        val preview = preview(
            event(0L, nftTransfer(own, other)),
            messages = emptyList(),
            risk = risk,
            nftItems = mapOf(nftAddress to nftRecord(nftAddress)),
        )

        val sent = assertIs<TonTransactionRecord.Action.Type.Send>(preview.record.actions.single().type).value
        val known = assertIs<TransactionValue.NftValue>(sent)
        assertEquals("olegleonov.ton", known.tokenName)
        assertEquals("https://img/nft.png", known.coinIconUrl)
        val unknown = assertIs<TransactionValue.NftValue>(preview.riskValues.single())
        assertNull(unknown.tokenName)
        assertNull(unknown.coinIconUrl)
    }

    private fun preview(
        event: Event,
        messages: List<RawMessageEntity>,
        risk: EmulationRisk = EmulationRisk(emptyList(), emptyList()),
        nftItems: Map<String, NftItemRecord> = emptyMap(),
    ): TonConnectRequestPreview {
        val coinManager = mockk<ICoinManager>()
        every { coinManager.getToken(any()) } returns null
        return converter(TokenType.Native, v4r2Address, TonWalletVersion.V4R2, coinManager)
            .requestPreview(TransactionDetails(event, risk), messages, nftItems)
    }

    private fun event(extra: Long, vararg actions: Action) =
        Event("e", 1L, 1_715_000_000L, false, true, extra, actions.toList())

    private fun nftRecord(address: String) = NftItemRecord(
        accountId = account.id,
        blockchainType = BlockchainType.Ton,
        ownerAddress = v4r2Address.toUserFriendly(bounceable = false),
        address = address,
        position = 0,
        name = "olegleonov.ton",
        description = null,
        realOwnerAddress = null,
        collectionAddress = null,
        collectionName = null,
        collectionDescription = null,
        trust = NftTrust.Whitelist,
        verified = true,
        imageUrl = "https://img/nft.png",
        largeImageUrl = null,
    )

    private fun message(amount: Long, address: String = RECIPIENT) = RawMessageEntity(address, amount, null, "")

    private fun liquidityRecord(vararg actions: Action) = historyRecord(extra = 0L, *actions)

    private fun historyRecord(extra: Long, vararg actions: Action): TonTransactionRecord {
        val coinManager = mockk<ICoinManager>()
        every { coinManager.getToken(any()) } returns null
        val event = Event("e", 1L, 1_715_000_000L, false, false, extra, actions.toList())
        return converter(TokenType.Native, v4r2Address, TonWalletVersion.V4R2, coinManager)
            .createTransactionRecord(event)
    }

    private fun converter(
        tokenType: TokenType,
        address: Address,
        version: TonWalletVersion,
        coinManager: ICoinManager = mockk(relaxed = true),
    ) = tonTransactionConverter(tonKitMock(address), account, tokenType, version, coinManager)

    private fun transferEvent(from: Address, to: Address) = event(
        Action(
            type = Action.Type.TonTransfer,
            status = Action.Status.OK,
            tonTransfer = TonTransfer(
                sender = wallet(from),
                recipient = wallet(to),
                amount = BigInteger.valueOf(1_000_000_000L),
                comment = null,
            ),
            jettonTransfer = null,
            jettonBurn = null,
            jettonMint = null,
            contractDeploy = null,
            jettonSwap = null,
            smartContractExec = null,
        )
    )

    private fun event(action: Action) = Event(
        id = EVENT_ID,
        lt = 1L,
        timestamp = 1_715_000_000L,
        scam = false,
        inProgress = false,
        extra = 0L,
        actions = listOf(action),
    )
}

private fun refund(amount: Long, sender: AccountAddress = item) = action(
    Action.Type.TonTransfer,
    tonTransfer = TonTransfer(sender, own, BigInteger.valueOf(amount), null),
)

private fun nftTransfer(from: AccountAddress, to: AccountAddress) = action(
    Action.Type.NftTransfer,
    nftTransfer = NftTransfer(Address.parse(NFT_RAW), from, to, null),
)

private fun tonTransfer(from: AccountAddress, to: AccountAddress) = action(
    Action.Type.TonTransfer,
    tonTransfer = TonTransfer(from, to, BigInteger.valueOf(1_000_000_000L), null),
)

private fun sendJetton(comment: String?) = action(
    Action.Type.JettonTransfer,
    jettonTransfer = JettonTransfer(own, other, own.address, other.address, BigInteger.TEN, comment, usdt),
)

private fun receiveJetton(amount: Long = 10) = action(
    Action.Type.JettonTransfer,
    jettonTransfer = JettonTransfer(other, own, other.address, own.address, BigInteger.valueOf(amount), null, usdt),
)

private fun burn(
    sender: AccountAddress = own,
    amount: BigInteger = BigInteger.TEN,
    status: Action.Status = Action.Status.OK,
) = action(
    Action.Type.JettonBurn,
    status = status,
    jettonBurn = JettonBurn(sender, own.address, amount, usdt),
)

private fun contractCall(tonAttached: Long) = action(
    Action.Type.SmartContract,
    smartContractExec = SmartContractExec(item, BigInteger.valueOf(tonAttached), "renew", null),
)

private fun swap() = action(
    Action.Type.JettonSwap,
    jettonSwap = JettonSwap(
        dex = "stonfi",
        amountIn = BigInteger.TEN,
        amountOut = BigInteger.TEN,
        tonIn = null,
        tonOut = BigInteger.ONE,
        userWallet = own,
        router = other,
        jettonMasterIn = usdt,
        jettonMasterOut = null,
    ),
)

private fun action(
    type: Action.Type,
    status: Action.Status = Action.Status.OK,
    tonTransfer: TonTransfer? = null,
    jettonTransfer: JettonTransfer? = null,
    jettonBurn: JettonBurn? = null,
    jettonSwap: JettonSwap? = null,
    smartContractExec: SmartContractExec? = null,
    liquidityDeposit: LiquidityDeposit? = null,
    nftTransfer: NftTransfer? = null,
) = Action(
    type, status, tonTransfer, jettonTransfer, jettonBurn, null, null, jettonSwap, smartContractExec,
    liquidityDeposit, nftTransfer
)
