package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.buy_cosanta
import cash.p.terminal.resources.buy_pirate
import cash.p.terminal.resources.buy_wdash
import cash.p.terminal.resources.coin_placeholder
import cash.p.terminal.resources.hide_balance
import cash.p.terminal.resources.ic_calculator
import cash.p.terminal.resources.ic_chart_24
import cash.p.terminal.resources.ic_swap_24
import cash.p.terminal.resources.staking_coin_info
import cash.p.terminal.resources.staking_rewards_calculator
import cash.p.terminal.resources.staking_show_balance
import cash.p.terminal.resources.total_balance
import cash.p.terminal.ui.compose.components.coinIconPlate
import cash.p.terminal.ui_compose.components.ButtonPrimary
import cash.p.terminal.ui_compose.components.ButtonPrimaryCircle
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefaults
import cash.p.terminal.ui_compose.components.HsImage
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.coinImageUrl
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val DASH_COIN_UID = "dash"

@Composable
internal fun StakingBalanceBlock(uiState: StackingCoinUIState, onToggleBalanceVisibility: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        VSpacer(height = 26.dp)
        Text(
            text = stringResource(Res.string.total_balance),
            color = ComposeAppTheme.colors.textPrimary,
            style = ComposeAppTheme.typography.body,
            textAlign = TextAlign.Center,
        )
        VSpacer(height = 14.dp)
        StakingCoinImage(uiState.type)
        VSpacer(height = 12.dp)
        BalanceAmount(uiState, onToggleBalanceVisibility)
        VSpacer(height = 6.dp)
        Text(
            text = uiState.balance?.fiat.orEmpty(),
            color = ComposeAppTheme.colors.textSecondary,
            style = ComposeAppTheme.typography.body,
            maxLines = 1,
        )
    }
}

/** By the staking coin, not by the wallet token: the catalog lists wDASH under the DASH coin. */
@Composable
internal fun StakingCoinImage(type: StackingType) {
    HsImage(
        url = coinImageUrl(type.coinUid),
        placeholder = Res.drawable.coin_placeholder,
        modifier = Modifier.size(56.dp).coinIconPlate(),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BalanceAmount(uiState: StackingCoinUIState, onToggle: () -> Unit) {
    val style = ComposeAppTheme.typography.title2R.copy(
        color = ComposeAppTheme.colors.textPrimary,
        textAlign = TextAlign.Center,
        letterSpacing = (-0.4).sp,
    )
    val label = stringResource(if (uiState.balanceHidden) Res.string.staking_show_balance else Res.string.hide_balance)
    BasicText(
        text = uiState.balance?.coins.orEmpty(),
        style = style,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        color = null,
        autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = 32.sp, stepSize = 1.sp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onToggle),
    )
}

@Composable
internal fun StakingActionRow(uiState: StackingCoinUIState, actions: StackingCoinActions) {
    val compact = LocalStakingCompact.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (compact) 22.dp else 24.dp, end = if (compact) 12.dp else 24.dp, top = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StakingBuyButton(uiState, actions, Modifier.weight(1f))
        if (uiState.showCalculator && uiState.screen == StakingScreenKind.CONTENT) {
            ButtonPrimaryCircle(
                icon = Res.drawable.ic_calculator,
                contentDescription = stringResource(Res.string.staking_rewards_calculator),
                onClick = { actions.onCalculator(uiState.calculatorPrefill) },
            )
        }
        StakingCoinInfoButton(uiState, actions)
    }
}

@Composable
internal fun StakingBuyButton(
    uiState: StackingCoinUIState,
    actions: StackingCoinActions,
    modifier: Modifier = Modifier,
) {
    val enabled = !uiState.isWatchAccount && uiState.token != null
    ButtonPrimary(
        onClick = { uiState.token?.let(actions::onBuy) },
        modifier = modifier,
        buttonColors = ButtonPrimaryDefaults.filledColors(
            background = ComposeAppTheme.colors.brandDefault,
            content = ComposeAppTheme.colors.buttonPrimaryBrandContent,
        ),
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_swap_24),
            contentDescription = null,
            tint = if (enabled) LocalContentColor.current else ComposeAppTheme.colors.iconDisabled,
        )
        BasicText(
            text = stringResource(
                when (uiState.type) {
                    StackingType.PCASH -> Res.string.buy_pirate
                    StackingType.COSANTA -> Res.string.buy_cosanta
                    StackingType.WDASH -> Res.string.buy_wdash
                }
            ),
            style = LocalTextStyle.current.copy(color = LocalContentColor.current),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 16.sp, stepSize = 1.sp),
            modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false),
        )
    }
}

@Composable
private fun StakingCoinInfoButton(uiState: StackingCoinUIState, actions: StackingCoinActions) {
    ButtonPrimaryCircle(
        icon = Res.drawable.ic_chart_24,
        contentDescription = stringResource(Res.string.staking_coin_info),
        onClick = {
            actions.onCoinInfo(if (uiState.type == StackingType.WDASH) DASH_COIN_UID else uiState.type.coinUid)
        },
    )
}

@Preview(widthDp = 360, heightDp = 360)
@Composable
private fun StakingBalanceBlockPreview() {
    StakingPreviewFrame {
        Column {
            StakingBalanceBlock(previewWdashActive(), onToggleBalanceVisibility = {})
            StakingActionRow(previewWdashActive(), NoOpStackingCoinActions)
        }
    }
}
