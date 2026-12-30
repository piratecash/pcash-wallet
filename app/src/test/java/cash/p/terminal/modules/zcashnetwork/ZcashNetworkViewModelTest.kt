package cash.p.terminal.modules.zcashnetwork

import cash.p.terminal.core.managers.ZcashPrivateLookupManager
import cash.p.terminal.core.managers.ZcashServerManager
import cash.p.terminal.core.storage.BlockchainSettingsStorage
import cash.p.zcash.PrivateLookupMode
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ZcashNetworkViewModelTest {

    private var storedUrl: String? = null
    private var storedAuto = false
    private var storedAutoUrl: String? = null
    private var storedCustom: List<String> = emptyList()
    private val storage = mockk<BlockchainSettingsStorage> {
        every { zcashServerUrl() } answers { storedUrl }
        every { saveZcashServerUrl(any()) } answers { storedUrl = firstArg() }
        every { zcashServerAuto() } answers { storedAuto }
        every { saveZcashServerAuto(any()) } answers { storedAuto = firstArg() }
        every { zcashAutoServerUrl() } answers { storedAutoUrl }
        every { saveZcashAutoServerUrl(any()) } answers { storedAutoUrl = firstArg() }
        every { zcashCustomServers() } answers { storedCustom }
        every { saveZcashCustomServers(any()) } answers { storedCustom = firstArg() }
        every { zcashPrivateLookup } answers { storedLookup }
        every { zcashPrivateLookup = any() } answers { storedLookup = firstArg() }
    }
    private var storedLookup: List<String> = emptyList()
    private val manager = ZcashServerManager(storage)
    private val privateLookupManager = ZcashPrivateLookupManager(storage)
    private val customUrl = "https://custom.example.com:443"

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() = ZcashNetworkViewModel(manager, privateLookupManager)

    @Test
    fun uiState_customServerSelected_marksOnlyCurrentAsSelected() {
        storedCustom = listOf(customUrl)
        storedUrl = customUrl

        val state = createViewModel().uiState

        assertEquals(manager.defaultServers.map { it.url }, state.defaultItems.map { it.url })
        assertEquals(listOf(false, false, false, false, false), state.defaultItems.map { it.selected })
        assertEquals(
            listOf(ZcashNetworkViewModel.ViewItem("custom.example.com:443", customUrl, selected = true)),
            state.customItems
        )
    }

    @Test
    fun onSelect_otherServer_persistsSelectionAndMovesCheckmark() {
        val viewModel = createViewModel()
        val target = manager.defaultServers[3].url

        viewModel.onSelect(target)

        assertEquals(target, storedUrl)
        assertEquals(listOf(target), viewModel.uiState.defaultItems.filter { it.selected }.map { it.url })
    }

    @Test
    fun onDelete_unselectedCustomServer_removesRowFromList() {
        storedCustom = listOf(customUrl)
        val viewModel = createViewModel()
        assertEquals(1, viewModel.uiState.customItems.size)

        viewModel.onDelete(customUrl)

        assertEquals(emptyList<ZcashNetworkViewModel.ViewItem>(), viewModel.uiState.customItems)
    }

    @Test
    fun onSelectAuto_fromManual_uiStateIsAutoWithNoSelectedRow() {
        storedUrl = manager.defaultServers[3].url
        val viewModel = createViewModel()

        viewModel.onSelectAuto()

        assertEquals(true, viewModel.uiState.isAuto)
        assertEquals(manager.defaultServers.first().name, viewModel.uiState.autoServerName)
        assertEquals(emptyList<String>(), viewModel.uiState.defaultItems.filter { it.selected }.map { it.url })
    }

    @Test
    fun onSelect_afterAuto_turnsAutoOffAndMarksServer() {
        val viewModel = createViewModel()
        viewModel.onSelectAuto()
        val target = manager.defaultServers[2].url

        viewModel.onSelect(target)

        assertEquals(false, viewModel.uiState.isAuto)
        assertEquals(null, viewModel.uiState.autoServerName)
        assertEquals(listOf(target), viewModel.uiState.defaultItems.filter { it.selected }.map { it.url })
    }

    @Test
    fun onSelectLookupMode_on_showsTheModeAndItsServerWithoutTheScheme() {
        val viewModel = createViewModel()
        assertEquals(PrivateLookupMode.OFF, viewModel.uiState.lookupMode)

        viewModel.onSelectLookupMode(PrivateLookupMode.ON)

        assertEquals(PrivateLookupMode.ON, viewModel.uiState.lookupMode)
        assertEquals("rpc.fastz.cash", viewModel.uiState.lookupServer)
    }
}
