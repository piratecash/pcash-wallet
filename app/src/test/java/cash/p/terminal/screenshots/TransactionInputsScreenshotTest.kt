package cash.p.terminal.screenshots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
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

private const val LIGHT_QUALIFIERS = "en-w393dp-h851dp-port-notnight-xxhdpi"
private const val DARK_QUALIFIERS = "en-w393dp-h851dp-port-night-xxhdpi"
private const val NARROW_QUALIFIERS = "en-w320dp-h640dp-port-notnight-xxhdpi"

private val EXPECTED_PREVIEW_NAMES = setOf(
    "TransactionInfoInputsCellCollapsedPreview",
    "TransactionInfoInputsCellExpandedPreview",
    "TransactionInfoInputsCellOneInputExpandedPreview",
    "TransactionInfoInputsCellManyInputsPreview",
    "BitcoinReceivedStandardPreview",
    "BitcoinReceivedCompactPreview",
)

private fun discoverInputsPreviews(): List<ComposablePreview<AndroidPreviewInfo>> =
    AndroidComposablePreviewScanner()
        .scanPackageTrees("cash.p.terminal.ui.compose.components", "cash.p.terminal.modules.transactions")
        .includePrivatePreviews()
        .getPreviews()
        .filter { it.methodName in EXPECTED_PREVIEW_NAMES }
        .sortedBy { it.methodName }

/**
 * Local-only visual review suite for the bitcoin «Inputs» card and the history row without a subtitle.
 *
 * Record: `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*TransactionInputsScreenshot*"`
 * Output: `app/build/outputs/roborazzi/transactioninputs/<previewMethodName>_{light,dark,narrow}.png`
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    application = Application::class,
    qualifiers = LIGHT_QUALIFIERS,
)
class TransactionInputsScreenshotTest(
    private val preview: ComposablePreview<AndroidPreviewInfo>,
) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun previews(): List<ComposablePreview<AndroidPreviewInfo>> = discoverInputsPreviews()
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
            filePath = "build/outputs/roborazzi/transactioninputs/${preview.methodName}_$variant.png",
        ) {
            // Copy buttons take the clipboard from Koin outside a preview.
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ComposeAppTheme {
                    // The page scrolls, so a history row gets no height to fill.
                    Box(
                        modifier = Modifier
                            .background(ComposeAppTheme.colors.backgroundBase)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 8.dp)
                    ) {
                        preview()
                    }
                }
            }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = Application::class,
    qualifiers = LIGHT_QUALIFIERS,
)
class TransactionInputsScreenshotDiscoveryTest {

    @Test
    fun discoversEveryExpectedPreview() {
        val discoveredNames = discoverInputsPreviews().map { it.methodName }.toSet()
        assertEquals(EXPECTED_PREVIEW_NAMES, discoveredNames)
    }
}
