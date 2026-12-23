package cash.p.terminal.ui.compose.components

import cash.p.terminal.resources.Button_Back
import cash.p.terminal.resources.Button_Search
import cash.p.terminal.resources.ic_back
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_search
import cash.p.terminal.ui_compose.components.AppBarMenuButton
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.SearchBarRow
import cash.p.terminal.resources.Market_Search_Hint
import cash.p.terminal.ui_compose.components.title3_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

@OptIn(ExperimentalMaterial3Api::class)
@ExperimentalAnimationApi
@Composable
fun SearchBar(
    title: String,
    searchHintText: String = "",
    searchOnlyMode: Boolean = false,
    searchModeInitial: Boolean = false,
    focusRequester: FocusRequester = remember { FocusRequester() },
    menuItems: List<MenuItem> = listOf(),
    onClose: () -> Unit,
    onSearchTextChanged: (String) -> Unit = {},
) {

    var searchMode by rememberSaveable { mutableStateOf(searchModeInitial) }
    var searchText by rememberSaveable { mutableStateOf("") }
    val reportSearchText by rememberUpdatedState(onSearchTextChanged)

    LaunchedEffect(Unit) {
        // A restored query: the caller's filter may have started over, so it hears the query again.
        if (searchText.isNotEmpty()) reportSearchText(searchText)
    }

    if (searchMode) {
        SearchBarRow(
            query = searchText,
            onQueryChange = {
                searchText = it
                onSearchTextChanged(it)
            },
            onBack = {
                if (searchOnlyMode) {
                    onClose()
                } else {
                    searchText = ""
                    onSearchTextChanged("")
                    searchMode = false
                }
            },
            placeholder = searchHintText.ifBlank { stringResource(Res.string.Market_Search_Hint) },
            focusRequester = focusRequester,
        )
        return
    }

    TopAppBar(
        title = {
            title3_leah(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = ComposeAppTheme.colors.backgroundBase),
        navigationIcon = {
            HsIconButton(onClick = onClose) {
                Icon(
                    painter = painterResource(Res.drawable.ic_back),
                    contentDescription = stringResource(Res.string.Button_Back),
                    tint = ComposeAppTheme.colors.brandDefault
                )
            }
        },
        actions = {
            AppBarMenuButton(
                icon = Res.drawable.ic_search,
                tint = ComposeAppTheme.colors.brandDefault,
                onClick = { searchMode = true },
                description = stringResource(Res.string.Button_Search),
            )

            menuItems.forEach { menuItem ->
                val icon = menuItem.icon
                if (icon != null) {
                    AppBarMenuButton(
                        icon = icon,
                        onClick = menuItem.onClick,
                        description = menuItem.title.getString(),
                        enabled = menuItem.enabled,
                        tint = menuItem.tint
                    )
                } else {
                    Text(
                        modifier = Modifier
                            .padding(end = 16.dp)
                            .clickable(
                                enabled = menuItem.enabled,
                                onClick = menuItem.onClick
                            ),
                        text = menuItem.title.getString(),
                        style = ComposeAppTheme.typography.headline2,
                        color = if (menuItem.enabled) {
                            ComposeAppTheme.colors.brandDefault
                        } else {
                            ComposeAppTheme.colors.statusWarning50
                        }
                    )
                }
            }
        })
}
