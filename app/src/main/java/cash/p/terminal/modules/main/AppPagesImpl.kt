package cash.p.terminal.modules.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.core.managers.FaqManager
import cash.p.terminal.feature.wallet.FaqTopic
import cash.p.terminal.featureStacking.ui.staking.StackingPage
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.feature.wallet.TangemImportPlatformPages
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.feature.wallet.WalletSendPages
import cash.p.terminal.feature.wallet.rememberSecretAction
import cash.p.terminal.modules.backuplocal.BackupLocalPage
import cash.p.terminal.modules.blockchainstatus.BlockchainStatusPage
import cash.p.terminal.modules.balance.token.TokenBalancePage
import cash.p.terminal.modules.managewallets.ManageWalletsPage
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.modules.createaccount.CreateAccountPage
import cash.p.terminal.modules.hardwarewallet.HardwareWalletPage
import cash.p.terminal.modules.hardwarewallet.LedgerOption
import cash.p.terminal.modules.hardwarewallet.TangemCardOption
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.manageaccounts.PendingTangemImportViewModel
import cash.p.terminal.modules.market.MarketPages
import cash.p.terminal.modules.markdown.MarkdownPage
import cash.p.terminal.modules.markdown.openMarkdownOrWeblink
import cash.p.terminal.modules.manageaccount.backupkey.BackupKeyPage
import cash.p.terminal.modules.multiswap.SwapPage
import cash.p.terminal.modules.multiswap.exchanges.MultiSwapExchangesPage
import cash.p.terminal.modules.qrscanner.QRScannerPage
import cash.p.terminal.modules.resettofactorysettings.ResetToFactorySettingsPage
import cash.p.terminal.modules.restoreaccount.RestoreAccountPage
import cash.p.terminal.modules.settings.appearance.AppIconPage
import cash.p.terminal.modules.settings.privacy.PrivacyPage
import cash.p.terminal.navigation.AppPages
import cash.p.terminal.navigation.BackupKeyInput
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.QrScannerInput
import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.tangem.domain.usecase.INfcStatusProvider
import cash.p.terminal.tangem.ui.accesscoderecovery.AccessCodeRecoverySheet
import cash.p.terminal.tangem.ui.importwallet.TangemImportPage
import cash.p.terminal.tangem.ui.importwallet.TangemImportPendingTransferSheet
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.navigation.WalletPages
import com.tangem.common.doOnSuccess
import io.horizontalsystems.core.IPinComponent
import io.horizontalsystems.core.entities.Blockchain
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

class AppPagesImpl(
    private val tangemSdkManager: TangemSdkManager,
    private val nfcStatusProvider: INfcStatusProvider,
) : AppPages, WalletPages, MarketPages, WalletPlatformPages, WalletSendPages {
    override fun coin(coinUid: String): HSPage = CoinPage(CoinFragmentInput(coinUid))
    override fun createAccount(): HSPage = CreateAccountPage(null)
    override fun restoreAccount(): HSPage = RestoreAccountPage(null)
    override fun backupKey(input: BackupKeyInput): HSPage = BackupKeyPage(input)
    override fun qrScanner(input: QrScannerInput): HSPage = QRScannerPage(input)
    override fun swap(tokenOut: Token): HSPage = SwapPage(tokenOut = tokenOut)
    override fun backupLocal(account: Account): HSPage = BackupLocalPage(account)
    override fun tokenBalance(wallet: Wallet): HSPage = TokenBalancePage(wallet)
    override fun manageWallets(): HSPage = ManageWalletsPage()
    override fun markdown(url: String): HSPage = MarkdownPage(MarkdownPage.Input(url, true))
    override fun staking(coinUid: String): HSPage? = StackingType.ofCoin(coinUid)?.let(::StackingPage)

    override fun hardwareWallet(input: ManageAccountsModule.Input?): HSPage = HardwareWalletPage(input)

    @Composable
    override fun HardwareCardConnect(navigation: HSNavigation, accountName: () -> String, onCreate: () -> Unit) =
        TangemCardOption(navigation, accountName, onCreate)

    @Composable
    override fun LedgerConnect(
        navigation: HSNavigation,
        accountName: () -> String,
        onSetupFinish: (Boolean) -> Unit,
    ) = LedgerOption(navigation, accountName, onSetupFinish)

    override fun resetToFactory(account: Account): HSPage =
        ResetToFactorySettingsPage(ResetToFactorySettingsPage.Input(account))

    override val tangemImport: TangemImportPlatformPages = object : TangemImportPlatformPages {
        override fun transferToTangem(account: Account): HSPage? =
            if (nfcStatusProvider.hasNfcHardware()) {
                TangemImportPage(TangemImportPage.Input(accountId = account.id, resumePending = false))
            } else {
                null
            }

        @Composable
        override fun PendingTangemImportHost(navigation: HSNavigation) {
            val pinComponent = koinInject<IPinComponent>()
            val isLocked by pinComponent.isLockedFlow.collectAsStateWithLifecycle()
            if (isLocked) return

            val viewModel = koinViewModel<PendingTangemImportViewModel>()
            val pendingState by viewModel.uiState.collectAsStateWithLifecycle()
            val openAuthorized = navigation.rememberSecretAction<TangemImportPage.Input> { input ->
                navigation.slideFromRight(TangemImportPage(input))
            }

            val state = pendingState ?: return
            key(state.accountId, state.stage) {
                TangemImportPendingTransferSheet(
                    accountName = state.accountName,
                    stage = state.stage,
                    onDismiss = { viewModel.onDismiss(state.accountId, state.stage) },
                    onContinue = {
                        viewModel.onDismiss(state.accountId, state.stage)
                        openAuthorized(TangemImportPage.Input(accountId = state.accountId, resumePending = true))
                    },
                    onCancel = { viewModel.onCancelTransfer(state.accountId) },
                )
            }
        }
    }

    override fun faq(topic: FaqTopic): HSPage = FaqManager.faqPage(topic)
    override fun appIcon(): HSPage = AppIconPage()
    override fun privacy(): HSPage = PrivacyPage()
    override val isBlockchainStatusAvailable = true
    override fun blockchainStatus(blockchain: Blockchain): HSPage = BlockchainStatusPage(blockchain)
    override fun openMarkdownOrWeblink(navigation: HSNavigation, url: String) =
        navigation.openMarkdownOrWeblink(url)

    override val mainPage = MainPage::class
    override fun swapFrom(tokenIn: Token?): HSPage = SwapPage(tokenIn = tokenIn)
    override fun multiSwapExchanges(pendingMultiSwapId: String?): HSPage =
        MultiSwapExchangesPage(pendingMultiSwapId)

    override suspend fun accessCodeRecovery(): HSPage? {
        var page: HSPage? = null
        tangemSdkManager.scanCard(cardId = null, allowRequestAccessCodeFromRepository = false)
            .doOnSuccess { card ->
                page = AccessCodeRecoverySheet(
                    AccessCodeRecoverySheet.Input(card.userSettings.isUserCodeRecoveryAllowed)
                )
            }
        return page
    }

    override suspend fun changeAccessCode() {
        tangemSdkManager.setAccessCode(null)
    }

    override suspend fun forgotAccessCode(cardId: String) {
        tangemSdkManager.restoreAccessCode(cardId)
    }
}
