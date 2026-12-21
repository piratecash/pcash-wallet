package cash.p.terminal.tangem.domain

import android.app.Application
import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Looper
import org.robolectric.RuntimeEnvironment
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AndroidNfcStateProviderTest {

    private val context: Application
        get() = RuntimeEnvironment.getApplication()
    private val nfcAdapter = mockk<NfcAdapter>()
    private var adapterEnabled = false

    @Before
    fun setUp() {
        mockkStatic(NfcAdapter::class)
        every { NfcAdapter.getDefaultAdapter(context) } returns nfcAdapter
        every { nfcAdapter.isEnabled } answers { adapterEnabled }
    }

    @After
    fun tearDown() {
        unmockkStatic(NfcAdapter::class)
    }

    @Test
    fun initialState_readsAdapterEnabled() {
        adapterEnabled = true
        assertTrue(AndroidNfcStateProvider(context).isNfcEnabledFlow.value)

        adapterEnabled = false
        assertFalse(AndroidNfcStateProvider(context).isNfcEnabledFlow.value)
    }

    @Test
    fun initialState_nullAdapter_isDisabled() {
        every { NfcAdapter.getDefaultAdapter(context) } returns null

        assertFalse(AndroidNfcStateProvider(context).isNfcEnabledFlow.value)
    }

    @Test
    fun adapterStateBroadcast_updatesFlow() {
        adapterEnabled = false
        val provider = AndroidNfcStateProvider(context)
        assertFalse(provider.isNfcEnabledFlow.value)

        context.sendBroadcast(
            Intent(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
                .putExtra(NfcAdapter.EXTRA_ADAPTER_STATE, NfcAdapter.STATE_ON)
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(provider.isNfcEnabledFlow.value)

        context.sendBroadcast(
            Intent(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
                .putExtra(NfcAdapter.EXTRA_ADAPTER_STATE, NfcAdapter.STATE_TURNING_OFF)
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(provider.isNfcEnabledFlow.value)

        context.sendBroadcast(
            Intent(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
                .putExtra(NfcAdapter.EXTRA_ADAPTER_STATE, NfcAdapter.STATE_ON)
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(provider.isNfcEnabledFlow.value)

        context.sendBroadcast(
            Intent(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
                .putExtra(NfcAdapter.EXTRA_ADAPTER_STATE, NfcAdapter.STATE_OFF)
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(provider.isNfcEnabledFlow.value)
    }

    @Test
    fun refresh_updatesFlowFromAdapter() {
        adapterEnabled = false
        val provider = AndroidNfcStateProvider(context)
        assertFalse(provider.isNfcEnabledFlow.value)

        adapterEnabled = true
        assertTrue(provider.refresh())
        assertTrue(provider.isNfcEnabledFlow.value)

        adapterEnabled = false
        assertFalse(provider.refresh())
        assertFalse(provider.isNfcEnabledFlow.value)
    }
}
