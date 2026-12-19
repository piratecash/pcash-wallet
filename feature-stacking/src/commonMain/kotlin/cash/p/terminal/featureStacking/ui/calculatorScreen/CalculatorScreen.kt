package cash.p.terminal.featureStacking.ui.calculatorScreen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.PeriodType
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.day_period
import cash.p.terminal.resources.done
import cash.p.terminal.resources.enter_coin_amount
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.month_period
import cash.p.terminal.resources.period
import cash.p.terminal.resources.pos_calculator
import cash.p.terminal.resources.pos_calculator_cosanta_description
import cash.p.terminal.resources.pos_calculator_pirate_description
import cash.p.terminal.resources.staking_calculator_error
import cash.p.terminal.resources.staking_calculator_invalid
import cash.p.terminal.resources.staking_calculator_wdash_description
import cash.p.terminal.resources.staking_rewards_calculator
import cash.p.terminal.resources.week_period
import cash.p.terminal.resources.year_period
import cash.p.terminal.ui_compose.components.BottomSheetSurface
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.InputField
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import java.math.BigDecimal
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val MinCalculatorRowHeight = 40.dp

@Composable
internal fun CalculatorScreen(
    uiState: CalculatorUIState,
    onValueChanged: (String) -> Unit,
    onDoneClicked: () -> Unit
) {
    val wdash = uiState.stackingType == StackingType.WDASH
    Column(
        modifier = Modifier
            .imePadding()
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 14.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(if (wdash) Res.string.staking_rewards_calculator else Res.string.pos_calculator),
                style = ComposeAppTheme.typography.headline2,
                color = ComposeAppTheme.colors.textPrimary,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            HsIconButton(onClick = onDoneClicked, modifier = Modifier.size(44.dp)) {
                Icon(
                    painter = painterResource(Res.drawable.ic_close_24),
                    contentDescription = stringResource(Res.string.Button_Close),
                    tint = ComposeAppTheme.colors.iconSecondary
                )
            }
        }
        Text(
            text = stringResource(uiState.stackingType.descriptionRes()),
            style = ComposeAppTheme.typography.body,
            color = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 15.dp)
        )
        InputField(
            value = uiState.amount,
            onValueChange = onValueChanged,
            placeholderText = stringResource(Res.string.enter_coin_amount),
            keyboardType = KeyboardType.Decimal,
            modifier = Modifier.padding(vertical = 6.dp)
        )
        CalculatorOutcome(uiState)
        ButtonPrimaryYellow(
            title = stringResource(Res.string.done),
            onClick = onDoneClicked,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp, bottom = 32.dp)
        )
    }
}

@Suppress("MultipleEmitters")
@Composable
private fun CalculatorOutcome(uiState: CalculatorUIState) {
    val message = when {
        uiState.input == CalculatorInput.Invalid -> Res.string.staking_calculator_invalid
        uiState.error -> Res.string.staking_calculator_error
        else -> null
    }
    if (message != null) {
        Text(
            text = stringResource(message),
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textSecondary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
        return
    }
    if (uiState.calculateResult.isNotEmpty()) {
        CalculatorTable(uiState = uiState, modifier = Modifier.padding(top = 12.dp))
    }
    if (uiState.coinExchange.isNotEmpty()) {
        Text(
            text = uiState.coinExchange,
            style = ComposeAppTheme.typography.body,
            color = ComposeAppTheme.colors.textPrimary,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)
        )
    }
}

private fun StackingType.descriptionRes() = when (this) {
    StackingType.PCASH -> Res.string.pos_calculator_pirate_description
    StackingType.COSANTA -> Res.string.pos_calculator_cosanta_description
    StackingType.WDASH -> Res.string.staking_calculator_wdash_description
}

@Composable
internal fun CalculatorTable(uiState: CalculatorUIState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.border(
            width = 1.dp,
            color = ComposeAppTheme.colors.borderDefault,
            shape = RoundedCornerShape(12.dp)
        )
    ) {
        CalculatorItemHeader(
            period = stringResource(Res.string.period),
            coin = uiState.stackingType.ticker,
            coinSecondary = uiState.coinSecondary
        )
        uiState.calculateResult.forEach { calculatorItem ->

            val period = when (calculatorItem.period) {
                PeriodType.DAY -> stringResource(Res.string.day_period)
                PeriodType.WEEK -> stringResource(Res.string.week_period)
                PeriodType.MONTH -> stringResource(Res.string.month_period)
                PeriodType.YEAR -> stringResource(Res.string.year_period)
                PeriodType.UNKNOWN -> return@forEach
            }
            HorizontalDivider(
                color = ComposeAppTheme.colors.borderDivider,
                thickness = 1.dp
            )
            CalculatorItemRow(
                period = period,
                coin = calculatorItem.amount,
                coinSecondary = calculatorItem.amountSecondary
            )
        }
    }
}

@Composable
internal fun CalculatorItemHeader(period: String, coin: String, coinSecondary: String) {
    Row(
        modifier = Modifier
            .height(MinCalculatorRowHeight),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = period,
            style = ComposeAppTheme.typography.subhead1,
            color = ComposeAppTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        Spacer(
            modifier = Modifier
                .background(ComposeAppTheme.colors.borderDivider)
                .height(MinCalculatorRowHeight)
                .width(1.dp)
        )
        Text(
            text = coin,
            style = ComposeAppTheme.typography.subhead1,
            color = ComposeAppTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        Spacer(
            modifier = Modifier
                .background(ComposeAppTheme.colors.borderDivider)
                .height(MinCalculatorRowHeight)
                .width(1.dp)
        )
        Text(
            text = coinSecondary,
            style = ComposeAppTheme.typography.subhead1,
            color = ComposeAppTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
    }
}


@Composable
internal fun CalculatorItemRow(
    period: String,
    coin: String,
    coinSecondary: String
) {
    Row(
        modifier = Modifier
            .height(MinCalculatorRowHeight),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = period,
            style = ComposeAppTheme.typography.captionSB.copy(
                fontWeight = FontWeight.Medium,
            ),
            color = ComposeAppTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        Spacer(
            modifier = Modifier
                .background(ComposeAppTheme.colors.borderDivider)
                .height(MinCalculatorRowHeight)
                .width(1.dp)
        )
        Text(
            text = coin,
            style = ComposeAppTheme.typography.caption,
            color = ComposeAppTheme.colors.statusSuccess,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        Spacer(
            modifier = Modifier
                .background(ComposeAppTheme.colors.borderDivider)
                .height(MinCalculatorRowHeight)
                .width(1.dp)
        )
        Text(
            text = coinSecondary,
            style = ComposeAppTheme.typography.caption,
            color = ComposeAppTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
    }
}

private val previewCalculation = listOf(
    CalculatorItem(PeriodType.DAY, "+0,0095457", "+$0,272"),
    CalculatorItem(PeriodType.WEEK, "+0,06682691", "+$1,9"),
    CalculatorItem(PeriodType.MONTH, "+0,29605331", "+$8,44"),
    CalculatorItem(PeriodType.YEAR, "+3,50172113", "+$99,8"),
)

@Composable
private fun CalculatorPreviewFrame(uiState: CalculatorUIState, dark: Boolean = true) {
    ComposeAppTheme(darkTheme = dark) {
        BottomSheetSurface {
            CalculatorScreen(uiState = uiState, onValueChanged = {}, onDoneClicked = {})
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun CalculatorWdashPreview() = CalculatorPreviewFrame(
    uiState = CalculatorUIState(
        amount = "350.17246353",
        stackingType = StackingType.WDASH,
        input = CalculatorInput.Valid(BigDecimal("350.17246353")),
        coinSecondary = "USD",
        coinExchange = "350,17246353 wDASH ≈ $9 979,78",
        calculateResult = previewCalculation,
    ),
)

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun CalculatorPirateLightPreview() = CalculatorPreviewFrame(
    dark = false,
    uiState = CalculatorUIState(
        amount = "10000",
        input = CalculatorInput.Valid(BigDecimal(10_000)),
        coinSecondary = "USD",
        coinExchange = "10 000 PIRATE ≈ $221,6",
        calculateResult = previewCalculation,
    ),
)

@Preview(widthDp = 360, heightDp = 480)
@Composable
private fun CalculatorInvalidPreview() = CalculatorPreviewFrame(
    uiState = CalculatorUIState(amount = "0", stackingType = StackingType.COSANTA, input = CalculatorInput.Invalid),
)

@Preview(widthDp = 360, heightDp = 480)
@Composable
private fun CalculatorErrorPreview() = CalculatorPreviewFrame(
    uiState = CalculatorUIState(
        amount = "100",
        stackingType = StackingType.WDASH,
        input = CalculatorInput.Valid(BigDecimal(100)),
        error = true,
    ),
)
