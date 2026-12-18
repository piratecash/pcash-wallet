package cash.p.terminal.modules.restoreaccount

import androidx.compose.runtime.Composable
import cash.p.terminal.modules.restoreaccount.restoremenu.RestoreMenuModule.RestoreOption
import cash.p.terminal.modules.restoreaccount.restoremenu.RestoreMenuViewModel
import cash.p.terminal.modules.restoreaccount.restoremnemonic.RestorePhrase
import cash.p.terminal.modules.restoreaccount.restoreprivatekey.RestorePrivateKey
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.hdwalletkit.Language

@Composable
fun AdvancedRestoreScreen(
    navigation: HSNavigation,
    restoreMenuViewModel: RestoreMenuViewModel,
    mainViewModel: RestoreViewModel,
    openSelectCoinsScreen: () -> Unit,
    openNonStandardRestore: () -> Unit,
    onBackClick: () -> Unit,
    onFinish: () -> Unit,
    prefillWords: List<String>? = null,
    prefillPassphrase: String? = null,
    prefillMoneroHeight: Long? = null,
    prefillMnemonicLanguage: Language? = null,
    prefillScheme: MnemonicScheme? = null
) {
    when (restoreMenuViewModel.restoreOption) {
        RestoreOption.RecoveryPhrase, RestoreOption.LedgerRecoveryPhrase -> {
            RestorePhrase(
                navigation = navigation,
                advanced = true,
                restoreMenuViewModel = restoreMenuViewModel,
                mainViewModel = mainViewModel,
                openSelectCoins = openSelectCoinsScreen,
                openNonStandardRestore = openNonStandardRestore,
                onBackClick = onBackClick,
                onFinish = onFinish,
                prefillWords = prefillWords,
                prefillPassphrase = prefillPassphrase,
                prefillMoneroHeight = prefillMoneroHeight,
                prefillMnemonicLanguage = prefillMnemonicLanguage,
                prefillScheme = prefillScheme
            )
        }
        RestoreOption.PrivateKey -> {
            RestorePrivateKey(
                navigation = navigation,
                restoreMenuViewModel = restoreMenuViewModel,
                mainViewModel = mainViewModel,
                openSelectCoinsScreen = openSelectCoinsScreen,
                onBackClick = onBackClick,
            )
        }
    }
}
