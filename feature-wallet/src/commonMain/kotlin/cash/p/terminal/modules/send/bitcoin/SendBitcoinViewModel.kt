package cash.p.terminal.modules.send.bitcoin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.HardwareWalletSupport
import cash.p.terminal.core.IMwebAddressValidator
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.BitcoinSendResult
import cash.p.terminal.core.ISendBitcoinAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.OfflineBitcoinSignRequest
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.SignedOfflineBitcoinTransaction
import cash.p.terminal.core.adapters.BitcoinFeeInfo
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.BtcBlockchainManager
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.RecentAddressManager
import cash.p.terminal.entities.OfflineSignedTransactionDraft
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.core.providers.FeeSpeedRates
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.core.providers.formatFeeRate
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.fee.FeeSpeedOption
import cash.p.terminal.modules.fee.FeeSpeedUiState
import cash.p.terminal.modules.fee.UNKNOWN_FEE
import cash.p.terminal.modules.memo.fitsMemoBytes
import cash.p.terminal.modules.send.SendConfirmationData
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.bitcoin.SendBitcoinModule.rbfSupported
import cash.p.terminal.modules.send.offline.OfflineSignCapableViewModel
import cash.p.terminal.modules.send.offline.OfflineSigningController
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.send.toSendCaution
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Error
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_error_address_unavailable
import cash.p.terminal.resources.send_error_amount_unavailable
import cash.p.terminal.resources.send_error_balance_unavailable
import cash.p.terminal.resources.send_error_fee_rate_unavailable
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.collectWith
import cash.p.terminal.wallet.hardware.HardwareCancelledException
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.bitcoincore.storage.UnspentOutputInfo
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import cash.p.terminal.modules.send.BaseSendViewModel
import cash.p.terminal.wallet.isLitecoinMweb
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.logger.AppLogger
import io.horizontalsystems.hodler.LockTimeInterval
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal
import kotlin.getValue

class SendBitcoinViewModel(
    val adapter: ISendBitcoinAdapter,
    wallet: Wallet,
    private val feeRateService: SendBitcoinFeeRateService,
    private val feeService: SendBitcoinFeeService,
    private val amountService: SendBitcoinAmountService,
    private val addressService: SendBitcoinAddressService,
    private val pluginService: SendBitcoinPluginService,
    xRateService: XRateService,
    private val btcBlockchainManager: BtcBlockchainManager,
    private val contactsRepo: ContactsRepository,
    private val showAddressInput: Boolean,
    private val localStorage: TransactionSettingsStorage,
    private val address: Address?,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val adapterManager: IAdapterManager,
    private val dispatcherProvider: DispatcherProvider,
    private val numberFormatter: IAppNumberFormatter,
) : BaseSendViewModel<SendBitcoinUiState>(wallet, adapterManager), OfflineSignCapableViewModel {
    private companion object {
        val BLOCKCHAINS_NOT_SUPPORTING_EXTRA_SETTINGS = listOf(
            BlockchainType.Dogecoin,
            BlockchainType.Cosanta,
            BlockchainType.PirateCash
        )

        // Node relay policy limits for OP_RETURN data (data-carrier size).
        const val MEMO_MAX_BYTES = 80
        const val MEMO_MAX_BYTES_BCH_FAMILY = 220
    }

    private class SpeedFeesRequest(val speeds: FeeSpeedRates, val params: SendBitcoinFeeService.Params)

    private data class SendRequest(
        val address: Address,
        val amount: BigDecimal,
        val feeRate: FeeRate,
        val sdkBalance: BigDecimal
    )

    data class OfflineSignResult(
        val signedTransaction: SignedOfflineBitcoinTransaction,
        val amount: BigDecimal,
        val toAddress: String,
    )

    private val recentAddressManager: RecentAddressManager by inject(RecentAddressManager::class.java)
    private val offlineTransactionPayloadEncoder: OfflineTransactionPayloadEncoder = getKoinInstance()
    private val offlineSignedTransactionRepository: OfflineSignedTransactionRepository = getKoinInstance()

    @Suppress("UNCHECKED_CAST")
    private val offlineSignAdapter = adapter as? OfflineTransactionAdapter<SignedOfflineBitcoinTransaction>
    override val offlineSigningController = OfflineSigningController<OfflineSignResult>(
        scope = viewModelScope,
        dispatcherProvider = dispatcherProvider,
        payloadEncoder = offlineTransactionPayloadEncoder,
        repository = offlineSignedTransactionRepository,
        cautionFactory = Throwable::toSendCaution,
        isSilentCancellation = {
            HardwareWalletSupport.isReportedBySdk(it) || it is HardwareCancelledException
        },
    )

    override val coinMaxAllowedDecimals = wallet.token.decimals
    override val feeCoinMaxAllowedDecimals get() = coinMaxAllowedDecimals
    val fiatMaxAllowedDecimals = SharedAppConfig.fiatDecimal
    override val offlineSignSupported = offlineSignAdapter != null

    val blockchainType by adapter::blockchainType
    val memoMaxBytes = when (blockchainType) {
        BlockchainType.BitcoinCash, BlockchainType.ECash -> MEMO_MAX_BYTES_BCH_FAMILY
        else -> MEMO_MAX_BYTES
    }
    val feeRateChangeable by feeRateService::feeRateChangeable
    val isLockTimeEnabled by pluginService::isLockTimeEnabled
    val lockTimeIntervals by pluginService::lockTimeIntervals

    private var utxoExpertModeEnabled by localStorage::utxoExpertModeEnabled
    private var feeRateState = feeRateService.stateFlow.value
    private var amountState = amountService.stateFlow.value
    private var addressState = addressService.stateFlow.value
    private var pluginState = pluginService.stateFlow.value
    private var fee: BigDecimal? = feeService.bitcoinFeeInfoFlow.value?.fee
    private var feeSpeedExpanded = false
    private var speedFees: Map<FeeSpeed, BigDecimal?> = emptyMap()

    /** Null while the fees of the speeds are not on screen. */
    private val speedFeesRequest = MutableStateFlow<SpeedFeesRequest?>(null)
    private var utxoData = SendBitcoinModule.UtxoData()
    private var memo: String? = null
    private var pendingTxId: String? = null
    private val isMweb = wallet.token.isLitecoinMweb
    private var isMemoAvailable: Boolean = false
    private var isAdvancedSettingsAvailable: Boolean = false
    private var ledgerTaprootCaution: HSCaution? = null

    private val logger = AppLogger("Send-${wallet.coin.code}")

    var customUnspentOutputs: List<UnspentOutputInfo>? = null
        private set

    override var coinRate by mutableStateOf(xRateService.getRate(wallet.coin.uid))
        private set

    init {
        feeRateService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedFeeRateState(it)
        }
        amountService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedAmountState(it)
        }
        addressService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedAddressState(it)
        }
        pluginService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedPluginState(it)
        }
        feeService.bitcoinFeeInfoFlow.collectWith(viewModelScope) {
            handleUpdatedFeeInfo(it)
        }
        xRateService.getRateFlow(wallet.coin.uid).collectWith(viewModelScope) {
            coinRate = it
        }
        localStorage.utxoExpertModeEnabledFlow.collectWith(viewModelScope) { enabled ->
            utxoExpertModeEnabled = enabled
            emitState()
        }
        (adapter as? IBalanceAdapter)?.balanceUpdatedFlow?.let { balanceUpdatedFlow ->
            viewModelScope.launch {
                balanceUpdatedFlow.collectLatest {
                    withContext(dispatcherProvider.default) {
                        refreshBalanceDependentServices()
                    }
                    refreshSpeedFees()
                }
            }
        }

        viewModelScope.launch {
            speedFeesRequest.collectLatest { request ->
                // A closed list keeps its fees: it stays on screen while it folds.
                if (request == null) return@collectLatest
                speedFees = speedFees(request)
                emitState()
            }
        }

        refreshFeatureAvailability()
        viewModelScope.launch {
            feeRateService.start()
        }
        wallet.ledgerTaprootCaution().collectWith(viewModelScope) {
            ledgerTaprootCaution = it
            emitState()
        }

        addressService.setAddress(address)
    }

    private fun refreshBalanceDependentServices() {
        amountService.refreshAvailableBalance()
        feeService.refresh()
    }

    override fun createState(): SendBitcoinUiState {
        val poison = isAddressSuspicious(addressState.validAddress?.hex)
        return SendBitcoinUiState(
            availableBalance = amountState.availableBalance,
            amount = amountState.amount,
            feeRate = feeRateState.feeRate,
            feeSpeed = feeSpeedUiState(),
            address = addressState.validAddress,
            memo = memo,
            isMemoAvailable = isMemoAvailable,
            fee = fee,
            lockTimeInterval = pluginState.lockTimeInterval,
            addressError = addressState.addressError,
            amountCaution = amountState.amountCaution,
            feeRateCaution = feeRateState.feeRateCaution,
            ledgerTaprootCaution = ledgerTaprootCaution,
            canBeSend = amountState.canBeSend && addressState.canBeSend && feeRateState.canBeSend &&
                    memo.fitsMemoBytes(memoMaxBytes) && (!poison || riskAccepted),
            showAddressInput = showAddressInput,
            utxoData = if (utxoExpertModeEnabled && isAdvancedSettingsAvailable) utxoData else null,
            isAdvancedSettingsAvailable = isAdvancedSettingsAvailable,
            isPoisonAddress = poison,
            riskAccepted = riskAccepted,
        )
    }

    /** Null where the rate cannot be changed. */
    private fun feeSpeedUiState(): FeeSpeedUiState? {
        if (!feeRateChangeable) return null

        return FeeSpeedUiState(
            selectedSpeed = feeRateState.selectedSpeed,
            feeRate = feeRateState.feeRate?.let(numberFormatter::formatFeeRate),
            fee = formatFeeOrUnknown(fee),
            options = feeRateState.speeds?.let(::feeSpeedOptions).orEmpty(),
            choiceEnabled = true,
            expanded = feeSpeedExpanded,
            loading = feeRateState.feeRate == null,
        )
    }

    private fun feeSpeedOptions(speeds: FeeSpeedRates) = FeeSpeed.entries.map { speed ->
        FeeSpeedOption(
            speed = speed,
            feeRate = numberFormatter.formatFeeRate(speeds[speed]),
            fee = formatFeeOrUnknown(if (speed == feeRateState.selectedSpeed) fee else speedFees[speed]),
        )
    }

    private fun formatFeeOrUnknown(fee: BigDecimal?) = fee?.let(::formatFeePrimary) ?: UNKNOWN_FEE

    fun toggleFeeSpeed() {
        feeSpeedExpanded = !feeSpeedExpanded
        if (feeSpeedExpanded) speedFees = emptyMap()
        onFeeInputsChanged()
    }

    fun selectFeeSpeed(speed: FeeSpeed) {
        feeRateService.setSpeed(speed)
    }

    private fun onFeeInputsChanged() {
        refreshSpeedFees()
        emitState()
    }

    private fun refreshSpeedFees() {
        val speeds = feeRateState.speeds?.takeIf { feeSpeedExpanded }
        speedFeesRequest.value = speeds?.let { SpeedFeesRequest(it, feeService.params) }
    }

    private suspend fun speedFees(request: SpeedFeesRequest) = withContext(dispatcherProvider.io) {
        FeeSpeed.entries.associateWith { speed ->
            ensureActive()
            feeService.feeInfo(request.speeds[speed], request.params)?.fee
        }
    }

    fun onEnterAmount(amount: BigDecimal?) {
        amountService.setAmount(amount)
    }

    fun onEnterAddress(address: Address?) {
        resetRiskAccepted()
        addressService.setAddress(address)
    }

    fun onEnterMemo(memoValue: String) {
        if (!isMemoAvailable) return

        val memo = memoValue.ifBlank { null }

        this.memo = memo

        amountService.setMemo(memo)
        feeService.setMemo(memo)

        onFeeInputsChanged()
    }

    fun reset() {
        feeRateService.reset()
        onEnterLockTimeInterval(null)
    }

    fun updateFeeRate(value: FeeRate) {
        feeRateService.setFeeRate(value)
    }

    fun onEnterLockTimeInterval(lockTimeInterval: LockTimeInterval?) {
        pluginService.setLockTimeInterval(lockTimeInterval.takeIf { isAdvancedSettingsAvailable && isLockTimeEnabled })
    }

    fun updateCustomUnspentOutputs(customUnspentOutputs: List<UnspentOutputInfo>) {
        val unspentOutputs = customUnspentOutputs.ifEmpty { null }
        this.customUnspentOutputs = unspentOutputs
        fee = null
        updateUtxoData(customUnspentOutputs.size)
        feeService.setCustomUnspentOutputs(unspentOutputs)
        amountService.setCustomUnspentOutputs(unspentOutputs)
        onFeeInputsChanged()
    }

    private fun updateUtxoData(usedUtxosSize: Int) {
        val type = if (customUnspentOutputs == null) {
            SendBitcoinModule.UtxoType.Auto
        } else {
            SendBitcoinModule.UtxoType.Manual
        }
        utxoData = SendBitcoinModule.UtxoData(
            type = type,
            value = "$usedUtxosSize / ${adapter.unspentOutputs.size}"
        )
    }

    private fun handleUpdatedAmountState(amountState: SendBitcoinAmountService.State) {
        this.amountState = amountState

        feeService.setAmount(amountState.amount)

        onFeeInputsChanged()
    }

    private fun handleUpdatedAddressState(addressState: SendBitcoinAddressService.State) {
        this.addressState = addressState

        refreshFeatureAvailability()
        amountService.setValidAddress(addressState.validAddress)
        feeService.setValidAddress(addressState.validAddress)

        onFeeInputsChanged()
    }

    private fun refreshFeatureAvailability() {
        val mwebTransaction = isMwebTransaction(addressState.validAddress)
        isAdvancedSettingsAvailable = !mwebTransaction && blockchainType !in BLOCKCHAINS_NOT_SUPPORTING_EXTRA_SETTINGS
        isMemoAvailable = isAdvancedSettingsAvailable && pluginState.lockTimeInterval == null

        if (!isMemoAvailable && memo != null) {
            memo = null
            amountService.setMemo(null, forceEmit = false)
            feeService.setMemo(null, forceEmit = false)
        }
        if (mwebTransaction && pluginState.lockTimeInterval != null) {
            pluginService.setLockTimeInterval(null)
        }
    }

    private fun isMwebTransaction(address: Address?): Boolean {
        val destination = address?.hex ?: return isMweb
        val mwebAddressValidator = adapter as? IMwebAddressValidator
        return isMweb || mwebAddressValidator?.isMwebAddress(destination) == true
    }

    private fun handleUpdatedFeeRateState(feeRateState: SendBitcoinFeeRateService.State) {
        this.feeRateState = feeRateState

        feeService.setFeeRate(feeRateState.feeRate)
        amountService.setFeeRate(feeRateState.feeRate)

        onFeeInputsChanged()
    }

    private fun handleUpdatedPluginState(pluginState: SendBitcoinPluginService.State) {
        this.pluginState = pluginState

        // Must run before setPluginData: those calls publish fee and amount recalculated without the memo.
        refreshFeatureAvailability()
        feeService.setPluginData(pluginState.pluginData)
        amountService.setPluginData(pluginState.pluginData)
        addressService.setPluginData(pluginState.pluginData)

        onFeeInputsChanged()
    }

    private fun handleUpdatedFeeInfo(info: BitcoinFeeInfo?) {
        fee = info?.fee
        if (info == null && customUnspentOutputs == null) {
            utxoData = SendBitcoinModule.UtxoData()
        } else if (customUnspentOutputs == null) {
            //set unspent outputs as auto
            updateUtxoData(info?.selectedUtxoCount ?: 0)
        }
        emitState()
    }

    override fun getConfirmationData(): SendConfirmationData {
        val address = addressState.validAddress
            ?: throw LocalizedException(Res.string.send_error_address_unavailable)
        val amount = amountState.amount
            ?: throw LocalizedException(Res.string.send_error_amount_unavailable)
        val contact = contactsRepo.getContactsFiltered(
            blockchainType,
            addressQuery = address.hex
        ).firstOrNull()
        return SendConfirmationData(
            amount = amount,
            fee = fee,
            address = address,
            contact = contact,
            coin = wallet.token.coin,
            feeCoin = wallet.token.coin,
            lockTimeInterval = pluginState.lockTimeInterval,
            memo = memo,
            rbfEnabled = localStorage.rbfEnabled
        )
    }

    fun onClickSend() {
        if (!startSending()) return
        viewModelScope.launch {
            send()
        }
    }

    override fun onClickSignOffline(format: OfflineTransactionFormat) {
        offlineSigningController.sign(
            format = format,
            producer = ::signedOfflineTransaction,
            draftBuilder = ::offlineSignedTransactionDraft,
        )
    }

    private suspend fun signedOfflineTransaction(): OfflineSignResult {
        val logger = logger.getScopedUnique()
        logger.info("offline sign click")
        val request = sendRequest()
        val signingAdapter = offlineSignAdapter ?: throw LocalizedException(Res.string.Error)
        val signedTransaction = signingAdapter.signOffline(
            OfflineBitcoinSignRequest(
                amount = request.amount,
                address = request.address.hex,
                memo = memo,
                feeRate = request.feeRate,
                unspentOutputs = customUnspentOutputs,
                pluginData = pluginState.pluginData,
                transactionSorting = btcBlockchainManager.transactionSortMode(adapter.blockchainType),
                rbfEnabled = !isMweb && blockchainType.rbfSupported && localStorage.rbfEnabled,
                changeToFirstInput = false,
                utxoFilters = UtxoFilters(),
            )
        )
        logger.info("offline sign success")
        return OfflineSignResult(
            signedTransaction = signedTransaction,
            amount = request.amount,
            toAddress = request.address.hex,
        )
    }

    private fun offlineSignedTransactionDraft(result: OfflineSignResult): OfflineSignedTransactionDraft =
        OfflineSignedTransactionDraft(
            wallet = wallet,
            amount = result.amount,
            fee = fee,
            toAddress = result.toAddress,
            rawHex = result.signedTransaction.rawHex,
            txHash = result.signedTransaction.txHash,
            inputOutpoints = result.signedTransaction.inputOutpoints,
        )

    private suspend fun send() = withContext(dispatcherProvider.io) {
        val logger = logger.getScopedUnique()
        logger.info("click")
        try {
            logger.info("sending tx")
            val request = sendRequest()
            if (isMwebTransaction(request.address)) {
                logger.info("mweb send")
            }

            pendingTxId = pendingRegistrar.register(pendingTransactionDraft(request))
            val sendResult = broadcastTransaction(request)
            pendingTxId?.let { pendingRegistrar.updateTxId(it, sendResult.uid) }
            completeSuccessfulSend(request.address, sendResult, logger)
        } catch (e: Throwable) {
            pendingTxId?.let { pendingRegistrar.deleteFailed(it) }
            if (e.isHardwareWalletCancelled()) {
                sendResult = null
                logger.info("user cancelled")
                return@withContext
            }
            if (HardwareWalletSupport.isReportedBySdk(e)) {
                sendResult = null
                return@withContext
            }
            logger.warning("failed", e)
            sendResult = SendResult.Failed(e.toSendCaution())
        }
    }

    private fun sendRequest(): SendRequest {
        val validAddress = addressState.validAddress
            ?: missingSendRequestValue(Res.string.send_error_address_unavailable)
        val amount = amountState.amount
            ?: missingSendRequestValue(Res.string.send_error_amount_unavailable)
        val feeRate = feeRateState.feeRate
            ?: missingSendRequestValue(Res.string.send_error_fee_rate_unavailable)
        val sdkBalance = adapterManager.getBalanceAdapterForWallet(wallet)
            ?.balanceData?.available ?: amountState.availableBalance
        ?: missingSendRequestValue(Res.string.send_error_balance_unavailable)

        return SendRequest(validAddress, amount, feeRate, sdkBalance)
    }

    private fun missingSendRequestValue(messageRes: StringResource): Nothing =
        throw LocalizedException(messageRes)

    private fun pendingTransactionDraft(request: SendRequest): PendingTransactionDraft {
        return PendingTransactionDraft(
            wallet = wallet,
            token = wallet.token,
            amount = request.amount,
            fee = fee,
            sdkBalanceAtCreation = request.sdkBalance,
            fromAddress = "",
            toAddress = request.address.hex,
            memo = memo
        )
    }

    private suspend fun broadcastTransaction(request: SendRequest): BitcoinSendResult {
        return adapter.send(
            amount = request.amount,
            address = request.address.hex,
            memo = memo,
            feeRate = request.feeRate,
            unspentOutputs = customUnspentOutputs,
            pluginData = pluginState.pluginData,
            transactionSorting = btcBlockchainManager.transactionSortMode(adapter.blockchainType),
            rbfEnabled = !isMweb && blockchainType.rbfSupported && localStorage.rbfEnabled,
            changeToFirstInput = false,
            utxoFilters = UtxoFilters()
        )
    }

    private fun completeSuccessfulSend(address: Address, result: BitcoinSendResult, logger: AppLogger) {
        val isQueued = adapter.isTransactionInSendQueue(result.canonicalHashReversedHex)

        logger.info("success, queued=$isQueued")
        onSendSuccess(address.hex)
        sendResult = if (isQueued) {
            SendResult.SentButQueued(result.uid)
        } else {
            SendResult.Sent(result.uid)
        }

        this.address?.let {
            recentAddressManager.setRecentAddress(it, blockchainType)
        }
    }
}

data class SendBitcoinUiState(
    val availableBalance: BigDecimal?,
    val amount: BigDecimal?,
    val fee: BigDecimal?,
    val feeRate: FeeRate?,
    val feeSpeed: FeeSpeedUiState?,
    val address: Address?,
    val memo: String?,
    val isMemoAvailable: Boolean,
    val lockTimeInterval: LockTimeInterval?,
    val addressError: Throwable?,
    val amountCaution: HSCaution?,
    val feeRateCaution: HSCaution?,
    val ledgerTaprootCaution: HSCaution?,
    val canBeSend: Boolean,
    val showAddressInput: Boolean,
    val utxoData: SendBitcoinModule.UtxoData?,
    val isAdvancedSettingsAvailable: Boolean,
    val isPoisonAddress: Boolean = false,
    val riskAccepted: Boolean = false,
)
