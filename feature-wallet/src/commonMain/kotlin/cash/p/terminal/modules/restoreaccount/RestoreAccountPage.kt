package cash.p.terminal.modules.restoreaccount

import org.jetbrains.compose.resources.getString
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.core.getKoinInstance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import cash.p.terminal.modules.createaccount.PassphraseTermsPage
import cash.p.terminal.modules.declinedtokens.DeclinedTokensSheets
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.restoreaccount.duplicatewallet.DuplicateWalletScreen
import cash.p.terminal.modules.restoreaccount.duplicatewallet.DuplicateWalletViewModel
import cash.p.terminal.modules.restoreaccount.restoreblockchains.ManageWalletsScreen
import cash.p.terminal.modules.restoreaccount.restoremenu.RestoreMenuModule
import cash.p.terminal.modules.restoreaccount.restoremenu.RestoreMenuViewModel
import cash.p.terminal.modules.restoreaccount.restoremnemonic.RestorePhrase
import cash.p.terminal.modules.restoreaccount.restoremnemonicnonstandard.RestorePhraseNonStandard
import cash.p.terminal.modules.restoreaccount.restoreshamir.RestoreShamirPage
import cash.p.terminal.modules.restoreaccount.restoreshamir.ShamirPrefill
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.navigation.slideFromRight
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import io.horizontalsystems.core.Translator.getString
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MnemonicScheme
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.reflect.KClass
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.error_no_active_account

class RestoreAccountPage(val input: ManageAccountsModule.Input?) : HSPage(screenshotEnabled = false) {

    companion object {
        const val ROUTE_DUPLICATE = "duplicate_wallet"
    }

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val restoreMenuViewModel: RestoreMenuViewModel =
            viewModel { RestoreMenuViewModel() }
        val mainViewModel: RestoreViewModel = viewModel { RestoreViewModel() }
        val prefillWords = input?.prefillWords
        val prefillPassphrase = input?.prefillPassphrase
        val prefillMoneroHeight = input?.prefillMoneroHeight
        val prefillMnemonicLanguage = input?.prefillMnemonicLanguage
        val prefillScheme = input?.prefillScheme

        // Initialize prefill data in shared ViewModel once per page: returning from an inner
        // page must not overwrite data a QR scan put there.
        var prefillApplied by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(prefillWords, prefillPassphrase, prefillMoneroHeight, prefillMnemonicLanguage, prefillScheme) {
            if (prefillApplied) return@LaunchedEffect
            mainViewModel.setPrefillData(
                prefillWords,
                prefillPassphrase,
                prefillMoneroHeight,
                prefillMnemonicLanguage,
                prefillScheme
            )
            prefillScheme?.let { restoreMenuViewModel.onRestoreOptionSelected(RestoreMenuModule.optionFor(it)) }
            prefillApplied = true
        }

        // Only the advanced screen can take a passphrase or the Ledger scheme from a QR code
        when {
            !prefillPassphrase.isNullOrEmpty() || prefillScheme == MnemonicScheme.Ledger ->
                RestorePhraseAdvancedContent(navigation, input, restoreMenuViewModel, mainViewModel)

            input?.defaultRoute == ROUTE_DUPLICATE -> DuplicateWalletContent(navigation, input)

            else -> RestorePhrase(
                navigation = navigation,
                advanced = false,
                restoreMenuViewModel = restoreMenuViewModel,
                mainViewModel = mainViewModel,
                openRestoreAdvanced = { navigation.slideFromRight(RestorePhraseAdvancedPage(input)) },
                openSelectCoins = { navigation.openRestoreSelectCoins(input) },
                openNonStandardRestore = { navigation.slideFromRight(RestorePhraseNonStandardPage(input)) },
                onBackClick = navigation::navigateUpSafely,
                onFinish = { navigation.finishRestoreAccount(input) },
                prefillWords = prefillWords,
                prefillPassphrase = prefillPassphrase,
                prefillMoneroHeight = prefillMoneroHeight,
                prefillMnemonicLanguage = prefillMnemonicLanguage,
                prefillScheme = prefillScheme
            )
        }
    }
}

class RestorePhraseAdvancedPage(val input: ManageAccountsModule.Input?) : HSPage(screenshotEnabled = false) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val flowOwner = navigation.viewModelStoreOwnerForPage(RestoreAccountPage::class)
        val restoreMenuViewModel: RestoreMenuViewModel =
            viewModel(viewModelStoreOwner = flowOwner) { RestoreMenuViewModel() }
        val mainViewModel: RestoreViewModel = viewModel(viewModelStoreOwner = flowOwner) { RestoreViewModel() }
        RestorePhraseAdvancedContent(navigation, input, restoreMenuViewModel, mainViewModel)
    }
}

class RestorePhraseNonStandardPage(val input: ManageAccountsModule.Input?) : HSPage(screenshotEnabled = false) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        RestorePhraseNonStandard(
            navigation = navigation,
            mainViewModel = navigation.restoreViewModel(RestoreAccountPage::class),
            openSelectCoinsScreen = { navigation.openRestoreSelectCoins(input) },
            onBackClick = navigation::navigateUpSafely
        )
    }
}

class RestoreSelectCoinsPage(
    val owner: KClass<out HSPage>,
    val popOffOnSuccess: KClass<out HSPage>,
    val popOffInclusive: Boolean,
) : HSPage(screenshotEnabled = false) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val mainViewModel = navigation.restoreViewModel(owner)
        ManageWalletsScreen(
            mainViewModel = mainViewModel,
            openConfigure = { token, initialConfig ->
                navigation.openRestoreTokenConfigure(token, initialConfig, mainViewModel, owner)
            },
            // Also called from composition when the account type is missing.
            onBackClick = { navigation.navigateUpFrom(this) }
        ) { navigation.removeLastUntil(popOffOnSuccess, popOffInclusive) }
    }
}

@Composable
internal fun HSNavigation.restoreViewModel(owner: KClass<out HSPage>): RestoreViewModel =
    viewModel(viewModelStoreOwner = viewModelStoreOwnerForPage(owner)) { RestoreViewModel() }

@Composable
private fun RestorePhraseAdvancedContent(
    navigation: HSNavigation,
    input: ManageAccountsModule.Input?,
    restoreMenuViewModel: RestoreMenuViewModel,
    mainViewModel: RestoreViewModel,
) {
    AdvancedRestoreScreen(
        navigation = navigation,
        restoreMenuViewModel = restoreMenuViewModel,
        mainViewModel = mainViewModel,
        openSelectCoinsScreen = { navigation.openRestoreSelectCoins(input) },
        openNonStandardRestore = { navigation.slideFromRight(RestorePhraseNonStandardPage(input)) },
        onBackClick = navigation::navigateUpSafely,
        onFinish = { navigation.finishRestoreAccount(input) },
        prefillWords = mainViewModel.prefillWords ?: input?.prefillWords,
        prefillPassphrase = mainViewModel.prefillPassphrase ?: input?.prefillPassphrase,
        prefillMoneroHeight = mainViewModel.prefillMoneroHeight ?: input?.prefillMoneroHeight,
        prefillMnemonicLanguage = mainViewModel.prefillMnemonicLanguage
            ?: input?.prefillMnemonicLanguage,
        prefillScheme = mainViewModel.prefillScheme ?: input?.prefillScheme
    )
}

@Composable
private fun DuplicateWalletContent(navigation: HSNavigation, input: ManageAccountsModule.Input?) {
    val accountManager: IAccountManager by lazy { getKoinInstance<IAccountManager>() }
    val accountToCopy = remember { accountManager.account(input?.accountId.orEmpty()) }
    if (accountToCopy == null) {
        val hudMessenger = rememberHudMessenger()
        LaunchedEffect(Unit) {
            hudMessenger.showError(getString(Res.string.error_no_active_account))
            navigation.navigateUp()
        }
        return
    }

    val viewModel: DuplicateWalletViewModel = koinViewModel(
        parameters = { parametersOf(accountToCopy) }
    )
    val passphraseTermsLauncher = navigation.rememberResultLauncher<Boolean> { agreed ->
        if (agreed) viewModel.onPassphraseTermsAgreed()
    }
    DuplicateWalletScreen(
        uiState = viewModel.uiState,
        passphraseTermsAccepted = viewModel.passphraseTermsAgreed,
        onEnterName = viewModel::onEnterName,
        onTogglePassphrase = viewModel::onTogglePassphrase,
        onChangePassphrase = viewModel::onChangePassphrase,
        onChangePassphraseConfirmation = viewModel::onChangePassphraseConfirmation,
        onCreate = viewModel::createAccount,
        onBackClick = navigation::navigateUpSafely,
        onOpenTerms = {
            passphraseTermsLauncher.slideFromRight(
                PassphraseTermsPage(screenshotEnabled = false, isShamir = accountToCopy.type is AccountType.Slip39)
            )
        },
        onFinish = { navigation.finishRestoreAccount(input) }
    )

    DeclinedTokensSheets(viewModel)
}

private fun ManageAccountsModule.Input?.popOffTarget(): KClass<out HSPage> =
    this?.popOffOnSuccess ?: RestoreAccountPage::class

private fun ManageAccountsModule.Input?.popOffTargetInclusive(): Boolean = this?.popOffInclusive ?: false

private fun HSNavigation.openRestoreSelectCoins(input: ManageAccountsModule.Input?) {
    slideFromRight(
        RestoreSelectCoinsPage(RestoreAccountPage::class, input.popOffTarget(), input.popOffTargetInclusive())
    )
}

/** A Shamir share scanned inside this flow finishes where the flow's own restore would. */
internal fun HSNavigation.openShamirRestore(prefill: ShamirPrefill) {
    val input = backStack.filterIsInstance<RestoreAccountPage>().lastOrNull()?.input
    slideFromRight(
        RestoreShamirPage(RestoreShamirPage.Input(input.popOffTarget(), input.popOffTargetInclusive(), prefill))
    )
}

private fun HSNavigation.finishRestoreAccount(input: ManageAccountsModule.Input?) {
    removeLastUntil(input.popOffTarget(), input.popOffTargetInclusive())
}
