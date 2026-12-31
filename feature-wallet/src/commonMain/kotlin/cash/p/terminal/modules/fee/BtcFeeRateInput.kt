package cash.p.terminal.modules.fee

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.providers.FEE_RATE_DECIMALS
import cash.p.terminal.core.providers.toFeeRate
import cash.p.terminal.core.providers.toSatPerVByte
import cash.p.terminal.modules.evmfee.EvmSettingsInput
import cash.p.terminal.modules.send.SendErrorLowFee
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.FeeSettings_FeeRate
import cash.p.terminal.resources.FeeSettings_FeeRate_Info
import cash.p.terminal.resources.FeeSettings_FeeRate_RecommendedInfo
import cash.p.terminal.resources.Res
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.bitcoincore.models.FeeRate
import org.jetbrains.compose.resources.stringResource

@Composable
fun BtcFeeRateInput(
    feeRate: FeeRate?,
    caution: HSCaution?,
    navigation: HSNavigation,
    onFeeRateChange: (FeeRate) -> Unit,
) {
    val rate = feeRate ?: FeeRate.ZERO
    EvmSettingsInput(
        title = stringResource(Res.string.FeeSettings_FeeRate),
        info = stringResource(Res.string.FeeSettings_FeeRate_Info),
        value = rate.toSatPerVByte(),
        decimals = FEE_RATE_DECIMALS,
        caution = caution,
        navigation = navigation,
        onValueChange = { onFeeRateChange(it.toFeeRate()) },
        onClickIncrement = { onFeeRateChange(rate.stepUp()) },
        onClickDecrement = { onFeeRateChange(rate.stepDown()) },
    )
    InfoText(
        text = stringResource(Res.string.FeeSettings_FeeRate_RecommendedInfo),
    )
}

private val WHOLE_STEP = FeeRate.perVByte(1)
private const val FRACTION_STEP_SAT_PER_KVB = 100L

/** Steps are whole above 1 sat/vB and 0.1 below, and never jump over 1 itself. */
internal fun FeeRate.stepUp(): FeeRate =
    if (this < WHOLE_STEP) minOf(FeeRate(satPerKvByte + FRACTION_STEP_SAT_PER_KVB), WHOLE_STEP) else this + WHOLE_STEP

internal fun FeeRate.stepDown(): FeeRate = when {
    this > WHOLE_STEP -> maxOf(FeeRate(satPerKvByte - WHOLE_STEP.satPerKvByte), WHOLE_STEP)
    else -> maxOf(FeeRate(satPerKvByte - FRACTION_STEP_SAT_PER_KVB), FeeRate.ZERO)
}

@Preview
@Composable
private fun BtcFeeRateInputPreview() {
    val navigation = HSNavigation(NavBackStack())
    ComposeAppTheme {
        Column {
            BtcFeeRateInput(FeeRate(837), caution = null, navigation = navigation, onFeeRateChange = {})
            BtcFeeRateInput(FeeRate(50), caution = SendErrorLowFee, navigation = navigation, onFeeRateChange = {})
        }
    }
}
