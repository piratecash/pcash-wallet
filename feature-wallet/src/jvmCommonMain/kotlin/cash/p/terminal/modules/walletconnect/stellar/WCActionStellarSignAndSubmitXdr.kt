package cash.p.terminal.modules.walletconnect.stellar

import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.services.SendTransactionServiceStellar
import cash.p.terminal.modules.multiswap.sendtransaction.services.StellarBroadcastGuard
import cash.p.terminal.modules.sendevmtransaction.SectionViewItem
import cash.p.terminal.modules.sendevmtransaction.ViewItem
import cash.p.terminal.modules.walletconnect.request.AbstractWCAction
import cash.p.terminal.modules.walletconnect.request.WCActionState
import cash.p.terminal.modules.walletconnect.request.WCRequestPayload
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_SendTransactionRequest_ButtonSend
import cash.p.terminal.resources.WalletConnect_SendTransactionRequest_Title
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class WCActionStellarSignAndSubmitXdr(
    private val payload: WCRequestPayload.StellarTransaction,
    private val peerName: String,
    private val walletAddress: String?,
    private val account: Account,
    private val stellarKitManager: StellarKitManager,
    token: Token,
    broadcastGuard: StellarBroadcastGuard,
) : AbstractWCAction() {

    override val submitsTransaction = true

    // Links the kit that release() unlinks.
    private val sendTransactionService = SendTransactionServiceStellar(account, token, broadcastGuard)
    private var sendTransactionState = try {
        sendTransactionService.stateFlow.value
    } catch (e: Exception) {
        // Nobody can release an action that was never created.
        runBlocking { release() }
        throw e
    }

    override fun start(coroutineScope: CoroutineScope) {
        coroutineScope.launch {
            sendTransactionService.stateFlow.collect { transactionState ->
                sendTransactionState = transactionState

                emitState()
            }
        }

        coroutineScope.launch {
            sendTransactionService.setSendTransactionData(
                SendTransactionData.Stellar.WithTransactionEnvelope(payload.xdr)
            )
        }
    }

    override fun getTitle(): TranslatableString {
        return TranslatableString.ResString(Res.string.WalletConnect_SendTransactionRequest_Title)
    }

    override fun getApproveButtonTitle(): TranslatableString {
        return TranslatableString.ResString(Res.string.WalletConnect_SendTransactionRequest_ButtonSend)
    }

    override suspend fun performAction(): String {
        sendTransactionService.send()

        return buildJsonObject { put("status", "success") }.toString()
    }

    override suspend fun release() = stellarKitManager.unlink(account)

    override fun createState(): WCActionState {
        var sectionViewItems = WCStellarHelper.getTransactionViewItems(
            payload.transaction, payload.xdr, peerName, walletAddress
        )
        sendTransactionState.networkFee?.let { networkFee ->
            sectionViewItems += SectionViewItem(
                listOf(ViewItem.Fee(networkFee))
            )
        }

        return WCActionState(
            runnable = sendTransactionState.sendable,
            items = sectionViewItems
        )
    }
}

