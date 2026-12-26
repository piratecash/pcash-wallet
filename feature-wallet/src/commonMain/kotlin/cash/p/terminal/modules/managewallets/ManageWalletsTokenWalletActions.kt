package cash.p.terminal.modules.managewallets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import cash.p.terminal.core.AccountTokenSupport
import cash.p.terminal.core.isDefault
import cash.p.terminal.core.isSupported
import cash.p.terminal.modules.balance.supportsCoinManager
import cash.p.terminal.modules.coin.TokenWalletActions
import cash.p.terminal.modules.enablecoin.restoresettings.RestoreSettingsViewModel
import cash.p.terminal.modules.enablecoin.restoresettings.openRestoreSettingsDialog
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager

class ManageWalletsTokenWalletActions(
    private val accountTokenSupport: AccountTokenSupport,
    private val accountManager: IAccountManager,
    private val hardwareCardVerificationManager: HardwareCardVerificationManager,
) : TokenWalletActions {
    // Bound to the screen's ViewModelStoreOwner by Dialogs(), which the screen composes before any enable/disable click.
    private var manageWalletsViewModel: ManageWalletsViewModel? = null

    override fun supports(token: Token, accountType: AccountType): Boolean =
        accountTokenSupport.supports(token, accountType)

    override fun addable(tokens: List<Token>): Token? {
        val account = unlockedAccount() ?: return null
        val supported = tokens.filter { it.isSupported && accountTokenSupport.supportsAccount(it, account) }
        return supported.firstOrNull(Token::isDefault) ?: supported.firstOrNull()
    }

    override fun canChangeWallets(): Boolean = unlockedAccount()?.type?.supportsCoinManager == true

    override fun needsScan(token: Token): Boolean = manageWalletsViewModel?.canEnableWithoutScan(token) != true

    override fun enable(token: Token) {
        manageWalletsViewModel?.enable(token)
    }

    override fun disable(token: Token) {
        manageWalletsViewModel?.disable(token)
    }

    private fun unlockedAccount() =
        accountManager.activeAccount?.takeUnless(hardwareCardVerificationManager::isAccountLocked)

    @Composable
    override fun Dialogs(navigation: HSNavigation) {
        val factory = remember { ManageWalletsModule.Factory() }
        val restoreSettingsViewModel = viewModel<RestoreSettingsViewModel>(factory = factory)
        val manageWallets = viewModel<ManageWalletsViewModel>(factory = factory)
        manageWalletsViewModel = manageWallets

        // A key may have been added on the coin manager page opened from here.
        PageResumeEffect(onResume = manageWallets::refreshPublicKeys, onPause = {})

        navigation.openRestoreSettingsDialog(
            token = restoreSettingsViewModel.openTokenConfigure,
            restoreSettingsViewModel = restoreSettingsViewModel
        )
    }
}
