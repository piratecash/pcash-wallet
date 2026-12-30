package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.adapters.stellar.BaseStellarAdapter
import cash.p.terminal.core.adapters.stellar.StellarAdapter
import cash.p.terminal.core.adapters.stellar.StellarAssetAdapter
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.stellar.sdk.exception.BadRequestException
import org.stellar.sdk.responses.Problem
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal

class StellarEmergencySenderTest {

    private val account = testAccount("source")
    private val xlm = testToken(BlockchainType.Stellar, code = "XLM", decimals = 7)
    private val usdc = testToken(BlockchainType.Stellar, TokenType.Asset("USDC", ISSUER), "USDC", decimals = 7)
    private val xlmWallet = testWallet(xlm, account)
    private val usdcWallet = testWallet(usdc, account)
    private val xlmAdapter = mockk<StellarAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("9"), minimumBalance = BigDecimal("1.5"))
        every { maxSpendableBalance } returns BigDecimal("8.99999")
        every { sendFee } returns BigDecimal("0.00001")
        coEvery { getMinimumSendAmount(any()) } returns null
    }
    private val assetAdapter = mockk<StellarAssetAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("40"))
        every { nativeBalanceData } returns BalanceData(BigDecimal("2"))
        every { sendFee } returns BigDecimal("0.00001")
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<BaseStellarAdapter>(xlmWallet) } returns xlmAdapter
        every { getAdapterForWallet<BaseStellarAdapter>(usdcWallet) } returns assetAdapter
    }
    private val locallyCreated = mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private val scope = TestScope(StandardTestDispatcher())
    private val sender = StellarEmergencySender(
        adapterManager = adapterManager,
        locallyCreatedTransactionRepository = locallyCreated,
        coinManager = mockk<ICoinManager> { every { getToken(any()) } returns xlm },
        dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(scope.testScheduler), scope),
    )

    @Test
    fun quote_xlm_aboveReserveMinusFeeWithReserveLocked() = scope.runTest {
        val quote = sender.quote(xlmWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("8.99999"), quote.amount)
        assertEquals(BigDecimal("0.00001"), quote.fee)
        assertEquals(BigDecimal("1.5"), quote.lockedAmount)
    }

    @Test
    fun quote_onlyReserveLeft_networkReserve() = scope.runTest {
        every { xlmAdapter.balanceData } returns BalanceData(BigDecimal.ZERO, minimumBalance = BigDecimal("1.5"))
        every { xlmAdapter.maxSpendableBalance } returns BigDecimal("-0.00001")

        assertEquals(AssetState.Skipped(SkipReason.NetworkReserve), sender.quote(xlmWallet, DESTINATION, FeeLevel.High))
    }

    @Test
    fun quote_newDestinationBelowItsMinimum_belowFee() = scope.runTest {
        every { xlmAdapter.maxSpendableBalance } returns BigDecimal("0.5")
        coEvery { xlmAdapter.getMinimumSendAmount(DESTINATION) } returns BigDecimal.ONE

        assertEquals(AssetState.Skipped(SkipReason.BelowFee), sender.quote(xlmWallet, DESTINATION, FeeLevel.High))
    }

    @Test
    fun quote_assetWithoutXlmForFee_notEnoughForFee() = scope.runTest {
        every { assetAdapter.nativeBalanceData } returns BalanceData(BigDecimal.ZERO)

        assertEquals(
            AssetState.Skipped(SkipReason.NotEnoughForFee, "XLM"),
            sender.quote(usdcWallet, DESTINATION, FeeLevel.High),
        )
    }

    @Test
    fun quote_destinationWithoutTrustline_unsupported() = scope.runTest {
        every { assetAdapter.validate(DESTINATION) } throws StellarAssetAdapter.NoTrustlineError("USDC")

        assertEquals(AssetState.Skipped(SkipReason.Unsupported), sender.quote(usdcWallet, DESTINATION, FeeLevel.High))
    }

    @Test
    fun send_kitReturnsHash_sentInHistory() = scope.runTest {
        val quote = sender.quote(usdcWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { assetAdapter.send(BigDecimal("40"), DESTINATION, null) } returns HASH

        assertEquals(AssetState.Sent(listOf(HASH)), sender.send(quote, mockk(relaxed = true)))
        coVerify { locallyCreated.markCreated(usdcWallet, HASH) }
    }

    @Test
    fun send_kitThrows_unacknowledged() = scope.runTest {
        val quote = sender.quote(xlmWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { xlmAdapter.send(any(), any(), any()) } throws IOException("timeout")

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_horizonUnderfunded_notSentInsufficientFunds() = scope.runTest {
        val quote = sender.quote(xlmWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { xlmAdapter.send(any(), any(), any()) } throws rejected("tx_failed", listOf("op_underfunded"))

        assertEquals(AssetState.NotSent(SkipReason.InsufficientFunds), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_horizonOtherRejection_unacknowledged() = scope.runTest {
        val quote = sender.quote(xlmWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { xlmAdapter.send(any(), any(), any()) } throws rejected("tx_bad_seq", emptyList())

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_unknownOutcome_unacknowledgedWithHashInHistory() = scope.runTest {
        val quote = sender.quote(xlmWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { xlmAdapter.send(any(), any(), any()) } throws
            TransactionMaybeSentException(HASH, null, rejected("tx_failed", listOf("op_underfunded")))

        assertEquals(AssetState.Unacknowledged(listOf(HASH)), sender.send(quote, mockk(relaxed = true)))
        coVerify { locallyCreated.markCreated(xlmWallet, HASH) }
    }

    private fun rejected(transactionCode: String, operationCodes: List<String>): BadRequestException {
        val codes = mockk<Problem.Extras.ResultCodes> {
            every { transactionResultCode } returns transactionCode
            every { operationsResultCodes } returns operationCodes
        }
        val extras = mockk<Problem.Extras> { every { resultCodes } returns codes }
        return mockk { every { problem } returns mockk { every { this@mockk.extras } returns extras } }
    }

    private companion object {
        const val ISSUER = "GA5ZSEJYB37JRC5AVCIA5MOP4RHTM335X2KGX3IHOJAPP5RE34K4KZVN"
        const val DESTINATION = "GBRPYHIL2CI3FNQ4BXLFMNDLFJUNPU2HY3ZMFSHONUCEOASW7QC7OX2H"
        const val HASH = "stellar-hash"
    }
}
