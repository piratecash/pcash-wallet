package cash.p.terminal.modules.transactionInfo.resendbitcoin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.HSCaution
import cash.p.terminal.modules.fee.BtcFeeRateInput
import cash.p.terminal.modules.send.SendErrorLowFee
import cash.p.terminal.modules.send.bitcoin.advanced.FeeRateCaution
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Apply
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SendEvmSettings_Title
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.bitcoincore.models.FeeRate
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ResendBitcoinFeeRateScreen(
    initialFeeRate: FeeRate?,
    cautionOf: (FeeRate) -> HSCaution?,
    navigation: HSNavigation,
    onApply: (FeeRate) -> Unit,
) {
    var satPerKvByte by rememberSaveable { mutableLongStateOf((initialFeeRate ?: FeeRate.ZERO).satPerKvByte) }
    val feeRate = FeeRate(satPerKvByte)
    val caution = cautionOf(feeRate)

    Column(Modifier.background(color = ComposeAppTheme.colors.backgroundBase)) {
        AppBar(
            title = stringResource(Res.string.SendEvmSettings_Title),
            navigationIcon = { HsBackButton(onClick = navigation::navigateUpSafely) },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            VSpacer(12.dp)
            BtcFeeRateInput(
                feeRate = feeRate,
                caution = caution,
                navigation = navigation,
                onFeeRateChange = { satPerKvByte = it.satPerKvByte },
            )
            caution?.let {
                FeeRateCaution(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    feeRateCaution = it
                )
            }
            VSpacer(32.dp)
        }
        ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = stringResource(Res.string.Button_Apply),
                enabled = caution?.type != HSCaution.Type.Error,
                onClick = { onApply(feeRate) },
            )
        }
    }
}

@Preview
@Composable
private fun ResendBitcoinFeeRateScreenPreview() = FeeRatePreview(caution = null)

@Preview
@Composable
private fun ResendBitcoinFeeRateScreenTooLowPreview() = FeeRatePreview(caution = SendErrorLowFee)

@Composable
private fun FeeRatePreview(caution: HSCaution?) {
    ComposeAppTheme {
        ResendBitcoinFeeRateScreen(
            initialFeeRate = FeeRate(5_100),
            cautionOf = { caution },
            navigation = HSNavigation(NavBackStack()),
            onApply = {},
        )
    }
}
