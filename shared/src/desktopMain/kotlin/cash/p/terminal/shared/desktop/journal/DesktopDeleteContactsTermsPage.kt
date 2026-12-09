package cash.p.terminal.shared.desktop.journal

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ColorFilter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.core.Caution
import cash.p.terminal.core.rememberPremiumAction
import cash.p.terminal.feature.logging.settings.LoginJournalSecrets
import cash.p.terminal.modules.contacts.DeleteContactsPinSettings
import cash.p.terminal.modules.contacts.screen.ConfirmationBottomSheet
import cash.p.terminal.modules.settings.advancedsecurity.terms.DeleteContactsTermsScreen
import cash.p.terminal.modules.settings.advancedsecurity.terms.DeleteContactsTermsViewModel
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.navigation.slideFromRight
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SettingsSecurity_DisablePin
import cash.p.terminal.resources.SettingsSecurity_EditPin
import cash.p.terminal.resources.SettingsSecurity_EnablePin
import cash.p.terminal.resources.confirm_pin_to_disable_delete_all_contacts_passcode
import cash.p.terminal.resources.delete_all_contacts_terms_checkboxes
import cash.p.terminal.resources.disable_delete_contacts_passcode_warning
import cash.p.terminal.resources.ic_passcode
import cash.p.terminal.resources.icon_warning_2_20
import cash.p.terminal.resources.pin_set_for_delete_all_contacts
import cash.p.terminal.shared.desktop.lock.ConfirmPasswordPage
import cash.p.terminal.shared.desktop.lock.rememberEnsurePasswordSet
import cash.p.terminal.shared.desktop.settings.ManageSecretSection
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** As Android's `DeleteContactsTermsPage`; Agree checks the app password. */
class DesktopDeleteContactsTermsPage : HSPage(
    desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = false),
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val termTitles = stringArrayResource(Res.array.delete_all_contacts_terms_checkboxes).toTypedArray()
        val viewModel: DeleteContactsTermsViewModel = koinViewModel { parametersOf(termTitles) }

        DeleteContactsTermsScreen(
            uiState = viewModel.uiState,
            onCheckboxToggle = viewModel::toggleCheckbox,
            onAgreeClick = navigation.rememberEnsurePasswordSet({
                navigation.slideFromRight(SetJournalSecretPage(JournalSecretKind.DELETE_CONTACTS))
            }),
            onNavigateBack = navigation::navigateUpSafely,
        )
    }
}

/** As Android: turning on needs premium and the terms; turning off takes the delete-contacts password itself. */
@Composable
internal fun HSNavigation.rememberDeleteContactsToggle(): (Boolean) -> Unit {
    val openTerms = rememberOpenDeleteContactsTerms()
    return { enabled -> if (enabled) openTerms() else openDisableDeleteContacts() }
}

@Composable
private fun HSNavigation.rememberOpenDeleteContactsTerms(): () -> Unit =
    rememberPremiumAction { slideFromRight(DesktopDeleteContactsTermsPage()) }

private fun HSNavigation.openDisableDeleteContacts() = slideFromRight(
    ConfirmJournalSecretPage(
        JournalSecretKind.DELETE_CONTACTS,
        Res.string.confirm_pin_to_disable_delete_all_contacts_passcode,
    )
)

/** The delete-contacts password block of Contacts → Settings, as Android's `AndroidDeleteContactsPinSettings`. */
class DesktopDeleteContactsPinSettings(private val secrets: LoginJournalSecrets) : DeleteContactsPinSettings {

    // Re-read on every (re)collection: the password is changed on pages that stop this one's collector.
    private val setFlow = secrets.changes.onStart { emit(Unit) }.map { secrets.isDeleteContactsSecretSet() }

    @Composable
    override fun Section(navigation: HSNavigation) {
        val initial = remember { secrets.isDeleteContactsSecretSet() }
        val set by setFlow.collectAsStateWithLifecycle(initial)
        var showDisableConfirmation by remember { mutableStateOf(false) }
        val openTerms = navigation.rememberOpenDeleteContactsTerms()
        val edit = navigation.rememberResultLauncher<ConfirmPasswordPage.Result> { result ->
            if (result.success) navigation.slideFromRight(SetJournalSecretPage(JournalSecretKind.DELETE_CONTACTS))
        }
        ManageSecretSection(
            set = set,
            icon = Res.drawable.ic_passcode,
            setText = Res.string.SettingsSecurity_EnablePin,
            editText = Res.string.SettingsSecurity_EditPin,
            disableText = Res.string.SettingsSecurity_DisablePin,
            onManageClick = {
                if (set) {
                    edit.slideFromRight(
                        ConfirmJournalSecretPage(
                            JournalSecretKind.DELETE_CONTACTS_CHECK,
                            Res.string.confirm_pin_to_disable_delete_all_contacts_passcode,
                        )
                    )
                } else {
                    openTerms()
                }
            },
            onDisableClick = { showDisableConfirmation = true },
        )
        InfoText(text = stringResource(Res.string.pin_set_for_delete_all_contacts))
        if (showDisableConfirmation) {
            DisableConfirmationSheet(
                onConfirm = {
                    showDisableConfirmation = false
                    navigation.openDisableDeleteContacts()
                },
                onDismiss = { showDisableConfirmation = false },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DisableConfirmationSheet(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        ConfirmationBottomSheet(
            title = stringResource(Res.string.SettingsSecurity_DisablePin),
            text = stringResource(Res.string.disable_delete_contacts_passcode_warning),
            iconPainter = painterResource(Res.drawable.icon_warning_2_20),
            iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
            confirmText = stringResource(Res.string.SettingsSecurity_DisablePin),
            cautionType = Caution.Type.Error,
            cancelText = stringResource(Res.string.Button_Cancel),
            onConfirm = onConfirm,
            onClose = onDismiss,
        )
    }
}
