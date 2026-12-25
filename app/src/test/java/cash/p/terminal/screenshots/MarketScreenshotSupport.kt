package cash.p.terminal.screenshots

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import cash.p.terminal.strings.helpers.AndroidLocalizedResources
import cash.p.terminal.strings.helpers.LibraryInitializer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import com.github.takahirom.roborazzi.captureRoboImage
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.LocalizedResources
import io.mockk.mockk
import io.mockk.unmockkAll
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SETTLE_MS = 500L

/**
 * Local-only design check of the markets screens: every frame is drawn light and dark, the layout of the dark
 * 360 dp frames goes to build/outputs/market-layout. The dump happens for the frames whose name ends with "-full"
 * when [dumpFull] is true and for the other ones when it is false.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
abstract class MarketScreenshotSupport(
    private val filePrefix: String,
    private val suffix: String = "",
    private val fontScale: Float = 1f,
    private val dumpFull: Boolean? = null,
) {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        stopKoin()
        Robolectric.setupContentProvider(LibraryInitializer::class.java)
        startKoin {
            modules(
                module {
                    single { mockk<IAppNumberFormatter>(relaxed = true) }
                    single<LocalizedResources> { AndroidLocalizedResources() }
                }
            )
        }
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(RuntimeEnvironment.getApplication())
                .components { add(Interceptor { chain -> ErrorResult(null, chain.request, IllegalStateException()) }) }
                .build()
        )
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkAll()
    }

    protected fun sheet(name: String, content: @Composable () -> Unit) = capture(name) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { content() }
    }

    /** [prepare] runs after the first composition, e.g. to scroll to the part the frame is about. */
    protected fun capture(name: String, prepare: () -> Unit = {}, content: @Composable () -> Unit) {
        composeRule.mainClock.autoAdvance = false
        var dark by mutableStateOf(false)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                ComposeAppTheme(darkTheme = dark) {
                    Box(Modifier.fillMaxSize().background(ComposeAppTheme.colors.backgroundBase)) { content() }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.mainClock.autoAdvance = true
        prepare()
        composeRule.mainClock.autoAdvance = false
        listOf(false to "light", true to "dark").forEach { (isDark, theme) ->
            dark = isDark
            Snapshot.sendApplyNotifications()
            composeRule.mainClock.advanceTimeBy(SETTLE_MS)
            composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/${filePrefix}_${name}${suffix}_$theme.png")
            if (isDark && dumpFull == name.endsWith("-full")) {
                composeRule.dumpTaggedLayout(File("build/outputs/market-layout/$name.json"))
            }
        }
    }
}
