package cash.p.terminal.modules.walletconnect.request

import cash.p.terminal.core.ServiceState
import cash.p.terminal.strings.helpers.TranslatableString
import kotlinx.coroutines.CoroutineScope

abstract class AbstractWCAction : ServiceState<WCActionState>() {
    abstract fun start(coroutineScope: CoroutineScope)
    abstract suspend fun performAction(): String

    /** Gives back what the action holds; called once, when its page is gone. */
    abstract suspend fun release()

    /** The action already changed the network, so its result is sent even if the request became invalid meanwhile. */
    abstract val submitsTransaction: Boolean

    abstract fun getTitle(): TranslatableString
    abstract fun getApproveButtonTitle(): TranslatableString
}
