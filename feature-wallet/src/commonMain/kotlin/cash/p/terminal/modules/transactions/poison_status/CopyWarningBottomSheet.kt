@file:Suppress("PackageNaming")

package cash.p.terminal.modules.transactions.poison_status

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import cash.p.terminal.ui_compose.components.SheetButtons
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.annotatedStringResource
import cash.p.terminal.ui_compose.components.ButtonPrimaryRed
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.copy_warning_body_1
import cash.p.terminal.resources.copy_warning_body_2
import cash.p.terminal.resources.copy_warning_body_3
import cash.p.terminal.resources.copy_warning_copy_anyway
import cash.p.terminal.resources.copy_warning_dont_copy
import cash.p.terminal.resources.copy_warning_title
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.poison_warning_add_anyway
import cash.p.terminal.resources.poison_warning_add_body_2
import cash.p.terminal.resources.poison_warning_dont_add
import cash.p.terminal.resources.poison_warning_verify_before_adding

enum class SuspiciousAddressAction {
    COPY,
    ADD_TO_CONTACTS,
}

@Suppress("LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CopyWarningBottomSheet(
    onCopyAnyway: () -> Unit,
    onDismiss: () -> Unit,
    action: SuspiciousAddressAction = SuspiciousAddressAction.COPY,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        BottomSheetHeader(
            iconPainter = painterResource(Res.drawable.ic_attention_24),
            iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
            title = stringResource(Res.string.copy_warning_title),
            onCloseClick = {
                scope.launch { sheetState.hide() }.invokeOnCompletion {
                    onDismiss()
                }
            },
        ) {
            TextImportantWarning(modifier = Modifier.padding(horizontal = 16.dp)) {
                subhead2_leah(stringResource(Res.string.copy_warning_body_1))
                val body2Res = when (action) {
                    SuspiciousAddressAction.COPY -> Res.string.copy_warning_body_2
                    SuspiciousAddressAction.ADD_TO_CONTACTS -> Res.string.poison_warning_add_body_2
                }
                subhead2_leah(annotatedStringResource(body2Res))
                val body3Res = when (action) {
                    SuspiciousAddressAction.COPY -> Res.string.copy_warning_body_3
                    SuspiciousAddressAction.ADD_TO_CONTACTS -> Res.string.poison_warning_verify_before_adding
                }
                subhead2_leah(annotatedStringResource(body3Res))
            }
            Spacer(Modifier.height(24.dp))
            val buttonModifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
            SheetButtons(
                primaryModifier = buttonModifier,
                secondaryModifier = Modifier.padding(top = 12.dp).then(buttonModifier),
                primary = {
                    ButtonPrimaryRed(
                        modifier = it,
                        title = stringResource(
                            when (action) {
                                SuspiciousAddressAction.COPY -> Res.string.copy_warning_copy_anyway
                                SuspiciousAddressAction.ADD_TO_CONTACTS -> Res.string.poison_warning_add_anyway
                            }
                        ),
                        onClick = {
                            scope.launch { sheetState.hide() }.invokeOnCompletion {
                                onCopyAnyway()
                            }
                        },
                    )
                },
                secondary = {
                    ButtonPrimaryTransparent(
                        modifier = it,
                        title = stringResource(
                            when (action) {
                                SuspiciousAddressAction.COPY -> Res.string.copy_warning_dont_copy
                                SuspiciousAddressAction.ADD_TO_CONTACTS -> Res.string.poison_warning_dont_add
                            }
                        ),
                        onClick = {
                            scope.launch { sheetState.hide() }.invokeOnCompletion {
                                onDismiss()
                            }
                        },
                    )
                },
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

