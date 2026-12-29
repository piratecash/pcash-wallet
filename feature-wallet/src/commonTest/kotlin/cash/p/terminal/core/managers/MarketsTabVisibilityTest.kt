package cash.p.terminal.core.managers

import cash.p.terminal.core.AppearanceSettingsStore
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import cash.p.terminal.network.pirate.data.entity.MarketsFlags
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MarketsTabVisibilityTest {

    private val enabledByUser = MutableStateFlow(true)
    private val flags = MutableStateFlow(FeatureFlags())
    private val store = mockk<AppearanceSettingsStore> { every { marketsTabEnabledFlow } returns enabledByUser }
    private val visibility = MarketsTabVisibility(
        store,
        mockk { every { flags } returns this@MarketsTabVisibilityTest.flags },
    )

    @Test
    fun isVisible_userAndServer_bothMustAllowTheTab() = runTest {
        for (user in listOf(true, false)) for (server in listOf(true, false)) {
            enabledByUser.value = user
            flags.value = FeatureFlags(markets = MarketsFlags(enabled = server))

            assertEquals("user=$user server=$server", user && server, visibility.isVisible)
            assertEquals("user=$user server=$server", user && server, visibility.isVisibleFlow.first())
        }
        verify(exactly = 0) { store.marketsTabEnabled = any() }
    }
}
