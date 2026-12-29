package cash.p.terminal.network.pirate

import cash.p.terminal.network.pirate.data.entity.CexProviderFlags
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFailsWith

class FeatureFlagsTest {

    @Test
    fun parse_everyFieldDiffersFromTheDefault_readsTheAnswer() {
        val flags = FeatureFlags.parse(
            """{
              "sdk": {"zcash": {"sapling_pause_date": "2027-02-01"}},
              "cex_providers": {
                "changenow":   {"enabled": true, "fixed_rate_enabled": false},
                "quickex":     {"enabled": false},
                "exolix":      {"enabled": true},
                "baltex":      {"enabled": false, "fixed_rate_enabled": false},
                "yifi":        {"enabled": true},
                "p_changelly": {"enabled": false}
              },
              "markets": {"enabled": false}
            }"""
        )

        assertEquals("2027-02-01", flags.sdk.zcash.saplingPauseDate)
        assertEquals(setOf("changenow", "exolix", "yifi"), flags.cexProviders.filterValues { it.enabled }.keys)
        assertEquals(false, flags.cexProviders["changenow"]?.fixedRateEnabled)
        assertEquals(false, flags.cexProviders["baltex"]?.fixedRateEnabled)
        assertFalse(flags.markets.enabled)
    }

    @Test
    fun parse_emptyAnswer_givesTheDefaults() {
        val flags = FeatureFlags.parse("{}")

        assertEquals(FeatureFlags(), flags)
        assertEquals(setOf("exolix", "yifi"), flags.cexProviders.filterValues { !it.enabled }.keys)
        assertEquals("2027-01-12", flags.sdk.zcash.saplingPauseDate)
        assertTrue(flags.markets.enabled)
    }

    @Test
    fun parse_fieldMissingInsideAnObject_takesTheDefaultOfThatObject() {
        val flags = FeatureFlags.parse("""{"sdk": {"zcash": {}}, "cex_providers": {"exolix": {}}, "markets": {}}""")

        assertEquals(FeatureFlags(), flags)
    }

    @Test
    fun parse_providerNotListed_keepsItsDefault() {
        val flags = FeatureFlags.parse("""{"cex_providers": {"changenow": {"enabled": false}}}""")

        assertEquals(CexProviderFlags(enabled = false, fixedRateEnabled = true), flags.cexProviders["changenow"])
        assertEquals(false, flags.cexProviders["yifi"]?.enabled)
        assertEquals(true, flags.cexProviders["baltex"]?.enabled)
    }

    @Test
    fun parse_nullPauseDate_isNotReplacedByTheDefault() {
        val flags = FeatureFlags.parse("""{"sdk": {"zcash": {"sapling_pause_date": null}}}""")

        assertNull(flags.sdk.zcash.saplingPauseDate)
    }

    @Test
    fun parse_unknownFields_areIgnored() {
        val flags = FeatureFlags.parse(
            """{"dex": {"enabled": false}, "markets": {"enabled": false, "mode": 2}, "sdk": {"ton": {}}}"""
        )

        assertFalse(flags.markets.enabled)
    }

    @Test
    fun parse_unreadableAnswer_throws() {
        listOf(
            "<html>Sign in</html>",
            """{"markets": {"enabled": """,
            "[]",
            """{"markets": []}""",
            """{"markets": {"enabled": 42}}""",
            """{"cex_providers": null}""",
        ).forEach { text ->
            assertFailsWith<IllegalArgumentException>(text) { FeatureFlags.parse(text) }
        }
    }
}
