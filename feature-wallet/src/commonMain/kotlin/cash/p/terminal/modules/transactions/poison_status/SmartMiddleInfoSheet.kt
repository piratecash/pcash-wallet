@file:Suppress("PackageNaming")

package cash.p.terminal.modules.transactions.poison_status

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_info_24
import cash.p.terminal.resources.smart_middle_info_paragraph_1
import cash.p.terminal.resources.smart_middle_info_paragraph_2
import cash.p.terminal.resources.smart_middle_info_paragraph_3
import cash.p.terminal.resources.smart_middle_info_title
import cash.p.terminal.strings.helpers.AddressDisplayParts
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val EXAMPLE_PLACEHOLDER = "__SMART_MIDDLE_EXAMPLE__"
private const val EXAMPLE_FRAGMENT = "c0ffee"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartMiddleInfoSheet(
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        SmartMiddleInfoContent(
            onCloseClick = {
                scope.launch { sheetState.hide() }.invokeOnCompletion {
                    onDismiss()
                }
            },
        )
    }
}

@Composable
private fun SmartMiddleInfoContent(
    onCloseClick: () -> Unit,
) {
    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.ic_info_24),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary),
        title = stringResource(Res.string.smart_middle_info_title),
        onCloseClick = onCloseClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
        ) {
            VSpacer(12.dp)
            ParagraphWithExamplePill()
            VSpacer(16.dp)
            body_leah(text = stringResource(Res.string.smart_middle_info_paragraph_2))
            VSpacer(16.dp)
            body_leah(text = stringResource(Res.string.smart_middle_info_paragraph_3))
        }
        VSpacer(32.dp)
    }
}

@Composable
private fun ParagraphWithExamplePill() {
    val paragraph = stringResource(Res.string.smart_middle_info_paragraph_1, EXAMPLE_PLACEHOLDER)
    val placeholderIndex = paragraph.indexOf(EXAMPLE_PLACEHOLDER)
    if (placeholderIndex < 0) {
        body_leah(text = paragraph)
        return
    }
    SmartMiddleAddressText(
        parts = AddressDisplayParts(
            before = "",
            highlight = EXAMPLE_FRAGMENT,
            after = "",
        ),
        style = ComposeAppTheme.typography.body,
        color = ComposeAppTheme.colors.textPrimary,
        prefix = paragraph.substring(0, placeholderIndex),
        suffix = paragraph.substring(placeholderIndex + EXAMPLE_PLACEHOLDER.length),
        pillStyle = ComposeAppTheme.typography.subhead1,
        onHighlightClick = null,
    )
}

@Preview
@Composable
private fun SmartMiddleInfoSheetPreview() {
    ComposeAppTheme {
        SmartMiddleInfoContent(onCloseClick = {})
    }
}
