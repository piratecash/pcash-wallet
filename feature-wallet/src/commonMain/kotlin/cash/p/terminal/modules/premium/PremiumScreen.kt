package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.PremiumCoin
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlin.time.Instant
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.duration_short_days
import cash.p.terminal.resources.duration_short_hours
import cash.p.terminal.resources.premium_all_conditions
import cash.p.terminal.resources.premium_approx_value
import cash.p.terminal.resources.premium_balance_title
import cash.p.terminal.resources.premium_early_can_spend
import cash.p.terminal.resources.premium_early_cheapest
import cash.p.terminal.resources.premium_early_coins_stay
import cash.p.terminal.resources.premium_early_example
import cash.p.terminal.resources.premium_early_lost_box
import cash.p.terminal.resources.premium_early_protection
import cash.p.terminal.resources.premium_early_reserve_cheaper
import cash.p.terminal.resources.premium_early_spend_all_text
import cash.p.terminal.resources.premium_early_spend_all_title
import cash.p.terminal.resources.premium_early_spend_hint
import cash.p.terminal.resources.premium_early_threshold
import cash.p.terminal.resources.premium_early_threshold_met
import cash.p.terminal.resources.premium_early_threshold_value
import cash.p.terminal.resources.premium_early_warning_single
import cash.p.terminal.resources.premium_early_warning_single_no_price
import cash.p.terminal.resources.premium_early_when_lost
import cash.p.terminal.resources.premium_early_coin_below_subtitle
import cash.p.terminal.resources.premium_early_coin_below_title
import cash.p.terminal.resources.premium_footer_coins_stay
import cash.p.terminal.resources.premium_footer_view_lock
import cash.p.terminal.resources.premium_functions_all
import cash.p.terminal.resources.premium_functions_title
import cash.p.terminal.resources.premium_function_1_title
import cash.p.terminal.resources.premium_function_2_title
import cash.p.terminal.resources.premium_function_5_title
import cash.p.terminal.resources.premium_function_7_title
import cash.p.terminal.resources.premium_notice_early_lost
import cash.p.terminal.resources.premium_notice_trial_used
import cash.p.terminal.resources.premium_price_note
import cash.p.terminal.resources.premium_price_unavailable
import cash.p.terminal.resources.premium_promo_after
import cash.p.terminal.resources.premium_promo_block
import cash.p.terminal.resources.premium_promo_blocks_left
import cash.p.terminal.resources.premium_promo_cheaper_option
import cash.p.terminal.resources.premium_promo_conservative_option
import cash.p.terminal.resources.premium_promo_countdown
import cash.p.terminal.resources.premium_promo_date
import cash.p.terminal.resources.premium_promo_date_warning
import cash.p.terminal.resources.premium_promo_description
import cash.p.terminal.resources.premium_promo_enough
import cash.p.terminal.resources.premium_promo_how_much
import cash.p.terminal.resources.premium_promo_now_coin
import cash.p.terminal.resources.premium_promo_time_left
import cash.p.terminal.resources.premium_promo_title_none
import cash.p.terminal.resources.premium_promo_title_trial
import cash.p.terminal.resources.premium_promo_you_have
import cash.p.terminal.resources.premium_rate_fell_text
import cash.p.terminal.resources.premium_rate_fell_title
import cash.p.terminal.resources.premium_rate_rose_text
import cash.p.terminal.resources.premium_rate_rose_title
import cash.p.terminal.resources.premium_reserve_max_both
import cash.p.terminal.resources.premium_reserve_max_single
import cash.p.terminal.resources.premium_reserve_title
import cash.p.terminal.resources.premium_reserve_toggle_title
import cash.p.terminal.resources.premium_status_early_terms
import cash.p.terminal.resources.manage_accounts_premium_active
import cash.p.terminal.resources.premium_status_new_active
import cash.p.terminal.resources.premium_status_new_inactive
import cash.p.terminal.resources.premium_status_promo_none
import cash.p.terminal.resources.premium_status_trial
import cash.p.terminal.resources.premium_title
import cash.p.terminal.resources.premium_try_for_free
import cash.p.terminal.resources.premium_topup_hold_amounts
import cash.p.terminal.resources.premium_topup_how_much
import cash.p.terminal.resources.premium_topup_intro
import cash.p.terminal.resources.premium_topup_price
import cash.p.terminal.resources.premium_topup_missing
import cash.p.terminal.resources.premium_topup_need
import cash.p.terminal.resources.premium_topup_enough
import cash.p.terminal.resources.premium_topup_total
import cash.p.terminal.resources.premium_trial_buy_now
import cash.p.terminal.resources.premium_trial_end
import cash.p.terminal.resources.premium_trial_ends_text
import cash.p.terminal.resources.premium_trial_ends_title
import cash.p.terminal.resources.premium_trial_start
import cash.p.terminal.resources.premium_trial_title
import cash.p.terminal.resources.premium_trial_wallet
import cash.p.terminal.resources.premium_word_and
import cash.p.terminal.resources.premium_word_or
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui.compose.components.ButtonPrimaryCustomColor
import cash.p.terminal.ui_compose.components.BadgeText
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.RowWithArrow
import cash.p.terminal.ui_compose.components.TextImportantError
import cash.p.terminal.ui_compose.components.TextImportantInfo
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.TitleCenteredTopBar
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

class PremiumPageActions(
    val onBuy: (PremiumCoin) -> Unit,
    val onOpenReserve: () -> Unit,
    val onOpenConditions: () -> Unit,
    val onOpenFunctions: () -> Unit,
    val onOpenLiquidityLock: () -> Unit,
    val onToggleReserve: (Boolean) -> Unit,
    val onTryFree: () -> Unit = {},
)

@Composable
fun PremiumScreen(
    state: PremiumPageState,
    actions: PremiumPageActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = false,
    tryFreeLoading: Boolean = false,
    formatter: PremiumFormatter = rememberPremiumFormatter(),
) {
    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = { PremiumTopBar(showBackButton, onClose) },
        bottomBar = {
            Column {
                if (state.buyOffers.isNotEmpty()) {
                    BuyButtons(state.buyOffers, formatter, actions.onBuy, Modifier.padding(bottom = 20.dp))
                }
                if (state.canTryFree) TryFreeButton(tryFreeLoading, actions.onTryFree)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            val (statusText, tone) = headerStatus(state)
            PremiumHeaderRow(statusText, tone)
            state.notice?.let { Notice(it) }
            state.trial?.let { TrialSection(it, formatter) }
            when (val content = state.content) {
                is PremiumContent.Promo -> PromoContent(content, state, formatter, actions.onOpenFunctions)
                is PremiumContent.EarlyTerms ->
                    EarlyTermsContent(content, formatter, actions.onBuy, actions.onToggleReserve)
                is PremiumContent.NewTermsActive ->
                    NewTermsActiveContent(content, formatter, actions.onOpenReserve)
                is PremiumContent.NewTermsTopUp -> TopUpContent(content, state, formatter)
            }
            VSpacer(24.dp)
            Footer(actions.onOpenConditions, actions.onOpenLiquidityLock)
            VSpacer(24.dp)
        }
    }
}

@Composable
private fun TryFreeButton(isLoading: Boolean, onClick: () -> Unit) {
    ButtonPrimaryCustomColor(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        title = stringResource(Res.string.premium_try_for_free),
        brush = premiumButtonBrush(),
        onClick = onClick,
        isLoading = isLoading,
    )
}

/** A page slid in from the right goes back with an arrow; one slid in from the bottom closes with a cross. */
@Composable
internal fun PremiumTopBar(showBackButton: Boolean, onClose: () -> Unit) {
    if (showBackButton) {
        AppBar(
            title = stringResource(Res.string.premium_title),
            navigationIcon = { HsBackButton(onClick = onClose) },
        )
    } else {
        TitleCenteredTopBar(title = stringResource(Res.string.premium_title), onCloseClick = onClose)
    }
}

@Composable
private fun headerStatus(state: PremiumPageState): Pair<String, StatusTone> {
    state.trial?.let {
        return pluralStringResource(Res.plurals.premium_status_trial, it.daysLeft, it.daysLeft) to StatusTone.WARNING
    }
    return when (state.content) {
        is PremiumContent.Promo -> stringResource(Res.string.premium_status_promo_none) to StatusTone.WARNING
        is PremiumContent.EarlyTerms -> stringResource(Res.string.premium_status_early_terms) to StatusTone.SUCCESS
        is PremiumContent.NewTermsActive -> stringResource(
            if (state.content.fromAnotherWallet) Res.string.manage_accounts_premium_active
            else Res.string.premium_status_new_active
        ) to StatusTone.SUCCESS
        is PremiumContent.NewTermsTopUp -> stringResource(Res.string.premium_status_new_inactive) to StatusTone.INACTIVE
    }
}

@Composable
private fun Notice(notice: PremiumNotice) {
    val text = when (notice) {
        PremiumNotice.TRIAL_USED -> stringResource(Res.string.premium_notice_trial_used)
        PremiumNotice.EARLY_TERMS_LOST -> stringResource(Res.string.premium_notice_early_lost)
    }
    TextImportantWarning(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), text = text)
}

@Composable
private fun TrialSection(trial: TrialInfo, formatter: PremiumFormatter) {
    HeaderText(stringResource(Res.string.premium_trial_title))
    CellUniversalLawrenceSection(
        listOfNotNull<@Composable () -> Unit>(
            { PremiumRow(stringResource(Res.string.premium_trial_wallet), value = trial.walletName) },
            trial.start?.let { start ->
                { PremiumRow(stringResource(Res.string.premium_trial_start), value = formatter.day(start)) }
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_trial_end),
                    value = formatter.day(trial.end),
                    valueTone = ColorName.Warning,
                )
            },
        )
    )
    VSpacer(24.dp)
}

@Composable
private fun PriceNote(priceDate: Instant?, formatter: PremiumFormatter) {
    val text = if (priceDate == null) {
        stringResource(Res.string.premium_price_unavailable)
    } else {
        stringResource(Res.string.premium_price_note, formatter.rateMoment(priceDate))
    }
    InfoText(text)
}

@Composable
private fun Countdown(countdown: PromoCountdown, title: String, formatter: PremiumFormatter) {
    HeaderText(title)
    CellUniversalLawrenceSection(
        listOf(
            {
                PremiumRow(
                    stringResource(Res.string.premium_promo_time_left),
                    value = stringResource(
                        Res.string.premium_promo_countdown,
                        stringResource(Res.string.duration_short_days, countdown.daysLeft),
                        stringResource(Res.string.duration_short_hours, countdown.hoursLeft),
                    ),
                    valueTone = ColorName.Warning,
                )
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_promo_date),
                    value = stringResource(
                        Res.string.premium_approx_value,
                        formatter.dayWithYear(countdown.approximateDate),
                    ),
                )
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_promo_block),
                    value = "#${formatter.integer(countdown.snapshotBlock)}",
                )
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_promo_blocks_left),
                    value = formatter.integer(countdown.blocksLeft),
                )
            },
        )
    )
}

@Composable
private fun PromoContent(
    content: PremiumContent.Promo,
    state: PremiumPageState,
    formatter: PremiumFormatter,
    onOpenFunctions: () -> Unit,
) {
    val hasTrial = state.trial != null
    content.countdown?.let {
        Countdown(
            it,
            stringResource(
                if (hasTrial) Res.string.premium_promo_title_trial else Res.string.premium_promo_title_none
            ),
            formatter,
        )
        VSpacer(12.dp)
    }
    if (hasTrial) TrialHoldings(content, state, formatter) else PromoHoldings(content, state, formatter)
    VSpacer(12.dp)
    if (hasTrial) {
        state.trial?.let {
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                title = stringResource(Res.string.premium_trial_ends_title, formatter.day(it.end)),
                text = stringResource(Res.string.premium_trial_ends_text),
            )
        }
    } else {
        content.countdown?.let {
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.premium_promo_date_warning, formatter.day(it.buyUntil)),
            )
        }
    }
    VSpacer(24.dp)
    FunctionsBlock(onOpenFunctions)
}

@Composable
private fun PromoHoldings(content: PremiumContent.Promo, state: PremiumPageState, formatter: PremiumFormatter) {
    val or = stringResource(Res.string.premium_word_or)
    val and = stringResource(Res.string.premium_word_and)
    Text(
        modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp),
        text = boldArgs(
            stringResource(Res.string.premium_promo_description),
            formatter.coin(content.pirateOption),
            or,
            formatter.coin(content.cosaOption),
            formatter.usd(PremiumRule.USD_TOTAL),
            and,
            formatter.usd(PremiumRule.USD_PER_COIN),
            boldIndices = setOf(2, 4, 5),
        ),
        style = ComposeAppTheme.typography.subhead2,
        color = ComposeAppTheme.colors.textSecondary,
    )
    HeaderText(stringResource(Res.string.premium_promo_how_much))
    CellUniversalLawrenceSection(
        listOf(
            {
                PremiumRow(
                    stringResource(Res.string.premium_promo_now_coin, content.cosaOption.coin.name),
                    subtitle = stringResource(Res.string.premium_promo_cheaper_option),
                    value = formatter.coinWithUsd(content.cosaOption),
                    valueTone = ColorName.Warning,
                )
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_promo_now_coin, content.pirateOption.coin.name),
                    subtitle = stringResource(Res.string.premium_promo_conservative_option),
                    value = formatter.coinWithUsd(content.pirateOption),
                )
            },
            { AfterPromoRow(formatter) },
        )
    )
    PriceNote(state.priceDate, formatter)
}

@Composable
private fun AfterPromoRow(formatter: PremiumFormatter) {
    val usd = formatter.usd(PremiumRule.USD_PER_COIN)
    PremiumRow(
        stringResource(Res.string.premium_promo_after),
        value = "$usd PIRATE + $usd COSA",
    )
}

@Composable
private fun TrialHoldings(content: PremiumContent.Promo, state: PremiumPageState, formatter: PremiumFormatter) {
    val held = content.held.joinToString(" · ") { formatter.coin(it) }
    val usd = formatter.usd(PremiumRule.USD_PER_COIN)
    CellUniversalLawrenceSection(
        listOf(
            { PremiumRow(stringResource(Res.string.premium_promo_you_have), value = held) },
            {
                PremiumRow(
                    stringResource(Res.string.premium_promo_enough),
                    value = formatter.coinWithUsd(content.cosaOption),
                    valueTone = ColorName.Warning,
                )
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_promo_after),
                    value = "$usd + $usd ${formatter.approxUsd(PremiumRule.USD_TOTAL)}",
                )
            },
        )
    )
    val trialEnd = state.trial?.end
    val factor = content.savingsFactor
    if (trialEnd != null && factor != null && state.priceDate != null) {
        InfoText(
            pluralStringResource(
                Res.plurals.premium_trial_buy_now,
                factor,
                formatter.day(trialEnd),
                factor,
                formatter.rateMoment(state.priceDate),
            )
        )
    } else {
        PriceNote(state.priceDate, formatter)
    }
}

@Composable
private fun EarlyTermsContent(
    content: PremiumContent.EarlyTerms,
    formatter: PremiumFormatter,
    onBuy: (PremiumCoin) -> Unit,
    onToggleReserve: (Boolean) -> Unit,
) {
    content.countdown?.let {
        Countdown(it, stringResource(Res.string.premium_promo_title_trial), formatter)
        VSpacer(12.dp)
    }
    val met = content.coins.filter { it.meetsThreshold }
    HeaderText(stringResource(Res.string.premium_balance_title))
    if (met.size == 2) {
        BothCoinsBalance(content, formatter)
    } else {
        SingleCoinBalance(content, met.firstOrNull() ?: content.pirate, formatter)
    }
    VSpacer(12.dp)
    HeaderText(stringResource(Res.string.premium_early_protection))
    CellUniversalLawrenceSection(
        listOf {
            PremiumSwitchRow(
                title = stringResource(Res.string.premium_reserve_toggle_title),
                subtitle = maxSpendHint(content, formatter),
                checked = content.reserveEnabled,
                onCheckedChange = onToggleReserve,
            )
        }
    )
    EarlyReserveNotes(content, formatter, met.size)
    content.switchToCosa?.takeIf { met.size == 1 && met.first().coin == PremiumCoin.PIRATE }?.let {
        SwitchToCosa(content, it, formatter, onBuy)
    }
}

@Composable
private fun BothCoinsBalance(content: PremiumContent.EarlyTerms, formatter: PremiumFormatter) {
    Column {
        CellUniversalLawrenceSection(
            content.coins.map { coin ->
                { CoinBalanceRow(coin, formatter) }
            }
        )
        Text(
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp),
            text = boldArgs(
                stringResource(Res.string.premium_early_spend_hint),
                formatter.coin(content.pirate.coin, content.pirate.free),
                formatter.coin(content.cosa.coin, content.cosa.free),
            ),
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textSecondary,
        )
        HeaderText(stringResource(Res.string.premium_early_when_lost))
        CellUniversalLawrenceSection(
            content.coins.map { coin ->
                {
                    PremiumRow(
                        title = stringResource(
                            Res.string.premium_early_coin_below_title,
                            coin.coin.name,
                            formatter.number(coin.threshold),
                        ),
                        subtitle = stringResource(
                            Res.string.premium_early_coin_below_subtitle,
                            coin.coin.other.name,
                            coin.coin.name,
                            formatter.number(coin.threshold),
                        ),
                    )
                }
            }
        )
        InfoText(stringResource(Res.string.premium_early_example))
        if (content.promo == false) {
            TextImportantError(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.premium_early_lost_box),
            )
        }
        VSpacer(12.dp)
    }
}

@Composable
private fun CoinBalanceRow(coin: EarlyCoin, formatter: PremiumFormatter) {
    PremiumRow(
        title = coin.coin.name,
        value = coin.held?.let { formatter.numberWithUsd(it, coin.heldUsd) } ?: NO_VALUE,
        valueTone = ColorName.Primary,
        badge = if (coin.meetsThreshold) {
            {
                BadgeText(
                    text = stringResource(Res.string.premium_early_threshold_met),
                    background = ComposeAppTheme.colors.statusSuccess20,
                    textColor = ComposeAppTheme.colors.statusSuccess,
                )
            }
        } else null,
    )
}

@Composable
private fun SingleCoinBalance(
    content: PremiumContent.EarlyTerms,
    met: EarlyCoin,
    formatter: PremiumFormatter,
) {
    val other = content.coins.first { it.coin != met.coin }
    CellUniversalLawrenceSection(
        listOf(
            { CoinBalanceRow(met, formatter) },
            {
                PremiumRow(
                    stringResource(Res.string.premium_early_threshold),
                    value = formatter.coin(met.coin, met.threshold),
                )
            },
            {
                PremiumRow(
                    stringResource(Res.string.premium_early_can_spend),
                    value = formatter.coinWithUsd(CoinAmount(met.coin, met.free, met.freeUsd)),
                    valueTone = ColorName.Remus,
                )
            },
            {
                PremiumRow(
                    other.coin.name,
                    value = stringResource(
                        Res.string.premium_early_threshold_value,
                        other.held?.let(formatter::number) ?: NO_VALUE,
                        formatter.number(other.threshold),
                    ),
                )
            },
        )
    )
    // Before the snapshot a sale can still be bought back, so the permanent-loss warning does not apply.
    if (content.promo != false) return
    VSpacer(12.dp)
    val warning = if (content.returnToNewTerms.isEmpty() || content.returnToNewTermsUsd == null) {
        stringResource(
            Res.string.premium_early_warning_single_no_price,
            met.coin.name,
            formatter.number(met.threshold),
            formatter.usd(PremiumRule.USD_PER_COIN),
        )
    } else {
        stringResource(
            Res.string.premium_early_warning_single,
            met.coin.name,
            formatter.number(met.threshold),
            content.returnToNewTerms.joinToString(" ${stringResource(Res.string.premium_word_and)} ") {
                formatter.coin(it)
            },
            formatter.approxUsd(content.returnToNewTermsUsd),
        )
    }
    TextImportantWarning(modifier = Modifier.padding(horizontal = 16.dp), text = warning)
    VSpacer(12.dp)
}

@Composable
private fun maxSpendHint(content: PremiumContent.EarlyTerms, formatter: PremiumFormatter): String =
    when (content.maxSpend.size) {
        0 -> NO_VALUE
        1 -> stringResource(
            Res.string.premium_reserve_max_single,
            formatter.number(content.maxSpend.first().amount),
            content.reserve.firstOrNull()?.let { formatter.number(it.amount) }.orEmpty(),
        )
        else -> stringResource(
            Res.string.premium_reserve_max_both,
            formatter.coin(content.maxSpend[0]),
            formatter.coin(content.maxSpend[1]),
        )
    }

@Composable
private fun EarlyReserveNotes(content: PremiumContent.EarlyTerms, formatter: PremiumFormatter, metCount: Int) {
    if (metCount == 2 && content.reserve.isNotEmpty()) {
        InfoText(
            stringResource(
                Res.string.premium_early_reserve_cheaper,
                content.reserve.joinToString(" ") { formatter.coin(it) },
            )
        )
        return
    }
    InfoText(stringResource(Res.string.premium_early_coins_stay))
    if (content.coins.first { it.meetsThreshold }.coin == PremiumCoin.COSA) {
        InfoText(stringResource(Res.string.premium_early_cheapest), paddingTop = 0.dp)
    }
}

@Composable
private fun SwitchToCosa(
    content: PremiumContent.EarlyTerms,
    cosa: CoinAmount,
    formatter: PremiumFormatter,
    onBuy: (PremiumCoin) -> Unit,
) {
    HeaderText(stringResource(Res.string.premium_early_spend_all_title, PremiumCoin.PIRATE.name))
    InfoText(
        stringResource(
            Res.string.premium_early_spend_all_text,
            formatter.coin(cosa),
            cosa.coin.name,
            formatter.usd(cosa.usd),
            formatter.usd(content.pirate.thresholdUsd),
        ),
        paddingTop = 0.dp,
    )
    BuyButtons(listOf(cosa), formatter, onBuy)
}

@Composable
private fun NewTermsActiveContent(
    content: PremiumContent.NewTermsActive,
    formatter: PremiumFormatter,
    onOpenReserve: () -> Unit,
) {
    HeaderText(stringResource(Res.string.premium_balance_title))
    CellUniversalLawrenceSection(
        content.balances.map { balance ->
            {
                PremiumRow(
                    balance.coin.name,
                    value = formatter.numberWithUsd(balance.amount, balance.usd),
                    valueTone = ColorName.Primary,
                )
            }
        }
    )
    if (content.fromAnotherWallet) return
    VSpacer(12.dp)
    CellUniversalLawrenceSection(
        listOf { RowWithArrow(text = stringResource(Res.string.premium_reserve_title), onClick = onOpenReserve) }
    )
    HeaderText(stringResource(Res.string.premium_rate_fell_title))
    InfoText(stringResource(Res.string.premium_rate_fell_text), paddingTop = 0.dp)
}

@Composable
private fun TopUpContent(content: PremiumContent.NewTermsTopUp, state: PremiumPageState, formatter: PremiumFormatter) {
    Column {
        val usd = formatter.usd(PremiumRule.USD_PER_COIN)
        TextImportantInfo(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = boldArgs(
                stringResource(Res.string.premium_topup_intro),
                stringResource(Res.string.premium_topup_hold_amounts, usd),
            ),
        )
        HeaderText(stringResource(Res.string.premium_topup_how_much))
        content.coins.forEach { coin ->
            TopUpCoinSection(coin, formatter)
            VSpacer(12.dp)
        }
        CellUniversalLawrenceSection(
            listOf {
                PremiumRow(
                    stringResource(Res.string.premium_topup_total),
                    value = formatter.approxUsd(content.totalMissingUsd),
                    valueTone = ColorName.Warning,
                )
            }
        )
        PriceNote(state.priceDate, formatter)
        TextImportantInfo(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = boldLeadText(
                stringResource(Res.string.premium_rate_rose_title),
                stringResource(Res.string.premium_rate_rose_text),
                stringResource(Res.string.premium_rate_fell_title),
                stringResource(Res.string.premium_rate_fell_text),
            ),
        )
    }
}

@Composable
private fun TopUpCoinSection(coin: TopUpCoin, formatter: PremiumFormatter) {
    val held = coin.held
    HeaderText(coin.coin.name + held?.let { " · ${formatter.numberWithUsd(it, coin.heldUsd)}" }.orEmpty())
    val missing = coin.missing
    CellUniversalLawrenceSection(
        listOf(
            { PremiumRow(stringResource(Res.string.premium_topup_price), value = formatter.usd(coin.price)) },
            {
                PremiumRow(
                    stringResource(Res.string.premium_topup_need),
                    value = coin.required?.let { formatter.numberWithUsd(it.amount, it.usd) } ?: NO_VALUE,
                    valueTone = ColorName.Primary,
                )
            },
            {
                if (held != null && missing != null && missing.amount.signum() == 0) {
                    PremiumRow(
                        stringResource(Res.string.premium_topup_enough),
                        value = formatter.coin(coin.coin, held),
                        valueTone = ColorName.Remus,
                    )
                } else {
                    PremiumRow(
                        stringResource(Res.string.premium_topup_missing),
                        value = missing?.let { formatter.coinWithUsd(it) } ?: NO_VALUE,
                        valueTone = ColorName.Warning,
                    )
                }
            },
        )
    )
}

@Composable
private fun boldLeadText(vararg titlesAndTexts: String): AnnotatedString {
    val pairs = titlesAndTexts.toList().chunked(2)
    return buildAnnotatedString {
        pairs.forEachIndexed { index, (title, text) ->
            if (index > 0) append("\n\n")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(title) }
            append("\n$text")
        }
    }
}

@Composable
internal fun FunctionsBlock(onOpenFunctions: () -> Unit) {
    HeaderText(stringResource(Res.string.premium_functions_title))
    CellUniversalLawrenceSection(
        listOf(
            { PremiumRow(stringResource(Res.string.premium_function_1_title)) },
            { PremiumRow(stringResource(Res.string.premium_function_2_title)) },
            { PremiumRow(stringResource(Res.string.premium_function_5_title)) },
            { PremiumRow(stringResource(Res.string.premium_function_7_title)) },
            { RowWithArrow(text = stringResource(Res.string.premium_functions_all), onClick = onOpenFunctions) },
        )
    )
}

@Composable
private fun Footer(onOpenConditions: () -> Unit, onOpenLiquidityLock: () -> Unit) {
    CellUniversalLawrenceSection(
        listOf { RowWithArrow(text = stringResource(Res.string.premium_all_conditions), onClick = onOpenConditions) }
    )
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
}

@Composable
fun PremiumPreviewContent(state: PremiumPageState, darkTheme: Boolean = true) {
    ComposeAppTheme(darkTheme = darkTheme) {
        PremiumScreen(
            state = state,
            actions = PremiumPageActions({}, {}, {}, {}, {}, {}),
            onClose = {},
            formatter = previewPremiumFormatter(),
        )
    }
}

@Preview
@Composable
private fun PromoNonePreview() = PremiumPreviewContent(PremiumPreviewStates.promoNone)

@Preview
@Composable
private fun PromoNoneLightPreview() = PremiumPreviewContent(PremiumPreviewStates.promoNone, darkTheme = false)

@Preview
@Composable
private fun PromoTrialPreview() = PremiumPreviewContent(PremiumPreviewStates.promoTrial)

@Preview
@Composable
private fun PromoTrialUsedPreview() = PremiumPreviewContent(PremiumPreviewStates.promoTrialUsed)

@Preview
@Composable
private fun PromoPriceNotLoadedPreview() = PremiumPreviewContent(PremiumPreviewStates.promoPriceNotLoaded)

@Preview
@Composable
private fun EarlyPirateOnlyPreview() = PremiumPreviewContent(PremiumPreviewStates.earlyPirateOnly)

@Preview
@Composable
private fun EarlyCosaOnlyPreview() = PremiumPreviewContent(PremiumPreviewStates.earlyCosaOnly)

@Preview
@Composable
private fun EarlyBothPreview() = PremiumPreviewContent(PremiumPreviewStates.earlyBoth)

@Preview
@Composable
private fun EarlyBothLightPreview() = PremiumPreviewContent(PremiumPreviewStates.earlyBoth, darkTheme = false)

@Preview
@Composable
private fun TopUpPreview() = PremiumPreviewContent(PremiumPreviewStates.topUp)

@Preview
@Composable
private fun TopUpEarlyTermsLostPreview() = PremiumPreviewContent(PremiumPreviewStates.topUpEarlyTermsLost)

@Preview
@Composable
private fun TopUpTrialPreview() = PremiumPreviewContent(PremiumPreviewStates.topUpTrial)

@Preview
@Composable
private fun TopUpPriceNotLoadedPreview() = PremiumPreviewContent(PremiumPreviewStates.topUpPriceNotLoaded)

@Preview
@Composable
private fun NewTermsActivePreview() = PremiumPreviewContent(PremiumPreviewStates.newTermsActive)

@Preview
@Composable
private fun NewTermsActiveFromAnotherWalletPreview() =
    PremiumPreviewContent(PremiumPreviewStates.newTermsActiveFromAnotherWallet)

@Preview
@Composable
private fun EarlyBothPromoPreview() = PremiumPreviewContent(PremiumPreviewStates.earlyBothPromo)
