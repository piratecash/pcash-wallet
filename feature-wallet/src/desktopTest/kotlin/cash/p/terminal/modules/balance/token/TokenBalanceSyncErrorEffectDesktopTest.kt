package cash.p.terminal.modules.balance.token

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.modules.syncerror.SyncErrorSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertSame

@OptIn(ExperimentalTestApi::class)
class TokenBalanceSyncErrorEffectDesktopTest {

    private val root = StubPage()
    private val navigation = HSNavigation(NavBackStack<HSPage>(root))
    private var failing by mutableStateOf(false)
    private var sheetAvailable = true

    @Test
    fun syncErrorEffect_failsAgainAfterTheSheetWasClosed_leavesItClosed() = runDesktopComposeUiTest {
        setEffect()
        fail()
        assertIs<SyncErrorSheet>(navigation.lastOrNull())
        navigation.navigateUp()

        retry()
        fail()

        assertSame(root, navigation.lastOrNull())
    }

    @Test
    fun syncErrorEffect_firstFailureShowsNoSheet_opensItForTheNextOne() = runDesktopComposeUiTest {
        setEffect()
        sheetAvailable = false
        fail()
        assertSame(root, navigation.lastOrNull())

        retry()
        sheetAvailable = true
        fail()

        assertIs<SyncErrorSheet>(navigation.lastOrNull())
    }

    private fun ComposeUiTest.setEffect() = setContent {
        TokenBalanceSyncErrorEffect(
            failedIconVisible = failing,
            balanceViewItem = mockk(),
            isLocked = false,
            navigation = navigation,
            onSyncErrorClick = { if (sheetAvailable) navigation.slideFromBottom(sheet()) },
        )
    }

    private fun ComposeUiTest.fail() = setFailing(true)

    private fun ComposeUiTest.retry() = setFailing(false)

    private fun ComposeUiTest.setFailing(value: Boolean) {
        failing = value
        waitForIdle()
    }

    private fun sheet() = SyncErrorSheet(
        SyncErrorSheet.Input(mockk(), errorMessage = "error", isBlockedByProvider = false, isDeviceError = false)
    )

    private class StubPage : HSPage() {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }
}
