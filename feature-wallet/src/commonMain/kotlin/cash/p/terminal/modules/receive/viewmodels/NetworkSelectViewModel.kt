package cash.p.terminal.modules.receive.viewmodels

import cash.p.terminal.wallet.IAdapterManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import cash.p.terminal.core.eligibleTokens
import cash.p.terminal.core.utils.Utils
import cash.p.terminal.modules.send.catchingHardwareFailure
import cash.p.terminal.ui.compose.components.ErrorHudEvent
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.FullCoin
import cash.p.terminal.wallet.policy.PlatformChainSupport
import cash.p.terminal.wallet.useCases.WalletUseCase
import org.koin.java.KoinJavaComponent.inject

class NetworkSelectViewModel(
    val activeAccount: Account,
    val fullCoin: FullCoin,
    private val adapterManager: IAdapterManager,
) : ViewModel() {
    val eligibleTokens = fullCoin.eligibleTokens(activeAccount.type)

    private val walletUseCase: WalletUseCase by inject(WalletUseCase::class.java)
    private val chainSupport: PlatformChainSupport by inject(PlatformChainSupport::class.java)

    var errorEvent by mutableStateOf<ErrorHudEvent?>(null)
        private set

    fun isSupported(token: Token) = chainSupport.isSupported(token, activeAccount)

    suspend fun getOrCreateWallet(token: Token): Wallet? =
        catchingHardwareFailure(onError = { errorEvent = ErrorHudEvent(it) }) {
            walletUseCase.getWallet(token) ?: createWallet(token)
        }

    fun onErrorShown() {
        errorEvent = null
    }

    private suspend fun createWallet(token: Token): Wallet? {
        val wallet = walletUseCase.createWalletIfNotExists(token) ?: return null

        Utils.waitUntil(1000L, 100L) {
            adapterManager.getReceiveAdapterForWallet(wallet) != null
        }

        return wallet
    }
}
