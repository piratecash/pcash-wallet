package cash.p.terminal.core.usecase

import cash.p.terminal.core.IAccountFactory
import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.modules.hardwarewallet.HardwareWalletPage
import cash.p.terminal.modules.main.MainPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.tangem.domain.usecase.ITangemImportNavigationFactory

class TangemImportNavigationFactoryImpl(
    private val accountFactory: IAccountFactory,
    private val localStorage: ILocalStorage,
) : ITangemImportNavigationFactory {

    override fun hardwareWalletPage(): HSPage = HardwareWalletPage(input = null)

    override fun nextHardwareAccountName(): String = accountFactory.getNextHardwareAccountName()

    override fun navigateToBalanceAfterImport(navigation: HSNavigation) {
        localStorage.selectBalanceTabOnNextLaunch = true
        navigation.removeLastUntil(MainPage::class, inclusive = false)
    }
}
