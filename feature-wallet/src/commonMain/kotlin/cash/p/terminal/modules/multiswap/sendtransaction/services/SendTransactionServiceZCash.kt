package cash.p.terminal.modules.multiswap.sendtransaction.services

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.ethereum.toCautionViewItem
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.broadcasting
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.amount.AmountValidator
import cash.p.terminal.modules.amount.SendAmountService
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.multiswap.ui.DataField
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.modules.send.zcash.SendZCashAddressService
import cash.p.terminal.modules.send.zcash.ZcashSendFeeQuote
import cash.p.terminal.modules.send.zcash.toSendResult
import cash.p.terminal.modules.send.zcash.updateAvailableBalance
import cash.p.terminal.modules.send.zcash.zcashPendingDraft
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.wallet.Token
import cash.p.zcash.BroadcastResult
import io.horizontalsystems.core.collectWith
import io.horizontalsystems.core.entities.CurrencyValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.wallet.MarketKitWrapper
import io.horizontalsystems.core.CurrencyManager

class SendTransactionServiceZCash(
    token: Token
) : ISendTransactionService<ISendZcashAdapter>(token) {

    private val xRateService =

        XRateService(getKoinInstance<MarketKitWrapper>(), getKoinInstance<CurrencyManager>().baseCurrency)
    private val feeQuote = ZcashSendFeeQuote(adapter)
    private val availableToSend: BigDecimal
        get() = feeQuote.maxSendable.value.amount

    private val amountService = SendAmountService(
        amountValidator = AmountValidator(),
        coinCode = wallet.token.coin.code,
        availableBalance = availableToSend
    )
    private val addressService = SendZCashAddressService(adapter)

    val blockchainType = wallet.token.blockchainType
    val coinMaxAllowedDecimals = wallet.token.decimals
    val fiatMaxAllowedDecimals = SharedAppConfig.fiatDecimal

    private val pendingRegistrar: PendingTransactionRegistrar by inject(PendingTransactionRegistrar::class.java)

    private var amountState = amountService.stateFlow.value
    private var addressState = addressService.stateFlow.value
    private var memo: String = ""

    var coinRate by mutableStateOf(xRateService.getRate(wallet.coin.uid))
        private set

    override fun start(coroutineScope: CoroutineScope) {
        xRateService.getRateFlow(wallet.coin.uid).collectWith(coroutineScope) {
            coinRate = it
        }
        amountService.stateFlow.collectWith(coroutineScope) {
            handleUpdatedAmountState(it)
        }
        addressService.stateFlow.collectWith(coroutineScope) {
            handleUpdatedAddressState(it)
        }
        feeQuote.start(coroutineScope)
        feeQuote.maxSendable.collectWith(coroutineScope) {
            amountService.updateAvailableBalance(it)
            emitState()
        }
        feeQuote.quote.collectWith(coroutineScope) {
            refreshSendability()
        }
    }

    override val requiresSendableState = true

    private val _sendTransactionSettingsFlow = MutableStateFlow(
        SendTransactionSettings.Common
    )
    override val sendTransactionSettingsFlow: StateFlow<SendTransactionSettings> =
        _sendTransactionSettingsFlow.asStateFlow()

    private val feeAmountData: SendModule.AmountData
        get() {
            val fee = feeQuote.quote.value.fee
            val coinValue = CoinValue(token, fee)
            val primaryAmountInfo = SendModule.AmountInfo.CoinValueInfo(coinValue)
            val secondaryAmountInfo = rate?.let {
                SendModule.AmountInfo.CurrencyValueInfo(
                    CurrencyValue(
                        it.currency,
                        it.value * fee
                    )
                )
            }

            return SendModule.AmountData(primaryAmountInfo, secondaryAmountInfo)
        }

    private var sendCaution: CautionViewItem? = null
    private var sendable = false
    private var loading = true
    private var fields = listOf<DataField>()

    override fun createState() = SendTransactionServiceState(
        availableBalance = availableToSend,
        networkFee = feeAmountData,
        cautions = listOfNotNull(
            addressState.addressError?.let { createCaution(it) },
            sendCaution,
            feeQuote.quote.value.planCaution?.toCautionViewItem(),
        ),
        sendable = sendable,
        loading = loading || !feeQuote.quote.value.isCurrent,
        fields = fields
    )

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.Btc)
        memo = data.memo
        feeQuote.update(amountState, addressState, memo)

        amountService.setAmount(data.amount)
        coroutineScope.launch {
            addressService.setAddress(
                Address(
                    hex = data.address,
                    blockchainType = blockchainType
                )
            )
            // Until now the error of the failed send kept the previous address from being paid again.
            sendCaution = null
            handleUpdatedAddressState(addressService.stateFlow.value)
        }
    }

    override fun hasSettings() = false

    @Composable
    override fun GetSettingsContent(navigation: HSNavigation) = Unit

    private fun handleUpdatedAmountState(amountState: SendAmountService.State) {
        this.amountState = amountState
        feeQuote.update(amountState, addressState, memo)
        refreshSendability()
    }

    private fun handleUpdatedAddressState(addressState: SendZCashAddressService.State) {
        this.addressState = addressState
        loading = false
        feeQuote.update(amountState, addressState, memo)
        refreshSendability()
    }

    private fun refreshSendability() {
        val quote = feeQuote.quote.value
        sendable = amountState.canBeSend && addressState.canBeSend && quote.isCurrent && quote.planCaution == null
        emitState()
    }

    override suspend fun sendTransaction(mevProtectionEnabled: Boolean): SendTransactionResult {
        val amount = checkNotNull(amountState.amount)
        val address = checkNotNull(addressState.address).hex
        try {
            val draft = adapterManager.zcashPendingDraft(
                wallet = wallet,
                amount = amount,
                fee = feeQuote.quote.value.fee,
                toAddress = address,
                memo = memo,
                availableBalance = amountState.availableBalance,
            )
            val result = pendingRegistrar.broadcasting(draft, BroadcastResult::message) {
                adapter.send(amount = amount, address = address, memo = memo)
            }

            return SendTransactionResult.ZCash(result.toSendResult())
        } catch (e: Throwable) {
            sendCaution = failureCautions(e).firstOrNull()
            emitState()
            throw e
        }
    }
}
