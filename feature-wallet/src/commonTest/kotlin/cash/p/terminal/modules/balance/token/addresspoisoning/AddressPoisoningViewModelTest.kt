package cash.p.terminal.modules.balance.token.addresspoisoning

import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TransactionInfo_Sent
import cash.p.terminal.resources.Transactions_To
import cash.p.terminal.strings.helpers.SmartMiddleFinder
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.helpers.DateHelper
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddressPoisoningViewModelTest {

    private val localStorage = mockk<TransactionSettingsStorage>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val currencyManager = mockk<CurrencyManager>(relaxed = true)
    private val numberFormatter = mockk<IAppNumberFormatter>(relaxed = true)

    @Before
    fun setUp() {
        // On the real main thread a state update outlives unmockkAll() and fails the next test class.
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(DateHelper)
        mockkObject(Translator)
        every { DateHelper.shortDate(any(), any(), any()) } returns "Apr 6"
        every { Translator.getString(Res.string.TransactionInfo_Sent) } returns "Sent"
        every { Translator.getString(Res.string.Transactions_To, *anyVararg()) } answers {
            "to ${secondArg<Array<Any>>().first()}"
        }
        every { currencyManager.baseCurrency } returns Currency(code = "USD", symbol = "$", decimal = 2)
        every { marketKit.coin(any()) } returns null
        every { marketKit.coinPrice(any(), any()) } returns null
        every { numberFormatter.formatCoinFull(any(), any(), any()) } returns "1 ETH"
        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.STANDARD
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun initialState_smartMiddleEnabledTrue_matchesStorageDefault() {
        every { localStorage.smartMiddleEnabled } returns true

        val viewModel = createViewModel(BlockchainType.Ethereum)

        assertTrue(viewModel.uiState.smartMiddleEnabled)
        assertTrue(viewModel.uiState.standardItem.smartMiddleEnabled)
        assertTrue(viewModel.uiState.compactItem.smartMiddleEnabled)
    }

    @Test
    fun initialState_smartMiddleEnabledFalse_matchesStorage() {
        every { localStorage.smartMiddleEnabled } returns false

        val viewModel = createViewModel(BlockchainType.Ethereum)

        assertFalse(viewModel.uiState.smartMiddleEnabled)
        assertFalse(viewModel.uiState.standardItem.smartMiddleEnabled)
        assertFalse(viewModel.uiState.compactItem.smartMiddleEnabled)
    }

    @Test
    fun onToggleSmartMiddle_false_persistsAndUpdatesBothPreviewItems() {
        every { localStorage.smartMiddleEnabled } returns true
        val viewModel = createViewModel(BlockchainType.Ethereum)

        viewModel.onToggleSmartMiddle(false)

        verify { localStorage.smartMiddleEnabled = false }
        assertFalse(viewModel.uiState.smartMiddleEnabled)
        assertFalse(viewModel.uiState.standardItem.smartMiddleEnabled)
        assertFalse(viewModel.uiState.compactItem.smartMiddleEnabled)
    }

    @Test
    fun previewAddress_whenDonateAddressHasNoSmartMiddleMatch_fallsBackToSampleWithCoffee() {
        val noMatchBlockchains = SharedAppConfig.donateAddresses
            .filterValues { SmartMiddleFinder.find(it) == null }
            .keys
        assertTrue(noMatchBlockchains.isNotEmpty())

        noMatchBlockchains.forEach { blockchainType ->
            every { localStorage.smartMiddleEnabled } returns true

            val viewModel = createViewModel(blockchainType)
            val previewRawAddress = requireNotNull(viewModel.uiState.standardItem.subtitleAddress).rawAddress

            assertTrue(previewRawAddress.contains("c0ffee"))
            assertNotNull(SmartMiddleFinder.find(previewRawAddress))
            assertEquals(
                previewRawAddress,
                requireNotNull(viewModel.uiState.compactItem.subtitleAddress).rawAddress,
            )
        }
    }

    private fun createViewModel(blockchainType: BlockchainType) = AddressPoisoningViewModel(
        coinUid = "ethereum",
        isPirate = false,
        blockchainType = blockchainType,
        localStorage = localStorage,
        marketKit = marketKit,
        currencyManager = currencyManager,
        numberFormatter = numberFormatter,
        coinAmountFormatter = testCoinAmountFormatter(numberFormatter),
    )
}
