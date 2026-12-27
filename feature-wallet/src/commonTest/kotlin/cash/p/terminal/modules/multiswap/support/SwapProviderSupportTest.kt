package cash.p.terminal.modules.multiswap.support

import cash.p.terminal.network.swaprepository.SwapProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwapProviderSupportTest {

    @Test
    fun swapProviderSupport_orderProviders_contactsAndOwnTransactionId() {
        val expected = mapOf(
            SwapProvider.CHANGENOW to ("support@changenow.io" to "changenow.io"),
            SwapProvider.BALTEX to ("support@baltex.io" to "baltex.io"),
            SwapProvider.QUICKEX to ("help@support.quickex.io" to "quickex.io"),
        )

        expected.forEach { (provider, contacts) ->
            val support = requireNotNull(support(provider, externalId = "external"))

            assertEquals(contacts, support.email to support.website)
            assertEquals("order", support.exchangeId)
        }
    }

    @Test
    fun swapProviderSupport_changelly_usesExternalId() {
        val support = requireNotNull(support(SwapProvider.PCASH_BACKEND, "changelly", "external"))

        assertEquals("support@changelly.com", support.email)
        assertEquals("external", support.exchangeId)
    }

    @Test
    fun swapProviderSupport_changellyWithoutExternalId_noExchangeId() {
        val support = requireNotNull(support(SwapProvider.PCASH_BACKEND, "changelly", externalId = null))

        assertNull(support.exchangeId)
    }

    @Test
    fun swapProviderSupport_noExchangeService_noEntry() {
        assertNull(support(provider = null))
        assertNull(support(SwapProvider.THORCHAIN))
        assertNull(support(SwapProvider.UNSTOPPABLE))
        assertNull(support(SwapProvider.PCASH_BACKEND, "another"))
    }

    private fun support(provider: SwapProvider?, subProviderId: String? = null, externalId: String? = null) =
        swapProviderSupport(provider, subProviderId, "order", externalId)
}
