# Third-party notices

The desktop package includes the following third-party components for QR scanning with a webcam.

| Component | License | Upstream |
|---|---|---|
| openpnp-capture (native camera library) | MIT | https://github.com/openpnp/openpnp-capture (built from https://github.com/piratecash/openpnp-capture) |
| openpnp-capture-java (Java binding) | MIT | https://github.com/openpnp/openpnp-capture-java (built from https://github.com/piratecash/openpnp-capture-java) |
| libjpeg-turbo (MJPEG decoding inside openpnp-capture on Linux) | BSD-3-Clause, IJG | https://github.com/libjpeg-turbo/libjpeg-turbo |
| JNA (Java Native Access) | Apache-2.0 | https://github.com/java-native-access/jna |
| Sparrow Wallet `WebcamService` (camera selection logic, ported and modified) | Apache-2.0 | https://github.com/sparrowwallet/sparrow |

The macOS and Linux packages include Tor from the Tor Expert Bundle 16.0.1 (https://www.torproject.org).

| Component | License | Upstream |
|---|---|---|
| tor 0.4.9.16 (this build reports itself as covered by GPL-3.0, text in `GPL-3.0.txt` next to this file; the Tor sources are BSD-3-Clause) | GPL-3.0, BSD-3-Clause | https://dist.torproject.org/tor-0.4.9.16.tar.gz, build recipe: https://gitlab.torproject.org/tpo/applications/tor-browser-build/-/tags/tbb-16.0.1-build1 |
| libevent 2.1 | BSD-3-Clause | https://libevent.org |
| OpenSSL 3 (Linux package only) | Apache-2.0 | https://www.openssl.org |

The desktop package includes usb4java for talking to a Trezor over USB. libusb is statically linked into `libusb4java`,
which ships as a separate file in the app resources (`libusb4java.dylib`, `libusb4java.so`, `usb4java.dll`), so a user can rebuild it from the
sources below and replace it. LGPL-2.1 text: `libusb-LGPL-2.1.txt`; MIT text: `usb4java-MIT.txt`.

| Component | License | Upstream |
|---|---|---|
| usb4java (Java binding, Sparrow Wallet fork 1.3.6) | MIT | https://github.com/sparrowwallet/usb4java/tree/3c40c44f6766cf30f57482990b2f89a614d8d46d |
| libusb4java (JNI native) | MIT | https://github.com/usb4java/libusb4java |
| libusb | LGPL-2.1-or-later | https://github.com/libusb/libusb |

Source of the shipped natives:

| Platform | libusb4java revision | libusb | Evidence |
|---|---|---|---|
| Windows x64 | `0842e81`, unmodified | `v1.0.27`, release tarball, unpatched | https://github.com/sparrowwallet/sparrow/issues/2092 |
| macOS arm64 | not published | `v1.0.27` (the binary reports libusb 1.0.27.11882) | https://github.com/usb4java/libusb4java |
| Linux x64 | not published | `v1.0.27` (the binary reports libusb 1.0.27.11882) | https://github.com/usb4java/libusb4java |

The desktop package includes hid4java and hidapi for talking to a Ledger hardware wallet over USB HID.
MIT text: `hid4java-MIT.txt`; BSD-3-Clause text: `hidapi-BSD-3-Clause.txt`.

| Component | License | Upstream |
|---|---|---|
| hid4java 0.8.0 (Java HID wrapper) | MIT | https://github.com/gary-rowe/hid4java |
| hidapi (native USB HID library, bundled by hid4java) | BSD-3-Clause | https://github.com/libusb/hidapi |
