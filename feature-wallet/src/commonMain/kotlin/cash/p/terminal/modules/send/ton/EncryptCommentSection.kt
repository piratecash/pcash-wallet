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
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_encrypt_comment
import cash.p.terminal.resources.send_encrypt_comment_check_failed
import cash.p.terminal.resources.send_encrypt_comment_check_failed_retry
import cash.p.terminal.resources.send_encrypt_comment_not_activated
import cash.p.terminal.resources.send_encrypt_comment_private
import cash.p.terminal.resources.send_encrypt_comment_public
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * [unavailableReason] disables the switch and replaces the caption; [notice] only replaces the off caption;
 * [checkFailed] means the switch is on but the recipient key lookup failed: a comment cannot be sent until
 * a retry succeeds, the comment is cleared or encryption is turned off.
 */
data class EncryptCommentUiState(
    val checked: Boolean,
    val unavailableReason: StringResource?,
    val notice: StringResource? = null,
    val checkFailed: Boolean = false,
)

/** Nothing is shown for a null [state]: the wallet cannot encrypt comments. */
@Composable
fun EncryptCommentSection(
    state: EncryptCommentUiState?,
    onCheckedChange: (Boolean) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EncryptCommentRestore(state, onCheckedChange)
    if (state == null) return
    Column(modifier) {
        SectionUniversalLawrence { EncryptCommentSwitch(state, onCheckedChange) }
        EncryptCommentCaption(state, onRetry, Modifier.padding(start = 32.dp, top = 12.dp, end = 32.dp))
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

// Two lines are always reserved, so a caption change alone never moves the content below.
@Composable
internal fun EncryptCommentCaption(state: EncryptCommentUiState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val reason = state.unavailableReason
    val text = when {
        reason != null -> reason
        state.checkFailed -> Res.string.send_encrypt_comment_check_failed_retry
        state.checked -> Res.string.send_encrypt_comment_private
        state.notice != null -> state.notice
        else -> Res.string.send_encrypt_comment_public
    }
    val isError = reason != null || state.checkFailed
    Column(modifier) {
        Text(
            text = stringResource(text),
            style = ComposeAppTheme.typography.subhead2,
            color = if (isError) ComposeAppTheme.colors.statusError else ComposeAppTheme.colors.textSecondary,
            minLines = 2,
        )
        if (state.checkFailed) {
            VSpacer(12.dp)
            ButtonSecondaryDefault(title = stringResource(Res.string.Button_Retry), onClick = onRetry)
        }
    }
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
            EncryptCommentSection(EncryptCommentUiState(checked = false, unavailableReason = null), {}, {})
            EncryptCommentSection(EncryptCommentUiState(checked = true, unavailableReason = null), {}, {})
            EncryptCommentSection(
                state = EncryptCommentUiState(
                    checked = false,
                    unavailableReason = Res.string.send_encrypt_comment_not_activated,
                ),
                onCheckedChange = {},
                onRetry = {},
            )
            EncryptCommentSection(
                state = EncryptCommentUiState(
                    checked = false,
                    unavailableReason = null,
                    notice = Res.string.send_encrypt_comment_check_failed,
                ),
                onCheckedChange = {},
                onRetry = {},
            )
            EncryptCommentSection(
                state = EncryptCommentUiState(checked = true, unavailableReason = null, checkFailed = true),
                onCheckedChange = {},
                onRetry = {},
            )
        }
    }
}
