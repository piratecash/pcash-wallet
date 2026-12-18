package cash.p.terminal.modules.receive.viewmodels

import androidx.lifecycle.ViewModel
import cash.p.terminal.modules.receive.ui.AddressFormatItem
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.bitcoinCashCoinType
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.zCashCoinType

class BchAddressTypeSelectViewModel(coinUid: String, walletManager: IWalletManager) : ViewModel() {
    val items = walletManager.activeWallets
        .filter {
            it.coin.uid == coinUid
        }
        .mapNotNull { wallet ->
            when (val tokenType = wallet.token.type) {
                is TokenType.AddressTyped -> {
                    val bitcoinCashCoinType = tokenType.type.bitcoinCashCoinType
                    AddressFormatItem(
                        title = bitcoinCashCoinType.title,
                        subtitle = bitcoinCashCoinType.value.uppercase(),
                        wallet = wallet
                    )
                }

                is TokenType.AddressSpecTyped -> {
                    AddressFormatItem(
                        title = tokenType.type.zCashCoinType.title,
                        subtitle = wallet.token.badge.orEmpty(),
                        wallet = wallet
                    )
                }

                else -> null
            }
        }
}
