package cash.p.terminal.modules.walletconnect.request.signtransaction

import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.ethereum.EvmCoinService
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.to0xHexString
import cash.p.terminal.modules.evmfee.GasData
import cash.p.terminal.modules.multiswap.ui.DataField
import cash.p.terminal.modules.multiswap.ui.DataFieldNonce
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.modules.sendevmtransaction.SectionViewItem
import cash.p.terminal.modules.sendevmtransaction.SendEvmTransactionViewItemFactory
import cash.p.terminal.modules.sendevmtransaction.ValueType
import cash.p.terminal.modules.sendevmtransaction.ViewItem
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.handling
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WalletConnectTransaction
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_SignMessageRequest_dApp
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.ethereumkit.core.TransactionBuilder
import io.horizontalsystems.ethereumkit.models.RawTransaction
import io.horizontalsystems.ethereumkit.models.TransactionData
import kotlinx.coroutines.withContext

class WCSignEthereumTransactionRequestViewModel(
    private val evmKit: EvmKitWrapper,
    baseCoinService: EvmCoinService,
    private val sendEvmTransactionViewItemFactory: SendEvmTransactionViewItemFactory,
    private val dAppName: String,
    transaction: WalletConnectTransaction,
    private val request: WCRequest,
    private val sessionManager: WCSessionManager,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModelUiState<WCSignEthereumTransactionRequestUiState>() {

    private val transactionData = TransactionData(
        transaction.to,
        transaction.value,
        transaction.data
    )

    private var gasData: GasData? = null
    private var nonce: Long? = null
    private var feeAmountData: SendModule.AmountData?
    private var fields: List<DataField>

    init {
        val gasPrice = transaction.getGasPriceObj()

        feeAmountData = if (gasPrice != null && transaction.gasLimit != null) {
            GasData(gasLimit = transaction.gasLimit, gasPrice = gasPrice).let {
                gasData = it
                baseCoinService.amountData(
                    it.estimatedFee,
                    it.isSurcharged
                )
            }
        } else {
            null
        }

        nonce = transaction.nonce

        fields = if (transaction.nonce != null) {
            listOf(DataFieldNonce(transaction.nonce))
        } else {
            emptyList()
        }
    }

    override fun createState() = WCSignEthereumTransactionRequestUiState(
        networkFee = feeAmountData,
        cautions = emptyList(),
        transactionFields = fields,
        sectionViewItems = getSectionViewItems()
    )

    private fun getSectionViewItems(): List<SectionViewItem> {
        val items = sendEvmTransactionViewItemFactory.getItems(
            transactionData,
            evmKit.evmKit.decorate(transactionData)
        ) + SectionViewItem(
            buildList {
                add(
                    ViewItem.Value(
                        Translator.getString(
                            Res.string.WalletConnect_SignMessageRequest_dApp
                        ),
                        dAppName,
                        ValueType.Regular
                    )
                )
            }
        )

        return items
    }

    suspend fun sign() = withContext(dispatcherProvider.default) {
        sessionManager.handling(request) { signAndRespond() }
    }

    private suspend fun signAndRespond() {
        evmKit.signer ?: throw WCSessionManager.RequestDataError.NoSigner
        val gasData = gasData ?: throw WCSessionManager.RequestDataError.InvalidGasPrice

        val rawTransaction = RawTransaction(
            gasPrice = gasData.gasPrice,
            gasLimit = gasData.gasLimit,
            to = transactionData.to,
            value = transactionData.value,
            nonce = requireNonce(),
            data = transactionData.input
        )
        // Route through the wrapper so hardware wallets sign on-device. The base
        // Signer.signedTransaction() would sign with a mock key for Trezor/Tangem.
        val (signedRawTransaction, signature) = evmKit.signReconciled(rawTransaction)
        val signedBytes = TransactionBuilder.encode(signedRawTransaction, signature, evmKit.evmKit.chain.id)

        sessionManager.ensureRequestValid(request)
        WCDelegate.respondPendingRequest(request.id, request.topic, signedBytes.to0xHexString())
    }

    private fun requireNonce(): Long = nonce ?: throw WCSessionManager.RequestDataError.InvalidNonce

    fun reject() {
        sessionManager.reject(request)
    }
}

data class WCSignEthereumTransactionRequestUiState(
    val networkFee: SendModule.AmountData?,
    val cautions: List<CautionViewItem>,
    val transactionFields: List<DataField>,
    val sectionViewItems: List<SectionViewItem>
)
