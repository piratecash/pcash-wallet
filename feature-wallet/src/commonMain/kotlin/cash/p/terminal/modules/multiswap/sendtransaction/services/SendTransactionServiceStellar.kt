package cash.p.terminal.modules.multiswap.sendtransaction.services

import androidx.compose.runtime.Composable
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.core.ISendMemoAdapter
import cash.p.terminal.core.adapters.stellar.translatingStellarUnconfirmed
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.core.managers.settleFailed
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.stellarkit.room.StellarAsset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.java.KoinJavaComponent.inject
import org.stellar.sdk.responses.TransactionResponse
import java.math.BigDecimal

/** Asked between signing, which may wait for a hardware wallet, and the broadcast; throws to stop it. */
fun interface StellarBroadcastGuard {
    fun beforeBroadcast()
}

class SendTransactionServiceStellar(
    account: Account,
    token: Token,
    private val broadcastGuard: StellarBroadcastGuard? = null,
) : ISendTransactionService<ISendMemoAdapter>(token) {
    private val stellarKitManager: StellarKitManager by inject(StellarKitManager::class.java)
    private val stellarKit: StellarKit = runBlocking { stellarKitManager.getStellarKitWrapper(account) }.stellarKit

    private val pendingRegistrar: PendingTransactionRegistrar by inject(PendingTransactionRegistrar::class.java)

    private var fee: BigDecimal? = stellarKit.sendFee

    private var transactionEnvelope: String? = null

    private var recipient: String? = null
    private var memo: String? = null
    private var amount: BigDecimal? = null

    private val _sendTransactionSettingsFlow = MutableStateFlow(
        SendTransactionSettings.Common
    )
    override val sendTransactionSettingsFlow: StateFlow<SendTransactionSettings> =
        _sendTransactionSettingsFlow.asStateFlow()

    override fun start(coroutineScope: CoroutineScope) = Unit

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.Stellar)

        when (data) {
            is SendTransactionData.Stellar.Regular -> {
                recipient = data.address
                memo = data.memo
                amount = data.amount
            }

            is SendTransactionData.Stellar.WithTransactionEnvelope -> {
                transactionEnvelope = data.transactionEnvelope
                recipient = data.recipient
                amount = data.amount
                fee = StellarKit.estimateFee(data.transactionEnvelope)
            }
        }

        emitState()
    }

    override fun hasSettings() = false

    @Composable
    override fun GetSettingsContent(navigation: HSNavigation) = Unit

    override suspend fun sendTransaction(mevProtectionEnabled: Boolean): SendTransactionResult {
        var pendingTxId: String? = null
        try {
            pendingTxId = pendingDraft()?.let { pendingRegistrar.register(it) }
            val response = translatingStellarUnconfirmed { submit() }
            pendingTxId?.let { pendingRegistrar.updateTxId(it, response.hash) }
            markTransactionCreated(response.hash)
            return SendTransactionResult.Stellar(response)
        } catch (e: Throwable) {
            pendingRegistrar.settleFailed(pendingTxId, e)
            throw e
        }
    }

    private fun pendingDraft(): PendingTransactionDraft? {
        return PendingTransactionDraft(
            wallet = wallet,
            token = token,
            amount = amount ?: return null,
            fee = fee,
            sdkBalanceAtCreation = adapter.balanceData.available,
            fromAddress = "",
            toAddress = recipient ?: return null,
            memo = memo?.ifBlank { null },
        )
    }

    private suspend fun submit(): TransactionResponse =
        if (transactionEnvelope != null) {
            val transactionEnvelope = requireNotNull(transactionEnvelope)
            stellarKit.sendTransaction(transactionEnvelope) { broadcastGuard?.beforeBroadcast() }
        } else if (recipient != null && amount != null && memo != null) {
            val recipient = requireNotNull(recipient)
            val amount = requireNotNull(amount)
            sendPayment(recipient, amount, memo?.ifBlank { null })
        } else {
            throw IllegalStateException("Transaction data not set")
        }

    private suspend fun sendPayment(recipient: String, amount: BigDecimal, memo: String?): TransactionResponse =
        when (val type = token.type) {
            TokenType.Native -> stellarKit.sendNative(recipient, amount, memo)
            is TokenType.Asset -> {
                val assetId = StellarAsset.Asset(type.code, type.issuer).id
                stellarKit.sendAsset(assetId, recipient, amount, memo)
            }
            else -> error("Unsupported Stellar token type: $type")
        }

    override fun createState(): SendTransactionServiceState {
        val adjustedBalance = adapterManager.getAdjustedBalanceData(wallet)?.available
        val maxSendable = adapter.maxSpendableBalance
        // Use minOf to ensure we don't show more than maxSpendableBalance (which accounts for fee)
        val availableBalance = if (adjustedBalance != null) {
            minOf(adjustedBalance, maxSendable)
        } else {
            maxSendable
        }
        return SendTransactionServiceState(
            availableBalance = availableBalance,
            networkFee = fee?.let {
                getAmountData(CoinValue(feeToken, it))
            },
            cautions = listOf(),
            sendable = transactionEnvelope != null,
            loading = false,
            fields = listOf(),
            extraFees = extraFees
        )
    }
}
