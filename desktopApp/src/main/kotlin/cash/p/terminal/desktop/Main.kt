package cash.p.terminal.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.pollSystemTheme
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import cash.p.terminal.core.NonFatalReporter
import cash.p.terminal.core.crash.CrashReportSource
import cash.p.terminal.core.crash.CrashReporters
import cash.p.terminal.core.installRxErrorHandler
import cash.p.terminal.network.data.AppHeadersProvider
import cash.p.terminal.network.desktopAppDataFile
import cash.p.terminal.network.di.networkModule
import cash.p.terminal.network.pirate.di.PREMIUM_API_BASE_URL_QUALIFIER
import cash.p.terminal.network.initializeProtectedMacStorage
import cash.p.terminal.network.secureDesktopAppDataDirectory
import cash.p.terminal.feature.market.di.marketFeatureModule
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.desktop_already_running
import cash.p.terminal.shared.desktop.DesktopAppExit
import cash.p.terminal.shared.desktop.DesktopAppVersion
import cash.p.terminal.shared.desktop.DesktopBalanceAutoHide
import cash.p.terminal.shared.desktop.DesktopForegroundEffect
import cash.p.terminal.shared.desktop.DesktopLaunchArguments
import cash.p.terminal.shared.desktop.DesktopDAppAttentionEffect
import cash.p.terminal.shared.desktop.DesktopFeatureFlagsRefresh
import cash.p.terminal.shared.desktop.DesktopUpdateAutoCheck
import cash.p.terminal.shared.desktop.DesktopWalletSession
import cash.p.terminal.shared.desktop.DesktopWipeCoordinator
import cash.p.terminal.shared.desktop.WindowCaptureProtectionEffect
import cash.p.terminal.shared.desktop.crash.DesktopCrashSharingStorage
import cash.p.terminal.shared.desktop.crash.SentryDesktopCrashReporter
import cash.p.terminal.shared.desktop.crash.TorConnectionStatusProvider
import cash.p.terminal.shared.desktop.desktopFeatureModule
import cash.p.terminal.shared.desktop.desktopSettingsModule
import cash.p.terminal.shared.desktop.openDesktopSettings
import cash.p.terminal.shared.desktop.rememberDesktopDarkTheme
import cash.p.terminal.shared.desktop.lock.DesktopInactivityLock
import cash.p.terminal.shared.desktop.menu.DesktopRootWithMenu
import cash.p.terminal.shared.desktop.qrscanner.DesktopOs
import cash.p.terminal.shared.desktop.tor.DesktopTorPlatform
import cash.p.terminal.shared.desktop.tor.DesktopTorSettings
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.desktop.vault.SingleInstanceLock
import cash.p.terminal.shared.market.MarketCatalogSyncer
import cash.p.terminal.core.ITorManager
import cash.p.terminal.core.tor.TorSyncState
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.di.marketModule
import cash.p.zcash.ZcashNativeLibrary
import co.touchlab.kermit.Logger
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.piratecash.monero.MoneroNative
import io.horizontalsystems.core.DesktopClipboardManager
import io.horizontalsystems.core.DesktopLanguageManager
import io.horizontalsystems.core.DesktopSettingsStore
import io.horizontalsystems.dashlibnative.DashjBlsLibrary
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.sqlcipher.SqlCipherDriver
import java.awt.Desktop
import java.awt.Dimension
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.jetbrains.compose.resources.stringResource
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import javax.swing.JOptionPane
import javax.swing.UIManager
import kotlin.system.exitProcess

private const val APPLICATION_NAME = "P.CASH"

// Frame size with decorations: windows inside it are capped by its height, below this their content would be cut off.
private const val MIN_WINDOW_WIDTH = 480
private const val MIN_WINDOW_HEIGHT = 560
private const val INSTANCE_LOCK_FILE = ".instance.lock"
private const val BEAM_NATIVE_PATH_PROPERTY = "beam.sdk.native.path"
private val NATIVE_DIR_PROPERTIES = listOf(
    SqlCipherDriver.NATIVE_DIR_PROPERTY,
    DashjBlsLibrary.NATIVE_DIR_PROPERTY,
    MoneroNative.NATIVE_DIR_PROPERTY,
    ZcashNativeLibrary.NATIVE_DIR_PROPERTY,
)

private val applicationScope = MainScope()

// Releasing the lock holder releases the lock, so it stays referenced for the whole process.
private var instanceLock: SingleInstanceLock? = null

// A broken icon must not keep the wallet from opening: fall back to the platform default.
private val appIcon: Painter? by lazy {
    try {
        BitmapPainter(checkNotNull(ClassLoader.getSystemResource("p-cash.png")).readBytes().decodeToImageBitmap())
    } catch (e: Exception) {
        Logger.withTag("Main").w(e) { "App icon is unavailable" }
        null
    }
}

fun main(args: Array<String>) {
    configurePlatformLook()
    val launchArguments = DesktopLaunchArguments.parse(args)
    useBundledNatives()
    launchArguments.awaitPreviousInstance()
    openAppDataDirectory()
    instanceLock = SingleInstanceLock.acquire(desktopAppDataFile(INSTANCE_LOCK_FILE))
    if (instanceLock == null) {
        showAlreadyRunning()
        return
    }
    val settings = openDesktopSettings()
    val torConnection = TorConnectionStatusProvider(DesktopTorSettings(settings, DesktopTorPlatform(DesktopOs.current)))
    val sentry = packagedAppCrashReporter(settings, torConnection)
    val crashReporters = CrashReporters(listOfNotNull(sentry))
    crashReporters.setEnabled(DesktopCrashSharingStorage(settings).isSharing)
    val koin = try {
        startServices(settings, crashReporters, torConnection)
    } catch (e: Throwable) {
        if (sentry?.sendStartFailure(e) == true) {
            Logger.withTag("Main").e(e) { "The wallet could not start" }
            exitProcess(1)
        }
        throw e
    }
    val vault = koin.get<DesktopVault>()
    val appExit = koin.get<DesktopAppExit>()
    application(exitProcessOnExit = false) {
        val quit: () -> Unit = {
            applicationScope.launch {
                try {
                    vault.lock()
                } finally {
                    exitApplication()
                }
            }
        }
        val windowState = rememberWindowState()
        Window(onCloseRequest = quit, state = windowState, title = APPLICATION_NAME, icon = appIcon) {
            LaunchedEffect(window) { window.minimumSize = Dimension(MIN_WINDOW_WIDTH, MIN_WINDOW_HEIGHT) }
            LaunchedEffect(appExit) {
                appExit.requested.first { it }
                quit()
            }
            DesktopForegroundEffect(windowState.isMinimized)
            DesktopDAppAttentionEffect(windowState)
            WindowCaptureProtectionEffect(window, koin.get())
            ComposeAppTheme(darkTheme = rememberDesktopDarkTheme()) {
                DesktopRootWithMenu(launchArguments.wipeFailed)
            }
        }
    }
    closeAndExit(vault, koin.get())
}

/** `null` in a run from Gradle: a developer's crashes would mix with those of the users. */
private fun packagedAppCrashReporter(
    settings: DesktopSettingsStore,
    torConnection: TorConnectionStatusProvider,
): SentryDesktopCrashReporter? {
    // Set by the jpackage launcher.
    System.getProperty("jpackage.app-path") ?: return null
    return SentryDesktopCrashReporter(
        source = CrashReportSource(
            versionName = APP_VERSION_NAME,
            buildNumber = APP_BUILD_NUMBER,
            environment = "release",
            distribution = "desktop",
        ),
        storage = DesktopCrashSharingStorage(settings),
        reportsDirectory = desktopAppDataFile("crash-reports"),
        connectionStatus = torConnection,
    )
}

/** Everything between the first moment a crash can be reported and the window. */
private fun startServices(
    settings: DesktopSettingsStore,
    crashReporters: CrashReporters,
    torConnection: TorConnectionStatusProvider,
): Koin {
    // Registers the crypto provider the kits sign and derive keys with, before anything touches a key.
    EthereumKit.init()
    // Without the native, Dash InstantSend lock votes are rejected silently.
    if (!DashjBlsLibrary.available) Logger.withTag("Main").w { "Dash BLS native is unavailable on this platform" }
    val koin = startKoin {
        modules(
            networkModule,
            marketModule,
            marketFeatureModule,
            desktopFeatureModule,
            desktopModule,
            desktopSettingsModule { settings },
            module { single { crashReporters } bind NonFatalReporter::class },
        )
    }.koin
    installRxErrorHandler(crashReporters)
    // Applies the stored language before the first request reads Locale.getDefault() for its headers.
    koin.get<DesktopLanguageManager>()
    // Sets the SOCKS proxy before the first request, as createdAtStart does on Android.
    torConnection.follow(koin.get<ITorManager>(), applicationScope)
    koin.get<TorSyncState>()
    SingletonImageLoader.setSafe(::buildImageLoader)
    startBackgroundWork(koin)
    koin.get<DesktopInactivityLock>().run {
        start(applicationScope)
        watchUserInput()
    }
    routeSystemQuit(koin.get())
    return koin
}

private fun startBackgroundWork(koin: Koin) {
    koin.get<MarketCatalogSyncer>().start(applicationScope)
    koin.get<DesktopWalletSession>().start(applicationScope)
    koin.get<DesktopBalanceAutoHide>().start(applicationScope)
    koin.get<DesktopUpdateAutoCheck>().start(applicationScope)
    koin.get<DesktopFeatureFlagsRefresh>().start(applicationScope)
    koin.get<DesktopWipeCoordinator>().start(applicationScope)
}

private fun openAppDataDirectory() {
    if (PROTECTED_MAC) {
        try {
            initializeProtectedMacStorage()
        } catch (_: Exception) {
            exitWithoutProtectedStorage()
        } catch (_: LinkageError) {
            exitWithoutProtectedStorage()
        }
    }
    secureDesktopAppDataDirectory()
}

private fun exitWithoutProtectedStorage(): Nothing {
    JOptionPane.showMessageDialog(
        null,
        "P.CASH could not open protected storage. Close other copies and retry on macOS 15 or later. " +
            "If this continues, keep both data locations intact and contact support.",
        APPLICATION_NAME,
        JOptionPane.ERROR_MESSAGE,
    )
    exitProcess(1)
}

/** The packager re-signs natives inside jars, so every kit native and JNA load their copies from the app resources. */
private fun useBundledNatives() {
    val resourcesDir = System.getProperty("compose.application.resources.dir") ?: return
    NATIVE_DIR_PROPERTIES.forEach { property -> System.setProperty(property, resourcesDir) }
    System.setProperty(BEAM_NATIVE_PATH_PROPERTY, File(resourcesDir, System.mapLibraryName("beam_sdk_kmp")).path)
    System.setProperty("jna.boot.library.path", resourcesDir)
    System.setProperty("jna.library.path", resourcesDir)
    // Never unpack a jar's copy into a temp directory: only the packaged natives may load.
    System.setProperty("jna.nounpack", "true")
    // usb4java loads its native by this name from java.library.path, which the launcher points here.
    System.setProperty("org.usb4java.LibraryName", "usb4java")
}

/** Before anything touches AWT: macOS reads the menu bar placement once, at toolkit start. */
@OptIn(ExperimentalComposeUiApi::class)
private fun configurePlatformLook() {
    when (DesktopOs.current) {
        DesktopOs.MacOs -> System.setProperty("apple.laf.useScreenMenuBar", "true")
        DesktopOs.Windows -> UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
        // Off by default on Linux only: without it a system theme change is not seen until a restart.
        DesktopOs.Linux -> ComposeUiFlags.pollSystemTheme = true
    }
}

/** macOS Quit (Cmd+Q, menu, Dock) would otherwise exit at once and skip closing the vault. */
private fun routeSystemQuit(appExit: DesktopAppExit) {
    if (!Desktop.isDesktopSupported()) return
    val desktop = Desktop.getDesktop()
    if (!desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) return
    // The response stays unanswered: cancelling it would also cancel a macOS log out or shut down.
    desktop.setQuitHandler { _, _ -> appExit.request() }
}

/** After the screens and their ViewModels are gone: a storage closed under them fails what they still run. */
private fun closeAndExit(vault: DesktopVault, clipboard: DesktopClipboardManager) {
    // Only now no window is left that could copy a secret after the clear.
    runBlocking(Dispatchers.Main) { clipboard.clearCopiedSecret() }
    try {
        applicationScope.cancel()
        runBlocking { vault.close() }
    } catch (e: Exception) {
        Logger.withTag("Main").e(e) { "Closing the storage on quit failed" }
    } finally {
        exitProcess(0)
    }
}

private fun showAlreadyRunning() = application {
    DialogWindow(onCloseRequest = ::exitApplication, title = APPLICATION_NAME, icon = appIcon) {
        ComposeAppTheme {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                body_leah(text = stringResource(Res.string.desktop_already_running))
            }
        }
    }
}

private fun buildImageLoader(context: PlatformContext): ImageLoader {
    val okHttpClient = OkHttpClient.Builder()
        .addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            // Error responses must not be cached, or a placeholder icon sticks forever.
            if (response.isSuccessful) response else response.newBuilder().header("Cache-Control", "no-store").build()
        }
        .build()
    return ImageLoader.Builder(context)
        .crossfade(true)
        .components {
            add(SvgDecoder.Factory())
            add(OkHttpNetworkFetcherFactory(okHttpClient))
        }
        .build()
}

private val desktopModule = module {
    single { DesktopAppVersion(APP_VERSION_NAME) }
    single<AppHeadersProvider> {
        object : AppHeadersProvider {
            override val appVersion = "desktop-$APP_VERSION_NAME"
            override val currentLanguage: String
                get() = Locale.getDefault().language.ifEmpty { "en" }
            override val appSignature: String? = null
        }
    }
    single(named(PREMIUM_API_BASE_URL_QUALIFIER)) { "https://p.cash/api/" }
}
