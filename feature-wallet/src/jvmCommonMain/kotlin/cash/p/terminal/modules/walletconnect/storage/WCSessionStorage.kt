package cash.p.terminal.modules.walletconnect.storage

import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.core.storage.acrossAccounts

/** Session owners recorded before the SDK stored them; read only to migrate those sessions. */
class WCSessionStorage(private val router: StorageRouter) {

    fun getAllSessions(): List<WalletConnectV2Session> {
        return router.acrossAccounts { wcSessionDao().getAll() }
    }

}
