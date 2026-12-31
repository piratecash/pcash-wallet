package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.manager.ITorConnectionStatusUseCase
import cash.p.terminal.manager.ITorConnectionStatusUseCase.RestartResult
import cash.p.terminal.manager.TorViewState
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TorPage_Connecting
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse

@OptIn(ExperimentalTestApi::class)
class ConnectionStatusViewDesktopTest {

    @AfterTest
    fun tearDown() = stopKoin()

    @Test
    fun noConnectionView_click_doesNotReachContentBehind() = runComposeUiTest {
        assertFalse(clickReachesContentBehind { NoConnectionView() })
    }

    @Test
    fun connectionStatusView_clickWhileTorConnecting_doesNotReachContentBehind() = runComposeUiTest {
        provideTor(active = false)

        assertFalse(clickReachesContentBehind { ConnectionStatusView(TorEnabled) })
    }

    @Test
    fun connectionStatusView_clickWhileTorActive_doesNotReachContentBehind() = runComposeUiTest {
        provideTor(active = true)

        assertFalse(clickReachesContentBehind { ConnectionStatusView(TorEnabled) })
    }

    private fun ComposeUiTest.clickReachesContentBehind(strip: @Composable () -> Unit): Boolean {
        var reached = false
        setContent {
            ComposeAppTheme {
                Box {
                    Box(Modifier.matchParentSize().clickable { reached = true })
                    Column(Modifier.testTag(STRIP)) { strip() }
                }
            }
        }
        onNodeWithTag(STRIP).performClick()
        return reached
    }

    private fun provideTor(active: Boolean) {
        val useCase = object : ITorConnectionStatusUseCase {
            override val torViewState = flowOf(
                TorViewState(
                    stateText = Res.string.TorPage_Connecting,
                    showRetryButton = false,
                    torIsActive = active,
                    showNetworkConnectionError = false,
                )
            )

            override fun restartTor() = RestartResult.Success
        }
        startKoin { modules(module { single<ITorConnectionStatusUseCase> { useCase } }) }
    }

    private object TorEnabled : IConnectivityManager {
        override val torEnabled = true
        override val isConnected = MutableStateFlow(true)
        override val networkAvailabilityFlow = MutableSharedFlow<Boolean>()
        override val validatedNetworksFlow = MutableStateFlow(emptySet<Any>())
        override fun refresh() = true
        override suspend fun refreshAndAwaitValidation() = true
        override fun acquireMonitoringLease() = AutoCloseable {}
    }

    private companion object {
        const val STRIP = "strip"
    }
}
