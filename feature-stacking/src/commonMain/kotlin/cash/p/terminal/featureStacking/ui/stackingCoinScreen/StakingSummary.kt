package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.premium.data.config.PremiumConfig
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.resources.Balance_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.estimated_annual_interest
import cash.p.terminal.resources.premium_available
import cash.p.terminal.resources.premium_demo_days_left
import cash.p.terminal.resources.staking_annual_yield
import cash.p.terminal.resources.staking_in_hours
import cash.p.terminal.resources.staking_next_accrual
import cash.p.terminal.resources.staking_next_accrual_info_body_cosanta
import cash.p.terminal.resources.staking_next_accrual_info_body_pirate
import cash.p.terminal.resources.staking_next_accrual_info_body_wdash
import cash.p.terminal.resources.staking_next_accrual_info_title
import cash.p.terminal.resources.staking_next_payout
import cash.p.terminal.resources.staking_next_payout_info_body
import cash.p.terminal.resources.staking_unpaid_info_body_cosanta
import cash.p.terminal.resources.staking_unpaid_info_body_pirate
import cash.p.terminal.resources.staking_unpaid_info_body_wdash
import cash.p.terminal.resources.staking_unpaid_info_title
import cash.p.terminal.resources.staking_yield_calculating
import cash.p.terminal.resources.staking_yield_info
import cash.p.terminal.resources.total_income
import cash.p.terminal.resources.unpaid
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private const val NO_VALUE = "-"

@Composable
internal fun StakingSummaryCard(
    uiState: StackingCoinUIState,
    summary: StakingSummaryUi,
    modifier: Modifier = Modifier,
) {
    val type = uiState.type
    CellUniversalLawrenceSection(
        modifier = modifier,
        composableItems = buildList {
            add {
                StakingValueRow(
                    label = stringResource(Res.string.total_income),
                    value = summary.totalIncome?.coins ?: NO_VALUE,
                    secondLine = summary.totalIncome?.fiat,
                )
            }
            add {
                StakingValueRow(
                    label = stringResource(Res.string.unpaid),
                    value = summary.unpaid?.coins ?: NO_VALUE,
                    secondLine = summary.unpaid?.fiat,
                    info = InfoSheetContent(
                        stringResource(Res.string.staking_unpaid_info_title),
                        stringResource(unpaidInfoBody(type)),
                    ),
                )
            }
            roiRow(uiState)?.let { row -> add { row() } }
            summary.nextAccrualHours?.let { hours ->
                add {
                    StakingValueRow(
                        label = stringResource(Res.string.staking_next_accrual),
                        value = pluralStringResource(Res.plurals.staking_in_hours, hours, hours),
                        info = InfoSheetContent(
                            stringResource(Res.string.staking_next_accrual_info_title),
                            stringResource(nextAccrualInfoBody(type)),
                        ),
                    )
                }
            }
            summary.nextPayout?.let { nextPayout ->
                add {
                    StakingValueRow(
                        label = stringResource(Res.string.staking_next_payout),
                        value = nextPayout,
                        info = InfoSheetContent(
                            stringResource(Res.string.staking_unpaid_info_title),
                            stringResource(Res.string.staking_next_payout_info_body),
                        ),
                    )
                }
            }
            if (uiState.showPremium) add { StakingPremiumRow(uiState) }
        },
    )
}

private fun roiRow(uiState: StackingCoinUIState): (@Composable () -> Unit)? = when (val roi = uiState.roi) {
    is StakingRoiUi.Percent -> {
        { StakingValueRow(stringResource(Res.string.estimated_annual_interest), roi.text) }
    }

    StakingRoiUi.Calculating -> {
        {
            StakingValueRow(
                label = stringResource(Res.string.staking_annual_yield),
                value = stringResource(Res.string.staking_yield_calculating),
                info = InfoSheetContent(
                    stringResource(Res.string.staking_annual_yield),
                    stringResource(Res.string.staking_yield_info, uiState.type.ticker),
                ),
            )
        }
    }

    StakingRoiUi.Hidden -> null
}

@Composable
private fun StakingPremiumRow(uiState: StackingCoinUIState) {
    val text = when (uiState.premiumType) {
        PremiumType.PIRATE -> premiumText(StackingType.PCASH, PremiumConfig.MIN_PREMIUM_AMOUNT_PIRATE)
        PremiumType.COSA -> premiumText(StackingType.COSANTA, PremiumConfig.MIN_PREMIUM_AMOUNT_COSANTA)
        PremiumType.NEW_TERMS -> stringResource(Res.string.premium_available)
        PremiumType.TRIAL -> "⭐ " + pluralStringResource(Res.plurals.premium_demo_days_left, uiState.daysPremiumLeft)
            .format(uiState.daysPremiumLeft)

        PremiumType.NONE -> ""
    }
    StakingValueRow(label = text, value = "")
}

@Composable
private fun premiumText(stacking: StackingType, minAmount: Int) =
    "${stringResource(Res.string.premium_available)} " +
        "(${stringResource(Res.string.Balance_Title)} ${stacking.ticker} $minAmount+)"

private fun unpaidInfoBody(type: StackingType): StringResource = when (type) {
    StackingType.PCASH -> Res.string.staking_unpaid_info_body_pirate
    StackingType.COSANTA -> Res.string.staking_unpaid_info_body_cosanta
    StackingType.WDASH -> Res.string.staking_unpaid_info_body_wdash
}

private fun nextAccrualInfoBody(type: StackingType): StringResource = when (type) {
    StackingType.PCASH -> Res.string.staking_next_accrual_info_body_pirate
    StackingType.COSANTA -> Res.string.staking_next_accrual_info_body_cosanta
    StackingType.WDASH -> Res.string.staking_next_accrual_info_body_wdash
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun StakingSummaryCardPreview() {
    StakingPreviewFrame {
        Column(Modifier.padding(vertical = 16.dp)) {
            val pirate = previewPirateActive().copy(premiumType = PremiumType.TRIAL, daysPremiumLeft = 3)
            StakingSummaryCard(pirate, requireNotNull(pirate.summary))
            val wdash = previewWdashActive()
            StakingSummaryCard(wdash, requireNotNull(wdash.summary), Modifier.padding(top = 16.dp))
        }
    }
}
