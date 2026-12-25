package cash.p.terminal.screenshots

import android.app.Application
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

private val EXPECTED_PREVIEW_NAMES = setOf(
    "CreateAccountIntroContentPreview",
    "CreateAccountAdvancedContentPreview",
    "CreateAccountAdvancedMoneroPreview",
    "PassphraseTermsScreenPreview",
    "PassphraseTermsScreenAlreadyAgreedPreview",
    "HumanEntropyGateScreenPreview",
    "HumanEntropyModeScreenPreview",
    "HumanEntropyModeTermsPhysicalPreview",
    "HumanEntropyModeTermsPasswordPreview",
    "HumanEntropySourceScreenPreview",
    "HumanEntropyCollectCoinPreview",
    "HumanEntropyCollectLongHistoryPreview",
    "HumanEntropyCollectD6Preview",
    "HumanEntropyCollectCardsPreview",
    "HumanEntropyCollectCardsUnselectedPreview",
    "HumanEntropyCollectCustomLargePreview",
    "HumanEntropyCollectResetDialogPreview",
    "HumanEntropyPasswordNormalPreview",
    "HumanEntropyPasswordWeakPreview",
    "HumanEntropyReviewPhysicalPreview",
    "HumanEntropyReviewPasswordPreview",
    "HumanEntropyConfirmNormalPreview",
    "HumanEntropyConfirmStrongPasswordPreview",
    "HumanEntropyConfirmWeakPasswordPreview",
    "AcceptedTermsAccordionPreview",
    "AcceptedTermsAccordionExpandedPreview",
    "OutcomeHistoryGridPreview",
    "DiePipFacePreview",
    "TermsListPreview",
)

private fun discoverHumanEntropyPreviews(): List<ComposablePreview<AndroidPreviewInfo>> {
    val createAccountPreviews = AndroidComposablePreviewScanner()
        .scanPackageTrees("cash.p.terminal.modules.createaccount")
        .includePrivatePreviews()
        .getPreviews()
    val termsListPreviews = AndroidComposablePreviewScanner()
        .scanPackageTrees("cash.p.terminal.ui_compose.components")
        .includePrivatePreviews()
        .getPreviews()
        .filter { it.methodName == "TermsListPreview" }
    return (createAccountPreviews + termsListPreviews).sortedBy { it.methodName }
}

/**
 * Local-only visual review suite for Create Wallet & Human Entropy previews in Light and Dark themes.
 *
 * Record: `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*HumanEntropyScreenshot*"`
 * Output: `app/build/outputs/roborazzi/humanentropy/<previewMethodName>_{light,dark}.png`
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    application = Application::class,
    qualifiers = LIGHT_QUALIFIERS,
)
class HumanEntropyScreenshotTest(
    private val preview: ComposablePreview<AndroidPreviewInfo>,
) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun previews(): List<ComposablePreview<AndroidPreviewInfo>> = discoverHumanEntropyPreviews()
    }

    @Test
    fun snapshot_light() = capturePreview("light")

    @Test
    @Config(qualifiers = DARK_QUALIFIERS)
    fun snapshot_dark() = capturePreview("dark")

    private fun capturePreview(theme: String) {
        captureRoboImage(
            filePath = "build/outputs/roborazzi/humanentropy/${preview.methodName}_$theme.png",
        ) {
            preview()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = Application::class,
    qualifiers = LIGHT_QUALIFIERS,
)
class HumanEntropyScreenshotDiscoveryTest {

    @Test
    fun discoversEveryExpectedPreview() {
        val discoveredNames = discoverHumanEntropyPreviews().map { it.methodName }.toSet()
        assertEquals(emptySet<String>(), EXPECTED_PREVIEW_NAMES - discoveredNames)
    }
}
