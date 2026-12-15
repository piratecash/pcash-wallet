package cash.p.terminal.modules.premium

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.premium_all_conditions
import cash.p.terminal.resources.premium_rate_fell_text
import cash.p.terminal.resources.premium_rate_fell_title
import cash.p.terminal.resources.premium_reserve_app_only
import cash.p.terminal.resources.premium_reserve_explain
import cash.p.terminal.resources.premium_reserve_free
import cash.p.terminal.resources.premium_reserve_row
import cash.p.terminal.resources.premium_reserve_title
import cash.p.terminal.resources.premium_reserve_toggle_sub
import cash.p.terminal.resources.premium_reserve_toggle_title
import cash.p.terminal.resources.premium_reserve_warn_sub
import cash.p.terminal.resources.premium_reserve_warn_title
import cash.p.terminal.resources.premium_price_unavailable
import cash.p.terminal.resources.premium_status_new_active
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.RowWithArrow
import cash.p.terminal.ui_compose.components.TextImportantInfo
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import androidx.compose.ui.tooling.preview.Preview
import org.jetbrains.compose.resources.stringResource

@Composable
fun PremiumReserveScreen(
    state: PremiumReserveState,
    onBack: () -> Unit,
    onToggleReserve: (Boolean) -> Unit,
    onToggleWarn: (Boolean) -> Unit,
    onOpenConditions: () -> Unit,
    modifier: Modifier = Modifier,
    formatter: PremiumFormatter = rememberPremiumFormatter(),
) {
    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.premium_reserve_title),
                navigationIcon = { HsBackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            PremiumHeaderRow(stringResource(Res.string.premium_status_new_active), StatusTone.SUCCESS)
            state.coins.forEach { ReserveCoinSection(it, formatter) }
            val note = state.priceDate?.let {
                stringResource(Res.string.premium_reserve_explain, formatter.rateMoment(it))
            } ?: stringResource(Res.string.premium_price_unavailable)
            InfoText(note)
            ReserveToggles(state, onToggleReserve, onToggleWarn)
            VSpacer(12.dp)
            TextImportantInfo(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.premium_reserve_app_only),
            )
            VSpacer(24.dp)
            HeaderText(stringResource(Res.string.premium_rate_fell_title))
            InfoText(stringResource(Res.string.premium_rate_fell_text), paddingTop = 0.dp)
            VSpacer(24.dp)
            CellUniversalLawrenceSection(
                listOf {
                    RowWithArrow(
                        text = stringResource(Res.string.premium_all_conditions),
                        onClick = onOpenConditions,
                    )
                }
            )
            VSpacer(24.dp)
        }
    }
}

@Composable
private fun ReserveToggles(
    state: PremiumReserveState,
    onToggleReserve: (Boolean) -> Unit,
    onToggleWarn: (Boolean) -> Unit,
) {
    CellUniversalLawrenceSection(
        listOf(
            {
                PremiumSwitchRow(
                    stringResource(Res.string.premium_reserve_toggle_title),
                    stringResource(Res.string.premium_reserve_toggle_sub),
                    state.reserveEnabled,
                    onToggleReserve,
                )
            },
            {
                PremiumSwitchRow(
                    stringResource(Res.string.premium_reserve_warn_title),
                    stringResource(Res.string.premium_reserve_warn_sub),
                    state.warnEnabled,
                    onToggleWarn,
                )
            },
        )
    )
}

@Composable
private fun ReserveCoinSection(coin: ReserveCoin, formatter: PremiumFormatter) {
    HeaderText("${coin.coin.name} · ${formatter.numberWithUsd(coin.held, coin.heldUsd)}")
    CellUniversalLawrenceSection(
        listOf(
            {
                PremiumRow(
                    stringResource(Res.string.premium_reserve_row),
                    value = coin.reserve?.let(formatter::number) ?: NO_VALUE,
                    valueTone = ColorName.Warning,
                )
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_reserve_free),
                    value = coin.free?.let { formatter.numberWithUsd(it, coin.freeUsd) } ?: NO_VALUE,
                    valueTone = ColorName.Primary,
                )
            },
        )
    )
    VSpacer(12.dp)
}

@Composable
fun PremiumReservePreviewContent(state: PremiumReserveState, darkTheme: Boolean = true) {
    ComposeAppTheme(darkTheme = darkTheme) {
        PremiumReserveScreen(
            state = state,
            onBack = {},
            onToggleReserve = {},
            onToggleWarn = {},
            onOpenConditions = {},
            formatter = previewPremiumFormatter(),
        )
    }
}

@Preview
@Composable
private fun PremiumReserveScreenPreview() {
    PremiumReservePreviewContent(PremiumPreviewStates.reserve)
}

@Preview
@Composable
private fun PremiumReserveScreenLightPreview() {
    PremiumReservePreviewContent(PremiumPreviewStates.reserve, darkTheme = false)
}

@Preview
@Composable
private fun PremiumReserveScreenNoPricePreview() {
    PremiumReservePreviewContent(PremiumPreviewStates.reserveNoPrice)
}
