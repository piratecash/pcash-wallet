package cash.p.terminal.modules.basecurrency

import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Change
import cash.p.terminal.resources.SettingsCurrency_DisclaimerText
import cash.p.terminal.resources.SettingsCurrency_DisclaimerTitle
import cash.p.terminal.resources.SettingsCurrency_Other
import cash.p.terminal.resources.SettingsCurrency_Title
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.ic_checkmark_20
import cash.p.terminal.resources.Res
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import cash.p.terminal.ui_compose.components.SheetButtons
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.koin.compose.viewmodel.koinViewModel
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

class BaseCurrencySettingsPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        BaseCurrencyScreen(navigation)
    }

}

@Composable
private fun BaseCurrencyScreen(
    navigation: HSNavigation,
    viewModel: BaseCurrencySettingsViewModel = koinViewModel()
) {
    if (viewModel.closeScreen) {
        navigation.navigateUp()
    }

    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.SettingsCurrency_Title),
                navigationIcon = {
                    HsBackButton(onClick = navigation::navigateUpSafely)
                }
            )
        }
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues)) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
            ) {
                VSpacer(12.dp)
                CellUniversalLawrenceSection(viewModel.popularItems) { item ->
                    CurrencyCell(
                        item.currency.code,
                        item.currency.symbol,
                        currencyFlag(item.currency.code),
                        item.selected
                    ) { viewModel.onSelectBaseCurrency(item.currency) }
                }
                VSpacer(24.dp)
                HeaderText(
                    stringResource(Res.string.SettingsCurrency_Other)
                )
                CellUniversalLawrenceSection(viewModel.otherItems) { item ->
                    CurrencyCell(
                        item.currency.code,
                        item.currency.symbol,
                        currencyFlag(item.currency.code),
                        item.selected
                    ) { viewModel.onSelectBaseCurrency(item.currency) }
                }
                VSpacer(24.dp)
            }
        }
    }

    if (viewModel.showDisclaimer) {
        WarningBottomSheet(
            text = TranslatableString.ResString(
                Res.string.SettingsCurrency_DisclaimerText,
                viewModel.disclaimerCurrencies
            ).getString(),
            onCloseClick = viewModel::closeDisclaimer,
            onOkClick = viewModel::onAcceptDisclaimer
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WarningBottomSheet(
    text: String,
    onCloseClick: () -> Unit,
    onOkClick: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    TransparentModalBottomSheet(
        onDismissRequest = onCloseClick,
        sheetState = sheetState,
    ) {
        BottomSheetHeader(
            iconPainter = painterResource(Res.drawable.ic_attention_24),
            title = stringResource(Res.string.SettingsCurrency_DisclaimerTitle),
            iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
            onCloseClick = {
                scope.launch { sheetState.hide() }.invokeOnCompletion { onCloseClick() }
            }
        ) {
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                text = text
            )

            SheetButtons(
                primaryModifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 20.dp),
                secondaryModifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                primary = {
                    ButtonPrimaryYellow(
                        modifier = it,
                        title = stringResource(Res.string.Button_Change),
                        onClick = {
                            scope.launch { sheetState.hide() }.invokeOnCompletion { onOkClick() }
                        }
                    )
                },
                secondary = {
                    ButtonPrimaryTransparent(
                        modifier = it,
                        title = stringResource(Res.string.Button_Cancel),
                        onClick = {
                            scope.launch { sheetState.hide() }.invokeOnCompletion { onCloseClick() }
                        }
                    )
                },
            )
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun CurrencyCell(
    title: String,
    subtitle: String,
    icon: DrawableResource,
    checked: Boolean,
    onClick: () -> Unit
) {
    RowUniversal(
        onClick = onClick
    ) {
        Image(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .size(32.dp),
            painter = painterResource(icon),
            contentDescription = null
        )
        Column(modifier = Modifier.weight(1f)) {
            body_leah(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            subhead2_grey(
                text = subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .width(52.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    painter = painterResource(Res.drawable.ic_checkmark_20),
                    tint = ComposeAppTheme.colors.brandDefault,
                    contentDescription = null,
                )
            }
        }
    }
}
