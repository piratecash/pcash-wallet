package cash.p.terminal.modules.walletconnect

import cash.p.terminal.modules.manageaccount.dialogs.BackupRequiredSheet
import cash.p.terminal.modules.walletconnect.list.WCListPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Error_NeedBackup
import cash.p.terminal.resources.WalletConnect_Title
import cash.p.terminal.resources.ic_wallet_connect_24
import io.horizontalsystems.core.Translator

/** A locked hardware card is left to the caller. */
fun HSNavigation.openWalletConnect(supportState: SupportState) = when (supportState) {
    SupportState.Supported -> slideFromRight(WCListPage(null))
    else -> openWalletConnectNotSupported(supportState)
}

/** Every entry point explains an unsupported account the same way; a locked hardware card is left to the caller. */
fun HSNavigation.openWalletConnectNotSupported(supportState: SupportState) {
    when (supportState) {
        SupportState.Supported, SupportState.NotSupportedDueToLockedHardwareCard -> Unit
        SupportState.NotSupportedDueToNoActiveAccount -> slideFromBottom(WCErrorNoAccountSheet())
        SupportState.Unavailable -> slideFromBottom(WCUnavailableSheet())
        is SupportState.NotSupportedDueToNonBackedUpAccount -> {
            val text = Translator.getString(Res.string.WalletConnect_Error_NeedBackup)
            slideFromBottom(BackupRequiredSheet(BackupRequiredSheet.Input(supportState.account, text)))
        }

        SupportState.NotSupported -> slideFromBottom(
            AccountTypeNotSupportedSheet(
                AccountTypeNotSupportedSheet.Input(
                    icon = Res.drawable.ic_wallet_connect_24,
                    title = Res.string.WalletConnect_Title,
                    connectionLabel = Translator.getString(Res.string.WalletConnect_Title),
                )
            )
        )
    }
}
