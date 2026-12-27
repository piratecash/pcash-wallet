package cash.p.terminal.modules.evmfee.eip1559

import cash.p.terminal.core.ethereum.EvmCoinService
import cash.p.terminal.modules.evmfee.IEvmFeeService
import cash.p.terminal.ui_compose.entities.DataState
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.eip1559.Eip1559GasPriceProvider
import io.horizontalsystems.ethereumkit.core.eip1559.FeeHistory
import io.horizontalsystems.ethereumkit.models.Chain
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Flowable
import io.reactivex.Single
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Eip1559FeeSettingsViewModelTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun onIncrementPriorityFee_robinhood_addsSmallStepToTipAndMaxFee() = runBlocking {
        val viewModel = createViewModel(Chain.RobinhoodChain, BlockchainType.RobinhoodChain)

        viewModel.onIncrementPriorityFee(viewModel.maxFee(), viewModel.tip())

        assertEquals(1_000_000L, viewModel.tip())
        assertEquals(26_000_000L, viewModel.maxFee())
    }

    @Test
    fun onDecrement_robinhood_subtractsSmallStep() = runBlocking {
        val viewModel = createViewModel(Chain.RobinhoodChain, BlockchainType.RobinhoodChain)
        viewModel.onSelectPriorityFee(viewModel.maxFee(), 5_000_000)

        viewModel.onDecrementPriorityFee(viewModel.maxFee(), viewModel.tip())
        assertEquals(4_000_000L, viewModel.tip())

        viewModel.onDecrementMaxFee(viewModel.maxFee(), viewModel.tip())
        assertEquals(28_000_000L, viewModel.maxFee())
    }

    @Test
    fun onSelectPriorityFee_robinhood_keepsTypedTipAndRaisesMaxFee() = runBlocking {
        val viewModel = createViewModel(Chain.RobinhoodChain, BlockchainType.RobinhoodChain)

        viewModel.onSelectPriorityFee(viewModel.maxFee(), 40_000_000)

        assertEquals(40_000_000L, viewModel.tip())
        assertEquals(65_000_000L, viewModel.maxFee())
    }

    @Test
    fun onIncrementPriorityFee_ethereum_addsOneGweiAndKeepsMaxFee() = runBlocking {
        val viewModel = createViewModel(Chain.Ethereum, BlockchainType.Ethereum)

        viewModel.onIncrementPriorityFee(viewModel.maxFee(), viewModel.tip())

        assertEquals(1_004_000_000L, viewModel.tip())
        assertEquals(30_000_000L, viewModel.maxFee())
    }

    private fun Eip1559FeeSettingsViewModel.maxFee() = requireNotNull(maxFeeViewItem).weiValue
    private fun Eip1559FeeSettingsViewModel.tip() = requireNotNull(priorityFeeViewItem).weiValue

    private suspend fun createViewModel(
        chain: Chain,
        blockchainType: BlockchainType,
    ): Eip1559FeeSettingsViewModel {
        val gasProvider = mockk<Eip1559GasPriceProvider> {
            every { feeHistorySingle(any(), any(), any()) } returns Single.just(feeHistory)
        }
        val gasPriceService = Eip1559GasPriceService(gasProvider, Flowable.empty(), chain)
        gasPriceService.start()
        withTimeout(TIMEOUT_MS) { gasPriceService.stateFlow.first { it is DataState.Success } }
        return Eip1559FeeSettingsViewModel(
            gasPriceService = gasPriceService,
            feeService = mockk<IEvmFeeService> { every { transactionStatusFlow } returns emptyFlow() },
            coinService = mockk<EvmCoinService> { every { token.blockchainType } returns blockchainType },
        )
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        // Base fee and tip of a real Robinhood Chain block.
        val feeHistory = FeeHistory(
            baseFeePerGas = listOf(20_000_000L),
            gasUsedRatio = listOf(0.5),
            oldestBlock = 1L,
            reward = listOf(listOf(4_000_000L)),
        )
    }
}
