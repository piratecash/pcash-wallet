package cash.p.terminal.modules.send.bitcoin.advanced

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Reset
import cash.p.terminal.resources.Res
import cash.p.terminal.ui_compose.components.AppModalBottomSheetLayout
import androidx.compose.material.ModalBottomSheetValue
import androidx.compose.material3.Scaffold
import androidx.compose.material.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.HSCaution
import cash.p.terminal.entities.TransactionDataSortMode
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.evmfee.EvmSettingsInput
import cash.p.terminal.modules.fee.HSFeeRaw
import cash.p.terminal.modules.hodler.HSHodlerInput
import cash.p.terminal.modules.send.bitcoin.SendBitcoinViewModel
import cash.p.terminal.modules.send.TransactionInputsSortInfoPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.ButtonSecondaryWithIcon
import cash.p.terminal.ui_compose.components.HsSwitch
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.TextImportantError
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.RowUniversal
import kotlinx.coroutines.launch
import java.math.BigDecimal
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.BtcBlockchainSettings_InputsOutputs
import cash.p.terminal.resources.BtcBlockchainSettings_TransactionInputsOutputsSettingsDescription
import cash.p.terminal.resources.BtcBlockchainSettings_TransactionSettings
import cash.p.terminal.resources.FeeSettings_FeeRate
import cash.p.terminal.resources.FeeSettings_FeeRate_Info
import cash.p.terminal.resources.FeeSettings_FeeRate_RecommendedInfo
import cash.p.terminal.resources.Send_Advanced
import cash.p.terminal.resources.Send_Hodler_Description
import cash.p.terminal.resources.Send_Rbf
import cash.p.terminal.resources.Send_Rbf_Description
import cash.p.terminal.resources.Send_UtxoExpertMode
import cash.p.terminal.resources.Send_Utxo_Description
import cash.p.terminal.resources.ic_arrow_up_right_12
import cash.p.terminal.resources.ic_checkmark_20
import cash.p.terminal.resources.ic_down_arrow_20
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun SendBtcAdvancedSettingsScreen(
    navigation: HSNavigation,
    sendBitcoinViewModel: SendBitcoinViewModel,
    amountInputType: AmountInputType,
) {

    val wallet = sendBitcoinViewModel.wallet
    val sendUiState = sendBitcoinViewModel.uiState
    val feeRateVisible = sendBitcoinViewModel.feeRateChangeable
    val rate = sendBitcoinViewModel.coinRate
    val blockchainType = sendBitcoinViewModel.blockchainType
    val lockTimeIntervals = sendBitcoinViewModel.lockTimeIntervals
    val lockTimeEnabled = sendBitcoinViewModel.isLockTimeEnabled
    val lockTimeInterval = sendUiState.lockTimeInterval
    val feeRate = sendUiState.feeRate
    val feeRateCaution = sendUiState.feeRateCaution

    val viewModel: SendBtcAdvancedSettingsViewModel =
        koinViewModel { parametersOf(blockchainType) }

    val coroutineScope = rememberCoroutineScope()
    val modalBottomSheetState = rememberModalBottomSheetState(ModalBottomSheetValue.Hidden)

    ComposeAppTheme {
        AppModalBottomSheetLayout(
            sheetState = modalBottomSheetState,
            sheetContent = {
                BottomSheetTransactionOrderSelector(
                    items = viewModel.uiState.transactionSortOptions,
                    onSelect = { mode ->
                        viewModel.setTransactionMode(mode)
                    },
                    onCloseClick = {
                        coroutineScope.launch {
                            modalBottomSheetState.hide()
                        }
                    }
                )
            },
        ) {
            Scaffold(
                containerColor = ComposeAppTheme.colors.backgroundBase,
                topBar = {
                    AppBar(
                        title = stringResource(Res.string.Send_Advanced),
                        navigationIcon = {
                            HsBackButton(onClick = { navigation.navigateUpSafely() })
                        },
                        menuItems = listOf(
                            MenuItem(
                                title = TranslatableString.ResString(Res.string.Button_Reset),
                                onClick = {
                                    sendBitcoinViewModel.reset()
                                    viewModel.reset()
                                }
                            )
                        )
                    )
                }
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .padding(paddingValues)
                        .verticalScroll(rememberScrollState())
                ) {

                    VSpacer(12.dp)
                    CellUniversalLawrenceSection(
                        listOf {
                            HSFeeRaw(
                                unit = koinInject<CoinAmountFormatter>().unit(wallet.token),
                                fee = sendUiState.fee,
                                amountInputType = amountInputType,
                                rate = rate,
                                navigation = navigation
                            )
                        }
                    )

                    if (feeRateVisible) {
                        VSpacer(24.dp)
                        EvmSettingsInput(
                            title = stringResource(Res.string.FeeSettings_FeeRate),
                            info = stringResource(Res.string.FeeSettings_FeeRate_Info),
                            value = feeRate?.toBigDecimal() ?: BigDecimal.ZERO,
                            decimals = 0,
                            caution = feeRateCaution,
                            navigation = navigation,
                            onValueChange = {
                                sendBitcoinViewModel.updateFeeRate(it.toInt())
                            },
                            onClickIncrement = {
                                sendBitcoinViewModel.incrementFeeRate()
                            },
                            onClickDecrement = {
                                sendBitcoinViewModel.decrementFeeRate()
                            }
                        )
                        InfoText(
                            text = stringResource(Res.string.FeeSettings_FeeRate_RecommendedInfo),
                        )
                    }

                    VSpacer(24.dp)
                    TransactionDataSortSettings(
                        navigation,
                        viewModel.uiState.transactionSortTitle,
                    ) {
                        coroutineScope.launch {
                            modalBottomSheetState.show()
                        }
                    }

                    if (lockTimeEnabled) {
                        VSpacer(32.dp)
                        CellUniversalLawrenceSection(
                            listOf {
                                HSHodlerInput(
                                    lockTimeIntervals = lockTimeIntervals,
                                    lockTimeInterval = lockTimeInterval,
                                    onSelect = {
                                        sendBitcoinViewModel.onEnterLockTimeInterval(it)
                                    }
                                )
                            }
                        )
                        InfoText(
                            text = stringResource(Res.string.Send_Hodler_Description),
                        )
                    }

                    VSpacer(32.dp)
                    CellUniversalLawrenceSection(
                        listOf {
                            UtxoSwitch(
                                enabled = viewModel.uiState.utxoExpertModeEnabled,
                                onChange = { viewModel.setUtxoExpertMode(it) }
                            )
                        }
                    )
                    InfoText(
                        text = stringResource(Res.string.Send_Utxo_Description),
                    )

                    VSpacer(32.dp)
                    CellUniversalLawrenceSection {
                        RbfSwitch(
                            enabled = viewModel.uiState.rbfEnabled,
                            onChange = { viewModel.setRbfEnabled(it) }
                        )
                    }

                    InfoText(
                        text = stringResource(Res.string.Send_Rbf_Description),
                    )

                    feeRateCaution?.let {
                        FeeRateCaution(
                            modifier = Modifier.padding(
                                start = 16.dp,
                                end = 16.dp,
                                top = 12.dp
                            ),
                            feeRateCaution = it
                        )
                    }

                    VSpacer(32.dp)
                }
            }
        }
    }
}

@Composable
fun UtxoSwitch(enabled: Boolean, onChange: (Boolean) -> Unit) {
    RowUniversal(
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = { onChange.invoke(!enabled) }
        ),
    ) {
        body_leah(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = stringResource(Res.string.Send_UtxoExpertMode),
        )
        Spacer(modifier = Modifier.weight(1f))
        HsSwitch(
            modifier = Modifier.padding(end = 16.dp),
            checked = enabled,
            onCheckedChange = { onChange.invoke(it) }
        )
        Spacer(modifier = Modifier.width(16.dp))
    }
}

@Composable
fun RbfSwitch(enabled: Boolean, onChange: (Boolean) -> Unit) {
    RowUniversal(
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = { onChange.invoke(!enabled) }
        ),
    ) {
        body_leah(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = stringResource(Res.string.Send_Rbf),
        )
        Spacer(modifier = Modifier.weight(1f))
        HsSwitch(
            modifier = Modifier.padding(end = 16.dp),
            checked = enabled,
            onCheckedChange = { onChange.invoke(it) }
        )
        Spacer(modifier = Modifier.width(16.dp))
    }
}

@Composable
private fun BottomSheetTransactionOrderSelector(
    items: List<SendBtcAdvancedSettingsModule.SortModeViewItem>,
    onSelect: (TransactionDataSortMode) -> Unit,
    onCloseClick: () -> Unit
) {
    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.ic_arrow_up_right_12),
        title = stringResource(Res.string.BtcBlockchainSettings_TransactionSettings),
        onCloseClick = onCloseClick,
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary)
    ) {
        Spacer(Modifier.height(12.dp))
        CellUniversalLawrenceSection(items, showFrame = true) { item ->
            RowUniversal(
                onClick = {
                    onSelect.invoke(item.mode)
                    onCloseClick.invoke()
                },
            ) {
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    body_leah(text = stringResource(item.mode.title))
                    subhead2_grey(text = stringResource(item.mode.description))
                }
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    if (item.selected) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_checkmark_20),
                            tint = ComposeAppTheme.colors.brandDefault,
                            contentDescription = null,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(44.dp))
    }
}

@Composable
private fun TransactionDataSortSettings(
    navigation: HSNavigation,
    valueTitle: String,
    onClick: () -> Unit
) {
    HeaderText(
        text = stringResource(Res.string.BtcBlockchainSettings_TransactionSettings),
        onInfoClick = {
            navigation.slideFromBottom(TransactionInputsSortInfoPage())
        })
    CellUniversalLawrenceSection(
        listOf {
            RowUniversal() {
                body_leah(
                    modifier = Modifier
                        .padding(start = 16.dp)
                        .weight(1f),
                    text = stringResource(Res.string.BtcBlockchainSettings_InputsOutputs)
                )
                ButtonSecondaryWithIcon(
                    modifier = Modifier
                        .padding(end = 16.dp)
                        .height(28.dp),
                    title = valueTitle,
                    iconRight = painterResource(Res.drawable.ic_down_arrow_20),
                    onClick = onClick
                )
            }
        }
    )
    InfoText(
        text = stringResource(Res.string.BtcBlockchainSettings_TransactionInputsOutputsSettingsDescription),
    )
}

@Composable
fun FeeRateCaution(modifier: Modifier, feeRateCaution: HSCaution) {
    when (feeRateCaution.type) {
        HSCaution.Type.Error -> {
            TextImportantError(
                modifier = modifier,
                icon = Res.drawable.ic_attention_20,
                title = feeRateCaution.getString(),
                text = feeRateCaution.getDescription() ?: ""
            )
        }

        HSCaution.Type.Warning -> {
            TextImportantWarning(
                modifier = modifier,
                icon = Res.drawable.ic_attention_20,
                title = feeRateCaution.getString(),
                text = feeRateCaution.getDescription() ?: ""
            )
        }
    }
}
