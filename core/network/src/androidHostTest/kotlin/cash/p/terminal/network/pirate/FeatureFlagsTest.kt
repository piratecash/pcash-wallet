package cash.p.terminal.network.pirate

import cash.p.terminal.network.pirate.data.entity.CexProviderFlags
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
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
    fun cexMinAmountUsd_ownMinimumWinsOverTheCommonOne() {
        val flags = FeatureFlags.parse(
            """{
              "cex": {"min_amount_usd": "10"},
              "cex_providers": {
                "changenow": {"enabled": true, "fixed_rate_enabled": true},
                "quickex": {"enabled": true, "min_amount_usd": "25"},
                "baltex": {"min_amount_usd": "0.5"}
              }
            }"""
        )

        assertEquals(BigDecimal("25"), flags.cexMinAmountUsd("quickex"))
        assertEquals(BigDecimal("0.5"), flags.cexMinAmountUsd("baltex"))
        assertEquals(BigDecimal("10"), flags.cexMinAmountUsd("changenow"))
        assertEquals(BigDecimal("10"), flags.cexMinAmountUsd("p_changelly"))
        assertEquals(BigDecimal("10"), flags.cexMinAmountUsd("not_listed"))
    }

    @Test
    fun cexMinAmountUsd_notSet_fallsBack() {
        listOf("null", "\"\"").forEach { notSet ->
            val providers = """"cex_providers": {"quickex": {"min_amount_usd": $notSet}}"""

            val common = FeatureFlags.parse("""{"cex": {"min_amount_usd": "10"}, $providers}""")
            val none = FeatureFlags.parse("""{"cex": {"min_amount_usd": $notSet}, $providers}""")

            assertEquals(BigDecimal("10"), common.cexMinAmountUsd("quickex"))
            assertEquals(BigDecimal.ONE, none.cexMinAmountUsd("quickex"))
        }
        assertEquals(BigDecimal.ONE, FeatureFlags.parse("{}").cexMinAmountUsd("quickex"))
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
            """{"cex": {"min_amount_usd": "ten"}}""",
            """{"cex_providers": {"quickex": {"min_amount_usd": "25$"}}}""",
        ).forEach { text ->
            assertFailsWith<IllegalArgumentException>(text) { FeatureFlags.parse(text) }
        }
    }
}
