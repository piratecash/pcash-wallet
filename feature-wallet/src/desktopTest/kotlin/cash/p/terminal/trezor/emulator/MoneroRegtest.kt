package cash.p.terminal.trezor.emulator

import cash.p.terminal.core.IRestoreSettingsStorage
import cash.p.terminal.core.KoinLogsDao
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.DefaultMoneroDeviceWalletNative
import cash.p.terminal.core.managers.MoneroDaemonSelector
import cash.p.terminal.core.managers.MoneroDeviceWalletFileStore
import cash.p.terminal.core.managers.MoneroDeviceWalletProvisioner
import cash.p.terminal.core.managers.MoneroHardwareGateway
import cash.p.terminal.core.managers.MoneroKitWrapper
import cash.p.terminal.core.managers.MoneroNativeWalletRuntime
import cash.p.terminal.core.managers.NetworkErrorTracker
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.RestoreSettingsTrezorMoneroHeightStore
import cash.p.terminal.core.storage.MoneroFileDao
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.core.usecase.MoneroWalletServiceProvider
import cash.p.terminal.core.usecase.MoneroWalletStorage
import cash.p.terminal.core.usecase.ValidateMoneroHeightUseCase
import cash.p.terminal.entities.MoneroFileRecord
import cash.p.terminal.entities.RestoreSettingRecord
import cash.p.terminal.modules.send.mockConnectivityManager
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import com.m2049r.xmrwallet.data.Node
import com.m2049r.xmrwallet.model.TransactionInfo
import com.m2049r.xmrwallet.model.Wallet
import com.m2049r.xmrwallet.model.WalletManager
import com.piratecash.monero.MoneroNative
import io.horizontalsystems.core.BackgroundManagerState
import io.horizontalsystems.core.IBackgroundManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import java.io.File
import java.math.BigDecimal
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.minutes

/** A private `monerod --regtest --offline --fixed-difficulty 1 --rpc-ssl disabled` at `MONERO_REGTEST_URL`; only [mine] adds blocks. */
internal object MoneroRegtest {
    class Transaction(val blockHeight: Long?, val fee: Long, val inputs: Int)

    private val url = URI(requireNotNull(System.getenv("MONERO_REGTEST_URL")) { "MONERO_REGTEST_URL is not set" })
    private val http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()

    val address = InetSocketAddress(url.host, url.port)

    /** The chain length: a wallet restored from it sees only what is mined later. */
    val height: Long get() = post("/get_height").getValue("height").jsonPrimitive.long

    init {
        println("Monero native ${WalletManager.moneroVersion()}, sha256 ${nativeSha256()}")
        // A ring takes 15 matured outputs of other people, and a wallet cannot sync a chain of the genesis block alone.
        if (height < FIRST_BLOCKS) mine(FIRST_BLOCKS)
    }

    /** Points the kit at [node]. */
    fun connectKit(node: InetSocketAddress = address) {
        // Regtest blocks are v16 from height 1, which wallet2 otherwise rejects.
        WalletManager.getInstance().allowMismatchedDaemonVersion(true)
        WalletManager.getInstance().setDaemon(Node.fromString("${node.hostString}:${node.port}"))
    }

    /** Mines [blocks] paying to [to] and returns the sum of their rewards. */
    fun mine(blocks: Int, to: String = BURN_ADDRESS): Long {
        val first = height
        rpc("generateblocks") {
            put("amount_of_blocks", blocks)
            put("wallet_address", to)
        }
        val headers = rpc("get_block_headers_range") {
            put("start_height", first)
            put("end_height", first + blocks - 1)
        }
        return headers.getValue("headers").jsonArray.sumOf { it.jsonObject.getValue("reward").jsonPrimitive.long }
    }

    fun transaction(id: String): Transaction {
        val entry = post("/get_transactions") {
            putJsonArray("txs_hashes") { add(id) }
            put("decode_as_json", true)
        }.getValue("txs").jsonArray.single().jsonObject
        val body = Json.parseToJsonElement(entry.getValue("as_json").jsonPrimitive.content).jsonObject
        return Transaction(
            blockHeight = entry["block_height"]?.jsonPrimitive?.long
                .takeUnless { entry.getValue("in_pool").jsonPrimitive.boolean },
            fee = body.getValue("rct_signatures").jsonObject.getValue("txnFee").jsonPrimitive.long,
            inputs = body.getValue("vin").jsonArray.size,
        )
    }

    private fun rpc(method: String, params: JsonObjectBuilder.() -> Unit): JsonObject {
        val reply = post("/json_rpc") {
            put("jsonrpc", "2.0")
            put("id", "0")
            put("method", method)
            put("params", buildJsonObject(params))
        }
        return requireNotNull(reply["result"]) { "$method failed: $reply" }.jsonObject
    }

    private fun post(path: String, body: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        val request = HttpRequest.newBuilder(url.resolve(path))
            .POST(HttpRequest.BodyPublishers.ofString(buildJsonObject(body).toString()))
            .build()
        return Json.parseToJsonElement(http.send(request, HttpResponse.BodyHandlers.ofString()).body()).jsonObject
    }

    private fun nativeSha256(): String {
        val library = System.mapLibraryName("monerujo")
        val host = if (System.getProperty("os.name").startsWith("Mac")) "macos-arm64" else "linux-x64"
        val bytes = System.getProperty(MoneroNative.NATIVE_DIR_PROPERTY)?.let { File(it, library).readBytes() }
            ?: requireNotNull(MoneroNative::class.java.getResource("/native/$host/$library")).readBytes()
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private const val FIRST_BLOCKS = 100

    // Generated for this fixture, its keys were never kept.
    private const val BURN_ADDRESS =
        "43Mdu3DMh2nCq7RSNkYnyrQzCfNXFHFC751S8pywC6Ko5q3yxBVyP8xRh6u62c26chjPpzLkiiWSwDvovyk3UmNtCSwJNrq"
}

/** Asks for a refresh and waits until the wallet has read the whole chain. */
internal suspend fun MoneroKitWrapper.awaitTip() = withTimeout(2.minutes) {
    val tip = MoneroRegtest.height
    refresh()
    lastBlockInfoFlow.first { it?.height?.toLong() == tip }
    syncState.first { it is AdapterState.Synced }
}

internal fun Long.toXmr(): BigDecimal = BigDecimal.valueOf(this, XMR_DECIMALS)

private const val XMR_DECIMALS = 12

/** A TCP relay in front of the node that can go silent or lose one answer. */
internal class SilentRelay(private val target: InetSocketAddress = MoneroRegtest.address) : AutoCloseable {
    private val server = ServerSocket(0, BACKLOG, InetAddress.getLoopbackAddress())
    private val sockets = CopyOnWriteArrayList<Socket>()

    @Volatile
    private var silentAfter: String? = null

    @Volatile
    private var passFirst = 0

    @Volatile
    var isSilent = false
        private set

    @Volatile
    private var answerToLose: String? = null

    @Volatile
    var isAnswerLost = false
        private set

    val address = InetSocketAddress(server.inetAddress.hostAddress, server.localPort)

    init {
        thread(isDaemon = true) {
            untilClosed {
                while (true) {
                    val client = server.accept()
                    val node = Socket(target.address, target.port)
                    sockets += listOf(client, node)
                    val losesAnswer = AtomicBoolean()
                    thread(isDaemon = true) { pump(client, node, losesAnswer, fromClient = true) }
                    thread(isDaemon = true) { pump(node, client, losesAnswer, fromClient = false) }
                }
            }
        }
    }

    /** The node answers nothing at all from the request containing [request] that follows [passFirst] such ones. */
    fun goSilentOn(request: String, passFirst: Int) {
        this.passFirst = passFirst
        silentAfter = request
    }

    /** The node gets the next [request] and answers it, but the connection breaks before the answer is passed on. */
    fun loseAnswerTo(request: String) {
        answerToLose = request
    }

    fun restore() {
        silentAfter = null
        isSilent = false
        sockets.forEach(Socket::close)
        sockets.clear()
    }

    override fun close() {
        server.close()
        restore()
    }

    private fun pump(from: Socket, to: Socket, losesAnswer: AtomicBoolean, fromClient: Boolean) = untilClosed {
        val buffer = ByteArray(BUFFER_SIZE)
        var read = from.getInputStream().read(buffer)
        while (read >= 0) {
            if (fromClient) {
                val request = buffer.decodeToString(0, read)
                if (startsSilence(request)) isSilent = true
                if (takesLostAnswer(request)) losesAnswer.set(true)
            } else if (losesAnswer.get()) {
                isAnswerLost = true
                from.close()
                break
            }
            if (!isSilent) to.getOutputStream().write(buffer, 0, read)
            read = from.getInputStream().read(buffer)
        }
        to.close()
    }

    private fun startsSilence(request: String) = silentAfter?.let { it in request } == true && passFirst-- <= 0

    private fun takesLostAnswer(request: String): Boolean {
        if (answerToLose?.let { it in request } != true) return false
        answerToLose = null
        return true
    }

    private fun untilClosed(block: () -> Unit) = try {
        block()
    } catch (_: SocketException) {
        // The other side or close() ended the connection.
    }

    private companion object {
        const val BACKLOG = 50
        const val BUFFER_SIZE = 64 * 1024
    }
}

/** A software wallet of the test's own; no other wallet may be open while it is created or read. */
internal class RegtestPayee(folder: File) {
    private val file = File(folder, "payee")

    val address: String
    val subaddress: String
    val integratedAddress: String
    val paymentId: String = Wallet.generatePaymentId()

    init {
        val wallet = WalletManager.getInstance().createWallet(file, PASSWORD, "English", MoneroRegtest.height)
        check(wallet.status.isOk) { wallet.status.toString() }
        address = wallet.address
        subaddress = wallet.getSubaddress(0, 1)
        integratedAddress = wallet.getIntegratedAddress(paymentId)
        check(wallet.close(true))
    }

    /** Everything that arrived, by transaction id. */
    fun received(): Map<String, TransactionInfo> {
        MoneroRegtest.connectKit()
        val wallet = WalletManager.getInstance().openWallet(file.path, PASSWORD)
        try {
            check(wallet.init(0) && wallet.refresh()) { wallet.status.toString() }
            wallet.refreshHistory()
            return wallet.history.all.associateBy { it.hash }
        } finally {
            wallet.close(false)
        }
    }

    private companion object {
        const val PASSWORD = "payee"
    }
}

/** The app's Monero stack over real wallet files in [root]; only the rows, the lifecycle and the node are the test's. */
internal class MoneroAppStack(
    private val root: File,
    private val gateway: MoneroHardwareGateway = mockk(),
) : AutoCloseable {
    val background = TestBackground()
    var node: InetSocketAddress = MoneroRegtest.address

    private val storage = object : MoneroWalletStorage {
        override fun walletsRoot() = root
        override fun newWalletPassword() = PASSWORD
        override fun deviceWalletBaseName(account: Account, attempt: Int) = account.id
    }
    private val files = InMemoryMoneroFiles()
    private val router = mockk<StorageRouter> {
        every { account(any()) } returns mockk { every { moneroFileDao() } returns files }
    }
    private val dispatchers = TestDispatcherProvider(Dispatchers.IO, CoroutineScope(Dispatchers.IO))
    private val settingsStorage = InMemoryRestoreSettings()
    private val restoreSettings = RestoreSettingsManager(
        settingsStorage,
        mockk(),
        mockk(),
        ValidateMoneroHeightUseCase(),
        RestoreSettingsTrezorMoneroHeightStore(settingsStorage),
    )
    private val logs = KoinLogsDao()

    val service = MoneroWalletServiceProvider(storage).service

    init {
        loadKoinModules(
            module {
                single<StorageRouter> { router }
                single<MoneroWalletStorage> { storage }
            },
        )
    }

    suspend fun provision(account: Account, restoreHeight: Long) {
        MoneroDeviceWalletProvisioner(
            router,
            DefaultMoneroDeviceWalletNative(gateway),
            object : MoneroNativeWalletRuntime {
                override suspend fun <T> withExclusiveWallet(block: suspend () -> T): T = block()
            },
            MoneroDeviceWalletFileStore(storage),
            restoreSettings,
            dispatchers,
        ).provision(account, restoreHeight)
    }

    /** A software account with a random phrase whose wallet files already exist. */
    fun createSoftwareAccount(id: String, restoreHeight: Long): Account {
        val wallet = WalletManager.getInstance().createWallet(File(root, id), PASSWORD, "English", restoreHeight)
        check(wallet.status.isOk) { wallet.status.toString() }
        val words = wallet.getSeed("").split(" ")
        check(wallet.close(true))
        return Account(
            id = id,
            name = id,
            type = AccountType.MnemonicMonero(words, PASSWORD, restoreHeight, walletInnerName = id),
            origin = AccountOrigin.Created,
            level = 0,
        )
    }

    fun wrapper(account: Account) = MoneroKitWrapper(
        moneroWalletService = service,
        restoreSettingsManager = restoreSettings,
        account = account,
        dispatcherProvider = dispatchers,
        networkErrorTracker = NetworkErrorTracker(),
        moneroHardwareGateway = gateway,
        connectivityManager = mockConnectivityManager(),
        backgroundManager = background,
        ledgerUserOperations = null,
        ledgerGateway = null,
        daemonSelector = object : MoneroDaemonSelector {
            override suspend fun selectDaemon() = MoneroRegtest.connectKit(node)
        },
    )

    override fun close() {
        service.stop(false)
        logs.close()
    }

    companion object {
        const val PASSWORD = "regtest"
    }
}

/** The app stays in the foreground until [leaves] answers true; the kit asks on every block of a device pass. */
internal class TestBackground : IBackgroundManager {
    @Volatile
    var leaves: () -> Boolean = { false }

    override val stateFlow = MutableStateFlow(BackgroundManagerState.EnterForeground)
    override val foregroundEpoch = MutableStateFlow(0)
    override val inForeground: Boolean get() = !leaves()
}

private class InMemoryMoneroFiles : MoneroFileDao {
    private val records = mutableMapOf<String, MoneroFileRecord>()

    override suspend fun getAssociatedRecord(accountId: String) = records[accountId]

    override suspend fun deleteAssociatedRecord(accountId: String) {
        records -= accountId
    }

    override suspend fun insert(record: MoneroFileRecord) {
        records[record.accountId] = record
    }
}

private class InMemoryRestoreSettings : IRestoreSettingsStorage {
    private val records = mutableMapOf<Triple<String, String, String>, RestoreSettingRecord>()

    override fun restoreSettings(accountId: String, blockchainTypeUid: String) =
        restoreSettings(accountId).filter { it.blockchainTypeUid == blockchainTypeUid }

    override fun restoreSettings(accountId: String) = records.values.filter { it.accountId == accountId }

    override fun save(restoreSettingRecords: List<RestoreSettingRecord>) =
        restoreSettingRecords.forEach { records[Triple(it.accountId, it.blockchainTypeUid, it.key)] = it }

    override fun prepareForNewAccount(accountId: String) = Unit

    override fun deleteAllRestoreSettings(accountId: String) {
        records.keys.removeAll { it.first == accountId }
    }
}
