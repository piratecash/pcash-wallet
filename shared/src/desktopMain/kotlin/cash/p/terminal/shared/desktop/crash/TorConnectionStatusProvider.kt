package cash.p.terminal.shared.desktop.crash

import cash.p.terminal.core.ITorManager
import cash.p.terminal.core.tor.TorSettings
import cash.p.terminal.modules.settings.security.tor.TorStatus
import io.sentry.IConnectionStatusProvider
import io.sentry.IConnectionStatusProvider.ConnectionStatus
import io.sentry.IConnectionStatusProvider.IConnectionStatusObserver
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** With Tor on, reports wait on disk until it is connected. */
class TorConnectionStatusProvider(torSettings: TorSettings) : IConnectionStatusProvider {

    // Read once: the proxy of a running process does not change, the setting is followed by a restart.
    private val torEnabled = torSettings.torEnabled
    private val observers = CopyOnWriteArraySet<IConnectionStatusObserver>()

    @Volatile
    private var torConnected = false

    fun follow(torManager: ITorManager, scope: CoroutineScope) {
        if (!torEnabled) return
        scope.launch {
            torManager.torStatusFlow.collect { status ->
                torConnected = status == TorStatus.Connected
                observers.forEach { it.onConnectionStatusChanged(connectionStatus) }
            }
        }
    }

    override fun getConnectionStatus(): ConnectionStatus = when {
        !torEnabled -> ConnectionStatus.UNKNOWN
        torConnected -> ConnectionStatus.CONNECTED
        else -> ConnectionStatus.DISCONNECTED
    }

    override fun getConnectionType(): String? = null

    override fun addConnectionStatusObserver(observer: IConnectionStatusObserver) = observers.add(observer)

    override fun removeConnectionStatusObserver(observer: IConnectionStatusObserver) {
        observers.remove(observer)
    }

    // The SDK closes it when reporting is switched off, and reporting can be switched on again.
    override fun close() = Unit
}
