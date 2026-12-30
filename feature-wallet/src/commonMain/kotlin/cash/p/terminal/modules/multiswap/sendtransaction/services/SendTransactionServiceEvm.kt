package cash.p.terminal.modules.multiswap.sendtransaction.services

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.core.OfflineEvmSignRequest
import cash.p.terminal.core.adapters.BaseEvmAdapter
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.ethereum.CautionViewItemFactory
import cash.p.terminal.core.ethereum.EvmCoinServiceFactory
import cash.p.terminal.core.EvmError
import cash.p.terminal.core.convertedError
import cash.p.terminal.core.isNative
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.settleFailed
import cash.p.terminal.core.managers.PreparedEvmTransaction
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.modules.evmfee.Cautions
import cash.p.terminal.modules.evmfee.FeeSettingsError
import cash.p.terminal.modules.evmfee.Eip1559FeeSettings
import cash.p.terminal.modules.evmfee.EvmCommonGasDataService
import cash.p.terminal.modules.evmfee.EvmFeeModule
import cash.p.terminal.modules.evmfee.EvmFeeService
import cash.p.terminal.modules.evmfee.EvmSettingsInput
import cash.p.terminal.modules.evmfee.IEvmGasPriceService
import cash.p.terminal.modules.evmfee.LegacyFeeSettings
import cash.p.terminal.modules.evmfee.eip1559.Eip1559FeeSettingsViewModel
import cash.p.terminal.modules.evmfee.eip1559.Eip1559GasPriceService
import cash.p.terminal.modules.evmfee.legacy.LegacyFeeSettingsViewModel
import cash.p.terminal.modules.evmfee.legacy.LegacyGasPriceService
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.multiswap.ui.DataField
import cash.p.terminal.modules.multiswap.ui.DataFieldNonce
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.modules.send.evm.settings.SendEvmNonceService
import cash.p.terminal.modules.send.evm.settings.SendEvmNonceViewModel
import cash.p.terminal.modules.send.evm.settings.SendEvmSettingsModule
import cash.p.terminal.modules.send.evm.settings.SendEvmSettingsService
import cash.p.terminal.modules.send.evm.settings.SendEvmSettingsViewModel
import cash.p.terminal.resources.Button_Reset
import cash.p.terminal.resources.Res
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.getMaxSendableBalance
import io.horizontalsystems.ethereumkit.core.LegacyGasPriceProvider
import io.horizontalsystems.ethereumkit.core.eip1559.Eip1559GasPriceProvider
import io.horizontalsystems.ethereumkit.decorations.TransactionDecoration
import io.horizontalsystems.ethereumkit.models.FullTransaction
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.reactivex.Flowable
import org.koin.java.KoinJavaComponent.inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.BigInteger
import cash.p.terminal.resources.SendEvmSettings_Nonce
import cash.p.terminal.resources.SendEvmSettings_Nonce_Info
import cash.p.terminal.resources.SendEvmSettings_Title
import cash.p.terminal.resources.ic_back
import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.wallet.MarketKitWrapper
import io.horizontalsystems.core.CurrencyManager

/** Asked between signing, which may wait for a hardware wallet, and the broadcast; throws to stop it. */
fun interface BroadcastGuard {
    fun beforeBroadcast(prepared: PreparedEvmTransaction)
}

class SendTransactionServiceEvm(
    token: Token,
    initialGasPrice: GasPrice? = null,
    initialNonce: Long? = null,
    private val ignoreMevErrors: Boolean = false,
    private val evmKitWrapper: EvmKitWrapper = checkNotNull(
        getKoinInstance<EvmBlockchainManager>().getEvmKitManager(token.blockchainType).evmKitWrapper
    ) { "EVM kit is not running for ${token.blockchainType.uid}" },
    private val broadcastGuard: BroadcastGuard? = null,
) : ISendTransactionService<BaseEvmAdapter>(token) {
    private val gasPriceService: IEvmGasPriceService by lazy {
        val evmKit = evmKitWrapper.evmKit
        if (evmKit.chain.isEIP1559Supported) {
            val gasPriceProvider = Eip1559GasPriceProvider(evmKit)
            Eip1559GasPriceService(
                gasProvider = gasPriceProvider,
                refreshSignalFlowable = Flowable.empty(),
                chain = evmKit.chain,
                initialGasPrice = initialGasPrice as? GasPrice.Eip1559
            )
        } else {
            val gasPriceProvider = LegacyGasPriceProvider(evmKit)
            LegacyGasPriceService(
                gasPriceProvider = gasPriceProvider,
                initialGasPrice = (initialGasPrice as? GasPrice.Legacy)?.legacyGasPrice
            )
        }
    }
    private val feeService by lazy {
        val gasDataService = EvmCommonGasDataService.instance(
            evmKitWrapper.evmKit,
            evmKitWrapper.blockchainType
        )
        EvmFeeService(evmKitWrapper.evmKit, gasPriceService, gasDataService)
    }
    private val coinServiceFactory by lazy {
        EvmCoinServiceFactory(
            getKoinInstance<EvmBlockchainManager>().getBaseToken(token.blockchainType)!!,
            getKoinInstance<MarketKitWrapper>(),
            getKoinInstance<CurrencyManager>(),
            getKoinInstance<ICoinManager>()
        )
    }
    private val nonceService by lazy {
        SendEvmNonceService(evmKitWrapper.evmKit, initialNonce)
    }
    private val settingsService by lazy { SendEvmSettingsService(feeService, nonceService) }
    private val pendingRegistrar: PendingTransactionRegistrar by inject(PendingTransactionRegistrar::class.java)
    private var sendAmount: BigDecimal? = null

    private val baseCoinService = coinServiceFactory.baseCoinService
    private val cautionViewItemFactory by lazy { CautionViewItemFactory(baseCoinService, numberFormatter) }

    private val _sendTransactionSettingsFlow = MutableStateFlow(
        SendTransactionSettings.Evm(null, evmKitWrapper.evmKit.receiveAddress)
    )
    override val sendTransactionSettingsFlow = _sendTransactionSettingsFlow.asStateFlow()
    override val mevProtectionAvailable = evmKitWrapper.merkleTransactionAdapter != null

    private var transaction: SendEvmSettingsService.Transaction? = null
    @Volatile
    private var requestedData: TransactionData? = null
    private var feeAmountData: SendModule.AmountData? = null
    private var cautions: List<CautionViewItem> = listOf()
    private var sendable = false
    private var loading = true
    private var retryAvailable = false
    private var fields = listOf<DataField>()

    override fun createState() = SendTransactionServiceState(
        availableBalance = tryOrNull {
            spendableWithCurrentEstimate() ?: adapterManager.getMaxSendableBalance(wallet, adapter.maxSpendableBalance)
        },
        networkFee = feeAmountData,
        cautions = cautions,
        sendable = sendable,
        loading = loading,
        fields = fields,
        extraFees = extraFees,
        retryAvailable = retryAvailable
    )

    // Balance minus everything the current estimate debits besides the amount, so the swap input can shrink to fit.
    private fun spendableWithCurrentEstimate(): BigDecimal? {
        if (!token.type.isNative) return null
        val transaction = transaction ?: return null
        val amount = sendAmount ?: return null
        val balance = evmKitWrapper.evmKit.accountState?.balance ?: return null
        val amountWei = amount.movePointRight(token.decimals).toBigInteger()
        val valueBeyondAmount = (transaction.transactionData.value - amountWei).max(BigInteger.ZERO)
        val spendable = (balance - transaction.gasData.fee - valueBeyondAmount).max(BigInteger.ZERO)
        return adapterManager.getMaxSendableBalance(wallet, BigDecimal(spendable, token.decimals))
    }

    override fun start(coroutineScope: CoroutineScope) {
        gasPriceService.start()
        feeService.start()

        coroutineScope.launch {
            gasPriceService.stateFlow.collect { gasPriceState ->
                _sendTransactionSettingsFlow.update {
                    SendTransactionSettings.Evm(
                        gasPriceState.dataOrNull,
                        evmKitWrapper.evmKit.receiveAddress
                    )
                }
            }
        }
        coroutineScope.launch {
            settingsService.start()
        }
        coroutineScope.launch(Dispatchers.Default) {
            nonceService.start()
        }
        coroutineScope.launch {
            settingsService.stateFlow.collect { transactionState ->
                handleTransactionState(transactionState)
            }
        }
        coroutineScope.launch {
            nonceService.stateFlow.collect { nonceState ->
                handleNonceState(nonceState)
            }
        }
    }

    private fun handleNonceState(nonceState: DataState<SendEvmNonceService.State>) {
        fields = emptyList()

        nonceState.dataOrNull?.let {
            if (!it.default || it.fixed) {
                fields = listOf(DataFieldNonce(it.nonce))
            }
        }

        emitState()
    }

    private fun handleTransactionState(transactionState: DataState<SendEvmSettingsService.Transaction>) {
        // A late estimate for replaced data must neither become sendable nor discard the current one.
        if (transactionState is DataState.Success && !transactionState.data.isForRequestedData()) return
        loading = transactionState.loading
        retryAvailable = transactionState is DataState.Error
        transaction = transactionState.dataOrNull
        feeAmountData = transaction?.let {
            baseCoinService.amountData(
                it.gasData.estimatedFee,
                it.gasData.isSurcharged
            )
        }
        cautions = listOf()
        sendable = false

        when (transactionState) {
            is DataState.Error -> {
                val error = transactionState.error
                val errorsToShow = if (ignoreMevErrors && isMevRelatedError(error)) {
                    listOf()
                } else {
                    listOf(error)
                }

                cautions = cautionViewItemFactory.cautionViewItems(
                    listOf(),
                    errorsToShow.filterNot { !token.type.isNative && it is FeeSettingsError.InsufficientBalance }
                )
            }

            is DataState.Success -> {
                val errors = transactionState.data.errors
                    .filter { !ignoreMevErrors || !isMevRelatedError(it) }
                cautions = cautionViewItemFactory.cautionViewItems(
                    transactionState.data.warnings,
                    errors.filterNot { !token.type.isNative && it is FeeSettingsError.InsufficientBalance }
                )
                sendable = errors.isEmpty()
            }

            DataState.Loading -> {
            }
        }

        emitState()
    }

    private fun SendEvmSettingsService.Transaction.isForRequestedData() = estimatedFor === requestedData

    /**
     * Checks if the error is related to MEV protection
     */
    private fun isMevRelatedError(error: Throwable): Boolean {
        return error.message?.contains("merkle.io", ignoreCase = true) == true
    }

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.Evm)

        sendAmount = data.amount
        requestedData = data.transactionData
        handleTransactionState(DataState.Loading)
        feeService.setGasLimit(data.gasLimit)
        feeService.setTransactionData(data.transactionData)

        setExtraFeesMap(data.feesMap)
    }

    suspend fun retry() = settingsService.retry()

    override suspend fun sendTransaction(mevProtectionEnabled: Boolean): SendTransactionResult {
        val transaction = requireValidTransaction()

        var pendingTxId: String? = null
        try {
            pendingTxId = sendAmount?.let { registerPending(it, transaction) }
            return SendTransactionResult.Evm(
                signAndBroadcast(transaction.toSignRequest(), mevProtectionEnabled, pendingTxId)
            )
        } catch (e: Throwable) {
            pendingRegistrar.settleFailed(pendingTxId, e)
            throw e
        }
    }

    fun requireOnline() = offlineOperationGate.requireOnline(wallet)

    /** Signs exactly [request], whatever the current settings are, and broadcasts it again. */
    suspend fun resend(request: OfflineEvmSignRequest) {
        requireOnline()
        signAndBroadcast(request)
    }

    private suspend fun signAndBroadcast(
        request: OfflineEvmSignRequest,
        mevProtectionEnabled: Boolean = false,
        pendingTxId: String? = null,
    ): FullTransaction {
        val prepared = evmKitWrapper.prepare(
            request.transactionData,
            request.gasPrice,
            request.gasLimit,
            request.nonce,
            mevProtectionEnabled
        )
        broadcastGuard?.beforeBroadcast(prepared)
        try {
            // A lost RPC response still leaves the transaction on-chain, so mark it while the
            // hash is already final. The broadcast result may identify another transaction.
            markTransactionCreated(prepared.hash)

            val fullTransaction = evmKitWrapper.broadcast(prepared)

            pendingTxId?.let { pendingRegistrar.updateTxId(it, prepared.hash) }
            return fullTransaction
        } catch (e: Throwable) {
            // The signed transaction may have reached the network: a re-confirm must reuse its nonce.
            // Pin it first so a failing cleanup in the caller cannot skip it.
            nonceService.fixNonce(prepared.rawTransaction.nonce)
            throw e
        }
    }

    private suspend fun registerPending(
        amount: BigDecimal,
        transaction: SendEvmSettingsService.Transaction,
    ): String {
        val sdkBalance = adapterManager.getBalanceAdapterForWallet(wallet)
            ?.balanceData?.available ?: adapter.maxSpendableBalance
        val draft = PendingTransactionDraft(
            wallet = wallet,
            token = wallet.token,
            amount = amount,
            fee = if (token.type.isNative) BigDecimal(
                transaction.gasData.estimatedFee, feeToken.decimals
            ) else null,
            sdkBalanceAtCreation = sdkBalance,
            fromAddress = evmKitWrapper.evmKit.receiveAddress.eip55,
            toAddress = transaction.transactionData.to.eip55,
            nonce = transaction.nonce
        )
        return pendingRegistrar.register(draft)
    }

    fun offlineSignRequest(): OfflineEvmSignRequest = requireValidTransaction().toSignRequest()

    private fun SendEvmSettingsService.Transaction.toSignRequest() = OfflineEvmSignRequest(
        transactionData = transactionData,
        gasPrice = gasData.gasPrice,
        gasLimit = gasData.gasLimit,
        nonce = nonce,
    )

    private fun requireValidTransaction(): SendEvmSettingsService.Transaction {
        val transaction = checkNotNull(transaction) { "Transaction is empty" }
        check(transaction.isForRequestedData()) { "Transaction was estimated for replaced data" }
        if (transaction.errors.isNotEmpty()) {
            throw IllegalStateException(transaction.errors.firstOrNull()?.cause)
        }
        return transaction
    }

    fun decorate(transactionData: TransactionData): TransactionDecoration? {
        return evmKitWrapper.evmKit.decorate(transactionData)
    }

    fun fixNonce(nonce: Long) {
        nonceService.fixNonce(nonce)
    }

    override fun hasSettings() = true

    // Only the funds case has its own text; other HTTP replies keep the node's short message.
    override fun sendFailureCaution(error: Throwable) =
        createCaution(error.convertedError.takeIf { it == EvmError.InsufficientBalanceWithFee } ?: error)

    @Composable
    override fun GetSettingsContent(navigation: HSNavigation) {
        val nonceViewModel = viewModel<SendEvmNonceViewModel>(initializer = {
            SendEvmNonceViewModel(nonceService)
        })

        val feeSettingsViewModel = viewModel<ViewModel>(initializer = {
            EvmFeeModule.feeSettingsViewModel(
                feeService,
                gasPriceService,
                baseCoinService
            )
        })
        val sendSettingsViewModel = viewModel<SendEvmSettingsViewModel>(initializer = {
            SendEvmSettingsModule.viewModel(settingsService, baseCoinService)
        })
        SendEvmFeeSettingsScreen(
            viewModel = sendSettingsViewModel,
            feeSettingsViewModel = feeSettingsViewModel,
            nonceViewModel = nonceViewModel,
            navigation = navigation
        )
    }
}

@Composable
fun SendEvmFeeSettingsScreen(
    viewModel: SendEvmSettingsViewModel,
    feeSettingsViewModel: ViewModel,
    nonceViewModel: SendEvmNonceViewModel,
    navigation: HSNavigation
) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .fillMaxSize()
            .background(color = ComposeAppTheme.colors.backgroundBase)
    ) {
        AppBar(
            title = stringResource(Res.string.SendEvmSettings_Title),
            navigationIcon = {
                HsIconButton(onClick = { navigation.navigateUpSafely() }) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_back),
                        contentDescription = "back button",
                        tint = ComposeAppTheme.colors.brandDefault
                    )
                }
            },
            menuItems = listOf(
                MenuItem(
                    title = TranslatableString.ResString(Res.string.Button_Reset),
                    enabled = !viewModel.isRecommendedSettingsSelected,
                    onClick = { viewModel.onClickReset() }
                )
            )
        )

        when (feeSettingsViewModel) {
            is LegacyFeeSettingsViewModel -> {
                LegacyFeeSettings(feeSettingsViewModel)
            }

            is Eip1559FeeSettingsViewModel -> {
                Eip1559FeeSettings(feeSettingsViewModel)
            }
        }

        val nonceUiState = nonceViewModel.uiState
        if (nonceUiState.showInSettings) {
            Spacer(modifier = Modifier.height(24.dp))
            EvmSettingsInput(
                title = stringResource(Res.string.SendEvmSettings_Nonce),
                info = stringResource(Res.string.SendEvmSettings_Nonce_Info),
                value = nonceUiState.nonce?.toBigDecimal() ?: BigDecimal.ZERO,
                decimals = 0,
                warnings = nonceUiState.warnings,
                errors = nonceUiState.errors,
                onValueChange = {
                    nonceViewModel.onEnterNonce(it.toLong())
                },
                onClickIncrement = nonceViewModel::onIncrementNonce,
                onClickDecrement = nonceViewModel::onDecrementNonce
            )
        }

        Cautions(viewModel.cautions)

        Spacer(modifier = Modifier.height(32.dp))
    }
}
