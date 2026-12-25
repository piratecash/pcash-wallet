package cash.p.terminal.core.managers

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.wallet.amount.BitcoinUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LocalStorageManagerAmountDisplayTest {

    private val prefs = ApplicationProvider.getApplicationContext<Application>()
        .getSharedPreferences("amount_display_test", Context.MODE_PRIVATE)

    @Test
    fun amountDisplay_nothingStored_isBtcWithRounding() {
        val storage = LocalStorageManager(prefs)

        assertEquals(BitcoinUnit.Btc, storage.bitcoinUnit)
        assertTrue(storage.isRoundingAmountMainPage)
    }

    @Test
    fun amountDisplay_written_updatesFlowsAndSurvivesRestart() {
        val storage = LocalStorageManager(prefs)

        storage.bitcoinUnit = BitcoinUnit.Sats
        storage.isRoundingAmountMainPage = false

        listOf(storage, LocalStorageManager(prefs)).forEach {
            assertEquals(BitcoinUnit.Sats, it.bitcoinUnit)
            assertEquals(BitcoinUnit.Sats, it.bitcoinUnitFlow.value)
            assertFalse(it.isRoundingAmountMainPage)
            assertFalse(it.isRoundingAmountMainPageFlow.value)
        }
    }

    @Test
    fun isRoundingAmountMainPage_storedByOlderVersion_isKept() {
        prefs.edit { putBoolean("rounding_amount_main_page", false) }

        assertFalse(LocalStorageManager(prefs).isRoundingAmountMainPageFlow.value)
    }

    @Test
    fun bitcoinUnit_unknownStoredValue_isBtc() {
        prefs.edit { putString("bitcoin_unit", "Bits") }

        assertEquals(BitcoinUnit.Btc, LocalStorageManager(prefs).bitcoinUnit)
    }

    @Test
    fun clear_satsWithoutRounding_resetsBothToDefaults() {
        val storage = LocalStorageManager(prefs)
        storage.bitcoinUnit = BitcoinUnit.Sats
        storage.isRoundingAmountMainPage = false

        storage.clear()

        assertEquals(BitcoinUnit.Btc, storage.bitcoinUnitFlow.value)
        assertTrue(storage.isRoundingAmountMainPageFlow.value)
    }
}
