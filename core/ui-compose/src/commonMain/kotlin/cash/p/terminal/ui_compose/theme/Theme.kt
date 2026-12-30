package cash.p.terminal.ui_compose.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density


val lightPalette = Colors(
    backgroundBase = BaseL,
    backgroundNavigation = NavigationL,
    backgroundOverlay = OverlayL,
    surfacePrimary = Color.White,
    surfaceElevated = Color.White,
    surfacePlaceholder = BorderDividerL,
    coinPlaceholder = Steel20,
    controlActionBackground = ActionBackgroundL,
    controlActionBorder = ActionBorderL,
    controlTrack = Steel20,
    brandDefault = BrandL,
    brandDefault15 = BrandL.copy(alpha = 0.15f),
    brandDefault18 = BrandL.copy(alpha = 0.18f),
    statusSuccess = StatusSuccessL,
    statusWarning = StatusWarningL,
    statusError = StatusErrorL,
    statusSuccess20 = StatusSuccessL.copy(alpha = 0.2f),
    statusWarning20 = StatusWarningL.copy(alpha = 0.2f),
    statusError10 = StatusErrorL.copy(alpha = 0.1f),
    statusError15 = StatusErrorL.copy(alpha = 0.15f),
    statusError20 = StatusErrorL.copy(alpha = 0.2f),
    statusSuccess50 = StatusSuccessL.copy(alpha = 0.5f),
    statusWarning50 = StatusWarningL.copy(alpha = 0.5f),
    statusError50 = StatusErrorL.copy(alpha = 0.5f),
    borderDefault = BorderDefaultL,
    borderDivider = BorderDividerL,
    borderAccentSubtle = BrandL.copy(alpha = 0.32f),
    textPrimary = TextPrimaryL,
    textSecondary = TextSecondaryL,
    textSecondaryDimmed = TextSecondaryL.copy(alpha = 0.5f),
    textDisabled = TextDisabledL,
    iconPrimary = TextPrimaryL,
    iconSecondary = TextSecondaryL,
    iconDisabled = TextDisabledL,
    buttonPrimaryBrandContent = TextPrimaryL,
    buttonPrimaryNeutralBackground = TextPrimaryL,
    buttonPrimaryNeutralContent = TextPrimaryD,
    buttonPrimaryDestructiveBackground = StatusErrorL,
    buttonPrimaryDestructiveContent = TextPrimaryD,
    buttonPrimaryDisabledBackground = DisabledButtonL,
    buttonPrimaryDisabledContent = DisabledButtonContentL,
    buttonPrimaryOutlineContent = TextPrimaryL,
    buttonPrimaryOutlineBorder = OutlineBorderL,
    buttonSecondaryFilledBackground = NavigationL,
    buttonSecondaryFilledBorder = SecondaryFilledBorderL,
    badgeBackground = SteelLight,
    contentInverse = Color.White,
    switchThumbOn = Color.White,
    switchThumbOff = Color.White,
    switchTrackOn = BrandL,
    switchTrackOff = TextDisabledL,
    qrBackground = Color.White,
    scannerBackground = Dark,
    snackbarNeutralBackground = TextSecondaryL,
    calculatorEqualsBackground = CalculatorAccentL,
    calculatorBackspaceIcon = CalculatorAccentL,
    contentOnColor = Color.White,
    premiumGradientStart = PremiumGradientStart,
    premiumGradientEnd = PremiumGradientEnd,
    premiumHeaderFade60 = BaseL.copy(alpha = 0.6f),
    premiumHeaderFade0 = BaseL.copy(alpha = 0f),
    premiumTitleShadow = BaseL.copy(alpha = 0.9f),
    chartSeriesA = ChartSeriesAL,
    chartSeriesB = ChartSeriesBL,
    chartRatio = ChartRatioL,
    chartSeriesA12 = ChartSeriesAL.copy(alpha = 0.12f),
    chartSeriesB12 = ChartSeriesBL.copy(alpha = 0.12f),
    chartRatio12 = ChartRatioL.copy(alpha = 0.12f),
    portfolioShares = PortfolioShares,
)

val darkPalette = Colors(
    backgroundBase = BaseD,
    backgroundNavigation = NavigationD,
    backgroundOverlay = OverlayD,
    surfacePrimary = SurfaceD,
    surfaceElevated = SurfaceElevatedD,
    surfacePlaceholder = BorderDividerD,
    coinPlaceholder = Steel50,
    controlActionBackground = ActionBackgroundD,
    controlActionBorder = ActionBorderD,
    controlTrack = Steel20,
    brandDefault = BrandD,
    brandDefault15 = BrandD.copy(alpha = 0.15f),
    brandDefault18 = BrandD.copy(alpha = 0.18f),
    statusSuccess = StatusSuccessD,
    statusWarning = StatusWarningD,
    statusError = StatusErrorD,
    statusSuccess20 = StatusSuccessD.copy(alpha = 0.2f),
    statusWarning20 = StatusWarningD.copy(alpha = 0.2f),
    statusError10 = StatusErrorD.copy(alpha = 0.1f),
    statusError15 = StatusErrorD.copy(alpha = 0.15f),
    statusError20 = StatusErrorD.copy(alpha = 0.2f),
    statusSuccess50 = StatusSuccessD.copy(alpha = 0.5f),
    statusWarning50 = StatusWarningD.copy(alpha = 0.5f),
    statusError50 = StatusErrorD.copy(alpha = 0.5f),
    borderDefault = BorderDefaultD,
    borderDivider = BorderDividerD,
    borderAccentSubtle = BrandD.copy(alpha = 0.32f),
    textPrimary = TextPrimaryD,
    textSecondary = TextSecondaryD,
    textSecondaryDimmed = TextSecondaryD.copy(alpha = 0.5f),
    textDisabled = TextDisabledD,
    iconPrimary = TextPrimaryD,
    iconSecondary = TextSecondaryD,
    iconDisabled = TextDisabledD,
    buttonPrimaryBrandContent = TextPrimaryL,
    buttonPrimaryNeutralBackground = TextPrimaryD,
    buttonPrimaryNeutralContent = TextPrimaryL,
    buttonPrimaryDestructiveBackground = StatusErrorD,
    buttonPrimaryDestructiveContent = TextPrimaryL,
    buttonPrimaryDisabledBackground = DisabledButtonD,
    buttonPrimaryDisabledContent = DisabledButtonContentD,
    buttonPrimaryOutlineContent = TextPrimaryD,
    buttonPrimaryOutlineBorder = TextDisabledD,
    buttonSecondaryFilledBackground = SecondaryFilledBackgroundD,
    buttonSecondaryFilledBorder = SecondaryFilledBorderD,
    badgeBackground = Steel20,
    contentInverse = Dark,
    switchThumbOn = TextPrimaryL,
    switchThumbOff = TextPrimaryD,
    switchTrackOn = BrandD,
    switchTrackOff = TextDisabledD,
    qrBackground = Color.White,
    scannerBackground = Dark,
    snackbarNeutralBackground = TextSecondaryD,
    calculatorEqualsBackground = CalculatorAccentD,
    calculatorBackspaceIcon = CalculatorAccentD,
    contentOnColor = Color.White,
    premiumGradientStart = PremiumGradientStart,
    premiumGradientEnd = PremiumGradientEnd,
    premiumHeaderFade60 = BaseD.copy(alpha = 0.6f),
    premiumHeaderFade0 = BaseD.copy(alpha = 0f),
    premiumTitleShadow = Color.Black.copy(alpha = 0.9f),
    chartSeriesA = ChartSeriesAD,
    chartSeriesB = ChartSeriesBD,
    chartRatio = ChartRatioD,
    chartSeriesA12 = ChartSeriesAD.copy(alpha = 0.12f),
    chartSeriesB12 = ChartSeriesBD.copy(alpha = 0.12f),
    chartRatio12 = ChartRatioD.copy(alpha = 0.12f),
    portfolioShares = PortfolioShares,
)

@Composable
fun ComposeAppTheme(
    darkTheme: Boolean = isAppInDarkTheme(),
    content: @Composable() () -> Unit
) {

    val colors = if (darkTheme) {
        darkPalette
    } else {
        lightPalette
    }

    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        ProvideLocalAssets(colors = colors, typography = Typography()) {
            PlatformMaterialTheme(content)
        }
    }
}

private val LocalDarkTheme = staticCompositionLocalOf<Boolean?> { null }

/** The theme of the enclosing [ComposeAppTheme]; the OS theme only when there is none. */
@Composable
internal fun isAppInDarkTheme(): Boolean = LocalDarkTheme.current ?: isSystemInDarkTheme()

object ComposeAppTheme {
    val colors: Colors
        @Composable
        get() = LocalColors.current

    val typography: Typography
        @Composable
        get() = LocalTypography.current
}

@Composable
fun ProvideLocalAssets(
    colors: Colors,
    typography: Typography,
    content: @Composable () -> Unit
) {

    val currentDensity = LocalDensity.current
    CompositionLocalProvider(
        LocalColors provides colors,
        LocalTypography provides typography,
        LocalDensity provides Density(currentDensity.density, fontScale = 1f),
        LocalContentColor provides colors.textPrimary,
        content = content
    )
}

val LocalColors = staticCompositionLocalOf<Colors> {
    error("No Colors provided")
}

@Composable
internal expect fun PlatformMaterialTheme(content: @Composable () -> Unit)
