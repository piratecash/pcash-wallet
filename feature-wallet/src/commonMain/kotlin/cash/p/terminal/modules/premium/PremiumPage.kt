package cash.p.terminal.modules.premium

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.modules.balance.BalanceAccountsViewModel
import cash.p.terminal.modules.balance.BalanceScreenState
import cash.p.terminal.modules.balance.ui.CardVerificationEventsEffect
import cash.p.terminal.modules.hardwarewallet.HardwareCardLockedView
import cash.p.terminal.modules.hardwarewallet.maskedWalletName
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.NavigationType
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.slideFromRightSafely
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.ui.compose.components.ListErrorView
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.openOrNotifyUnsupported
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SyncError
import cash.p.terminal.resources.premium_title
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.navigation.WalletPages
import io.horizontalsystems.core.common.CommonParcelable
import io.horizontalsystems.core.common.CommonParcelize
import kotlinx.coroutines.launch
import org.koin.compose.getKoin
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

private const val LIQUIDITY_LOCK_URL =
    "https://app.uncx.network/lockers/univ3/chain/56/address/0x8cb829111c90e0101492d5a1aa011f09614129e7"

/** With [input] the page is a gate for a Premium action: it reports [Result] and closes once Premium is on. */
class PremiumPage(val input: CloseOnPremiumInput?) : HSPage(requiresUnlockedWallet = true) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val koin = getKoin()
        val verificationManager = remember(koin) { koin.getOrNull<HardwareCardVerificationManager>() }
        val lockState = verificationManager?.activeAccountLockStateFlow
            ?.collectAsStateWithLifecycle()?.value
            ?: HardwareCardLockState.UNLOCKED

        if (verificationManager != null && lockState != HardwareCardLockState.UNLOCKED) {
            val accountsViewModel = koinViewModel<BalanceAccountsViewModel>()
            val nfcEnabled by accountsViewModel.nfcEnabledFlow.collectAsStateWithLifecycle()
            val isBalanceHidden by accountsViewModel.balanceHiddenFlow.collectAsStateWithLifecycle()
            val accountName = (accountsViewModel.balanceScreenState as? BalanceScreenState.HasAccount)
                ?.accountViewItem?.name.orEmpty()
            CardVerificationEventsEffect(accountsViewModel)
            PremiumLockedContent(
                walletName = maskedWalletName(accountName, isBalanceHidden),
                lockState = lockState,
                nfcEnabled = nfcEnabled,
                isScanning = accountsViewModel.isScanningCard,
                onBack = navigation::navigateUpSafely,
                onScanClick = accountsViewModel::verifyActiveCard,
            )
            return
        }

        PremiumUnlockedContent(navigation)
    }

    @Composable
    private fun PremiumUnlockedContent(navigation: HSNavigation) {
        val hud = rememberHudMessenger()
        val viewModel = rememberPremiumViewModel(navigation)
        val uiState = viewModel.uiState
        PageResumeEffect(onResume = viewModel::refresh, onPause = {})

        LaunchedEffect(uiState.hasPremium) {
            if (uiState.hasPremium && input != null) {
                navigation.setResult(this@PremiumPage, Result())
                navigation.navigateUp()
            }
        }
        val showBackButton = navType == NavigationType.SlideFromRight
        LaunchedEffect(Unit) {
            viewModel.trialMessages.collect {
                val text = getString(it.text)
                if (it.success) hud.showSuccess(text) else hud.showError(text)
            }
        }
        val page = uiState.page
        if (page == null) {
            PremiumLoading(showBackButton, uiState.loadFailed, viewModel::retry, navigation::navigateUpSafely)
            return
        }
        PremiumScreen(
            state = page,
            actions = PremiumPageActions(
                onBuy = rememberBuyAction(navigation, viewModel),
                onOpenReserve = { navigation.slideFromRightSafely(PremiumReservePage()) },
                onOpenConditions = { navigation.slideFromRightSafely(PremiumConditionsPage()) },
                onOpenFunctions = { navigation.slideFromRightSafely(PremiumFunctionsPage()) },
                onOpenLiquidityLock = rememberLiquidityLockAction(navigation),
                onToggleReserve = viewModel::setReserveEnabled,
                onTryFree = viewModel::activateTrial,
            ),
            tryFreeLoading = uiState.activatingTrial,
            onClose = navigation::navigateUpSafely,
            showBackButton = showBackButton,
        )
    }

    @CommonParcelize
    class CloseOnPremiumInput : CommonParcelable

    @CommonParcelize
    class Result : CommonParcelable
}

class PremiumReservePage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = rememberPremiumViewModel(navigation)
        viewModel.uiState.reserve?.let {
            PremiumReserveScreen(
                state = it,
                onBack = navigation::navigateUpSafely,
                onToggleReserve = viewModel::setReserveEnabled,
                onToggleWarn = viewModel::setWarnEnabled,
                onOpenConditions = { navigation.slideFromRightSafely(PremiumConditionsPage()) },
            )
        }
    }
}

class PremiumConditionsPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        rememberPremiumViewModel(navigation).uiState.conditions?.let {
            PremiumConditionsScreen(
                state = it,
                onBack = navigation::navigateUpSafely,
                onOpenLiquidityLock = rememberLiquidityLockAction(navigation),
            )
        }
    }
}

class PremiumFunctionsPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = rememberPremiumViewModel(navigation)
        viewModel.uiState.functions?.let {
            PremiumFunctionsScreen(
                state = it,
                onBack = navigation::navigateUpSafely,
                onBuy = rememberBuyAction(navigation, viewModel),
                onOpenConditions = { navigation.slideFromRightSafely(PremiumConditionsPage()) },
            )
        }
    }
}

/** The whole flow shares one view model, owned by the page that opened it. */
@Composable
private fun rememberPremiumViewModel(navigation: HSNavigation): PremiumViewModel =
    koinViewModel(viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(PremiumPage::class))

@Composable
private fun rememberBuyAction(navigation: HSNavigation, viewModel: PremiumViewModel): (PremiumCoin) -> Unit {
    val walletPages: WalletPages = koinInject()
    val hud = LocalHudMessenger.current
    val scope = rememberCoroutineScope()
    return { coin ->
        scope.launch {
            viewModel.tokenToBuy(coin)?.let { navigation.openOrNotifyUnsupported(walletPages.swap(it), hud) }
        }
    }
}

@Composable
private fun rememberLiquidityLockAction(navigation: HSNavigation): () -> Unit {
    val platformPages: WalletPlatformPages = koinInject()
    return { platformPages.openMarkdownOrWeblink(navigation, LIQUIDITY_LOCK_URL) }
}

@Composable
private fun PremiumLockedContent(
    walletName: String,
    lockState: HardwareCardLockState,
    nfcEnabled: Boolean,
    isScanning: Boolean,
    onBack: () -> Unit,
    onScanClick: () -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.premium_title),
                navigationIcon = { HsBackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        HardwareCardLockedView(
            walletName = walletName,
            lockState = lockState,
            nfcEnabled = nfcEnabled,
            isScanning = isScanning,
            onScanClick = onScanClick,
            modifier = Modifier.padding(padding),
        )
    }
}

@Composable
private fun PremiumLoading(showBackButton: Boolean, failed: Boolean, onRetry: () -> Unit, onClose: () -> Unit) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = { PremiumTopBar(showBackButton, onClose) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
            if (failed) {
                ListErrorView(stringResource(Res.string.SyncError), onRetry)
            } else {
                HSCircularProgressIndicator()
            }
        }
    }
}
