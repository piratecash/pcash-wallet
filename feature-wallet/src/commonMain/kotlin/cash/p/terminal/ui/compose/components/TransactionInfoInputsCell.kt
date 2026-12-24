package cash.p.terminal.ui.compose.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_arrow_big_up_20
import cash.p.terminal.resources.transaction_info_input_address_unknown
import cash.p.terminal.resources.transaction_info_inputs
import cash.p.terminal.resources.transaction_info_inputs_show_all
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsDivider
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.subhead1_brand
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.entities.BlockchainType
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val INPUTS_PREVIEW_LIMIT = 5
private val ROW_MIN_HEIGHT = 48.dp

@Composable
fun TransactionInfoInputsCell(
    addresses: List<String?>,
    blockchainType: BlockchainType,
    showCopyWarning: Boolean,
    hidden: Boolean,
    smartMiddleEnabled: Boolean,
    onSmartMiddleClick: (() -> Unit)?,
    onValueClick: (() -> Unit)?,
    initiallyExpanded: Boolean = false,
) {
    InputsCard(addresses = addresses, initiallyExpanded = initiallyExpanded) { title, address ->
        TransactionInfoAddressCell(
            title = title,
            value = address,
            showAdd = false,
            blockchainType = blockchainType,
            textAlign = if (hidden) TextAlign.Start else TextAlign.End,
            onValueClick = onValueClick,
            showCopyWarning = showCopyWarning,
            collapseAddress = true,
            hidden = hidden,
            smartMiddleEnabled = smartMiddleEnabled,
            onSmartMiddleClick = onSmartMiddleClick,
            smartMiddleWhenCollapsed = true,
        )
    }
}

@Composable
private fun InputsCard(
    addresses: List<String?>,
    initiallyExpanded: Boolean,
    addressRow: @Composable (title: String, address: String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val visibleCount = if (showAll) addresses.size else INPUTS_PREVIEW_LIMIT

    CellUniversalLawrenceSection {
        Column {
            InputsHeader(count = addresses.size, expanded = expanded, onClick = { expanded = !expanded })
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(250, easing = FastOutSlowInEasing)) + fadeIn(tween(250)),
                exit = shrinkVertically(tween(250, easing = FastOutSlowInEasing)) + fadeOut(tween(200)),
            ) {
                Column {
                    addresses.take(visibleCount).forEachIndexed { index, address ->
                        val title = "#${index + 1}"
                        InputDivider()
                        if (address == null) UnknownInputRow(title) else addressRow(title, address)
                    }
                    if (addresses.size > visibleCount) {
                        InputDivider()
                        ShowAllRow(count = addresses.size, onClick = { showAll = true })
                    }
                }
            }
        }
    }
}

@Composable
private fun InputDivider() {
    HsDivider(color = ComposeAppTheme.colors.borderDivider, thickness = 1.dp)
}

@Composable
private fun InputsHeader(count: Int, expanded: Boolean, onClick: () -> Unit) {
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 0f else 180f,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
    )
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        onClick = onClick,
        minHeight = ROW_MIN_HEIGHT,
    ) {
        subhead2_grey(
            text = stringResource(Res.string.transaction_info_inputs),
            modifier = Modifier.weight(1f),
        )
        subhead1_leah(text = count.toString())
        HSpacer(8.dp)
        Icon(
            painter = painterResource(Res.drawable.ic_arrow_big_up_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.rotate(arrowRotation),
        )
    }
}

@Composable
private fun UnknownInputRow(title: String) {
    RowUniversal(modifier = Modifier.padding(horizontal = 16.dp), minHeight = ROW_MIN_HEIGHT) {
        subhead2_grey(text = title)
        HSpacer(16.dp)
        subhead2_grey(
            text = stringResource(Res.string.transaction_info_input_address_unknown),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ShowAllRow(count: Int, onClick: () -> Unit) {
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        onClick = onClick,
        minHeight = ROW_MIN_HEIGHT,
    ) {
        subhead1_brand(
            text = stringResource(Res.string.transaction_info_inputs_show_all, count),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun InputsCellPreviewContent(addresses: List<String?>, expanded: Boolean) {
    ComposeAppTheme {
        TransactionInfoInputsCell(
            addresses = addresses,
            blockchainType = BlockchainType.Bitcoin,
            showCopyWarning = false,
            hidden = false,
            smartMiddleEnabled = true,
            onSmartMiddleClick = {},
            onValueClick = null,
            initiallyExpanded = expanded,
        )
    }
}

private val previewInputs = listOf(
    "bc1qm34lsc65zpw79lxes69zkqmk6ee3ewf0j77s3h",
    "1Pzaqw98PeRfyHypfqyEgg5yycJRsENrE7",
    null,
)

@Preview
@Composable
private fun TransactionInfoInputsCellCollapsedPreview() {
    InputsCellPreviewContent(previewInputs, expanded = false)
}

@Preview
@Composable
private fun TransactionInfoInputsCellExpandedPreview() {
    InputsCellPreviewContent(previewInputs, expanded = true)
}

@Preview
@Composable
private fun TransactionInfoInputsCellOneInputExpandedPreview() {
    InputsCellPreviewContent(previewInputs.take(1), expanded = true)
}

@Preview
@Composable
private fun TransactionInfoInputsCellManyInputsPreview() {
    InputsCellPreviewContent(List(24) { previewInputs[it % 2] }, expanded = true)
}
