package cash.p.terminal.modules.markdown

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.ktor.http.Url
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class MarkdownPage(val input: Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val platformPages = koinInject<WalletPlatformPages>()
        MarkdownScreen(
            showAsPopup = input.showAsPopup,
            markdownUrl = input.markdownUrl,
            onCloseClick = { navigation.navigateUpSafely() },
            onUrlClick = { url -> platformPages.openMarkdownOrWeblink(navigation, url) }
        )
    }

    data class Input(
        val markdownUrl: String,
        val showAsPopup: Boolean = false,
    )
}

private val WebScheme = Regex("^(https?|ftp|file|mailto):", RegexOption.IGNORE_CASE)

fun isMarkdownLink(link: String): Boolean {
    val url = validUrlOrNull(link) ?: return false
    return url.endsWith(".md", ignoreCase = true) || url.endsWith(".markdown", ignoreCase = true)
}

/** Returns [urlString] as a valid URL, adding the https scheme when it has none. */
fun validUrlOrNull(urlString: String): String? {
    val link = urlString.trim()
    if (link.isEmpty()) return null
    val scheme = WebScheme.find(link)?.value
    // Lower case: Android matches the scheme of an intent case-sensitively.
    val url = if (scheme == null) "https://$link" else scheme.lowercase() + link.removePrefix(scheme)
    return url.takeIf(::hasValidHost)
}

/** The rest of the link may hold anything, such as a stray percent sign, which [Url] would reject. */
private fun hasValidHost(url: String): Boolean {
    val schemeAndHost = url.split('/', '?', '#').take(3).joinToString("/")
    return tryOrNull { Url(schemeAndHost).host.none(Char::isWhitespace) } == true
}

@Composable
private fun MarkdownScreen(
    showAsPopup: Boolean,
    markdownUrl: String,
    onCloseClick: () -> Unit,
    onUrlClick: (String) -> Unit,
    viewModel: MarkdownViewModel = koinViewModel { parametersOf(markdownUrl) }
) {

    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            if (showAsPopup) {
                AppBar(
                    menuItems = listOf(
                        MenuItem(
                            title = TranslatableString.ResString(Res.string.Button_Close),
                            icon = Res.drawable.ic_close_24,
                            onClick = onCloseClick
                        )
                    )
                )
            } else {
                AppBar(navigationIcon = { HsBackButton(onClick = onCloseClick) })
            }
        }
    ) {
        MarkdownContent(
            modifier = Modifier.padding(it),
            viewState = viewModel.viewState,
            markdownContent = viewModel.markdownContent,
            addFooter = true,
            onRetryClick = { viewModel.retry() },
            onUrlClick = onUrlClick,
            baseUrl = markdownUrl,
        )
    }
}
