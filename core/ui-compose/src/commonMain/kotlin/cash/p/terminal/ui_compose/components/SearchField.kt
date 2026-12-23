package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Button_Back
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Market_Search_Hint
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_back
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.ic_search
import cash.p.terminal.resources.market_clear_search
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The app's one search field. It owns its text in a [TextFieldState]: [query] seeds it on every entry and replaces
 * it later only when [resetKey] changes, so the caller's state never feeds back into the text being typed.
 * With [onClose], the empty field keeps its X to close the search where no back button is shown.
 */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = stringResource(Res.string.Market_Search_Hint),
    plateColor: Color = if (LocalOnElevatedSurface.current) {
        ComposeAppTheme.colors.backgroundBase
    } else {
        ComposeAppTheme.colors.surfacePrimary
    },
    resetKey: Any? = null,
    autoFocus: Boolean = false,
    focusRequester: FocusRequester = remember { FocusRequester() },
    onClose: (() -> Unit)? = null,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val state = rememberSearchState(query, resetKey)
    ReportTextChanges(state, onQueryChange)
    if (autoFocus) {
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(plateColor)
            .padding(start = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_search),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        SearchInput(state, placeholder, focusRequester, Modifier.weight(1f))
        EndButton(isEmpty = state.text.isEmpty(), onClear = state::clearText, onClose = onClose)
    }
}

@Composable
private fun SearchInput(
    state: TextFieldState,
    placeholder: String,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    BasicTextField(
        state = state,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = ComposeAppTheme.typography.body.copy(color = ComposeAppTheme.colors.textPrimary),
        cursorBrush = SolidColor(ComposeAppTheme.colors.brandDefault),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { keyboard?.hide() },
        modifier = modifier.focusRequester(focusRequester),
        // Inside the decoration, so screen readers announce the hint on the editable field.
        decorator = { innerTextField ->
            Box {
                if (state.text.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = ComposeAppTheme.typography.body,
                        color = ComposeAppTheme.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                innerTextField()
            }
        },
    )
}

/**
 * A bar with a back button and [SearchField], in place of an app bar while searching. Its end edge sits on the
 * screen's content line ([endPadding]); [trailing] holds an action kept in search mode.
 */
@Composable
fun SearchBarRow(
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = stringResource(Res.string.Market_Search_Hint),
    endPadding: Dp = 16.dp,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    resetKey: Any? = null,
    focusRequester: FocusRequester = remember { FocusRequester() },
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ComposeAppTheme.colors.backgroundBase)
            .windowInsetsPadding(windowInsets)
            .height(62.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(2.dp))
        HsIconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("stop")) {
            Icon(
                painter = painterResource(Res.drawable.ic_back),
                contentDescription = stringResource(Res.string.Button_Back),
                tint = ComposeAppTheme.colors.brandDefault,
            )
        }
        Spacer(Modifier.width(1.dp))
        SearchField(
            query = query,
            onQueryChange = onQueryChange,
            modifier = Modifier.weight(1f).testTag("field"),
            placeholder = placeholder,
            resetKey = resetKey,
            autoFocus = true,
            focusRequester = focusRequester,
        )
        trailing()
        Spacer(Modifier.width(endPadding))
    }
}

@Composable
private fun rememberSearchState(query: String, resetKey: Any?): TextFieldState {
    val state = rememberSaveable(resetKey, saver = TextFieldState.Saver) {
        TextFieldState(query, TextRange(query.length))
    }
    val seenQuery = rememberSaveable(resetKey) { mutableStateOf(query) }
    // Restored text is stale only if the owner changed the query while the field was off screen,
    // not when the owner's query merely lags behind fast typing.
    remember(resetKey) {
        if (query != seenQuery.value) state.setTextAndPlaceCursorAtEnd(query)
    }
    SideEffect { seenQuery.value = query }
    return state
}

/** The text present when collection starts is the seed or restored text, which the owner already has. */
@Composable
private fun ReportTextChanges(state: TextFieldState, onQueryChange: (String) -> Unit) {
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.drop(1).collect { latestOnQueryChange(it) }
    }
}

@Composable
private fun EndButton(isEmpty: Boolean, onClear: () -> Unit, onClose: (() -> Unit)?) {
    when {
        !isEmpty -> ClearButton(stringResource(Res.string.market_clear_search), onClear)
        onClose != null -> ClearButton(stringResource(Res.string.Button_Close), onClose)
    }
}

@Composable
private fun ClearButton(description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_close_24),
            contentDescription = description,
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SearchFieldSamples() {
    Column(Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
        SearchBarRow(query = "", onQueryChange = {}, onBack = {}, windowInsets = WindowInsets(0))
        SearchBarRow(query = "pira", onQueryChange = {}, onBack = {}, windowInsets = WindowInsets(0))
        Column(Modifier.background(ComposeAppTheme.colors.surfacePrimary).padding(16.dp)) {
            CompositionLocalProvider(LocalOnElevatedSurface provides true) {
                SearchField(query = "", onQueryChange = {})
            }
        }
    }
}

@Preview
@Composable
private fun SearchFieldLightPreview() {
    ComposeAppTheme(darkTheme = false) { SearchFieldSamples() }
}

@Preview
@Composable
private fun SearchFieldDarkPreview() {
    ComposeAppTheme(darkTheme = true) { SearchFieldSamples() }
}
