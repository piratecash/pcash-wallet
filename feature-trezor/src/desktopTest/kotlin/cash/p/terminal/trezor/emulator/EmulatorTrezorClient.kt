package cash.p.terminal.trezor.emulator

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.trezor.client.UsbTrezorClientProvider
import cash.p.terminal.trezorkit.client.ITrezorClient
import cash.p.terminal.trezorkit.client.TrezorEthereumDefinitions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** The app's client over the emulator; Ethereum mainnet, where the scenarios sign, is built into the firmware. */
internal val emulatorTrezorClient: ITrezorClient by lazy {
    UsbTrezorClientProvider(
        TrezorEmulator.coordinator(),
        TestDispatcherProvider(Dispatchers.IO, CoroutineScope(Dispatchers.IO)),
        { TrezorEthereumDefinitions() },
    )
}
