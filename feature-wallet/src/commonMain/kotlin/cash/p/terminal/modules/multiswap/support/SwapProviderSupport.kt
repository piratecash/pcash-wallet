package cash.p.terminal.modules.multiswap.support

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.manageaccount.ui.rememberCopyWithHud
import cash.p.terminal.modules.syncerror.rememberSupportMailAction
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.resources.Button_Copy
import cash.p.terminal.resources.Button_GotIt
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_group_website
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_copy_20
import cash.p.terminal.resources.ic_support_24
import cash.p.terminal.resources.swap_provider_support
import cash.p.terminal.resources.swap_provider_support_description
import cash.p.terminal.resources.swap_provider_support_description_without_id
import cash.p.terminal.resources.swap_provider_support_email
import cash.p.terminal.resources.swap_provider_support_id
import cash.p.terminal.strings.helpers.shorten
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonSecondaryCircle
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.InfoTextBody
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.RowWithArrow
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Whom to contact about a swap. [exchangeId] is the order number that support knows. */
data class SwapProviderSupport(
    val providerTitle: String,
    val email: String,
    val website: String,
    val exchangeId: String?,
)

/** Null for a swap no exchange service carries out, and for the providers with contacts of their own. */
fun swapProviderSupport(
    provider: SwapProvider?,
    subProviderId: String?,
    transactionId: String?,
    externalId: String?,
): SwapProviderSupport? {
    val exchangeId = transactionId?.takeIf { it.isNotBlank() }
    return when (provider) {
        SwapProvider.CHANGENOW ->
            SwapProviderSupport(provider.title, "support@changenow.io", "changenow.io", exchangeId)
        SwapProvider.BALTEX ->
            SwapProviderSupport(provider.title, "support@baltex.io", "baltex.io", exchangeId)
        SwapProvider.QUICKEX ->
            SwapProviderSupport(provider.title, "help@support.quickex.io", "quickex.io", exchangeId)
        // Changelly knows its own order id, not the one of our backend.
        SwapProvider.PCASH_BACKEND -> SwapProviderSupport(
            "Changelly",
            "support@changelly.com",
            "changelly.com",
            externalId?.takeIf { it.isNotBlank() },
        ).takeIf { subProviderId.equals("changelly", ignoreCase = true) }
        else -> null
    }
}

internal val SwapProviderTransaction.support: SwapProviderSupport?
    get() = swapProviderSupport(provider, subProviderId, transactionId, providerExternalId)

/** The row "Support <provider>" that opens the contacts sheet. */
@Composable
fun SwapProviderSupportRow(support: SwapProviderSupport) {
    var sheetOpened by remember { mutableStateOf(false) }
    RowWithArrow(
        text = stringResource(Res.string.swap_provider_support, support.providerTitle),
        onClick = { sheetOpened = true },
    )
    if (sheetOpened) {
        SwapProviderSupportSheet(support, onDismiss = { sheetOpened = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwapProviderSupportSheet(support: SwapProviderSupport, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val copyWithHud = rememberCopyWithHud()
    val sendSupportMail = rememberSupportMailAction()
    val urlOpener = LocalUrlOpener.current

    TransparentModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        SwapProviderSupportContent(
            support = support,
            onCopyId = copyWithHud,
            onEmail = { sendSupportMail(support.email, support.exchangeId.orEmpty()) },
            onWebsite = { urlOpener.open("https://${support.website}") },
            onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
        )
    }
}

@Composable
private fun SwapProviderSupportContent(
    support: SwapProviderSupport,
    onCopyId: (String) -> Unit,
    onEmail: () -> Unit,
    onWebsite: () -> Unit,
    onClose: () -> Unit,
) {
    BottomSheetHeader(
        title = stringResource(Res.string.swap_provider_support, support.providerTitle),
        iconPainter = painterResource(Res.drawable.ic_support_24),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary),
        onCloseClick = onClose,
    ) {
        val description = if (support.exchangeId != null) {
            Res.string.swap_provider_support_description
        } else {
            Res.string.swap_provider_support_description_without_id
        }
        InfoTextBody(stringResource(description, support.providerTitle))
        VSpacer(height = 12.dp)
        CellUniversalLawrenceSection(
            listOfNotNull<@Composable () -> Unit>(
                support.exchangeId?.let { id -> { ExchangeIdRow(id, onCopy = { onCopyId(id) }) } },
                { ContactRow(stringResource(Res.string.swap_provider_support_email), support.email, onEmail) },
                { ContactRow(stringResource(Res.string.coin_group_website), support.website, onWebsite) },
            )
        )
        VSpacer(height = 32.dp)
        ButtonPrimaryYellow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            title = stringResource(Res.string.Button_GotIt),
            onClick = onClose,
        )
        VSpacer(height = 32.dp)
    }
}

@Composable
private fun ExchangeIdRow(exchangeId: String, onCopy: () -> Unit) {
    RowUniversal(modifier = Modifier.padding(horizontal = 16.dp), onClick = onCopy) {
        body_leah(text = stringResource(Res.string.swap_provider_support_id))
        HSpacer(width = 16.dp)
        subhead2_leah(
            text = exchangeId.shorten(),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
        HSpacer(width = 8.dp)
        ButtonSecondaryCircle(
            icon = Res.drawable.ic_copy_20,
            contentDescription = stringResource(Res.string.Button_Copy),
            onClick = onCopy,
        )
    }
}

@Composable
private fun ContactRow(title: String, value: String, onClick: () -> Unit) {
    RowUniversal(modifier = Modifier.padding(horizontal = 16.dp), onClick = onClick) {
        body_leah(text = title)
        HSpacer(width = 16.dp)
        subhead2_grey(
            text = value,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        HSpacer(width = 8.dp)
        Icon(
            painter = painterResource(Res.drawable.ic_arrow_right),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.size(20.dp),
        )
    }
}

private val previewSupport = SwapProviderSupport(
    providerTitle = "ChangeNow",
    email = "support@changenow.io",
    website = "changenow.io",
    exchangeId = "a8f3c1d07b5e4f2a9d27e",
)

@Preview
@Composable
private fun SwapProviderSupportRowPreview() {
    ComposeAppTheme {
        SwapProviderSupportRow(previewSupport)
    }
}

@Composable
private fun SwapProviderSupportPreview(support: SwapProviderSupport) {
    ComposeAppTheme {
        SwapProviderSupportContent(support = support, onCopyId = {}, onEmail = {}, onWebsite = {}, onClose = {})
    }
}

@Preview
@Composable
private fun SwapProviderSupportContentPreview() = SwapProviderSupportPreview(previewSupport)

@Preview
@Composable
private fun SwapProviderSupportContentWithoutIdPreview() =
    SwapProviderSupportPreview(previewSupport.copy(providerTitle = "Changelly", exchangeId = null))
