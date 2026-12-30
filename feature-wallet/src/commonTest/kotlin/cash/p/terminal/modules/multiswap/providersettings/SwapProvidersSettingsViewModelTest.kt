package cash.p.terminal.modules.multiswap.providersettings

import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.SwapProvidersOffer
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRegistry
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRepository
import cash.p.terminal.network.pirate.data.entity.CexProviderFlags
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_swap_24
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SwapProvidersSettingsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val disabledIdsFlow = MutableStateFlow<Set<String>>(emptySet())

    private var flags = FeatureFlags()

    private val registry = mockk<SwapProvidersRegistry> {
        every { allProviders } returns listOf(
            provider("changenow", "ChangeNow"),
            provider("quickex", "Quickex"),
        )
        every { offer() } answers { SwapProvidersOffer(this@mockk, flags) }
    }
    private val repository = mockk<SwapProvidersRepository>(relaxed = true) {
        every { disabledIds } returns disabledIdsFlow
        every { isDisabled(any()) } answers { firstArg<String>() in disabledIdsFlow.value }
        every { setDisabled(any(), any()) } answers {
            val id = firstArg<String>()
            disabledIdsFlow.update { if (secondArg()) it + id else it - id }
        }
        every { isMandatory(any()) } returns false
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun createState_registryProviders_listsEveryProvider() {
        val viewModel = SwapProvidersSettingsViewModel(registry, repository)

        assertEquals(listOf("changenow", "quickex"), viewModel.uiState.items.map { it.id })
    }

    @Test
    fun setProviderEnabled_flagsChangedSinceThePageOpened_keepsTheRows() {
        val viewModel = SwapProvidersSettingsViewModel(registry, repository)
        flags = FeatureFlags(cexProviders = mapOf("changenow" to CexProviderFlags(enabled = false)))

        viewModel.setProviderEnabled("quickex", false)

        val switches = viewModel.uiState.items.map { it.id to it.enabled }
        assertEquals(listOf("changenow" to true, "quickex" to false), switches)
        val reopened = SwapProvidersSettingsViewModel(registry, repository)
        assertEquals(listOf("quickex"), reopened.uiState.items.map { it.id })
    }

    private fun provider(providerId: String, providerTitle: String): IMultiSwapProvider =
        mockk(relaxed = true) {
            every { id } returns providerId
            every { title } returns providerTitle
            every { icon } returns Res.drawable.ic_swap_24
        }
}
