package cash.p.terminal.trezor.emulator

import cash.p.terminal.trezorkit.transport.TrezorUsbCoordinator
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import io.horizontalsystems.hdwalletkit.HDExtendedKeyVersion
import io.horizontalsystems.hdwalletkit.HDKeychain
import io.horizontalsystems.hdwalletkit.Mnemonic
import cash.p.terminal.trezorkit.transport.UdpTrezorBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

/**
 * A trezor-user-env Safe 5 emulator: `TREZOR_EMULATOR_UDP_PORT` for the wire, `TREZOR_USER_ENV_URL` for its
 * controller. The first use of a phrase, [MNEMONIC] by default, starts it wiped and loads that phrase; only
 * `desktopEmulatorTest` runs these tests.
 */
object TrezorEmulator {
    const val MNEMONIC = "all all all all all all all all all all all all"

    val seed: ByteArray by lazy { Mnemonic().toSeed(MNEMONIC.split(" ")) }

    /** A Trezor account of this device; its identity key is derived from [seed] in software, not read from it. */
    val account: Account by lazy { account("trezor-emulator", seed) }

    /** As [account], for the wallet of another [seed]. */
    fun account(id: String, seed: ByteArray): Account {
        val identityKey = HDKeychain(seed).getKeyByPath("m/84'/0'/0'").serializePublic(HDExtendedKeyVersion.zpub.value)
        return Account(
            id = id,
            name = "Trezor emulator",
            type = AccountType.TrezorDevice(
                deviceId = "unknown",
                model = "T3T1",
                firmwareVersion = "",
                walletPublicKey = identityKey,
            ),
            origin = AccountOrigin.Created,
            level = 0,
        )
    }

    private val udpPort = requireNotNull(System.getenv("TREZOR_EMULATOR_UDP_PORT")?.toIntOrNull()) {
        "TREZOR_EMULATOR_UDP_PORT is not set"
    }
    private val controller = URI(
        requireNotNull(System.getenv("TREZOR_USER_ENV_URL")) { "TREZOR_USER_ENV_URL is not set" },
    )
    private val http = HttpClient.newHttpClient()

    @Volatile
    private var loadedMnemonic: String? = null

    private fun load(mnemonic: String) {
        if (mnemonic == loadedMnemonic) return
        loadedMnemonic = null
        command("emulator-start") {
            put("model", "T3T1")
            put("wipe", true)
        }
        command("emulator-setup") {
            put("mnemonic", mnemonic)
            put("pin", "")
            put("passphrase_protection", false)
            put("label", "P.CASH emulator")
            put("needs_backup", false)
        }
        loadedMnemonic = mnemonic
    }

    /** A coordinator over the emulator holding [mnemonic], the way the app reaches a USB Trezor. */
    fun coordinator(mnemonic: String = MNEMONIC): TrezorUsbCoordinator {
        load(mnemonic)
        return TrezorUsbCoordinator(UdpTrezorBackend(udpPort))
    }

    /**
     * Runs [block] while confirming every prompt the device shows. Presses go straight to the debuglink port:
     * the controller's press-yes pings the wire port, and the emulator then replies to the ping's socket.
     */
    suspend fun <T> confirming(block: suspend () -> T): T {
        // Boot and load the seed before sending debuglink presses; otherwise a press can collide with load_device.
        withContext(Dispatchers.IO) { load(loadedMnemonic ?: MNEMONIC) }
        return coroutineScope {
            val presser = launch(Dispatchers.IO) {
                DatagramSocket().use { socket ->
                    val press = DatagramPacket(PRESS_YES, PRESS_YES.size, InetAddress.getLoopbackAddress(), udpPort + 1)
                    while (true) {
                        delay(PRESS_INTERVAL)
                        socket.send(press)
                    }
                }
            }
            try {
                block()
            } finally {
                withContext(NonCancellable) { presser.cancelAndJoin() }
            }
        }
    }

    private fun command(type: String, fields: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        val replies = Replies()
        val socket = http.newWebSocketBuilder().buildAsync(controller, replies).get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        try {
            val request = buildJsonObject {
                put("type", type)
                put("id", REQUEST_ID)
                fields()
            }
            socket.sendText(request.toString(), true).get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            while (true) {
                val text = replies.messages.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS) ?: error("No reply to $type")
                val reply = Json.parseToJsonElement(text).jsonObject
                if (reply["id"]?.jsonPrimitive?.intOrNull != REQUEST_ID) continue
                check(reply["success"]?.jsonPrimitive?.boolean == true) { "$type failed: $reply" }
                return reply
            }
        } finally {
            socket.abort()
        }
    }

    private class Replies : WebSocket.Listener {
        val messages = LinkedBlockingQueue<String>()
        private val partial = StringBuilder()

        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            partial.append(data)
            if (last) {
                messages.put(partial.toString())
                partial.setLength(0)
            }
            webSocket.request(1)
            return null
        }
    }

    private const val REQUEST_ID = 1
    private const val TIMEOUT_SECONDS = 120L
    private val PRESS_INTERVAL = 300.milliseconds

    // Protocol v1 packet: "?##", DebugLinkDecision (100), payload length 2, {button: YES}, zero padded.
    private val PRESS_YES = byteArrayOf(0x3F, 0x23, 0x23, 0, 100, 0, 0, 0, 2, 0x08, 0x01).copyOf(64)
}
