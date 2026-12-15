package cash.p.terminal.modules.transactionInfo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.send.offline.OfflineTransactionTransferScreen
import cash.p.terminal.modules.send.offline.OfflineTransferContent
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import org.koin.compose.viewmodel.koinViewModel

class TransactionRawTransferPage(private val rawHex: String) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val details = koinViewModel<TransactionInfoViewModel>(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(TransactionInfoPage::class)
        )
        // Relayed, mined or deleted meanwhile: these bytes must not be handed out any more.
        LaunchedEffect(details.canSendOffline) {
            if (!details.canSendOffline) navigation.navigateUpFrom(this@TransactionRawTransferPage)
        }

        OfflineTransactionTransferScreen(
            content = OfflineTransferContent(qrContent = rawHex, rawHex = rawHex),
            selectedFormat = OfflineTransactionFormat.Raw,
            onBackClick = navigation::navigateUpSafely,
            onDoneClick = navigation::navigateUpSafely,
        )
    }
}
