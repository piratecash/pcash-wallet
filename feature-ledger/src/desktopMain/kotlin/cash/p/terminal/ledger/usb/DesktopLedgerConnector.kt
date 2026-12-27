package cash.p.terminal.ledger.usb

import cash.p.terminal.ledger.domain.LedgerConnector
import cash.p.terminal.ledger.domain.LedgerNotFoundException
import cash.p.terminal.ledger.domain.LedgerPresence
import cash.p.terminal.ledgerkit.apdu.LedgerException
import cash.p.terminal.ledgerkit.device.LedgerModel
import cash.p.terminal.ledgerkit.transport.LedgerHidOpenException
import cash.p.terminal.ledgerkit.transport.LedgerTransport
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException.Problem
import cash.p.terminal.wallet.hardware.HardwareVendor
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

internal class DesktopLedgerConnector(
    private val bus: DesktopHidBus,
    private val dispatcherProvider: DispatcherProvider,
) : LedgerConnector {

    override val awaitingPermission: StateFlow<Boolean> = MutableStateFlow(false)

    override val presence: LedgerPresence
        get() = try {
            when (bus.attachedDevices().size) {
                0 -> LedgerPresence.None
                1 -> LedgerPresence.Single
                else -> LedgerPresence.Multiple
            }
        } catch (error: Exception) {
            logger.w(error) { "Failed to enumerate Ledger devices" }
            LedgerPresence.None
        }

    override val isDevicePresent: Boolean
        get() = presence == LedgerPresence.Single

    @Volatile
    override var model: LedgerModel = LedgerModel.Unknown
        private set

    @OptIn(ExperimentalAtomicApi::class)
    override suspend fun open(): LedgerTransport {
        // Kept outside withContext so cancellation during return dispatch still closes the handle.
        val opened = AtomicReference<LedgerTransport?>(null)
        return try {
            val transport = withContext(dispatcherProvider.io) {
                val result = try {
                    bus.openSingle()
                } catch (error: LedgerHidOpenException) {
                    throw error.toConnectorException()
                }
                opened.store(result.transport)
                ensureActive()
                model = result.device.model
                MappingLedgerTransport(result.transport)
            }
            opened.exchange(null)
            transport
        } catch (error: CancellationException) {
            val orphan = opened.exchange(null)
            if (orphan != null) {
                withContext(NonCancellable + dispatcherProvider.io) { orphan.close() }
            }
            throw error
        }
    }

    private fun LedgerHidOpenException.toConnectorException(): Exception = when (reason) {
        LedgerHidOpenException.Reason.NotFound -> LedgerNotFoundException()
        LedgerHidOpenException.Reason.AccessDenied ->
            DesktopUsbSetupException(Problem.OsAccessDenied, this, HardwareVendor.Ledger)
        LedgerHidOpenException.Reason.Busy ->
            DesktopUsbSetupException(Problem.ClaimedByOtherApp, this, HardwareVendor.Ledger)
        LedgerHidOpenException.Reason.Failed -> LedgerException.TransportClosed(this)
    }

    private class MappingLedgerTransport(private val inner: LedgerTransport) : LedgerTransport {
        override suspend fun exchange(apdu: ByteArray): ByteArray = try {
            inner.exchange(apdu)
        } catch (error: LedgerHidOpenException) {
            if (error.reason == LedgerHidOpenException.Reason.Busy) {
                throw DesktopUsbSetupException(Problem.ClaimedByOtherApp, error, HardwareVendor.Ledger)
            }
            throw LedgerException.TransportClosed(error)
        }

        override fun close() = inner.close()
    }

    private companion object {
        val logger = Logger.withTag("DesktopLedgerConnector")
    }
}
