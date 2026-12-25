package cash.p.terminal.modules.emergencytransfer.ui

import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.modules.emergencytransfer.AssetState
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferEngine
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferMapper
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferStorage
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferTracker
import cash.p.terminal.modules.emergencytransfer.FeeLevel
import cash.p.terminal.modules.emergencytransfer.ManualAction
import cash.p.terminal.modules.emergencytransfer.SkipReason
import cash.p.terminal.modules.emergencytransfer.testAccount
import cash.p.terminal.modules.emergencytransfer.testToken
import cash.p.terminal.modules.emergencytransfer.testWallet
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.VisibleAccounts
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.coroutines.test.runTest
import kotlin.test.assertTrue

class EmergencyReportViewModelTest {
    private val source = testAccount("source")
    private val destination = testAccount("destination")
    private val btc = testWallet(testToken(BlockchainType.Bitcoin), source)
    private val trx = testWallet(testToken(BlockchainType.Tron), source)
    private val flowInput = EmergencyReportInput(destination.id, TRANSFER_ID, stepsTotal = 5)
    private val bannerInput = EmergencyReportInput(destination.id, TRANSFER_ID)
    private val records = MutableStateFlow(listOf(record()))
    private var active = source

    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { account(any()) } answers { listOf(source, destination).find { it.id == firstArg() } }
        every { accounts } returns listOf(source, destination)
        every { activeAccount } answers { active }
        every { accountsFlow } returns emptyFlow()
        every { visibleAccounts } returns VisibleAccounts(0, setOf(source.id, destination.id))
    }
    private val walletManager = mockk<IWalletManager> {
        coEvery { getWallets(source) } returns listOf(btc, trx)
        coEvery { getWallets(destination) } returns emptyList()
    }
    private val marketKit = mockk<MarketKitWrapper> { every { token(any()) } returns null }
    private val storage = mockk<EmergencyTransferStorage>(relaxed = true) {
        every { observeForAccount(destination.id) } returns records
    }
    private val engine = mockk<EmergencyTransferEngine>(relaxed = true)
    private val tracker = mockk<EmergencyTransferTracker> {
        coEvery { record(any(), any(), any()) } returns null
    }
    private val itemFactory = EmergencyTransferItemFactory(
        marketKit = mockk { every { coinPrice(any(), any()) } returns null },
        currencyManager = mockk { every { baseCurrency } returns Currency("USD", "$", 2) },
        adapterManager = mockk(relaxed = true),
        balanceViewItemFactory = mockk(relaxed = true),
    )

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun init_partlySentRecord_splitsSectionsAndOffersRetry() {
        val viewModel = createViewModel()

        val state = viewModel.uiState
        assertEquals(listOf<AssetStatus>(AssetStatus.Waiting), state.sent.map { it.status })
        assertEquals(
            listOf<AssetStatus>(AssetStatus.Skipped(SkipReason.NotEnoughForFee, "TRX")),
            state.notSent.map { it.status },
        )
        assertEquals(listOf(ManualAction.RetryLater), state.manualHints.map { it.action })
        assertTrue(state.waiting)
        assertTrue(state.backupRequired)
        assertEquals(FeeLevel.High, state.retry?.retry?.feeLevel)
        assertEquals(setOf(btc.tokenQueryId, trx.tokenQueryId), state.retry?.retry?.storedAssets?.keys)
    }

    @Test
    fun init_recordDeletedAfterConfirmation_keepsLastShownReport() {
        val viewModel = createViewModel()

        records.value = emptyList()

        assertEquals(1, viewModel.uiState.sent.size)
    }

    @Test
    fun leave_handsOffWithBackupPromptAndCloses() {
        val viewModel = createViewModel()

        viewModel.leave()

        coVerify { engine.handOffToDestination(destination.id, promptBackup = true) }
        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun openBackup_handsOffWithoutBackupPromptOrClosing() {
        val viewModel = createViewModel()

        viewModel.openBackup()

        coVerify { engine.handOffToDestination(destination.id, promptBackup = false) }
        coVerify(exactly = 0) { engine.handOffToDestination(any(), promptBackup = true) }
        assertFalse(viewModel.uiState.closed)
    }

    @Test
    fun hide_marksDismissedThenHandsOff() {
        val viewModel = createViewModel()

        viewModel.hide()

        coVerify { storage.setDismissedAt(destination.id, TRANSFER_ID, any()) }
        coVerify { engine.handOffToDestination(destination.id, promptBackup = true) }
        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun leave_openedFromSourceBanner_closesWithoutHandOff() {
        val viewModel = createViewModel(bannerInput)

        viewModel.leave()

        coVerify(exactly = 0) { engine.handOffToDestination(any(), any()) }
        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun hide_openedFromSourceBanner_dismissesWithoutHandOff() {
        val viewModel = createViewModel(bannerInput)

        viewModel.hide()

        coVerify { storage.setDismissedAt(destination.id, TRANSFER_ID, any()) }
        coVerify(exactly = 0) { engine.handOffToDestination(any(), any()) }
        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun openBackup_openedFromSourceBanner_keepsActiveWallet() {
        val viewModel = createViewModel(bannerInput)

        viewModel.openBackup()

        coVerify(exactly = 0) { engine.handOffToDestination(any(), any()) }
    }

    @Test
    fun leave_openedFromDestinationBannerAfterRetrySwitch_handsOffToDestination() {
        active = destination
        val viewModel = createViewModel(bannerInput)
        active = source

        viewModel.leave()

        coVerify { engine.handOffToDestination(destination.id, promptBackup = true) }
    }

    @Test
    fun init_openedFromSourceBanner_cancelsQueuedHandOff() {
        createViewModel(bannerInput)

        verify { engine.cancelHandOff() }
    }

    @Test
    fun init_notOpenedFromSourceBanner_keepsQueuedHandOff() {
        createViewModel(flowInput)
        active = destination
        createViewModel(bannerInput)

        verify(exactly = 0) { engine.cancelHandOff() }
    }

    @Test
    fun init_destinationControlledBySomeoneElse_neverAdvisesSendingThereByHand() {
        records.value = listOf(record(trxReason = AssetState.Skipped(SkipReason.DestinationNotControlled)))
        every { accountManager.visibleAccounts } returns VisibleAccounts(0, setOf(destination.id))

        val hints = createViewModel().uiState.manualHints

        assertEquals(listOf(ManualAction.AvoidDestination), hints.map { it.action })
    }

    @Test
    fun init_earlierAttemptConfirmedLaterOneWaiting_showsBothAmounts() {
        records.value = listOf(
            record(
                attempts = listOf(
                    attempt(1, EmergencyTransferMapper.CONFIRMED, amount = "2"),
                    attempt(2, EmergencyTransferMapper.SENT, amount = "1"),
                ),
            ),
        )

        val sent = createViewModel().uiState.sent

        assertEquals(
            listOf<Pair<AssetStatus, BigDecimal?>>(
                AssetStatus.Waiting to BigDecimal("1"),
                AssetStatus.Confirmed to BigDecimal("2"),
            ),
            sent.map { it.status to it.amount },
        )
    }

    @Test
    fun init_mixedStatuses_notConfirmedFirstConfirmedLast() {
        records.value = listOf(
            record(
                attempts = listOf(
                    attempt(1, EmergencyTransferMapper.CONFIRMED, amount = "2"),
                    attempt(2, EmergencyTransferMapper.SENT, amount = "1"),
                    attempt(3, EmergencyTransferMapper.NOT_CONFIRMED, amount = "3"),
                ),
            ),
        )

        val sent = createViewModel().uiState.sent

        assertEquals(
            listOf(AssetStatus.NotConfirmed, AssetStatus.Waiting, AssetStatus.Confirmed),
            sent.map { it.status },
        )
    }

    @Test
    fun transaction_twoAttemptsOneRow_looksUpNewestHashFirst() = runTest {
        val found = mockk<TransactionRecord>()
        coEvery {
            tracker.record(source.id, match { it.tokenQueryId == btc.tokenQueryId }, listOf("hash2", "hash1"))
        } returns found
        records.value = listOf(
            record(
                attempts = listOf(
                    attempt(1, EmergencyTransferMapper.SENT),
                    attempt(2, EmergencyTransferMapper.SENT),
                ),
            ),
        )
        val viewModel = createViewModel()

        val transaction = viewModel.transaction(viewModel.uiState.sent.single())

        assertSame(found, transaction?.record)
    }

    @Test
    fun transaction_notInHistory_null() = runTest {
        val viewModel = createViewModel()

        assertNull(viewModel.transaction(viewModel.uiState.sent.single()))
    }

    @Test
    fun init_replacedAttempt_feeCountedOnce() {
        records.value = listOf(
            record(
                attempts = listOf(
                    attempt(1, EmergencyTransferMapper.REPLACED, amount = "1"),
                    attempt(2, EmergencyTransferMapper.SENT, amount = "1"),
                ),
            ),
        )

        val fee = createViewModel().uiState.fee

        assertEquals(listOf(BigDecimal("0.0001")), fee.lines.map { it.amount })
    }

    @Test
    fun init_latestAttemptReplacedByRetry_showsReplacedRow() {
        records.value = listOf(record(attempts = listOf(attempt(1, EmergencyTransferMapper.REPLACED, amount = "3"))))

        val sent = createViewModel().uiState.sent

        assertEquals(
            listOf<Pair<AssetStatus, BigDecimal?>>(AssetStatus.Replaced to BigDecimal("3")),
            sent.map { it.status to it.amount },
        )
    }

    @Test
    fun init_customTokenDisabledOnSource_resolvedFromDestinationWallet() {
        val custom = testToken(BlockchainType.Ethereum, TokenType.Eip20("0xc0ffee"), "CUSTOM")
        coEvery { walletManager.getWallets(destination) } returns listOf(testWallet(custom, destination))
        records.value = listOf(
            record().copy(
                assets = listOf(EmergencyTransferAsset(TRANSFER_ID, custom.tokenQuery.id, "address", "source", null)),
                attempts = listOf(attempt(1, EmergencyTransferMapper.SENT, tokenQueryId = custom.tokenQuery.id)),
            ),
        )

        val row = createViewModel().uiState.sent.single()

        assertEquals(custom, row.token)
        assertEquals(BigDecimal("1"), row.amount)
        assertEquals(listOf("hash1"), row.txHashes)
    }

    @Test
    fun transaction_destinationVariantOfDisabledToken_looksUpTransferredAsset() = runTest {
        val sourceVariant = testToken(BlockchainType.Ton, TokenType.Jetton("source-master"), "JET")
        val destinationVariant = testToken(BlockchainType.Ton, TokenType.Jetton("destination-master"), "JET")
        coEvery { walletManager.getWallets(destination) } returns listOf(testWallet(destinationVariant, destination))
        val asset = EmergencyTransferAsset(
            TRANSFER_ID, sourceVariant.tokenQuery.id, "address", "source", null,
            destinationTokenQueryId = destinationVariant.tokenQuery.id,
        )
        records.value = listOf(
            record().copy(
                assets = listOf(asset),
                attempts = listOf(attempt(1, EmergencyTransferMapper.SENT, tokenQueryId = sourceVariant.tokenQuery.id)),
            ),
        )
        val found = mockk<TransactionRecord>()
        coEvery { tracker.record(source.id, asset, listOf("hash1")) } returns found
        val viewModel = createViewModel()

        val transaction = viewModel.transaction(viewModel.uiState.sent.single())

        assertSame(found, transaction?.record)
    }

    private fun createViewModel(input: EmergencyReportInput = flowInput) = EmergencyReportViewModel(
        input, accountManager, walletManager, marketKit, storage, engine, itemFactory, tracker,
    )

    private fun record(
        trxReason: AssetState.Skipped = AssetState.Skipped(SkipReason.NotEnoughForFee, "TRX"),
        attempts: List<EmergencyTransferAttempt> = listOf(attempt(0, EmergencyTransferMapper.SENT)),
    ) = EmergencyTransferWithDetails(
        transfer = EmergencyTransfer(TRANSFER_ID, destination.id, source.id, 0, FeeLevel.High.name, true, null),
        assets = listOf(
            EmergencyTransferAsset(TRANSFER_ID, btc.tokenQueryId, "address", "source", null, plannedAt = 0),
            EmergencyTransferAsset(
                TRANSFER_ID, trx.tokenQueryId, null, null, EmergencyTransferMapper.skipColumn(trxReason),
            ),
        ),
        attempts = attempts,
    )

    private fun attempt(
        number: Int,
        state: String,
        amount: String = "1",
        tokenQueryId: String = btc.tokenQueryId,
    ) = EmergencyTransferAttempt(
        id = "attempt$number", transferId = TRANSFER_ID, tokenQueryId = tokenQueryId, attempt = number,
        txHashes = listOf("hash$number"), amount = BigDecimal(amount), fee = BigDecimal("0.0001"),
        feeTokenQueryId = btc.tokenQueryId, feeFiat = null, state = state, reason = null, startedAt = 0,
    )

    private companion object {
        const val TRANSFER_ID = "transfer"
    }
}
