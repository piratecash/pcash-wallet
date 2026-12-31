package cash.p.terminal.modules.fee

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.orHide
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.resources.Alert_Loading
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.fee
import cash.p.terminal.resources.fee_rate_sat_vb
import cash.p.terminal.resources.fee_set_manually
import cash.p.terminal.resources.fee_speed_fast
import cash.p.terminal.resources.fee_speed_fast_time
import cash.p.terminal.resources.fee_speed_manual
import cash.p.terminal.resources.fee_speed_slow
import cash.p.terminal.resources.fee_speed_slow_time
import cash.p.terminal.resources.fee_speed_standard
import cash.p.terminal.resources.fee_speed_standard_time
import cash.p.terminal.resources.ic_checkmark_20
import cash.p.terminal.resources.ic_down_arrow_20
import cash.p.terminal.ui_compose.components.ExpandableContent
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.SectionUniversalItem
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.animateArrowRotation
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead1_brand
import cash.p.terminal.ui_compose.components.subhead1_grey
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Texts are ready to show.
 *
 * @property selectedSpeed null while the rate is typed by hand
 * @property choiceEnabled false where the network has one automatic rate
 * @property loading the rate is being loaded, so there is no fee yet
 */
@Immutable
data class FeeSpeedUiState(
    val selectedSpeed: FeeSpeed?,
    val feeRate: String?,
    val fee: String,
    val options: List<FeeSpeedOption>,
    val choiceEnabled: Boolean,
    val expanded: Boolean,
    val loading: Boolean = false,
)

@Immutable
data class FeeSpeedOption(
    val speed: FeeSpeed,
    val feeRate: String,
    val fee: String,
)

const val UNKNOWN_FEE = "—"

private val FeeSpeed.title: StringResource
    get() = when (this) {
        FeeSpeed.Fast -> Res.string.fee_speed_fast
        FeeSpeed.Standard -> Res.string.fee_speed_standard
        FeeSpeed.Slow -> Res.string.fee_speed_slow
    }

private val FeeSpeed.time: StringResource
    get() = when (this) {
        FeeSpeed.Fast -> Res.string.fee_speed_fast_time
        FeeSpeed.Standard -> Res.string.fee_speed_standard_time
        FeeSpeed.Slow -> Res.string.fee_speed_slow_time
    }

@Composable
fun FeeSpeedCard(
    state: FeeSpeedUiState,
    balanceHidden: Boolean,
    onToggle: () -> Unit,
    onSelect: (FeeSpeed) -> Unit,
    onManualClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .clip(shape)
            .border(1.dp, ComposeAppTheme.colors.borderDefault, shape)
            .padding(1.dp)
    ) {
        FeeSpeedRows(state, balanceHidden, onToggle, onSelect, onManualClick)
    }
}

/** The rows of [FeeSpeedCard] without a frame, for screens that draw them inside their own card. */
@Composable
fun FeeSpeedRows(
    state: FeeSpeedUiState,
    balanceHidden: Boolean,
    onToggle: () -> Unit,
    onSelect: (FeeSpeed) -> Unit,
    onManualClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        HeaderRow(state, balanceHidden, onToggle)
        ExpandableContent(expanded = state.choiceEnabled && state.expanded) {
            state.options.forEach { option ->
                OptionRow(
                    option = option,
                    selected = option.speed == state.selectedSpeed,
                    balanceHidden = balanceHidden,
                    onClick = { onSelect(option.speed) },
                )
            }
            ManualRow(onManualClick)
        }
    }
}

@Composable
private fun HeaderRow(state: FeeSpeedUiState, balanceHidden: Boolean, onToggle: () -> Unit) {
    val title = stringResource(Res.string.fee)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = state.choiceEnabled, onClick = onToggle)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                body_leah(text = title)
                FeeInfoIcon(title)
            }
            subhead2_grey(text = state.subtitle())
        }
        HSpacer(16.dp)
        if (state.loading) {
            FeeProgressIndicator()
        } else {
            subhead1_grey(text = state.fee.orHide(balanceHidden))
        }
        if (state.choiceEnabled) {
            HSpacer(8.dp)
            Icon(
                painter = painterResource(Res.drawable.ic_down_arrow_20),
                contentDescription = null,
                modifier = Modifier.rotate(animateArrowRotation(if (state.expanded) 180f else 0f)),
                tint = if (state.expanded) {
                    ComposeAppTheme.colors.iconSecondary
                } else {
                    ComposeAppTheme.colors.brandDefault
                },
            )
        }
    }
}

@Composable
private fun FeeSpeedUiState.subtitle(): String {
    if (loading) return stringResource(Res.string.Alert_Loading)
    val rate = feeRate?.let { rateText(it) } ?: return UNKNOWN_FEE
    return when {
        selectedSpeed != null -> stringResource(selectedSpeed.title) + SEPARATOR + stringResource(selectedSpeed.time)
        choiceEnabled -> stringResource(Res.string.fee_speed_manual) + SEPARATOR + rate
        else -> rate
    }
}

/** On a narrow screen the line breaks before the rate, not inside "12 sat/vB". */
@Composable
private fun rateText(feeRate: String): String =
    stringResource(Res.string.fee_rate_sat_vb, feeRate).replace(" ", "\u00A0").replace("/", "/\u2060")

@Composable
private fun OptionRow(
    option: FeeSpeedOption,
    selected: Boolean,
    balanceHidden: Boolean,
    onClick: () -> Unit,
) {
    val fee = option.fee.orHide(balanceHidden)
    SectionUniversalItem(borderTop = true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 63.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                body_leah(text = stringResource(option.speed.title))
                subhead2_grey(text = stringResource(option.speed.time) + SEPARATOR + rateText(option.feeRate))
            }
            HSpacer(16.dp)
            if (selected) {
                subhead1_leah(text = fee)
                HSpacer(8.dp)
                Icon(
                    painter = painterResource(Res.drawable.ic_checkmark_20),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = ComposeAppTheme.colors.statusSuccess,
                )
            } else {
                subhead1_grey(text = fee)
            }
        }
    }
}

@Composable
private fun ManualRow(onClick: () -> Unit) {
    SectionUniversalItem(borderTop = true) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            subhead1_brand(text = stringResource(Res.string.fee_set_manually))
        }
    }
}

private const val SEPARATOR = " · "

@Preview
@Composable
private fun FeeSpeedCardPreview() {
    val options = listOf(
        FeeSpeedOption(FeeSpeed.Slow, "4", "0.00000564 BTC"),
        FeeSpeedOption(FeeSpeed.Standard, "12", "0.00001692 BTC"),
        FeeSpeedOption(FeeSpeed.Fast, "24", "0.00003384 BTC"),
    )
    val standard = FeeSpeedUiState(
        selectedSpeed = FeeSpeed.Standard,
        feeRate = "12",
        fee = "0.00001692 BTC",
        options = options,
        choiceEnabled = true,
        expanded = false,
    )
    ComposeAppTheme {
        Column {
            listOf(
                standard,
                standard.copy(expanded = true),
                standard.copy(selectedSpeed = null, feeRate = "3", fee = "0.00000423 BTC"),
                standard.copy(selectedSpeed = null, feeRate = null, options = emptyList(), loading = true),
                standard.copy(selectedSpeed = null, feeRate = "1.25", options = emptyList(), choiceEnabled = false),
            ).forEach {
                FeeSpeedCard(it, balanceHidden = false, onToggle = {}, onSelect = {}, onManualClick = {})
                VSpacer(12.dp)
            }
        }
    }
}
