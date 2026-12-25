package cash.p.terminal.modules.multiswap.exchanges

import cash.p.terminal.core.storage.PendingMultiSwapStorage
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.entities.PendingMultiSwap
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.multiswap.providers.buildSwapProviderTransaction
import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.transaction_swap_status_exchanging
import cash.p.terminal.resources.transaction_swap_status_waiting
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class MultiSwapExchangesViewModelTest {

    private val pendingFlow = MutableStateFlow(listOf(executingSwap()))
    private val providerTransactionsFlow = MutableStateFlow(emptyList<SwapProviderTransaction>())
    private var providerTransaction = providerTransaction(TransactionStatusEnum.WAITING)

    private val numberFormatter = mockk<IAppNumberFormatter> {
        every { formatCoinFull(any(), any(), any()) } answers {
            "${firstArg<BigDecimal>().toPlainString()} ${secondArg<String?>()}"
        }
    }
    private val pendingStorage = mockk<PendingMultiSwapStorage>(relaxed = true) {
        every { observeForActiveAccount(any()) } returns pendingFlow
    }
    private val providerStorage = mockk<SwapProviderTransactionsStorage>(relaxed = true) {
        every { observeForActiveAccount(any()) } returns providerTransactionsFlow
        every { getByOutgoingRecordUid(TX_ID) } answers { providerTransaction }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(Translator)
        every { Translator.getString(Res.string.transaction_swap_status_waiting, *anyVararg()) } returns "waiting"
        every { Translator.getString(Res.string.transaction_swap_status_exchanging, *anyVararg()) } returns "exchanging"
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun uiState_providerTransactionStatusChangesWithoutPendingChange_refreshesStatusText() {
        val viewModel = createViewModel()
        assertEquals("waiting", viewModel.uiState.items.single().statusText)

        providerTransaction = providerTransaction(TransactionStatusEnum.EXCHANGING)
        providerTransactionsFlow.value = listOf(providerTransaction)

        assertEquals("exchanging", viewModel.uiState.items.single().statusText)
    }

    @Test
    fun uiState_outgoingUidRelinkedAway_statusFoundByProviderTransactionId() {
        pendingFlow.value = listOf(executingSwap().copy(leg1ProviderTransactionId = PROVIDER_TX_ID))
        every { providerStorage.getByOutgoingRecordUid(TX_ID) } returns null
        coEvery { providerStorage.getTransaction(PROVIDER_TX_ID) } returns
            providerTransaction(TransactionStatusEnum.EXCHANGING)

        assertEquals("exchanging", createViewModel().uiState.items.single().statusText)
    }

    @Test
    fun uiState_satsChosen_onlyBitcoinChainAmountIsInSats() {
        val toBitcoin = executingSwap()
            .copy(id = "swap-2", blockchainTypeIn = "thorchain", blockchainTypeOut = "bitcoin")
        pendingFlow.value = listOf(executingSwap(), toBitcoin)

        val items = createViewModel(BitcoinUnit.Sats).uiState.items.associateBy { it.id }

        assertEquals("100000000 sats", items.getValue("swap-1").amountInFormatted)
        assertFalse(items.getValue("swap-1").amountOutFormatted.contains("sats"))
        assertFalse(items.getValue("swap-2").amountInFormatted.contains("sats"))
        assertEquals("1000000000 sats", items.getValue("swap-2").amountOutFormatted)
        assertFalse(createViewModel().uiState.items.any { "sats" in it.amountInFormatted + it.amountOutFormatted })
    }

    private fun createViewModel(unit: BitcoinUnit = BitcoinUnit.Btc) = MultiSwapExchangesViewModel(
        pendingMultiSwapStorage = pendingStorage,
        marketKit = mockk<MarketKitWrapper>(relaxed = true),
        coinAmountFormatter = testCoinAmountFormatter(numberFormatter, unit),
        swapProviderTransactionsStorage = providerStorage,
        accountManager = mockk<IAccountManager>(relaxed = true),
    )

    private fun providerTransaction(status: TransactionStatusEnum) =
        buildSwapProviderTransaction(SwapProvider.CHANGENOW, TX_ID).copy(status = status.name.lowercase())

    private fun executingSwap() = PendingMultiSwap(
        id = "swap-1",
        accountId = "account-1",
        createdAt = 1_000L,
        coinUidIn = "bitcoin",
        blockchainTypeIn = "bitcoin",
        amountIn = BigDecimal.ONE,
        coinUidIntermediate = "tether",
        blockchainTypeIntermediate = "ethereum",
        coinUidOut = "ethereum",
        blockchainTypeOut = "ethereum",
        leg1ProviderId = "changenow",
        leg1IsOffChain = true,
        leg1TransactionId = TX_ID,
        leg1AmountOut = null,
        leg1Status = PendingMultiSwap.STATUS_EXECUTING,
        leg2ProviderId = null,
        leg2IsOffChain = null,
        leg2TransactionId = null,
        leg2AmountOut = null,
        leg2Status = PendingMultiSwap.STATUS_PENDING,
        expectedAmountOut = BigDecimal.TEN,
    )

    private companion object {
        const val TX_ID = "outgoing-1"
        const val PROVIDER_TX_ID = "provider-1"
    }
}
