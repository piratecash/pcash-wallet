package cash.p.terminal.ui.compose.components

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import cash.p.terminal.ui_compose.components.HudHelper
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ErrorHudEffectTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        mockkObject(HudHelper)
        every { HudHelper.showErrorMessage(any(), any<String>(), any()) } returns null
    }

    @After
    fun tearDown() {
        unmockkObject(HudHelper)
    }

    @Test
    fun errorHudEffect_sameTextFailsAgainBeforeRecomposition_showsItAgain() {
        val event = mutableStateOf<ErrorHudEvent?>(null)
        var acknowledged = 0
        composeRule.setContent {
            ErrorHudEffect(event.value) {
                acknowledged++
                event.value = null
                // The next identical failure lands before Compose observes the cleared value.
                if (acknowledged == 1) event.value = ErrorHudEvent(ERROR)
            }
        }

        composeRule.runOnIdle { event.value = ErrorHudEvent(ERROR) }
        composeRule.waitForIdle()

        verify(exactly = 2) { HudHelper.showErrorMessage(any(), ERROR, any()) }
        assertNull(event.value)
    }

    private companion object {
        const val ERROR = "trezor_usb_claimed_by_other_app"
    }
}
