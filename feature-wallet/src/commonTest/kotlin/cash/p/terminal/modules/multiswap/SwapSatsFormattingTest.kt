package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.wallet.TestBitcoinUnitProvider
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal
import java.util.Locale
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SwapSatsFormattingTest {

    private val unitProvider = TestBitcoinUnitProvider(BitcoinUnit.Sats)
    private val btc = token("bitcoin", "BTC", BlockchainType.Bitcoin, 8)
    private val thorBtc = token("bitcoin", "BTC", BlockchainType.Thorchain, 8)
    private val eth = token("ethereum", "ETH", BlockchainType.Ethereum, 18)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        startKoin {
            modules(module {
                single<IAppNumberFormatter> { NumberFormatter(mockk { every { currentLocale } returns Locale.US }) }
                single { CoinAmountFormatter(get(), unitProvider) }
                single<CurrencyManager> { mockk { every { baseCurrency } returns Currency("USD", "$", 2) } }
            })
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
    }

    private fun token(uid: String, code: String, blockchainType: BlockchainType, decimals: Int) =
        Token(Coin(uid, code, code), Blockchain(blockchainType, code, null), TokenType.Native, decimals)

    @Test
    fun coinValue_satsChosen_onlyBitcoinBlockchainIsInSats() {
        val amount = BigDecimal("0.00384304")

        assertEquals("384,304 sats", CoinValue(btc, amount).getFormattedFull())
        assertEquals("384,304 sats", CoinValue(btc, amount).formattedExact())
        assertEquals("0.003843 BTC", CoinValue(thorBtc, amount).getFormattedFull())
        assertEquals("0.00384304 BTC", CoinValue(thorBtc, amount).formattedExact())
    }

    @Test
    fun coinValue_btcChosen_staysInBtc() {
        unitProvider.bitcoinUnitFlow.value = BitcoinUnit.Btc

        assertEquals("0.003843 BTC", CoinValue(btc, BigDecimal("0.00384304")).getFormattedFull())
        assertEquals("0.00384304 BTC", CoinValue(btc, BigDecimal("0.00384304")).formattedExact())
    }

    @Test
    fun swapPrice_satsChosen_ratesStayInBtc() {
        val helper = SwapPriceUIHelper(btc, eth, BigDecimal("2"), BigDecimal("50"))

        assertEquals("1 BTC ≈ 25 ETH", helper.priceStr)
        assertEquals("1 ETH ≈ 0.04 BTC", helper.priceInvStr)
    }

    @Test
    fun providerRate_satsChosen_staysInBtcInBothDirections() {
        val fiatRates = mockk<AssetFiatRateService> { every { rateFlow(any(), any(), any()) } returns emptyFlow() }
        val viewModel = SwapSelectProviderViewModel(listOf(btcToEthQuote()), SwapAmountDirection.In, fiatRates)

        assertEquals("1 BTC" to "25 ETH", viewModel.shownRate())

        viewModel.swapRates()

        assertEquals("1 ETH" to "0.04 BTC", viewModel.shownRate())
    }

    private fun SwapSelectProviderViewModel.shownRate() =
        uiState.quoteViewItems.single().let { it.rateFrom to it.rateTo }

    private fun btcToEthQuote(): SwapProviderQuote {
        val quote = mockk<ISwapQuote> {
            every { tokenIn } returns btc
            every { tokenOut } returns eth
            every { amountIn } returns BigDecimal("2")
            every { amountOut } returns BigDecimal("50")
            every { estimationTime } returns null
        }
        return SwapProviderQuote(mockk<IMultiSwapProvider> { every { id } returns "provider" }, quote)
    }
}
