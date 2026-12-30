package cash.p.terminal.modules.multiswap.sendtransaction.services

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.getFeeTokenBalance
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.isNative
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.settleFailed
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.modules.address.AddressHandlerTon
import cash.p.terminal.modules.amount.AmountValidator
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.multiswap.ui.DataField
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.fee.requiredBalanceCaution
import cash.p.terminal.modules.send.ton.FeeStatus
import cash.p.terminal.modules.send.ton.SendTonAddressService
import cash.p.terminal.modules.send.ton.SendTonAmountService
import cash.p.terminal.modules.send.ton.SendTonFeeService
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.not_enough_ton_for_fee
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.getMaxSendableBalance
import io.horizontalsystems.core.entities.CurrencyValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal
import kotlin.getValue
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.wallet.MarketKitWrapper
import io.horizontalsystems.core.CurrencyManager

class SendTransactionServiceTon(
    token: Token
) : ISendTransactionService<ISendTonAdapter>(token) {
    private val amountValidator = AmountValidator()

    private val adjustedAvailableBalance: BigDecimal
        get() = adapterManager.getMaxSendableBalance(wallet, adapter.maxSpendableBalance)

    private val amountService = SendTonAmountService(
        amountValidator = amountValidator,
        coinCode = wallet.coin.code,
        availableBalance = adjustedAvailableBalance,
        leaveSomeBalanceForFee = wallet.token.type.isNative
    )
    private val addressService = SendTonAddressService()
    private val addressHandlerTon = AddressHandlerTon()
    // One lane: a refresh that read a stale amount or address cannot cancel the estimate of a newer one.
    private val serialDispatcher = dispatcherProvider.default.limitedParallelism(1)
    private val feeService = SendTonFeeService(adapter, CoroutineScope(serialDispatcher))
    private val xRateService =
        XRateService(getKoinInstance<MarketKitWrapper>(), getKoinInstance<CurrencyManager>().baseCurrency)

    val blockchainType = wallet.token.blockchainType
    val feeTokenMaxAllowedDecimals = feeToken.decimals
    val fiatMaxAllowedDecimals = SharedAppConfig.fiatDecimal

    private var amountState = amountService.stateFlow.value
    private var addressState = addressService.stateFlow.value
    private var feeState = feeService.stateFlow.value

    private val pendingRegistrar: PendingTransactionRegistrar by inject(PendingTransactionRegistrar::class.java)

    var coinRate by mutableStateOf(xRateService.getRate(token.coin.uid))
        private set
    var feeCoinRate by mutableStateOf(xRateService.getRate(feeToken.coin.uid))
        private set

    private val accountManager: IAccountManager by inject(IAccountManager::class.java)
    private var feeCaution: CautionViewItem? = null
    private var hasEnoughFeeAmount: Boolean = true

    override fun createState() = SendTransactionServiceState(
        availableBalance = adjustedAvailableBalance,
        networkFee = feeAmountData,
        cautions = cautions,
        feeCaution = feeCaution,
        sendable = sendable,
        loading = loading,
        fields = fields,
        // A native estimate leaves the sent amount out: only a jetton's required TON is its whole native debit
        totalNativeDebit = (feeState.feeStatus as? FeeStatus.Success)?.requiredTon
            ?.takeUnless { token.type.isNative }
            ?.let { getAmountData(CoinValue(feeToken, it)) },
    )

    private fun handleUpdatedAmountState(amountState: SendTonAmountService.State) {
        this.amountState = amountState

        feeService.setAmount(amountState.amount)
        feeService.setMemo(amountState.memo)

        emitState()
    }

    private fun handleUpdatedAddressState(addressState: SendTonAddressService.State) {
        this.addressState = addressState

        feeService.setTonAddress(addressState.tonAddress)

        emitState()
    }

    private fun handleUpdatedFeeState(feeState: SendTonFeeService.State) {
        this.feeState = feeState
        checkFeeBalance(feeState)

        if (feeState.feeStatus is FeeStatus.Success) {
            val primaryAmountInfo =
                SendModule.AmountInfo.CoinValueInfo(CoinValue(feeToken, feeState.feeStatus.fee))
            val secondaryAmountInfo = rate?.let {
                SendModule.AmountInfo.CurrencyValueInfo(
                    CurrencyValue(
                        it.currency,
                        it.value * feeState.feeStatus.fee
                    )
                )
            }

            feeAmountData = SendModule.AmountData(primaryAmountInfo, secondaryAmountInfo)
        }
        // The fee of the previous order stays in the state while the next one is estimated.
        loading = feeState.feeStatus == null || feeState.feeStatus is FeeStatus.Success && feeState.inProgress
        emitState()
    }


    private val _sendTransactionSettingsFlow = MutableStateFlow(
        SendTransactionSettings.Common
    )
    override val sendTransactionSettingsFlow: StateFlow<SendTransactionSettings> =
        _sendTransactionSettingsFlow.asStateFlow()

    private var feeAmountData: SendModule.AmountData? = null
    private var cautions: List<CautionViewItem> = listOf()
    private val sendable: Boolean
        get() = hasEnoughFeeAmount && amountState.canBeSend && addressState.canBeSend
    private var loading = true
    private var fields = listOf<DataField>()

    override fun start(coroutineScope: CoroutineScope) {
        coroutineScope.launch(serialDispatcher) {
            amountService.stateFlow.collect {
                handleUpdatedAmountState(it)
            }
        }
        coroutineScope.launch(serialDispatcher) {
            addressService.stateFlow.collect {
                handleUpdatedAddressState(it)
            }
        }
        coroutineScope.launch(serialDispatcher) {
            feeService.stateFlow.collect {
                handleUpdatedFeeState(it)
            }
        }
        coroutineScope.launch(serialDispatcher) {
            xRateService.getRateFlow(token.coin.uid).collect {
                coinRate = it
            }
        }
        coroutineScope.launch(serialDispatcher) {
            xRateService.getRateFlow(feeToken.coin.uid).collect {
                feeCoinRate = it
                // The total native debit carries its fiat value from the current price
                emitState()
            }
        }

        // To calculate fee we need ton adapter
        coroutineScope.launch(dispatcherProvider.default) {
            // Do not create adapter for hardware wallet account - don't want to display scan dialog
            if (accountManager.activeAccount?.isHardwareWalletAccount == true) {
                return@launch
            }
            walletUseCase.createWalletIfNotExists(feeToken)?.also {
                adapterManager.awaitAdapterForWallet<ISendTonAdapter>(it)
            }
        }
    }

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.Ton)
        amountService.setAmount(data.amount)
        amountService.setMemo(data.memo)
        addressService.setAddress(addressHandlerTon.parseAddress(data.address))
        // The collectors run later: the emitted state must not offer the new order with the previous address.
        amountState = amountService.stateFlow.value
        addressState = addressService.stateFlow.value
        cautions = emptyList()
        emitState()
    }

    override suspend fun sendTransaction(mevProtectionEnabled: Boolean): SendTransactionResult {
        var pendingTxId: String? = null
        try {
            val sdkBalance = adapterManager.getBalanceAdapterForWallet(wallet)
                ?.balanceData?.available ?: amountState.availableBalance
                ?: throw IllegalStateException("Balance unavailable")
            val draft = PendingTransactionDraft(
                wallet = wallet,
                token = token,
                amount = amountState.amount!!,
                fee = (feeState.feeStatus as? FeeStatus.Success)?.fee,
                sdkBalanceAtCreation = sdkBalance,
                fromAddress = "",  // TON doesn't require from address
                toAddress = addressState.address!!.hex,
                memo = amountState.memo,
            )

            val message = adapter.sign(amountState.amount!!, addressState.tonAddress!!, amountState.memo)
            pendingTxId = pendingRegistrar.register(draft.copy(txHash = message.messageHash))

            adapter.send(message)
            return SendTransactionResult.Ton(SendResult.Sent(), message.messageHash)
        } catch (e: Throwable) {
            pendingRegistrar.settleFailed(pendingTxId, e)
            cautions = failureCautions(e)
            emitState()
            throw e
        }
    }

    private fun checkFeeBalance(feeState: SendTonFeeService.State) {
        val availableBalance = adapterManager.getFeeTokenBalance(feeToken, token)
        feeCaution = when (val feeStatus = feeState.feeStatus) {
            is FeeStatus.Success -> requiredBalanceCaution(availableBalance, feeStatus.requiredTon, feeToken)
            FeeStatus.NoEnoughBalance -> notEnoughTonCaution(availableBalance ?: BigDecimal.ZERO)
            null -> null
        }
        // Without a current estimate the required TON is unknown, so sending stays blocked.
        hasEnoughFeeAmount = feeState.feeStatus is FeeStatus.Success &&
            feeCaution?.type != CautionViewItem.Type.Error
    }

    private fun notEnoughTonCaution(availableBalance: BigDecimal): CautionViewItem {
        val formattedBalance = numberFormatter.formatCoinFull(availableBalance, null, feeToken.decimals)
        return createCaution(LocalizedException(Res.string.not_enough_ton_for_fee, formattedBalance))
    }

    override fun hasSettings() = false

    @Composable
    override fun GetSettingsContent(navigation: HSNavigation) = Unit
}
