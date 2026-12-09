package cash.p.terminal.shared.desktop.qrscanner

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.qr_scanner_no_camera_hint_linux
import cash.p.terminal.resources.qr_scanner_no_camera_hint_macos
import cash.p.terminal.resources.qr_scanner_no_camera_hint_windows

/** Where to grant camera access on this OS; shared by the QR scanner and the login journal. */
internal fun noCameraHint() = when (DesktopOs.current) {
    DesktopOs.MacOs -> Res.string.qr_scanner_no_camera_hint_macos
    DesktopOs.Windows -> Res.string.qr_scanner_no_camera_hint_windows
    DesktopOs.Linux -> Res.string.qr_scanner_no_camera_hint_linux
}
