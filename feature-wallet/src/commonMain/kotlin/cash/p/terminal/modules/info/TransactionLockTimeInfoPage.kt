package cash.p.terminal.modules.info

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.info.ui.InfoPage
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Info_LockTime_Description
import cash.p.terminal.resources.Info_LockTime_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.ui_compose.components.InfoTextBody
import io.horizontalsystems.core.common.CommonParcelable
import io.horizontalsystems.core.common.CommonParcelize
import org.jetbrains.compose.resources.stringResource

class TransactionLockTimeInfoPage(val input: Input) :
    HSPage(desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = true)) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        InfoScreen(
            input.lockTime,
            onClose = { navigation.navigateUpSafely() }
        )
    }

    @CommonParcelize
    data class Input(val lockTime: String) : CommonParcelable
}

@Composable
private fun InfoScreen(
    lockDate: String,
    onClose: () -> Unit
) {

    val description = stringResource(Res.string.Info_LockTime_Description).format(lockDate)
    InfoPage(title = Res.string.Info_LockTime_Title, onClose = onClose) {
        InfoTextBody(description)
        Spacer(Modifier.height(20.dp))
    }
}
