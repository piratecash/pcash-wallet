package cash.p.terminal.modules.info

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.modules.info.ui.InfoBody
import cash.p.terminal.modules.info.ui.InfoPage
import cash.p.terminal.modules.info.ui.InfoSubHeader
import cash.p.terminal.resources.FeeInfo_Average
import cash.p.terminal.resources.FeeInfo_AverageDescription
import cash.p.terminal.resources.FeeInfo_Description
import cash.p.terminal.resources.FeeInfo_Fast
import cash.p.terminal.resources.FeeInfo_FastDescription
import cash.p.terminal.resources.FeeInfo_Slow
import cash.p.terminal.resources.FeeInfo_SlowDescription
import cash.p.terminal.resources.FeeInfo_Title
import cash.p.terminal.resources.Res

class FeePriorityInfoPage : HSPage(desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = true)) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        InfoPage(title = Res.string.FeeInfo_Title, onClose = navigation::navigateUpSafely) {
            InfoBody(Res.string.FeeInfo_Description)
            InfoSubHeader(Res.string.FeeInfo_Slow)
            InfoBody(Res.string.FeeInfo_SlowDescription)
            InfoSubHeader(Res.string.FeeInfo_Average)
            InfoBody(Res.string.FeeInfo_AverageDescription)
            InfoSubHeader(Res.string.FeeInfo_Fast)
            InfoBody(Res.string.FeeInfo_FastDescription)
            Spacer(Modifier.height(20.dp))
        }
    }
}
