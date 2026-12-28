package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.BitcoinSendResult
import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.RebroadcastOutcome
import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.adapters.BitcoinFeeInfo
import cash.p.terminal.core.adapters.LitecoinAdapter
import cash.p.terminal.core.factories.FeeRateProviderFactory
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.providers.FeeRates
import cash.p.terminal.entities.TransactionDataSortMode
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.litecoinkit.LitecoinKit
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

class BitcoinEmergencySenderTest {

    private val account = testAccount("source")
    private val btc = testToken(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84))
    private val btcWallet = testWallet(btc, account)
    private val mwebWallet = testWallet(testToken(BlockchainType.Litecoin, TokenType.Mweb), account)
    private val adapter = mockk<BitcoinBaseAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("1.0"))
        every { minimumSendAmount(any()) } returns null
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<BitcoinBaseAdapter>(btcWallet) } returns adapter
        every { getBalanceAdapterForWallet(any()) } returns null
    }
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true) {
        coEvery { register(any()) } returns "draft"
    }
    private val sender = BitcoinEmergencySender(
        adapterManager = adapterManager,
        pendingRegistrar = pendingRegistrar,
        btcBlockchainManager = mockk { every { transactionSortMode(any()) } returns TransactionDataSortMode.Shuffle },
        transactionSettings = mockk(relaxed = true),
    )
    private val recorder = SignedTransactionRecorder {}

    @Before
    fun setUp() {
        mockkObject(FeeRateProviderFactory)
        val provider = mockk<IFeeRateProvider> { coEvery { getFeeRates() } returns FeeRates(RECOMMENDED) }
        every { FeeRateProviderFactory.provider(any()) } returns provider
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun quote_normal_maxAtRecommendedRateWithFeeAndLocked() = runTest {
        every { adapter.balanceData } returns BalanceData(BigDecimal("1.0"), timeLocked = BigDecimal("0.2"))
        maxSendable(RECOMMENDED, "0.99")
        every {
            adapter.bitcoinFeeInfo(BigDecimal("0.99"), RECOMMENDED, ADDRESS, any(), any(), any(), any(), any())
        } returns BitcoinFeeInfo(emptyList(), BigDecimal("0.01"), null, null)

        val quote = sender.quote(btcWallet, ADDRESS, FeeLevel.Normal) as Quote.Ready

        assertEquals(listOf("0.99", "0.01", "0.20"), quote.figures())
    }

    @Test
    fun quote_coinsNotYetSelectable_lockedIsWhatStaysAfterAmountAndFee() = runTest {
        maxSendable(RECOMMENDED, "0.7")
        every {
            adapter.bitcoinFeeInfo(BigDecimal("0.7"), RECOMMENDED, ADDRESS, any(), any(), any(), any(), any())
        } returns BitcoinFeeInfo(emptyList(), BigDecimal("0.01"), null, null)

        val quote = sender.quote(btcWallet, ADDRESS, FeeLevel.Normal) as Quote.Ready

        assertEquals(listOf("0.7", "0.01", "0.29"), quote.figures())
    }

    @Test
    fun quote_confirmedFeeRate_keptWhenRecommendationRose() = runTest {
        maxSendable(CONFIRMED, "0.99")
        every { adapter.bitcoinFeeInfo(any(), CONFIRMED, any(), any(), any(), any(), any(), any()) } returns
            BitcoinFeeInfo(emptyList(), BigDecimal("0.01"), null, null)

        val quote = sender.quote(btcWallet, ADDRESS, FeeLevel.Normal, BitcoinEmergencySender.Params(CONFIRMED))

        assertEquals(CONFIRMED, ((quote as Quote.Ready).params as BitcoinEmergencySender.Params).feeRate)
    }

    @Test
    fun quote_high_doublesRecommendedRate() = runTest {
        maxSendable(RECOMMENDED * 2, "0.98")
        every { adapter.bitcoinFeeInfo(any(), RECOMMENDED * 2, any(), any(), any(), any(), any(), any()) } returns
            BitcoinFeeInfo(emptyList(), BigDecimal("0.02"), null, null)

        val quote = sender.quote(btcWallet, ADDRESS, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("0.98"), quote.amount)
    }

    @Test
    fun quote_balanceBelowFee_skipsBelowFee() = runTest {
        every { adapter.balanceData } returns BalanceData(BigDecimal("0.00000100"))
        maxSendable(RECOMMENDED, "0")

        assertEquals(AssetState.Skipped(SkipReason.BelowFee), sender.quote(btcWallet, ADDRESS, FeeLevel.Normal))
    }

    @Test
    fun quote_onlyTimeLockedCoins_skipsLocked() = runTest {
        every { adapter.balanceData } returns BalanceData(BigDecimal.ZERO, timeLocked = BigDecimal("0.5"))
        maxSendable(RECOMMENDED, "0")

        assertEquals(AssetState.Skipped(SkipReason.Locked), sender.quote(btcWallet, ADDRESS, FeeLevel.Normal))
    }

    @Test
    fun quote_maxBelowDustLimit_skipsBelowFee() = runTest {
        maxSendable(RECOMMENDED, "0.00000500")
        every { adapter.minimumSendAmount(ADDRESS) } returns BigDecimal("0.00000546")

        assertEquals(AssetState.Skipped(SkipReason.BelowFee), sender.quote(btcWallet, ADDRESS, FeeLevel.Normal))
    }

    @Test
    fun quote_adapterSyncing_skipsSyncing() = runTest {
        every { adapter.balanceState } returns AdapterState.Syncing()

        assertEquals(AssetState.Skipped(SkipReason.Syncing), sender.quote(btcWallet, ADDRESS, FeeLevel.Normal))
    }

    @Test
    fun send_networkHasTransaction_sent() = runTest {
        sendReturns()
        every { adapter.deliveryInfo(HASH) } returns delivery(TransactionDeliveryInfo.Stage.InNetwork)

        assertEquals(AssetState.Sent(listOf(HASH)), sender.send(ready(btcWallet), recorder))
        coVerify(exactly = 0) { adapter.rebroadcast(any()) }
        coVerify { pendingRegistrar.updateTxId("draft", UID) }
    }

    @Test
    fun send_stillPendingAfterWait_rebroadcastsOnceUnacknowledged() = runTest {
        sendReturns()
        every { adapter.deliveryInfo(HASH) } returns delivery(TransactionDeliveryInfo.Stage.Pending)
        coEvery { adapter.rebroadcast(HASH) } returns RebroadcastOutcome.Submitted(1)

        assertEquals(AssetState.Unacknowledged(listOf(HASH)), sender.send(ready(btcWallet), recorder))
        coVerify(exactly = 1) { adapter.rebroadcast(HASH) }
    }

    @Test
    fun send_rebroadcastFindsItInNetwork_sent() = runTest {
        sendReturns()
        every { adapter.deliveryInfo(HASH) } returns delivery(TransactionDeliveryInfo.Stage.Pending)
        coEvery { adapter.rebroadcast(HASH) } returns RebroadcastOutcome.InNetwork

        assertEquals(AssetState.Sent(listOf(HASH)), sender.send(ready(btcWallet), recorder))
    }

    @Test
    fun send_kitRejects_notSentAndPendingRowDropped() = runTest {
        coEvery { adapter.send(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
            IllegalStateException("insufficient")

        assertEquals(AssetState.NotSent(SkipReason.Error), sender.send(ready(btcWallet), recorder))
        coVerify { pendingRegistrar.deleteFailed("draft") }
    }

    @Test
    fun quote_mwebHelperDisagreesWithOwnAddress_skipsAddressCheckFailed() = runTest {
        val litecoin = mwebAdapter()
        every { litecoin.receiveAddress } returns "ltcmweb1-own"
        every { LitecoinKit.mwebReceiveAddress(any()) } returns "ltcmweb1-other"

        val quote = sender.quote(mwebWallet, ADDRESS, FeeLevel.Normal)

        assertEquals(AssetState.Skipped(SkipReason.AddressCheckFailed), quote)
    }

    @Test
    fun quote_mweb_feeFromKitForAmountLockedIsTheRest() = runTest {
        val litecoin = mwebAdapter()
        every { litecoin.receiveAddress } returns "ltcmweb1-own"
        every { LitecoinKit.mwebReceiveAddress(any()) } returns "ltcmweb1-own"
        every { litecoin.balanceData } returns BalanceData(BigDecimal("1.5"))
        coEvery { litecoin.maxSpendableMweb(ADDRESS, RECOMMENDED) } returns BigDecimal("0.97")
        every { litecoin.mwebFee(BigDecimal("0.97"), ADDRESS, RECOMMENDED) } returns BigDecimal("0.01")

        val quote = sender.quote(mwebWallet, ADDRESS, FeeLevel.Normal) as Quote.Ready

        assertEquals(listOf("0.97", "0.01", "0.52"), quote.figures())
    }

    @Test
    fun send_mwebThrowsAfterStart_unacknowledged() = runTest {
        val litecoin = mwebAdapter()
        coEvery { litecoin.send(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
            IllegalStateException("local store failed")

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(ready(mwebWallet), recorder))
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    private fun mwebAdapter(): LitecoinAdapter {
        mockkObject(LitecoinKit.Companion)
        val litecoin = mockk<LitecoinAdapter>(relaxed = true) { every { balanceState } returns AdapterState.Synced }
        every { adapterManager.getAdapterForWallet<BitcoinBaseAdapter>(mwebWallet) } returns litecoin
        return litecoin
    }

    private fun maxSendable(feeRate: FeeRate, amount: String) {
        every {
            adapter.availableBalance(feeRate, ADDRESS, any(), any(), any(), any(), any())
        } returns BigDecimal(amount)
    }

    private fun sendReturns() {
        coEvery { adapter.send(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            BitcoinSendResult(UID, HASH)
    }

    private fun Quote.Ready.figures() = listOf(amount, fee, lockedAmount).map { it.toPlainString() }

    private fun delivery(stage: TransactionDeliveryInfo.Stage) = TransactionDeliveryInfo(stage, 1, 1)

    private fun ready(wallet: Wallet) = Quote.Ready(
        wallet = wallet,
        address = ADDRESS,
        amount = BigDecimal("0.5"),
        fee = BigDecimal("0.001"),
        feeToken = wallet.token,
        lockedAmount = BigDecimal.ZERO,
        params = BitcoinEmergencySender.Params(RECOMMENDED),
    )

    private companion object {
        val RECOMMENDED = FeeRate.perVByte(10)
        val CONFIRMED = FeeRate.perVByte(7)
        const val ADDRESS = "bc1-destination"
        const val UID = "uid"
        const val HASH = "hash"
    }
}
