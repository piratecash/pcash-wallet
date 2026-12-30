package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.modules.multiswap.providers.backendswap.BackendSwapProvider
import cash.p.terminal.modules.multiswap.providers.backendswap.BackendSwapProvidersFactory
import cash.p.terminal.network.pirate.data.entity.CexFlags
import cash.p.terminal.network.pirate.data.entity.CexProviderFlags
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class SwapProvidersRegistryTest {

    private val changeNow = provider<ChangeNowProvider>("changenow")
    private val exolix = provider<ExolixProvider>("exolix")
    private val stonFi = provider<StonFiProvider>("stonfi")
    private val flags = MutableStateFlow(FeatureFlags())
    private val backendFactory = mockk<BackendSwapProvidersFactory> { every { providers } returns emptyList() }
    private val registry = SwapProvidersRegistry(
        changeNowProvider = changeNow,
        quickexProvider = provider("quickex"),
        exolixProvider = exolix,
        baltexProvider = provider("baltex"),
        yiFiProvider = provider("yifi"),
        stonFiProvider = stonFi,
        unstoppableProvidersFactory = mockk { every { create() } returns emptyList() },
        backendSwapProvidersFactory = backendFactory,
        featureFlagsRepository = mockk { every { flags } returns this@SwapProvidersRegistryTest.flags },
    )

    @Test
    fun offer_defaultFlags_lacksOnlyExolixAndYiFi() {
        val offered = registry.offer().ids()

        assertEquals(setOf("exolix", "yifi"), registry.allProviders.map { it.id }.toSet() - offered)
    }

    @Test
    fun offer_switchedOnAndOff_followsTheFlags() {
        setFlags(
            "exolix" to CexProviderFlags(enabled = true),
            "yifi" to CexProviderFlags(enabled = true),
            "changenow" to CexProviderFlags(enabled = false),
        )

        val offered = registry.offer().ids()

        assertTrue("exolix" in offered)
        assertTrue("yifi" in offered)
        assertTrue("changenow" !in offered)
        assertTrue("stonfi" in offered)
    }

    @Test
    fun offer_flagsChangedLater_keepsItsProvidersWhileTheNextOfferChanges() {
        val opened = registry.offer()

        setFlags("changenow" to CexProviderFlags(enabled = false))

        assertTrue("changenow" in opened.ids())
        assertSame(changeNow, opened.fixedRateProvider(changeNow))
        assertTrue("changenow" !in registry.offer().ids())
    }

    @Test
    fun offer_backendProvidersArriveLater_includesTheAllowedOnes() {
        setFlags("p_changelly" to CexProviderFlags(enabled = false))
        val offer = registry.offer()

        every { backendFactory.providers } returns
            listOf(provider<BackendSwapProvider>("p_changelly"), provider<BackendSwapProvider>("p_new"))

        assertTrue("p_changelly" !in offer.ids())
        assertTrue("p_new" in offer.ids())
    }

    @Test
    fun findById_switchedOffProvider_isStillFound() {
        assertSame(exolix, registry.findById("exolix"))
        assertNull(registry.findById("unknown"))
    }

    @Test
    fun fixedRateProvider_followsBothFlagsAndTheProvider() {
        assertSame(changeNow, registry.offer().fixedRateProvider(changeNow))
        assertNull(registry.offer().fixedRateProvider(stonFi))

        setFlags("changenow" to CexProviderFlags(enabled = true, fixedRateEnabled = false))
        assertNull(registry.offer().fixedRateProvider(changeNow))

        setFlags("changenow" to CexProviderFlags(enabled = false, fixedRateEnabled = true))
        assertNull(registry.offer().fixedRateProvider(changeNow))
    }

    @Test
    fun cexMinimumUsd_ownMinimumElseCommon_nullForDex() {
        every { changeNow.isCex } returns true
        every { exolix.isCex } returns true
        flags.value = FeatureFlags(
            cex = CexFlags(BigDecimal.TEN),
            cexProviders = mapOf("changenow" to CexProviderFlags(minAmountUsd = BigDecimal("2.5"))),
        )
        val offer = registry.offer()

        flags.value = FeatureFlags()

        assertEquals(BigDecimal("2.5"), offer.cexMinimumUsd(changeNow))
        assertEquals(BigDecimal.TEN, offer.cexMinimumUsd(exolix))
        assertNull(offer.cexMinimumUsd(stonFi))
        assertEquals(BigDecimal.ONE, registry.offer().cexMinimumUsd(changeNow))
    }

    private fun setFlags(vararg providers: Pair<String, CexProviderFlags>) {
        flags.value = FeatureFlags(cexProviders = mapOf(*providers))
    }

    private fun SwapProvidersOffer.ids() = providers.map { it.id }.toSet()

    private inline fun <reified T : IMultiSwapProvider> provider(providerId: String): T =
        mockk(relaxed = true) { every { id } returns providerId }
}
