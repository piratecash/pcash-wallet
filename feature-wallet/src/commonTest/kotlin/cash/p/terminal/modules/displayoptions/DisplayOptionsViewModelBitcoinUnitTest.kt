package cash.p.terminal.modules.displayoptions

import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.nft.NftGramHintsRepository
import cash.p.terminal.wallet.amount.BitcoinUnit
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DisplayOptionsViewModelBitcoinUnitTest {

    private var storedUnit = BitcoinUnit.Btc
    private val settings = mockk<BalanceSettingsStorage> {
        every { bitcoinUnit } answers { storedUnit }
        every { bitcoinUnit = any() } answers { storedUnit = firstArg() }
        every { isRoundingAmountMainPage } returns true
        every { displayDiffPricePeriod } returns DisplayPricePeriod.ONE_DAY
        every { displayDiffOptionType } returns DisplayDiffOptionType.BOTH
        every { showNftCollectionsFlow } returns MutableStateFlow(true)
    }
    private val gramHints = mockk<NftGramHintsRepository> { every { eligibleVersions(any()) } returns emptyFlow() }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() =
        DisplayOptionsViewModel(mockk(relaxed = true), settings, mockk(relaxed = true), gramHints)

    @Test
    fun onBitcoinUnitChanged_sats_storesAndShowsSats() {
        val viewModel = createViewModel()
        assertEquals(BitcoinUnit.Btc, viewModel.uiState.value.bitcoinUnit)

        viewModel.onBitcoinUnitChanged(BitcoinUnit.Sats)

        assertEquals(BitcoinUnit.Sats, viewModel.uiState.value.bitcoinUnit)
        assertEquals(BitcoinUnit.Sats, storedUnit)
        assertEquals(BitcoinUnit.Sats, createViewModel().uiState.value.bitcoinUnit)
    }
}
