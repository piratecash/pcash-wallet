package cash.p.terminal.modules.restoreaccount.restoreblockchains

import org.jetbrains.compose.resources.getString
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cash.p.terminal.core.restoreSettingTypes
import cash.p.terminal.modules.enablecoin.blockchaintokens.BlockchainTokensViewModel
import cash.p.terminal.modules.enablecoin.restoresettings.RestoreSettingsViewModel
import cash.p.terminal.modules.enablecoin.restoresettings.TokenConfig
import cash.p.terminal.modules.restoreaccount.RestoreViewModel
import cash.p.terminal.modules.restoreaccount.TokenConfigResult
import cash.p.terminal.resources.Button_Restore
import cash.p.terminal.resources.Res
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui.extensions.BottomSheetSelectorMultiple
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellMultilineClear
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.HsSwitch
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui.compose.components.coinIconPlate
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.entities.Blockchain
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import cash.p.terminal.resources.Hud_Text_Restored
import cash.p.terminal.resources.Restore_Title
import cash.p.terminal.resources.ic_edit_20
import cash.p.terminal.resources.icon_add_to_wallet_2_24

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageWalletsScreen(
    mainViewModel: RestoreViewModel,
    openConfigure: (Token, TokenConfig?) -> Unit,
    onBackClick: () -> Unit,
    onFinish: () -> Unit
) {
    val hudMessenger = rememberHudMessenger()
    val accountType = mainViewModel.accountType ?: run {
        hudMessenger.showError("Error: accountType is NULL")
        onBackClick.invoke()
        return
    }

    val manualBackup = mainViewModel.manualBackup
    val fileBackup = mainViewModel.fileBackup

    val factory = RestoreBlockchainsModule.Factory(
        mainViewModel.accountName,
        accountType,
        manualBackup,
        fileBackup
    )
    val viewModel: RestoreBlockchainsViewModel = viewModel(factory = factory)
    val restoreSettingsViewModel: RestoreSettingsViewModel = viewModel(factory = factory)
    val blockchainTokensViewModel: BlockchainTokensViewModel = viewModel(factory = factory)

    val currentOpenConfigure by rememberUpdatedState(openConfigure)
    val currentOnFinish by rememberUpdatedState(onFinish)

    val coinItems = viewModel.viewItems
    val doneButtonEnabled = viewModel.restoreEnabled
    val restored = viewModel.restored

    val tokenConfigResult by mainViewModel.tokenConfigResult.collectAsStateWithLifecycle()
    LaunchedEffect(tokenConfigResult?.id) {
        val result = tokenConfigResult ?: return@LaunchedEffect
        when (result) {
            is TokenConfigResult.Entered -> restoreSettingsViewModel.onEnter(result.config)
            is TokenConfigResult.Cancelled -> restoreSettingsViewModel.onCancelEnterBirthdayHeight()
        }
        mainViewModel.clearTokenConfigResult(result.id)
    }

    val openTokenConfigure = restoreSettingsViewModel.openTokenConfigure
    LaunchedEffect(openTokenConfigure) {
        val token = openTokenConfigure ?: return@LaunchedEffect
        val initialConfig = restoreSettingsViewModel.consumeInitialConfig()
        restoreSettingsViewModel.tokenConfigureOpened()
        currentOpenConfigure(token, initialConfig)
    }

    LaunchedEffect(restored) {
        if (restored) {
            hudMessenger.showSuccess(getString(Res.string.Hud_Text_Restored), Res.drawable.icon_add_to_wallet_2_24)
            delay(300)
            currentOnFinish()
        }
    }

    val coroutineScope = rememberCoroutineScope()
    val bottomSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showBottomSheet by remember {
        mutableStateOf(false)
    }
    LaunchedEffect(blockchainTokensViewModel.showBottomSheetDialog) {
        if (blockchainTokensViewModel.showBottomSheetDialog) {
            showBottomSheet = true
            blockchainTokensViewModel.bottomSheetDialogShown()
        }
    }

    if (showBottomSheet) {
        TransparentModalBottomSheet(
            sheetState = bottomSheetState,
            onDismissRequest = { showBottomSheet = false },
            closeOnClickOutside = false,
        ) {
            blockchainTokensViewModel.config?.let { config ->
                BottomSheetSelectorMultiple(
                    config = config,
                    onItemsSelected = { indexes ->
                        val selectedTokens = blockchainTokensViewModel.currentRequest?.let { request ->
                            indexes.mapNotNull { request.tokens.getOrNull(it) }
                        }.orEmpty()

                        blockchainTokensViewModel.onSelect(indexes)
                        selectedTokens.firstOrNull { it.restoreSettingTypes.isNotEmpty() }
                            ?.let(viewModel::showApproveSettings)
                    },
                    onCloseClick = {
                        blockchainTokensViewModel.onCancelSelect()
                        coroutineScope.launch { bottomSheetState.hide() }.invokeOnCompletion {
                            if (!bottomSheetState.isVisible) {
                                showBottomSheet = false
                            }
                        }
                    },
                )
            }
        }
    }
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.Restore_Title),
                navigationIcon = {
                    HsBackButton(onClick = onBackClick)
                },
                menuItems = listOf(
                    MenuItem(
                        title = TranslatableString.ResString(Res.string.Button_Restore),
                        onClick = { viewModel.onRestore() },
                        enabled = doneButtonEnabled
                    )
                ),
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(
                    thickness = 1.dp,
                    color = ComposeAppTheme.colors.borderDivider,
                )
            }
            coinItems?.let {
                items(it) { viewItem ->
                    CellMultilineClear(
                        borderBottom = true,
                        onClick = { onItemClick(viewItem, viewModel) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp)
                        ) {
                            Image(
                                painter = viewItem.imageSource.painter(),
                                contentDescription = null,
                                modifier = Modifier
                                    .padding(end = 16.dp)
                                    .size(32.dp)
                                    .coinIconPlate()
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                body_leah(
                                    text = viewItem.title,
                                    maxLines = 1,
                                )
                                subhead2_grey(
                                    text = viewItem.subtitle,
                                    maxLines = 1,
                                    modifier = Modifier.padding(top = 1.dp)
                                )
                            }
                            HSpacer(12.dp)
                            if (viewItem.hasSettings) {
                                HsIconButton(
                                    onClick = { viewModel.onClickSettings(viewItem.item) }
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_edit_20),
                                        contentDescription = null,
                                        tint = ComposeAppTheme.colors.iconSecondary
                                    )
                                }
                            }
                            HsSwitch(
                                checked = viewItem.enabled,
                                onCheckedChange = { onItemClick(viewItem, viewModel) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun onItemClick(
    viewItem: CoinViewItem<Blockchain>,
    viewModel: RestoreBlockchainsViewModel
) {
    if (viewItem.enabled) {
        viewModel.disable(viewItem.item)
    } else {
        viewModel.enable(viewItem.item)
    }
}
