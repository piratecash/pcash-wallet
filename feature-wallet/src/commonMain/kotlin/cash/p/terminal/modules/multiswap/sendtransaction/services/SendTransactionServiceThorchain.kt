package cash.p.terminal.modules.multiswap.sendtransaction.services

import androidx.compose.runtime.Composable
import cash.p.terminal.core.adapters.thorchain.ThorchainAdapter
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.modules.emergencytransfer.failureOf
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.getMaxSendableBalance
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

class SendTransactionServiceThorchain(token: Token) : ISendTransactionService<ThorchainAdapter>(token) {

    private val pendingRegistrar by lazy { getKoinInstance<PendingTransactionRegistrar>() }
    private val logger = Logger.withTag("SendTransactionServiceThorchain")

    private var sendData: SendTransactionData.Thorchain? = null
    private var cautions: List<CautionViewItem> = emptyList()

    override val sendTransactionSettingsFlow: StateFlow<SendTransactionSettings> =
        MutableStateFlow(SendTransactionSettings.Common)

    // The fee is fetched asynchronously and balances move: re-check what setSendTransactionData checked.
    override fun start(coroutineScope: CoroutineScope) {
        coroutineScope.launch {
            merge(adapter.sendFeeUpdatedFlow, adapter.balanceUpdatedFlow, adapter.nativeBalanceUpdatedFlow)
                .collect { sendData?.let(::updateCautions) }
        }
    }

    override fun hasSettings() = false

    @Composable
    override fun GetSettingsContent(navigation: HSNavigation) = Unit

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.Thorchain)
        sendData = data
        updateCautions(data)
    }

    private fun updateCautions(data: SendTransactionData.Thorchain) {
        cautions = listOfNotNull(adapter.feeShortfall(data.amount)?.let { createCaution(it) })
        emitState()
    }

    override suspend fun sendTransaction(mevProtectionEnabled: Boolean): SendTransactionResult {
        val data = checkNotNull(sendData) { "Transaction data not set" }
        val draftId = pendingRegistrar.register(pendingDraft(data))
        val txHash = try {
            when (data) {
                is SendTransactionData.Thorchain.Deposit -> adapter.deposit(data.asset, data.amount, data.memo)
                is SendTransactionData.Thorchain.Send -> adapter.send(data.amount, data.address, data.memo)
            }
        } catch (e: CancellationException) {
            // The node may already hold it: the row stays for the pending matcher.
            throw e
        } catch (e: Throwable) {
            // The adapter returns a hash for an unknown outcome: anything thrown left the amount unspent.
            bestEffort { pendingRegistrar.deleteFailed(draftId) }
            throw e
        }
        // The node has the transaction: a local bookkeeping failure must not report the swap as failed.
        bestEffort { pendingRegistrar.updateTxId(draftId, txHash) }
        markTransactionCreated(txHash)
        return SendTransactionResult.Thorchain(txHash, adapter.recordUid(txHash))
    }

    private fun pendingDraft(data: SendTransactionData.Thorchain) = PendingTransactionDraft(
        wallet = wallet,
        token = token,
        amount = data.amount,
        fee = adapter.sendFee.takeIf { token.type == TokenType.Native },
        sdkBalanceAtCreation = adapter.balanceData.available,
        fromAddress = "",
        toAddress = (data as? SendTransactionData.Thorchain.Send)?.address.orEmpty(),
        memo = data.memo,
    )

    private suspend fun bestEffort(block: suspend () -> Unit) {
        failureOf(block)?.let { logger.w(it) { "Pending row bookkeeping failed" } }
    }

    override fun createState() = SendTransactionServiceState(
        availableBalance = adapterManager.getMaxSendableBalance(wallet, adapter.maxSpendableBalance),
        networkFee = getAmountData(CoinValue(feeToken, adapter.sendFee)),
        cautions = cautions,
        sendable = sendData != null && cautions.isEmpty(),
        loading = sendData == null,
        fields = emptyList(),
    )
}
