package cash.p.terminal.modules.multiswap.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnstoppableProviderTest {

    @Test
    fun registrable_newSwaps_yieldsOnlyNear() {
        assertEquals(listOf(UnstoppableProvider.Near), UnstoppableProvider.registrable())
    }

    @Test
    fun registrable_idsDoNotCollideWithDirectlyRegisteredProviderIds() {
        // Mirrors the directly-registered ids in SwapProvidersRegistry.staticProviders (everything in
        // that list outside the Unstoppable tail). Guards against a future Unstoppable
        // sub-provider silently duplicating an already-integrated provider's quotes.
        // ChangeNowProvider/QuickexProvider/ExolixProvider/YiFiProvider/StonFiProvider take constructor
        // dependencies, so their ids are hardcoded here rather than constructed.
        val directlyRegisteredIds = setOf(
            OneInchProvider.id,
            PancakeSwapProvider.id,
            PancakeSwapV3Provider.id,
            QuickSwapProvider.id,
            UniswapProvider.id,
            UniswapV3Provider.id,
            "changenow",
            "quickex",
            "baltex",
            "exolix",
            "yifi",
            ThorChainProvider.id,
            MayaProvider.id,
            AllBridgeProvider.id,
            "stonfi",
        )

        val unstoppableIds = UnstoppableProvider.registrable().map { it.id }

        assertTrue(unstoppableIds.none { it in directlyRegisteredIds })
    }

    @Test
    fun displayTitle_knownApiId_returnsDescriptorTitle() {
        assertEquals("Barter", UnstoppableProvider.displayTitle(UnstoppableProvider.Barter.apiId))
    }

    @Test
    fun displayTitle_unknownApiId_returnsRawId() {
        assertEquals("SOME_REMOVED_PROVIDER", UnstoppableProvider.displayTitle("SOME_REMOVED_PROVIDER"))
    }

    @Test
    fun displayTitle_nullApiId_returnsNull() {
        assertNull(UnstoppableProvider.displayTitle(null))
    }
}
