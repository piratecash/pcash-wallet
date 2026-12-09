package cash.p.terminal.modules.manageaccount.dialogs

import cash.p.terminal.navigation.DesktopPresentation
import io.horizontalsystems.core.common.CommonParcelable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.wallet.navigation.WalletPages
import cash.p.terminal.modules.manageaccount.backupkey.BackupKeyPage
import cash.p.terminal.navigation.BackupKeyInput
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.ui_compose.components.BackupButtons
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.wallet.Account
import io.horizontalsystems.core.common.CommonParcelize
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.BackupRecoveryPhrase_Later
import cash.p.terminal.resources.ManageAccount_BackupRequired_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_attention_24

class BackupRequiredSheet(val input: Input) : HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = true)) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        BackupRequiredScreen(navigation, input.account, input.text)
    }

    @CommonParcelize
    data class Input(val account: Account, val text: String) : CommonParcelable
}

fun HSNavigation.showBackupRequiredDialog(account: Account, text: String) {
    slideFromBottom(BackupRequiredSheet(BackupRequiredSheet.Input(account, text)))
}

@Composable
fun BackupRequiredScreen(navigation: HSNavigation, account: Account, text: String) {
    ComposeAppTheme {
        BottomSheetHeader(
            iconPainter = painterResource(Res.drawable.ic_attention_24),
            iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
            title = stringResource(Res.string.ManageAccount_BackupRequired_Title),
            onCloseClick = {
                navigation.navigateUpSafely()
            }
        ) {
            VSpacer(12.dp)
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = text
            )
            VSpacer(32.dp)
            BackupButtons(
                onManualBackupClick = {
                    navigation.slideFromBottom(
                        BackupKeyPage(BackupKeyInput(account.id))
                    )
                },
                onLocalBackupClick = {
                    navigation.slideFromBottom(getKoinInstance<WalletPages>().backupLocal(account))
                },
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            VSpacer(12.dp)
            ButtonPrimaryTransparent(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = stringResource(Res.string.BackupRecoveryPhrase_Later),
                onClick = {
                    navigation.navigateUpSafely()
                }
            )
            VSpacer(32.dp)
        }
    }
}
