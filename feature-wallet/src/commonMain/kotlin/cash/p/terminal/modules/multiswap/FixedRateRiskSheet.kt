package cash.p.terminal.modules.multiswap

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.button_enable
import cash.p.terminal.resources.common_attention
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.icon_24_lock
import cash.p.terminal.resources.swap_fixed_rate
import cash.p.terminal.resources.swap_fixed_rate_term_no_cancel
import cash.p.terminal.resources.swap_fixed_rate_term_support
import cash.p.terminal.resources.swap_fixed_rate_term_time
import cash.p.terminal.resources.swap_fixed_rate_warning
import cash.p.terminal.resources.swap_fixed_rate_warning_difference
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsCheckbox
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.SheetButtons
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.IAppNumberFormatter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

private const val TERMS_COUNT = 3

data class FixedRateRowState(val checked: Boolean, val offer: FixedRateOffer) {
    val switchEnabled: Boolean
        get() = checked || offer is FixedRateOffer.Available
}

data class FixedRateSheetState(val providerTitle: String, val differencePercent: BigDecimal)

/** The fixed-rate row of the swap form and its consent sheet: turning on only asks for the consent. */
class SwapFixedRateForm(private val quoteService: SwapQuoteService) {
    private val sheetRequested = MutableStateFlow(false)

    private val offer: FixedRateOffer
        get() = quoteService.fixedRateOffer.value

    val changes: Flow<Unit> = combine(quoteService.fixedRateOffer, sheetRequested) { offer, _ ->
        // A sheet closed by a lost offer must not come back with the next one.
        if (offer !is FixedRateOffer.Available) sheetRequested.value = false
    }

    fun row(enabled: Boolean) = FixedRateRowState(enabled, offer)

    fun sheet(providerTitle: String?): FixedRateSheetState? {
        val available = offer as? FixedRateOffer.Available ?: return null
        if (!sheetRequested.value || providerTitle == null) return null
        return FixedRateSheetState(providerTitle, available.differencePercent)
    }

    fun onSwitch(checked: Boolean) {
        if (checked) sheetRequested.value = true else quoteService.setFixedRateEnabled(false)
    }

    fun onAccepted() {
        if (!sheetRequested.value || offer !is FixedRateOffer.Available) return
        onSheetDismissed()
        quoteService.setFixedRateEnabled(true)
    }

    fun onSheetDismissed() {
        sheetRequested.value = false
    }
}

/** 1–2 significant decimals; null when the fixed rate is not worse after rounding. */
internal fun roundedRateDifference(percent: BigDecimal): BigDecimal? = percent
    .round(MathContext(2))
    .setScale(2, RoundingMode.HALF_UP)
    .stripTrailingZeros()
    .takeIf { it.signum() > 0 }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FixedRateRiskSheet(state: FixedRateSheetState, onEnable: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val formatter = remember { getKoinInstance<IAppNumberFormatter>() }
    var checkedTerms by remember(state.providerTitle) { mutableStateOf(emptySet<Int>()) }

    TransparentModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        FixedRateRiskContent(
            providerTitle = state.providerTitle,
            difference = roundedRateDifference(state.differencePercent)?.let { formatter.format(it, 0, 2) },
            checkedTerms = checkedTerms,
            onToggleTerm = { checkedTerms = if (it in checkedTerms) checkedTerms - it else checkedTerms + it },
            onEnable = onEnable,
            onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
        )
    }
}

@Composable
private fun FixedRateRiskContent(
    providerTitle: String,
    difference: String?,
    checkedTerms: Set<Int>,
    onToggleTerm: (Int) -> Unit,
    onEnable: () -> Unit,
    onClose: () -> Unit,
) {
    BottomSheetHeader(
        title = stringResource(Res.string.swap_fixed_rate),
        iconPainter = painterResource(Res.drawable.icon_24_lock),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary),
        onCloseClick = onClose,
    ) {
        VSpacer(height = 12.dp)
        FixedRateWarning(providerTitle, difference)
        VSpacer(height = 16.dp)
        FixedRateTerms(providerTitle, checkedTerms, onToggleTerm)
        VSpacer(height = 32.dp)
        FixedRateButtons(
            enableAllowed = checkedTerms.size == TERMS_COUNT,
            onEnable = onEnable,
            onCancel = onClose,
        )
        VSpacer(height = 32.dp)
    }
}

@Composable
private fun FixedRateWarning(providerTitle: String, difference: String?) {
    val warning = stringResource(Res.string.swap_fixed_rate_warning, providerTitle)
    val differenceText = difference?.let { stringResource(Res.string.swap_fixed_rate_warning_difference, it) }
    TextImportantWarning(
        modifier = Modifier.padding(horizontal = 16.dp),
        title = stringResource(Res.string.common_attention),
        icon = Res.drawable.ic_attention_20,
        text = listOfNotNull(warning, differenceText).joinToString(" "),
    )
}

@Composable
private fun FixedRateTerms(providerTitle: String, checkedTerms: Set<Int>, onToggle: (Int) -> Unit) {
    val terms = listOf(
        stringResource(Res.string.swap_fixed_rate_term_time, providerTitle),
        stringResource(Res.string.swap_fixed_rate_term_support, providerTitle),
        stringResource(Res.string.swap_fixed_rate_term_no_cancel),
    )
    CellUniversalLawrenceSection(items = terms.indices.toList(), showFrame = true) { index ->
        RowUniversal(modifier = Modifier.padding(horizontal = 16.dp), onClick = { onToggle(index) }) {
            HsCheckbox(checked = index in checkedTerms, onCheckedChange = { onToggle(index) })
            HSpacer(width = 16.dp)
            subhead2_leah(text = terms[index])
        }
    }
}

@Composable
private fun FixedRateButtons(enableAllowed: Boolean, onEnable: () -> Unit, onCancel: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
    SheetButtons(
        primaryModifier = modifier,
        secondaryModifier = modifier.padding(top = 12.dp),
        primary = {
            ButtonPrimaryYellow(
                modifier = it,
                title = stringResource(Res.string.button_enable),
                enabled = enableAllowed,
                onClick = onEnable,
            )
        },
        secondary = {
            ButtonPrimaryTransparent(
                modifier = it,
                title = stringResource(Res.string.Button_Cancel),
                onClick = onCancel,
            )
        },
    )
}

@Composable
private fun FixedRateRiskPreview(checkedTerms: Set<Int>) {
    ComposeAppTheme {
        FixedRateRiskContent(
            providerTitle = "ChangeNow",
            difference = "1.8",
            checkedTerms = checkedTerms,
            onToggleTerm = {},
            onEnable = {},
            onClose = {},
        )
    }
}

@Preview
@Composable
private fun FixedRateRiskEmptyPreview() = FixedRateRiskPreview(emptySet())

@Preview
@Composable
private fun FixedRateRiskAllCheckedPreview() = FixedRateRiskPreview(setOf(0, 1, 2))
