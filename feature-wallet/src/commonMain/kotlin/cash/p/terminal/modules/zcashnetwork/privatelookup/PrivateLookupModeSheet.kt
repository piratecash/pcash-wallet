package cash.p.terminal.modules.zcashnetwork.privatelookup

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.btcblockchainsettings.BlockchainSettingCell
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.zcash_private_lookup_footer
import cash.p.terminal.resources.zcash_private_lookup_off
import cash.p.terminal.resources.zcash_private_lookup_off_description
import cash.p.terminal.resources.zcash_private_lookup_on
import cash.p.terminal.resources.zcash_private_lookup_on_description
import cash.p.terminal.resources.zcash_private_lookup_title
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.zcash.PrivateLookupMode
import io.horizontalsystems.core.common.CommonParcelable
import io.horizontalsystems.core.common.CommonParcelize
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

class PrivateLookupModeSheet(private val selected: PrivateLookupMode) : HSBottomSheet(
    DesktopPresentation.Window(closeOnClickOutside = true)
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        PrivateLookupModeContent(
            selected = selected,
            onSelect = { mode ->
                navigation.setResult(this, Result(mode))
                navigation.navigateUpSafely()
            },
            onClose = navigation::navigateUpSafely,
        )
    }

    @CommonParcelize
    data class Result(val mode: PrivateLookupMode) : CommonParcelable
}

internal val PrivateLookupMode.titleRes: StringResource
    get() = when (this) {
        PrivateLookupMode.OFF -> Res.string.zcash_private_lookup_off
        PrivateLookupMode.ON -> Res.string.zcash_private_lookup_on
    }

private val PrivateLookupMode.descriptionRes: StringResource
    get() = when (this) {
        PrivateLookupMode.OFF -> Res.string.zcash_private_lookup_off_description
        PrivateLookupMode.ON -> Res.string.zcash_private_lookup_on_description
    }

@Composable
internal fun PrivateLookupModeContent(
    selected: PrivateLookupMode,
    onSelect: (PrivateLookupMode) -> Unit,
    onClose: () -> Unit,
) {
    BottomSheetHeader(
        title = stringResource(Res.string.zcash_private_lookup_title),
        onCloseClick = onClose,
    ) {
        VSpacer(4.dp)
        CellUniversalLawrenceSection(PrivateLookupMode.entries, showFrame = true) { mode ->
            BlockchainSettingCell(
                title = stringResource(mode.titleRes),
                subtitle = stringResource(mode.descriptionRes),
                checked = mode == selected,
                icon = null,
                subtitleMaxLines = Int.MAX_VALUE,
                onClick = { onSelect(mode) },
            )
        }
        subhead2_grey(
            modifier = Modifier.padding(start = 32.dp, top = 12.dp, end = 32.dp, bottom = 24.dp),
            text = stringResource(Res.string.zcash_private_lookup_footer),
        )
    }
}

@Preview
@Composable
private fun PrivateLookupModeContentPreview() {
    ComposeAppTheme {
        PrivateLookupModeContent(selected = PrivateLookupMode.OFF, onSelect = {}, onClose = {})
    }
}
