package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.rule.PremiumRule
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.premium_cond_duress_sub
import cash.p.terminal.resources.premium_cond_duress_title
import cash.p.terminal.resources.premium_cond_early_below_sub
import cash.p.terminal.resources.premium_cond_early_below_title
import cash.p.terminal.resources.premium_cond_early_keep_sub
import cash.p.terminal.resources.premium_cond_early_keep_title
import cash.p.terminal.resources.premium_cond_early_lost_sub
import cash.p.terminal.resources.premium_cond_early_lost_title
import cash.p.terminal.resources.premium_cond_early_section
import cash.p.terminal.resources.premium_cond_level_sub
import cash.p.terminal.resources.premium_cond_level_title
import cash.p.terminal.resources.premium_cond_new_amount_sub
import cash.p.terminal.resources.premium_cond_new_amount_title
import cash.p.terminal.resources.premium_cond_new_fell_sub
import cash.p.terminal.resources.premium_cond_new_fell_title
import cash.p.terminal.resources.premium_cond_new_price_sub
import cash.p.terminal.resources.premium_cond_new_price_title
import cash.p.terminal.resources.premium_cond_new_section
import cash.p.terminal.resources.premium_cond_new_sold_sub
import cash.p.terminal.resources.premium_cond_new_sold_title
import cash.p.terminal.resources.premium_cond_promo_end_sub
import cash.p.terminal.resources.premium_cond_promo_end_title
import cash.p.terminal.resources.premium_cond_promo_hold_sub
import cash.p.terminal.resources.premium_cond_promo_hold_title
import cash.p.terminal.resources.premium_cond_promo_on_sub
import cash.p.terminal.resources.premium_cond_promo_on_title
import cash.p.terminal.resources.premium_cond_promo_section
import cash.p.terminal.resources.premium_cond_reserve_coins_sub
import cash.p.terminal.resources.premium_cond_reserve_coins_title
import cash.p.terminal.resources.premium_cond_reserve_max_sub
import cash.p.terminal.resources.premium_cond_reserve_max_title
import cash.p.terminal.resources.premium_cond_reserve_warn_sub
import cash.p.terminal.resources.premium_cond_reserve_warn_title
import cash.p.terminal.resources.premium_cond_trial_section
import cash.p.terminal.resources.premium_cond_trial_sub
import cash.p.terminal.resources.premium_cond_trial_title
import cash.p.terminal.resources.premium_conditions_title
import cash.p.terminal.resources.premium_footer_coins_stay
import cash.p.terminal.resources.premium_footer_view_lock
import cash.p.terminal.resources.premium_not_advice
import cash.p.terminal.resources.premium_reserve_title
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun PremiumConditionsScreen(
    state: PremiumConditionsState,
    onBack: () -> Unit,
    onOpenLiquidityLock: () -> Unit,
    modifier: Modifier = Modifier,
    formatter: PremiumFormatter = rememberPremiumFormatter(),
) {
    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.premium_conditions_title),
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
            if (state.promoActive) PromoSection(state, formatter)
            Section(Res.string.premium_cond_early_section, EARLY_ROWS)
            Section(Res.string.premium_cond_new_section, newRows(formatter))
            Section(Res.string.premium_reserve_title, RESERVE_ROWS)
            Section(Res.string.premium_cond_trial_section, TRIAL_ROWS)
            Text(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 12.dp),
                text = linkText(
                    stringResource(Res.string.premium_footer_coins_stay),
                    stringResource(Res.string.premium_footer_view_lock),
                    onOpenLiquidityLock,
                ),
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textSecondary,
            )
            InfoText(stringResource(Res.string.premium_not_advice), paddingTop = 0.dp)
            VSpacer(24.dp)
        }
    }
}

private class ConditionRow(
    val title: StringResource,
    val subtitle: StringResource,
    val titleArg: String? = null,
    val subtitleArg: String? = null,
)

private val EARLY_ROWS = listOf(
    ConditionRow(Res.string.premium_cond_early_keep_title, Res.string.premium_cond_early_keep_sub),
    ConditionRow(Res.string.premium_cond_early_below_title, Res.string.premium_cond_early_below_sub),
    ConditionRow(Res.string.premium_cond_early_lost_title, Res.string.premium_cond_early_lost_sub),
)

private fun newRows(formatter: PremiumFormatter): List<ConditionRow> {
    val coinUsd = formatter.usd(PremiumRule.USD_PER_COIN)
    return listOf(
        ConditionRow(
            Res.string.premium_cond_new_amount_title,
            Res.string.premium_cond_new_amount_sub,
            titleArg = formatter.usd(PremiumRule.USD_TOTAL),
            subtitleArg = coinUsd,
        ),
        ConditionRow(
            Res.string.premium_cond_new_price_title,
            Res.string.premium_cond_new_price_sub,
            subtitleArg = formatter.dailyRateTime(),
        ),
        ConditionRow(Res.string.premium_cond_new_fell_title, Res.string.premium_cond_new_fell_sub),
        ConditionRow(
            Res.string.premium_cond_new_sold_title,
            Res.string.premium_cond_new_sold_sub,
            titleArg = coinUsd,
        ),
    )
}

private val RESERVE_ROWS = listOf(
    ConditionRow(Res.string.premium_cond_reserve_coins_title, Res.string.premium_cond_reserve_coins_sub),
    ConditionRow(Res.string.premium_cond_reserve_max_title, Res.string.premium_cond_reserve_max_sub),
    ConditionRow(Res.string.premium_cond_reserve_warn_title, Res.string.premium_cond_reserve_warn_sub),
)

private val TRIAL_ROWS = listOf(
    ConditionRow(Res.string.premium_cond_trial_title, Res.string.premium_cond_trial_sub),
    ConditionRow(Res.string.premium_cond_level_title, Res.string.premium_cond_level_sub),
    ConditionRow(Res.string.premium_cond_duress_title, Res.string.premium_cond_duress_sub),
)

@Composable
private fun PromoSection(state: PremiumConditionsState, formatter: PremiumFormatter) {
    HeaderText(stringResource(Res.string.premium_cond_promo_section))
    CellUniversalLawrenceSection(
        listOf(
            {
                PremiumRow(
                    stringResource(
                        Res.string.premium_cond_promo_hold_title,
                        formatter.number(PremiumCoin.PIRATE.legacyMinimumCoins),
                        formatter.number(PremiumCoin.COSA.legacyMinimumCoins),
                    ),
                    subtitle = stringResource(Res.string.premium_cond_promo_hold_sub),
                )
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_cond_promo_end_title),
                    subtitle = stringResource(
                        Res.string.premium_cond_promo_end_sub,
                        formatter.integer(state.snapshotBlock),
                        state.approximateDate?.let(formatter::dayWithYear).orEmpty(),
                    ),
                )
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_cond_promo_on_title),
                    subtitle = stringResource(Res.string.premium_cond_promo_on_sub),
                )
            },
        )
    )
    VSpacer(12.dp)
}

@Composable
private fun StringResource.resolve(arg: String?): String =
    if (arg == null) stringResource(this) else stringResource(this, arg)

@Composable
private fun Section(title: StringResource, rows: List<ConditionRow>) {
    HeaderText(stringResource(title))
    CellUniversalLawrenceSection(
        rows.map { row ->
            {
                PremiumRow(
                    title = row.title.resolve(row.titleArg),
                    subtitle = row.subtitle.resolve(row.subtitleArg),
                )
            }
        }
    )
    VSpacer(12.dp)
}

@Composable
fun PremiumConditionsPreviewContent(state: PremiumConditionsState, darkTheme: Boolean = true) {
    ComposeAppTheme(darkTheme = darkTheme) {
        PremiumConditionsScreen(
            state = state,
            onBack = {},
            onOpenLiquidityLock = {},
            formatter = previewPremiumFormatter(),
        )
    }
}

@Preview
@Composable
private fun PremiumConditionsScreenPreview() {
    PremiumConditionsPreviewContent(PremiumPreviewStates.conditionsPromo)
}

@Preview
@Composable
private fun PremiumConditionsScreenAfterPromoPreview() {
    PremiumConditionsPreviewContent(PremiumPreviewStates.conditionsAfterPromo, darkTheme = false)
}
