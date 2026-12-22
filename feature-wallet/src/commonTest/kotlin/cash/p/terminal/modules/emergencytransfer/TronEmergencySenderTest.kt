package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.adapters.BaseTronAdapter
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.ReceiveAccountStatus
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tronkit.TronKit.TransactionError
import io.horizontalsystems.tronkit.network.NodeResponseError
import io.horizontalsystems.tronkit.transaction.Fee
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class TronEmergencySenderTest {

    private val account = testAccount("source")
    private val trx = testToken(BlockchainType.Tron, code = "TRX", decimals = 6)
    private val usdt = testToken(BlockchainType.Tron, TokenType.Eip20(DESTINATION), "USDT", decimals = 6)
    private val trxWallet = testWallet(trx, account)
    private val usdtWallet = testWallet(usdt, account)
    private val adapter = mockk<BaseTronAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("100"))
        every { trxBalanceData } returns BalanceData(BigDecimal("100"))
        coEvery { accountStatus(any()) } returns ReceiveAccountStatus.Active
        coEvery { estimateFee(any(), any()) } returns listOf(Fee.Bandwidth(points = 345, price = 1000))
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<BaseTronAdapter>(any()) } returns adapter
    }
    private val locallyCreated = mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private val sender = TronEmergencySender(
        adapterManager = adapterManager,
        locallyCreatedTransactionRepository = locallyCreated,
        coinManager = mockk<ICoinManager> { every { getToken(any()) } returns trx },
    )

    @Test
    fun quote_trx_balanceMinusBandwidthFee() = runTest {
        val quote = sender.quote(trxWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("99.655000"), quote.amount)
        assertEquals(BigDecimal("0.345000"), quote.fee)
    }

    @Test
    fun quote_trxBalanceBelowFee_belowFee() = runTest {
        every { adapter.balanceData } returns BalanceData(BigDecimal("0.3"))

        assertEquals(AssetState.Skipped(SkipReason.BelowFee), sender.quote(trxWallet, DESTINATION, FeeLevel.High))
    }

    @Test
    fun quote_trc20WithoutTrxForEnergy_notEnoughForFee() = runTest {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(Fee.Energy(required = 65_000, price = 100))
        every { adapter.trxBalanceData } returns BalanceData(BigDecimal("1"))

        assertEquals(
            AssetState.Skipped(SkipReason.NotEnoughForFee, "TRX"),
            sender.quote(usdtWallet, DESTINATION, FeeLevel.High),
        )
    }

    @Test
    fun quote_trc20_wholeBalanceWithEnergyFeeLimit() = runTest {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(Fee.Energy(required = 65_000, price = 100))

        val quote = sender.quote(usdtWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("100"), quote.amount)
        assertEquals(BigDecimal("6.500000"), quote.fee)
    }

    @Test
    fun quote_trc20EstimateAboveConfirmedFeeLimit_feeIncreased() = runTest {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(Fee.Energy(required = 60_000, price = 100))
        val confirmed = TronEmergencySender.Params(feeLimit = 3_000_000)

        assertEquals(
            AssetState.Skipped(SkipReason.FeeIncreased),
            sender.quote(usdtWallet, DESTINATION, FeeLevel.High, confirmed),
        )
    }

    @Test
    fun quote_trc20EstimateWithinConfirmedFeeLimit_signsConfirmedLimit() = runTest {
        coEvery { adapter.estimateFee(any(), any()) } returns listOf(Fee.Energy(required = 30_000, price = 100))
        val confirmed = TronEmergencySender.Params(feeLimit = 6_000_000)

        val quote = sender.quote(usdtWallet, DESTINATION, FeeLevel.High, confirmed) as Quote.Ready

        assertEquals(6_000_000L, (quote.params as TronEmergencySender.Params).feeLimit)
    }

    @Test
    fun quote_destinationControlledByOthers_destinationNotControlled() = runTest {
        coEvery { adapter.accountStatus(DESTINATION) } returns ReceiveAccountStatus.ControlledByOthers

        assertEquals(
            AssetState.Skipped(SkipReason.DestinationNotControlled),
            sender.quote(trxWallet, DESTINATION, FeeLevel.High),
        )
    }

    @Test
    fun send_maybeSent_unacknowledgedWithHashInHistory() = runTest {
        val quote = sender.quote(trxWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), any()) } throws TransactionMaybeSentException(HASH, null, null)

        assertEquals(AssetState.Unacknowledged(listOf(HASH)), sender.send(quote, mockk(relaxed = true)))
        coVerify { locallyCreated.markCreated(trxWallet, HASH) }
    }

    @Test
    fun send_nodeRefusesToBuild_notSent() = runTest {
        val quote = sender.quote(trxWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), any()) } throws NodeResponseError("refused")

        assertEquals(AssetState.NotSent(SkipReason.Error), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_rejectedByNetwork_notSent() = runTest {
        val quote = sender.quote(trxWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), any()) } throws
            TransactionError.BroadcastFailed("CONTRACT_VALIDATE_ERROR", "no balance", HASH)

        assertEquals(AssetState.NotSent(SkipReason.Error), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_kitBookkeepingFailsAfterBroadcast_unacknowledged() = runTest {
        val quote = sender.quote(trxWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), any()) } throws IllegalStateException("database")

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_nodeRefusesForBalance_notSentInsufficientFunds() = runTest {
        val quote = sender.quote(trxWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), any()) } throws NodeResponseError(
            "createTransaction error: Validate TransferContract error, balance is not sufficient.",
        )

        assertEquals(AssetState.NotSent(SkipReason.InsufficientFunds), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_nodeReturnsTxId_sentInHistory() = runTest {
        val quote = sender.quote(trxWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), null) } returns HASH

        assertEquals(AssetState.Sent(listOf(HASH)), sender.send(quote, mockk(relaxed = true)))
        coVerify { locallyCreated.markCreated(trxWallet, HASH) }
    }

    private companion object {
        // The public USDT contract address: any valid base58 Tron address serves.
        const val DESTINATION = "TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t"
        const val HASH = "tron-hash"
    }
}
