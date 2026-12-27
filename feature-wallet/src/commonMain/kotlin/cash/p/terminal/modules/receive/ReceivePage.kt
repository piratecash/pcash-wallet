package cash.p.terminal.modules.receive

import org.jetbrains.compose.resources.StringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.beam.BeamNetwork
import cash.p.terminal.ledger.ui.LedgerVerifyAddressButton
import cash.p.terminal.core.titleResId
import cash.p.terminal.resources.Balance_Receive_UsedAddresses
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.modules.amount.rememberAmountUnit
import cash.p.terminal.modules.receive.ui.ReceiveAddressScreen
import cash.p.terminal.modules.receive.ui.UsedAddressesParams
import cash.p.terminal.modules.receive.viewmodels.ReceiveAddressViewModel
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.ui_compose.components.AppSelectorDialog
import cash.p.terminal.ui_compose.components.AppSelectorItem
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.body_grey
import cash.p.terminal.ui_compose.components.body_disabled
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import kotlin.reflect.KClass
import cash.p.terminal.resources.Deposit_Title
import cash.p.terminal.resources.beam_address_type_sbbs
import cash.p.terminal.resources.beam_send_receiver_type
import cash.p.terminal.resources.ic_down_arrow_20

class ReceivePage(val input: Input) : HSPage(requiresUnlockedWallet = true) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val wallet = input.wallet
        val token = wallet.token
        when (token.blockchainType) {
            BlockchainType.Stellar -> {
                if (token.type is TokenType.Asset) {
                    ReceiveStellarAssetScreen(navigation, wallet, input.receiveEntryPoint)
                } else if (token.type == TokenType.Native) {
                    ReceiveScreen(
                        navigation,
                        wallet,
                        input.receiveEntryPoint
                    )
                }
            }
//        BlockchainType.ArbitrumOne -> TODO()
//        BlockchainType.Avalanche -> TODO()
//        BlockchainType.Base -> TODO()
//        BlockchainType.BinanceSmartChain -> TODO()
//        BlockchainType.Bitcoin -> TODO()
//        BlockchainType.BitcoinCash -> TODO()
//        BlockchainType.Dash -> TODO()
//        BlockchainType.ECash -> TODO()
//        BlockchainType.Ethereum -> TODO()
//        BlockchainType.Fantom -> TODO()
//        BlockchainType.Gnosis -> TODO()
//        BlockchainType.Litecoin -> TODO()
//        BlockchainType.Optimism -> TODO()
//        BlockchainType.Polygon -> TODO()
//        BlockchainType.Solana -> TODO()
//        BlockchainType.Ton -> TODO()
//        BlockchainType.Tron -> TODO()
//        is BlockchainType.Unsupported -> TODO()
//        BlockchainType.Zcash -> TODO()
//        BlockchainType.ZkSync -> TODO()
            BlockchainType.Monero -> {
                ReceiveMoneroScreen(navigation, wallet, input.receiveEntryPoint)
            }

            else -> {
                ReceiveScreen(
                    navigation,
                    wallet,
                    input.receiveEntryPoint
                )
            }
        }
    }

    data class Input(val wallet: Wallet, val receiveEntryPoint: KClass<out HSPage>? = null)

}

@Composable
fun ReceiveScreen(navigation: HSNavigation, wallet: Wallet, receiveEntryPoint: KClass<out HSPage>?) {
    val viewModelKey = if (wallet.token.blockchainType == BlockchainType.Beam) {
        "beam-receive:${wallet.account.id}:${wallet.token.blockchainType.uid}:${BeamNetwork.Mainnet.name}"
    } else {
        null
    }
    val addressViewModel = koinViewModel<ReceiveAddressViewModel>(key = viewModelKey) { parametersOf(wallet) }

    val uiState = addressViewModel.uiState
    val beamTypeSelector: @Composable () -> Unit = {
        uiState.beamReceiveType?.let { type ->
            BeamReceiveTypeSelector(type, addressViewModel::onBeamReceiveTypeSelect)
        }
    }
    ReceiveAddressScreen(
        title = stringResource(Res.string.Deposit_Title, wallet.coin.code),
        uiState = uiState,
        amountUnit = rememberAmountUnit(wallet.token),
        setAmount = { amount -> addressViewModel.setAmount(amount) },
        onErrorClick = { addressViewModel.onErrorClick() },
        allowSetAmount = wallet.token.blockchainType != BlockchainType.Beam,
        statusContent = beamTypeSelector,
        bottomContent = { LedgerVerifyAddressButton(wallet, uiState.address) },
        topContent = {
            ReceiveTopContent(uiState, beamTypeSelector) {
                navigation.slideFromRight(
                    BtcUsedAddressesPage(
                        UsedAddressesParams(wallet.coin.name, uiState.usedAddresses, uiState.usedChangeAddresses)
                    )
                )
            }
        },
        onBackPress = navigation::navigateUpSafely,
        closeModule = { navigation.closeReceiveModule(receiveEntryPoint) }
    )
}

internal fun HSNavigation.closeReceiveModule(receiveEntryPoint: KClass<out HSPage>?) {
    if (receiveEntryPoint == null) {
        navigateUpSafely()
    } else {
        removeLastUntil(receiveEntryPoint, true)
    }
}

@Composable
private fun ReceiveTopContent(
    uiState: ReceiveModule.UiState,
    beamTypeSelector: @Composable () -> Unit,
    onUsedAddressesClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (uiState.beamReceiveType != null) {
            beamTypeSelector()
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 1.dp,
                color = ComposeAppTheme.colors.borderDivider,
            )
        }
        if (uiState.isAddressHistorySupported) {
            val hasHistory = uiState.usedAddresses.isNotEmpty() || uiState.usedChangeAddresses.isNotEmpty()
            UsedAddressesRow(
                enabled = hasHistory,
                onClick = if (hasHistory) onUsedAddressesClick else null,
            )
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 1.dp,
                color = ComposeAppTheme.colors.borderDivider,
            )
        }
    }
}

@Composable
private fun BeamReceiveTypeSelector(
    selected: ReceiveModule.BeamReceiveType,
    onSelect: (ReceiveModule.BeamReceiveType) -> Unit,
) {
    var showSelector by remember { mutableStateOf(false) }
    // The right-hand half of the Appearance screen's MenuItemWithDialog: no filled background,
    // subhead1 instead of the caption ButtonSecondary draws, the same 20.dp chevron. Not reused
    // from there because that component lays out a left-hand title with weight(1f), and this
    // control has none. leah rather than the reference's grey: standing alone the row is the
    // control itself, not a value read next to a label. Centred, because the receive screen is
    // a centred column around the QR rather than a left-aligned settings list.
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        onClick = { showSelector = true },
    ) {
        Spacer(modifier = Modifier.weight(1f))
        subhead1_leah(
            text = stringResource(selected.titleResId()),
            maxLines = 1,
        )
        Image(
            modifier = Modifier
                .padding(start = 8.dp)
                .size(20.dp),
            painter = painterResource(Res.drawable.ic_down_arrow_20),
            contentDescription = null,
        )
        Spacer(modifier = Modifier.weight(1f))
    }
    if (showSelector) {
        AppSelectorDialog(
            title = stringResource(Res.string.beam_send_receiver_type),
            items = ReceiveModule.BeamReceiveType.entries.map {
                AppSelectorItem(stringResource(it.titleResId()), it == selected, it)
            },
            onDismiss = { showSelector = false },
            onSelect = onSelect,
        )
    }
}

private fun ReceiveModule.BeamReceiveType.titleResId(): StringResource = when (this) {
    ReceiveModule.BeamReceiveType.Sbbs -> Res.string.beam_address_type_sbbs
    else -> addressType.titleResId()
}

@Composable
fun UsedAddressesRow(
    enabled: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    RowUniversal(
        modifier = modifier
            .padding(horizontal = 16.dp),
        onClick = onClick
    ) {
        if (enabled) {
            body_grey(
                modifier = Modifier
                    .weight(1f),
                text = stringResource(Res.string.Balance_Receive_UsedAddresses),
            )
        } else {
            body_disabled(
                modifier = Modifier
                    .weight(1f),
                text = stringResource(Res.string.Balance_Receive_UsedAddresses),
            )
        }

        Icon(
            painter = painterResource(Res.drawable.ic_arrow_right),
            contentDescription = null,
            tint = if (enabled) ComposeAppTheme.colors.iconSecondary else ComposeAppTheme.colors.iconDisabled,
        )
    }
}
