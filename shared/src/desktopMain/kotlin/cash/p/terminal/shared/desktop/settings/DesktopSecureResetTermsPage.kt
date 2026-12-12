package cash.p.terminal.shared.desktop.settings

import androidx.compose.runtime.Composable
import cash.p.terminal.modules.settings.advancedsecurity.securereset.SecureResetTermsScreen
import cash.p.terminal.modules.settings.advancedsecurity.securereset.SecureResetTermsViewModel
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SecureReset_Terms_Checkboxes
import cash.p.terminal.shared.desktop.journal.JournalSecretKind
import cash.p.terminal.shared.desktop.journal.SetJournalSecretPage
import cash.p.terminal.shared.desktop.lock.rememberEnsurePasswordSet
import org.jetbrains.compose.resources.stringArrayResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** As Android's `SecureResetTermsPage`. */
class DesktopSecureResetTermsPage : HSPage(
    desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = false),
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val termTitles = stringArrayResource(Res.array.SecureReset_Terms_Checkboxes).toTypedArray()
        val viewModel: SecureResetTermsViewModel = koinViewModel { parametersOf(termTitles) }

        SecureResetTermsScreen(
            uiState = viewModel.uiState,
            onCheckboxToggle = viewModel::toggleCheckbox,
            onAgreeClick = navigation.rememberEnsurePasswordSet({
                navigation.slideFromRight(SetJournalSecretPage(JournalSecretKind.SECURE_RESET))
            }),
            onNavigateBack = navigation::navigateUpSafely,
        )
    }
}
