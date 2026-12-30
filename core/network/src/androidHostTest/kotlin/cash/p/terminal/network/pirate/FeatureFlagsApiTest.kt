package cash.p.terminal.network.pirate

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.test.assertFails

class FeatureFlagsApiTest {

    private val fixture = PirateApiFixture()

    @Test
    fun getFeatureFlags_success_returnsTheAnswerUnchanged() = runTest {
        fixture.body = """{"markets": {"enabled":true, "unknown" : 1}}"""

        assertEquals(fixture.body, fixture.featureFlagsApi.getFeatureFlags())
        assertEquals(listOf("https://premium/mobile/feature-flags"), fixture.requestedUrls)
    }

    @Test
    fun getFeatureFlags_notFound_throws() = runTest {
        fixture.status = HttpStatusCode.NotFound
        fixture.body = """{"message": "Not found"}"""

        assertFails { fixture.featureFlagsApi.getFeatureFlags() }
    }
}
