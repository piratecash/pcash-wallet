package cash.p.terminal.trezor.ui

import cash.p.terminal.wallet.hardware.DesktopUsbSetupException

data class TrezorSetupUiState(
    val loading: Boolean = false,
    val success: Boolean = false,
    val showNotInitialized: Boolean = false,
    val osSetupProblem: DesktopUsbSetupException.Problem? = null,
    val moneroRestore: TrezorMoneroRestoreUiState = TrezorMoneroRestoreUiState(),
)

data class TrezorMoneroRestoreUiState(
    val visible: Boolean = false,
    val mode: TrezorMoneroRestoreMode? = null,
    val heightOrDate: String = "",
    val invalidHeight: Boolean = false,
    val automaticHeightUnavailable: Boolean = false,
) {
    val canSubmit: Boolean
        get() = mode == TrezorMoneroRestoreMode.NewWallet ||
            (mode == TrezorMoneroRestoreMode.ExistingWallet && heightOrDate.isNotBlank())
}

enum class TrezorMoneroRestoreMode {
    NewWallet,
    ExistingWallet,
}
