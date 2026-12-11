package cash.p.terminal.modules.configuredtoken

import cash.p.terminal.ui_compose.components.LocalUrlOpener
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.BottomSheetHeaderMultiline
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.AppDialogDefaultMaxWidth
import cash.p.terminal.ui_compose.components.ButtonSecondaryCircle
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui.compose.components.coinIconPlate
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import io.horizontalsystems.chartview.rememberAsyncImagePainterWithFallback
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Button_Browser
import cash.p.terminal.resources.ManageCoins_ContractAddress
import cash.p.terminal.resources.ic_globe_20
import cash.p.terminal.resources.ic_info_24
import cash.p.terminal.resources.ic_platform_placeholder_32

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfiguredTokenInfoBottomSheet(
    token: Token,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val viewModel = koinViewModel<ConfiguredTokenInfoViewModel>(
        key = token.tokenQuery.id
    ) {
        parametersOf(token)
    }
    val uiState = viewModel.uiState

    LaunchedEffect(viewModel) { viewModel.load() }

    val guideInfo = uiState.tokenInfoType as? ConfiguredTokenInfoType.Guide
    val coinPainter = uiState.iconSource.painter()

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        windowMaxWidth = if (guideInfo != null) TokenGuideWindowMaxWidth else AppDialogDefaultMaxWidth,
    ) {
        BottomSheetHeaderMultiline(
            iconPainter = if (guideInfo != null) painterResource(Res.drawable.ic_info_24) else coinPainter,
            iconTint = guideInfo?.let { ColorFilter.tint(ComposeAppTheme.colors.iconSecondary) },
            iconPlate = guideInfo == null,
            title = guideInfo?.guide?.title?.getString() ?: uiState.title,
            subtitle = if (guideInfo != null) "${uiState.subtitle} · ${uiState.title}" else uiState.subtitle,
            onCloseClick = {
                scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
            }
        ) {
            when (val info = uiState.tokenInfoType) {
                is ConfiguredTokenInfoType.Guide -> TokenGuideContent(
                    guide = info.guide,
                    details = info.details,
                    coinName = uiState.subtitle,
                    coinPainter = coinPainter,
                )

                is ConfiguredTokenInfoType.Contract -> {
                    ContractInfo(info)
                    VSpacer(32.dp)
                }

                null -> VSpacer(32.dp)
            }
        }
    }
}

@Composable
private fun ContractInfo(tokenInfoType: ConfiguredTokenInfoType.Contract) {
    val urlOpener = LocalUrlOpener.current

    InfoText(text = stringResource(Res.string.ManageCoins_ContractAddress))
    CellUniversalLawrenceSection(showFrame = true) {
        RowUniversal(
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            Image(
                modifier = Modifier.size(32.dp).coinIconPlate(),
                painter = rememberAsyncImagePainterWithFallback(
                    model = tokenInfoType.platformImageUrl,
                    error = painterResource(Res.drawable.ic_platform_placeholder_32)
                ),
                contentDescription = "platform"
            )
            HSpacer(16.dp)
            subhead2_leah(
                modifier = Modifier.weight(1f),
                text = tokenInfoType.reference,
            )

            tokenInfoType.explorerUrl?.let {
                HSpacer(16.dp)
                ButtonSecondaryCircle(
                    icon = Res.drawable.ic_globe_20,
                    contentDescription = stringResource(Res.string.Button_Browser),
                    onClick = { urlOpener.open(it) }
                )
            }
        }
    }

    VSpacer(24.dp)
}
