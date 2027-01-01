package cash.p.terminal.modules.tokenselect

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.modules.balance.BalanceSorter
import cash.p.terminal.modules.balance.BalanceViewItem2
import cash.p.terminal.modules.balance.BalanceViewItemFactory
import cash.p.terminal.modules.balance.BalanceViewTypeManager
import cash.p.terminal.modules.balance.DefaultBalanceService
import cash.p.terminal.modules.balance.TotalBalance
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.balance.BalanceViewType
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.jetbrains.compose.resources.StringResource
import org.koin.dsl.module
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class TokenSelectViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val balanceItems = MutableStateFlow<List<BalanceItem>>(emptyList())
    private val walletsLoaded = CompletableDeferred<Unit>()
    private val service = mockk<DefaultBalanceService>(relaxed = true) {
        every { balanceItemsFlow } returns balanceItems
        coEvery { awaitWalletsLoaded() } coAnswers { walletsLoaded.await() }
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val balanceViewItemFactory = mockk<BalanceViewItemFactory> {
        every { viewItem2(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            mockk<BalanceViewItem2> { every { wallet } returns firstArg<BalanceItem>().wallet }
        }
    }
    private val balanceViewTypeManager = mockk<BalanceViewTypeManager> {
        every { balanceViewTypeFlow } returns MutableStateFlow(BalanceViewType.CoinThenFiat)
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
        startKoin {
            modules(module {
                single<DispatcherProvider> { TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)) }
                single<IAdapterManager> { adapterManager }
            })
        }
    }

    @After
    fun tearDown() {
        unmockkObject(Translator)
        stopKoin()
        Dispatchers.resetMain()
    }

    @Test
    fun uiState_walletsNotLoaded_isLoadingWithoutEmptyState() {
        val viewModel = viewModel()

        assertTrue(viewModel.uiState.isLoading)
        assertFalse(viewModel.uiState.noItems)
    }

    @Test
    fun uiState_walletsLoadedEmpty_endsLoadingWithEmptyState() {
        val viewModel = viewModel()

        walletsLoaded.complete(Unit)

        assertFalse(viewModel.uiState.isLoading)
        assertTrue(viewModel.uiState.noItems)
    }

    @Test
    fun uiState_walletsLoadedWithBalance_showsItems() {
        balanceItems.value = listOf(balanceItem(BalanceData(available = BigDecimal.ONE)))
        val viewModel = viewModel()

        walletsLoaded.complete(Unit)

        assertFalse(viewModel.uiState.isLoading)
        assertFalse(viewModel.uiState.noItems)
        assertEquals(1, viewModel.uiState.items.size)
    }

    @Test
    fun uiState_walletsLoadedBeforeCreation_showsItems() = runTest(dispatcher) {
        balanceItems.value = listOf(balanceItem(BalanceData(available = BigDecimal.ONE)))
        // Already loaded: the first refresh runs synchronously from init.
        walletsLoaded.complete(Unit)

        val viewModel = viewModel()

        assertFalse(viewModel.uiState.isLoading)
        assertEquals(1, viewModel.uiState.items.size)
    }

    @Test
    fun updateFilter_beforeWalletsLoaded_keepsLoadingAndAppliesQueryAfterwards() {
        balanceItems.value = listOf(balanceItem(BalanceData(available = BigDecimal.ONE)))
        val viewModel = viewModel()

        viewModel.updateFilter("zzz")

        assertTrue(viewModel.uiState.isLoading)

        walletsLoaded.complete(Unit)

        assertFalse(viewModel.uiState.isLoading)
        assertTrue(viewModel.uiState.items.isEmpty())
    }

    @Test
    fun setRecipientAddress_oneZcashWalletRefusesIt_hidesOnlyThatWallet() {
        val postQuantum = zcashItem(refusal = ZcashAdapter.ZcashError.PostQuantumToTex)
        val unified = zcashItem(refusal = null)
        balanceItems.value = listOf(postQuantum, unified)
        val viewModel = viewModel()

        viewModel.setRecipientAddress(TEX_ADDRESS)
        walletsLoaded.complete(Unit)

        assertEquals(listOf(unified.wallet), viewModel.uiState.items.map { it.wallet })
        assertNull(viewModel.uiState.refusalText)
    }

    @Test
    fun setRecipientAddress_everyWalletRefusesIt_explainsWhy() {
        balanceItems.value = listOf(zcashItem(refusal = ZcashAdapter.ZcashError.PostQuantumToTex))
        val viewModel = viewModel()
        walletsLoaded.complete(Unit)

        viewModel.setRecipientAddress(TEX_ADDRESS)

        assertTrue(viewModel.uiState.noItems)
        assertEquals("zcash_error_post_quantum_to_tex", viewModel.uiState.refusalText)
    }

    @Test
    fun setRecipientAddress_notAZcashAddress_keepsTheZcashWallets() {
        balanceItems.value = listOf(zcashItem(refusal = ZcashAdapter.ZcashError.InvalidAddress))
        val viewModel = viewModel()

        viewModel.setRecipientAddress(TEX_ADDRESS)
        walletsLoaded.complete(Unit)

        assertEquals(1, viewModel.uiState.items.size)
    }

    private fun zcashItem(refusal: ZcashAdapter.ZcashError?): BalanceItem {
        val wallet = mockk<Wallet>(relaxed = true) {
            every { coin } returns Coin(uid = "zcash", name = "Zcash", code = "ZEC")
            every { token.blockchainType } returns BlockchainType.Zcash
        }
        every { adapterManager.getAdapterForWallet<IAdapter>(wallet) } returns mockk<ZcashAdapter> {
            every { recipientRefusal(TEX_ADDRESS, allowPublicOutput = true) } returns refusal
        }
        return BalanceItem(
            wallet = wallet,
            balanceData = BalanceData(available = BigDecimal.ONE),
            state = AdapterState.Synced,
            sendAllowed = true,
            coinPrice = null,
        )
    }

    private fun viewModel() = TokenSelectViewModel(
        service = service,
        balanceViewItemFactory = balanceViewItemFactory,
        balanceViewTypeManager = balanceViewTypeManager,
        itemsFilter = null,
        balanceSorter = BalanceSorter(),
        balanceHiddenManager = mockk<BalanceHiddenManager>(relaxed = true),
        blockchainTypes = null,
        tokenTypes = null,
        totalBalance = mockk<TotalBalance>(relaxed = true),
    )

    @Test
    fun hasSelectableBalance_pendingOnlyBalance_returnsTrue() {
        val item = balanceItem(
            BalanceData(
                available = BigDecimal.ZERO,
                pending = BigDecimal.ONE
            )
        )

        assertTrue(item.hasSelectableBalance())
    }

    @Test
    fun hasSelectableBalance_zeroTotalBalance_returnsFalse() {
        val item = balanceItem(BalanceData(available = BigDecimal.ZERO))

        assertFalse(item.hasSelectableBalance())
    }

    private companion object {
        const val TEX_ADDRESS = "tex1recipient"
    }

    private fun balanceItem(balanceData: BalanceData) = BalanceItem(
        wallet = mockk<Wallet>(relaxed = true) {
            every { coin } returns Coin(uid = "bitcoin", name = "Bitcoin", code = "BTC")
        },
        balanceData = balanceData,
        state = AdapterState.Synced,
        sendAllowed = true,
        coinPrice = null,
    )
}
