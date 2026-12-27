package cash.p.terminal.modules.walletconnect.stellar

import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.modules.walletconnect.request.AbstractWCAction
import cash.p.terminal.modules.walletconnect.request.WCActionState
import cash.p.terminal.modules.walletconnect.request.WCRequestPayload
import cash.p.terminal.resources.Button_Sign
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_SignMessageRequest_Title
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.Account
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class WCActionStellarSignXdr(
    private val payload: WCRequestPayload.StellarTransaction,
    private val peerName: String,
    private val walletAddress: String?,
    private val account: Account,
    private val stellarKitManager: StellarKitManager,
) : AbstractWCAction() {
    private val stellarKit = runBlocking { stellarKitManager.getStellarKitWrapper(account) }.stellarKit

    override val submitsTransaction = false

    override fun getTitle(): TranslatableString {
        return TranslatableString.ResString(Res.string.WalletConnect_SignMessageRequest_Title)
    }

    override fun getApproveButtonTitle(): TranslatableString {
        return TranslatableString.ResString(Res.string.Button_Sign)
    }

    override suspend fun performAction(): String {
        return buildJsonObject { put("signedXDR", stellarKit.signTransaction(payload.xdr)) }.toString()
    }

    override suspend fun release() = stellarKitManager.unlink(account)

    override fun start(coroutineScope: CoroutineScope) = Unit

    override fun createState(): WCActionState {
        return WCActionState(
            runnable = true,
            items = WCStellarHelper.getTransactionViewItems(
                payload.transaction, payload.xdr, peerName, walletAddress
            )
        )
    }
}
