package cash.p.terminal.modules.send.ton

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_encrypt_comment
import cash.p.terminal.resources.send_encrypt_comment_check_failed
import cash.p.terminal.resources.send_encrypt_comment_not_activated
import cash.p.terminal.resources.send_encrypt_comment_private
import cash.p.terminal.resources.send_encrypt_comment_public
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** [unavailableReason] disables the switch and replaces the caption; [notice] only replaces the off caption. */
data class EncryptCommentUiState(
    val checked: Boolean,
    val unavailableReason: StringResource?,
    val notice: StringResource? = null,
)

/** Nothing is shown for a null [state]: the wallet cannot encrypt comments. */
@Composable
fun EncryptCommentSection(
    state: EncryptCommentUiState?,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    EncryptCommentRestore(state, onCheckedChange)
    if (state == null) return
    Column(modifier) {
        SectionUniversalLawrence { EncryptCommentSwitch(state, onCheckedChange) }
        EncryptCommentCaption(state, Modifier.padding(start = 32.dp, top = 12.dp, end = 32.dp))
    }
}

@Composable
internal fun EncryptCommentSwitch(state: EncryptCommentUiState, onCheckedChange: (Boolean) -> Unit) {
    SwitchWithText(
        text = stringResource(Res.string.send_encrypt_comment),
        checked = state.checked,
        enabled = state.unavailableReason == null,
        onCheckedChange = onCheckedChange,
    )
}

// Two lines are always reserved, so a caption change never moves the content below.
@Composable
internal fun EncryptCommentCaption(state: EncryptCommentUiState, modifier: Modifier = Modifier) {
    val reason = state.unavailableReason
    val text = when {
        reason != null -> reason
        state.checked -> Res.string.send_encrypt_comment_private
        state.notice != null -> state.notice
        else -> Res.string.send_encrypt_comment_public
    }
    Text(
        text = stringResource(text),
        modifier = modifier,
        style = ComposeAppTheme.typography.subhead2,
        color = if (reason == null) ComposeAppTheme.colors.textSecondary else ComposeAppTheme.colors.statusError,
        minLines = 2,
    )
}

/** Saves the switch with the screen and replays it after process restore, like the memo. */
@Composable
internal fun EncryptCommentRestore(state: EncryptCommentUiState?, onCheckedChange: (Boolean) -> Unit) {
    var saved by rememberSaveable { mutableStateOf(false) }
    val checked by rememberUpdatedState(state?.checked == true)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    LaunchedEffect(Unit) {
        if (saved) currentOnCheckedChange(true)
        snapshotFlow { checked }.collect { saved = it }
    }
}

@Preview
@Composable
private fun EncryptCommentSectionPreview() {
    ComposeAppTheme {
        Column {
            EncryptCommentSection(EncryptCommentUiState(checked = false, unavailableReason = null), {})
            EncryptCommentSection(EncryptCommentUiState(checked = true, unavailableReason = null), {})
            EncryptCommentSection(
                state = EncryptCommentUiState(
                    checked = false,
                    unavailableReason = Res.string.send_encrypt_comment_not_activated,
                ),
                onCheckedChange = {},
            )
            EncryptCommentSection(
                state = EncryptCommentUiState(
                    checked = false,
                    unavailableReason = null,
                    notice = Res.string.send_encrypt_comment_check_failed,
                ),
                onCheckedChange = {},
            )
        }
    }
}
