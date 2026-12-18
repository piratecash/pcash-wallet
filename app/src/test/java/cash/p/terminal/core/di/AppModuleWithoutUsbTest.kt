package cash.p.terminal.core.di

import android.content.Context
import cash.p.terminal.core.factories.AdapterFactory
import cash.p.terminal.ledger.domain.LedgerConnector
import cash.p.terminal.ledger.domain.LedgerNotFoundException
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.trezorkit.TrezorUsbDeviceNotFoundException
import cash.p.terminal.trezorkit.transport.TrezorUsbCoordinator
import io.horizontalsystems.core.CoreApp
import io.horizontalsystems.core.security.KeyStoreManager
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertFailsWith

@RunWith(RobolectricTestRunner::class)
@Config(application = AppModuleWithoutUsbTest.NoUsbApplication::class)
class AppModuleWithoutUsbTest {

    class NoUsbApplication : CoreApp() {
        override val isSwapEnabled = false

        override fun localizedContext(): Context = this

        override fun onCreate() {
            super.onCreate()
            instance = this
        }

        override fun getSystemService(name: String): Any? =
            if (name == Context.USB_SERVICE) null else super.getSystemService(name)
    }

    private lateinit var koin: Koin

    // startKoin builds the eager singletons (CheckPremiumUseCase among them), as App.onCreate does.
    @Before
    fun setUp() {
        koin = startKoin {
            androidContext(RuntimeEnvironment.getApplication())
            // Host JVM has no AndroidKeyStore.
            modules(appModule, module { single<KeyStoreManager> { mockk(relaxed = true) } })
        }.koin
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun startKoin_deviceWithoutUsbService_createsStartupGraph() {
        koin.get<CheckPremiumUseCase>()
        koin.get<AdapterFactory>()
    }

    @Test
    fun ledgerSession_deviceWithoutUsbService_created() {
        koin.get<LedgerSession>()
    }

    @Test
    fun trezorTransport_deviceWithoutUsbService_reportsDeviceNotFound() = runTest {
        assertFailsWith<TrezorUsbDeviceNotFoundException> {
            koin.get<TrezorUsbCoordinator>().withTransport { }
        }
    }

    @Test
    fun ledgerConnector_deviceWithoutUsbService_reportsNoDevice() = runTest {
        val connector = koin.get<LedgerConnector>()

        assertFalse(connector.isDevicePresent)
        assertFailsWith<LedgerNotFoundException> { connector.open() }
    }
}
