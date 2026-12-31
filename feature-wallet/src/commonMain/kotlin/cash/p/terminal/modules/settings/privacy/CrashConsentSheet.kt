package cash.p.terminal.modules.settings.privacy

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.resources.Button_Share
import cash.p.terminal.resources.Privacy_BulletedText3
import cash.p.terminal.resources.Privacy_Information
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.crash_consent_decline
import cash.p.terminal.resources.crash_consent_title
import cash.p.terminal.resources.ic_share_24px
import cash.p.terminal.ui.compose.components.ErrorHudEffect
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.SheetButtons
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

class CrashConsentSheet : HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = false)) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: PrivacyViewModel = koinViewModel()
        // Closing the question in any way is a "no", and it is not asked again.
        LaunchedEffect(Unit) { viewModel.toggleCrashData(false) }
        ErrorHudEffect(viewModel.uiState.error, viewModel::onErrorShown)
        ComposeAppTheme {
            // Not navigateUpSafely: it can reject the close, and a stored "Share" would stay behind an open question.
            CrashConsentContent(
                onShare = { if (viewModel.toggleCrashData(true)) navigation.navigateUpFrom(this) },
                onClose = { navigation.navigateUpFrom(this) },
            )
        }
    }
}

@Composable
internal fun CrashConsentContent(onShare: () -> Unit, onClose: () -> Unit) {
    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.ic_share_24px),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.brandDefault),
        title = stringResource(Res.string.crash_consent_title),
        onCloseClick = onClose,
    ) {
        val textModifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
        body_leah(text = stringResource(Res.string.Privacy_Information), modifier = textModifier)
        subhead2_grey(text = stringResource(Res.string.Privacy_BulletedText3), modifier = textModifier)
        VSpacer(12.dp)
        SheetButtons(
            primary = {
                ButtonPrimaryYellow(modifier = it, title = stringResource(Res.string.Button_Share), onClick = onShare)
            },
            secondary = {
                ButtonPrimaryDefault(
                    modifier = it,
                    title = stringResource(Res.string.crash_consent_decline),
                    onClick = onClose,
                )
            },
            primaryModifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            secondaryModifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 12.dp, end = 24.dp),
        )
        VSpacer(24.dp)
    }
}

@Preview
@Composable
private fun CrashConsentLightPreview() {
    ComposeAppTheme(darkTheme = false) { CrashConsentContent(onShare = {}, onClose = {}) }
}

@Preview
@Composable
private fun CrashConsentDarkPreview() {
    ComposeAppTheme(darkTheme = true) { CrashConsentContent(onShare = {}, onClose = {}) }
}
