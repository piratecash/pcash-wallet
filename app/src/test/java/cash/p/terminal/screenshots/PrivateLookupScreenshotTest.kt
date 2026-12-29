package cash.p.terminal.screenshots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import sergio.sastre.composable.preview.scanner.android.AndroidComposablePreviewScanner
import sergio.sastre.composable.preview.scanner.android.AndroidPreviewInfo
import sergio.sastre.composable.preview.scanner.core.preview.ComposablePreview

private const val LIGHT_QUALIFIERS = "ru-w393dp-h851dp-port-notnight-xxhdpi"
private const val DARK_QUALIFIERS = "ru-w393dp-h851dp-port-night-xxhdpi"
private const val NARROW_QUALIFIERS = "ru-w320dp-h640dp-port-notnight-xxhdpi"

private val EXPECTED_PREVIEW_NAMES = setOf(
    "ZcashNetworkScreenPreview",
    "ZcashNetworkScreenLookupOffPreview",
    "PrivateLookupModeContentPreview",
    "PrivateLookupServerScreenDefaultPreview",
    "PrivateLookupServerScreenErrorPreview",
    "SyncErrorPrivateLookupPreview",
    "PrivateDetailsMissingCardPreview",
    "LoadDetailsPubliclyContentPreview",
)

private fun discoverPrivateLookupPreviews(): List<ComposablePreview<AndroidPreviewInfo>> =
    AndroidComposablePreviewScanner()
        .scanPackageTrees(
            "cash.p.terminal.modules.zcashnetwork",
            "cash.p.terminal.modules.syncerror",
            "cash.p.terminal.modules.transactionInfo",
        )
        .includePrivatePreviews()
        .getPreviews()
        .filter { it.methodName in EXPECTED_PREVIEW_NAMES }
        .sortedBy { it.methodName }

/**
 * Local-only visual review suite for the private lookup of Zcash.
 *
 * Record: `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*PrivateLookupScreenshot*"`
 * Output: `app/build/outputs/roborazzi/privatelookup/<previewMethodName>_{light,dark,narrow}.png`
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = LIGHT_QUALIFIERS)
class PrivateLookupScreenshotTest(
    private val preview: ComposablePreview<AndroidPreviewInfo>,
) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun previews(): List<ComposablePreview<AndroidPreviewInfo>> = discoverPrivateLookupPreviews()
    }

    @Test
    fun snapshot_light() = capturePreview("light")

    @Test
    @Config(qualifiers = DARK_QUALIFIERS)
    fun snapshot_dark() = capturePreview("dark")

    @Test
    @Config(qualifiers = NARROW_QUALIFIERS)
    fun snapshot_narrow() = capturePreview("narrow")

    private fun capturePreview(variant: String) {
        captureRoboImage(
            filePath = "build/outputs/roborazzi/privatelookup/${preview.methodName}_$variant.png",
        ) {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ComposeAppTheme {
                    Box(Modifier.background(ComposeAppTheme.colors.backgroundBase)) { preview() }
                }
            }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = LIGHT_QUALIFIERS)
class PrivateLookupScreenshotDiscoveryTest {

    @Test
    fun discoversEveryExpectedPreview() {
        assertEquals(EXPECTED_PREVIEW_NAMES, discoverPrivateLookupPreviews().map { it.methodName }.toSet())
    }
}
