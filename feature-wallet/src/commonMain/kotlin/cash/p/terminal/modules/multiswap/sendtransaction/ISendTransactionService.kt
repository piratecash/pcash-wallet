package cash.p.terminal.modules.multiswap.sendtransaction

import androidx.compose.runtime.Composable
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.core.EvmError
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.ServiceState
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.toResString
import cash.p.terminal.core.unwrapIoCause
import cash.p.terminal.core.userMessage
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.multiswap.ui.DataField
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.modules.send.hardwareWalletErrorMessage
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.strings.helpers.TranslatableString
import io.horizontalsystems.core.Translator
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.nativeTokenQuery
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.CurrencyValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal
import java.net.UnknownHostException
import java.util.UUID
import cash.p.terminal.resources.EthereumTransaction_Error_InsufficientBalanceWithFee
import cash.p.terminal.core.getKoinInstance

abstract class ISendTransactionService<T>(protected val token: Token) :
    ServiceState<SendTransactionServiceState>() {
    open val mevProtectionAvailable: Boolean = false
    open val requiresSendableState: Boolean = false
    protected var extraFees = mapOf<FeeType, SendModule.AmountData>()
    protected val walletUseCase: WalletUseCase by inject(WalletUseCase::class.java)
    protected val wallet: Wallet by lazy { runBlocking { walletUseCase.createWalletIfNotExists(token)!! } }
    protected val adapterManager: IAdapterManager by inject(IAdapterManager::class.java)
    protected val adapter: T by lazy {
        runBlocking {
            adapterManager.awaitAdapterForWallet(wallet)
                ?: throw IllegalStateException("Adapter not available for ${token.coin.code}")
        }
    }
    private val baseCurrency = getKoinInstance<CurrencyManager>().baseCurrency
    protected var uuid = UUID.randomUUID().toString()
    private val marketKit: MarketKitWrapper by inject(MarketKitWrapper::class.java)
    protected val numberFormatter: IAppNumberFormatter by inject(IAppNumberFormatter::class.java)
    private val locallyCreatedTransactionRepository: LocallyCreatedTransactionRepository by inject(
        LocallyCreatedTransactionRepository::class.java
    )
    protected val offlineOperationGate: OfflineOperationGate by inject(OfflineOperationGate::class.java)

    protected val rate: CurrencyValue?
        get() {
            val currencyManager: CurrencyManager by inject(CurrencyManager::class.java)
            val baseCurrency = currencyManager.baseCurrency
            return marketKit.coinPrice(feeToken.coin.uid, baseCurrency.code)?.let {
                CurrencyValue(baseCurrency, it.value)
            }
        }

    protected val feeToken: Token
        get() = marketKit.token(token.nativeTokenQuery) ?: token

    protected val dispatcherProvider: DispatcherProvider by inject(DispatcherProvider::class.java)
    protected val coroutineScope by lazy { CoroutineScope(dispatcherProvider.io) }

    abstract fun hasSettings(): Boolean
    abstract fun start(coroutineScope: CoroutineScope)
    abstract suspend fun setSendTransactionData(data: SendTransactionData)

    @Composable
    abstract fun GetSettingsContent(navigation: HSNavigation)

    /**
     * The last cancellable point before an irreversible signature or broadcast: a flow opened online
     * must not reach the network if the chain was switched to offline meanwhile.
     *
     * @throws TransactionMaybeSentException when the outcome is unknown; a normal return means "sent"
     */
    suspend fun send(mevProtectionEnabled: Boolean = false): SendTransactionResult {
        offlineOperationGate.requireOnline(wallet)
        return try {
            sendTransaction(mevProtectionEnabled)
        } catch (e: TransactionMaybeSentException) {
            markTransactionCreated(e.transactionHash)
            throw e
        }
    }

    protected abstract suspend fun sendTransaction(mevProtectionEnabled: Boolean = false): SendTransactionResult
    abstract val sendTransactionSettingsFlow: StateFlow<SendTransactionSettings>

    private fun getRate(coin: Coin): CurrencyValue? {
        return getKoinInstance<MarketKitWrapper>().coinPrice(coin.uid, baseCurrency.code)?.let {
            CurrencyValue(baseCurrency, it.value)
        }
    }

    protected fun getAmountData(coinValue: CoinValue): SendModule.AmountData {
        val primaryAmountInfo = SendModule.AmountInfo.CoinValueInfo(coinValue)

        val secondaryAmountInfo = getRate(coinValue.coin)?.let { rate ->
            SendModule.AmountInfo.CurrencyValueInfo(
                CurrencyValue(
                    rate.currency,
                    rate.value * coinValue.value
                )
            )
        }
        return SendModule.AmountData(primaryAmountInfo, secondaryAmountInfo)
    }

    protected fun setExtraFeesMap(feesMap: Map<FeeType, CoinValue>) {
        extraFees = feesMap.mapValues { (_, coinValue) ->
            getAmountData(coinValue)
        }
    }

    protected suspend fun markTransactionCreated(transactionHash: String?) {
        locallyCreatedTransactionRepository.markCreated(wallet, transactionHash)
    }

    /**
     * After a failure before the broadcast the same transaction can be sent again, so nothing may block it.
     * An unknown outcome is not a failure: the screen shows its own warning.
     */
    protected fun failureCautions(error: Throwable): List<CautionViewItem> =
        if (error.isBeforeBroadcast() || error is TransactionMaybeSentException) {
            emptyList()
        } else {
            listOf(sendFailureCaution(error))
        }

    /** What a failed [send] shows to the user. */
    open fun sendFailureCaution(error: Throwable): CautionViewItem = createCaution(error)

    protected fun createCaution(
        error: Throwable,
        type: CautionViewItem.Type = CautionViewItem.Type.Error
    ) = error.hardwareWalletErrorMessage()?.let { CautionViewItem(it, "", type) }
        ?: when (val failure = error.unwrapIoCause()) {
        is UnknownHostException -> CautionViewItem(
            TranslatableString.ResString(Res.string.Hud_Text_NoInternet).toString(),
            "",
            type
        )

        is LocalizedException -> CautionViewItem(
            failure.toResString().toString(),
            "",
            type
        )

        is EvmError.InsufficientBalanceWithFee -> CautionViewItem(
            Translator.getString(Res.string.EthereumTransaction_Error_InsufficientBalanceWithFee, feeToken.coin.code),
            "",
            type
        )

        else -> CautionViewItem(
            failure.userMessage,
            "",
            type
        )
    }
}

data class SendTransactionServiceState(
    val availableBalance: BigDecimal?,
    val networkFee: SendModule.AmountData?,
    val cautions: List<CautionViewItem>,
    val feeCaution: CautionViewItem? = null,
    val sendable: Boolean,
    val loading: Boolean,
    val fields: List<DataField>,
    val feeDetails: List<DataField> = emptyList(),
    val extraFees: Map<FeeType, SendModule.AmountData> = emptyMap(),
    val moneroSpendReadiness: MoneroSpendReadiness? = null,
    val retryAvailable: Boolean = false,
    /** The whole native-coin debit (attached value + fees) when [networkFee] covers only part of it. */
    val totalNativeDebit: SendModule.AmountData? = null,
)
