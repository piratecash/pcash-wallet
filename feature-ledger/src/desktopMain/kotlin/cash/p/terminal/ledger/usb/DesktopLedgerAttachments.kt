package cash.p.terminal.ledger.usb

import cash.p.terminal.ledger.domain.LedgerAttachments
import cash.p.terminal.ledgerkit.transport.DesktopLedgerDevice
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlin.time.Duration.Companion.seconds

internal class DesktopLedgerAttachments(
    private val bus: DesktopHidBus,
    private val dispatcherProvider: DispatcherProvider,
) : LedgerAttachments {

    override val attached: Flow<Unit> = flow {
        var previous: Set<String>? = null
        var hadFailure = false
        while (true) {
            val current = readPaths()
            if (current != null) {
                val changed = previous != null && current != previous
                if (current.size == 1 && (changed || hadFailure)) {
                    emit(Unit)
                }
                previous = current
                hadFailure = false
            } else {
                hadFailure = true
            }
            delay(POLL_INTERVAL)
        }
    }.flowOn(dispatcherProvider.io)

    private fun readPaths(): Set<String>? = try {
        bus.attachedDevices().mapTo(mutableSetOf(), DesktopLedgerDevice::path)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        logger.w(error) { "Failed to poll Ledger devices" }
        null
    }

    private companion object {
        val logger = Logger.withTag("DesktopLedgerAttachments")
        val POLL_INTERVAL = 2.seconds
    }
}
