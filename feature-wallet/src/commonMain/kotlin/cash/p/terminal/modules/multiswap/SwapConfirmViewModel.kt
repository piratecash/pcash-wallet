package cash.p.terminal.modules.multiswap

import cash.p.terminal.modules.premium.AcceptedPremiumLoss
import cash.p.terminal.modules.premium.PremiumLossSheetState
import cash.p.terminal.modules.premium.PremiumSpendGuard
import cash.p.terminal.modules.premium.isOtherPremiumBalanceHidden
import cash.p.terminal.modules.premium.premiumCoin
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.orUnexpectedError
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.requiresTrezorPreparation
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.ethereum.toCautionViewItem
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.storage.PendingMultiSwapStorage
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.entities.PendingMultiSwap
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.IExactOutSwapProvider
import cash.p.terminal.modules.multiswap.providers.IFixedRateSwapProvider
import cash.p.terminal.modules.multiswap.providers.InsufficientAllowanceCaution
import cash.p.terminal.modules.multiswap.providers.OffChainSwapProvider
import cash.p.terminal.modules.multiswap.providers.SwapDepositMemoUnsupported
import cash.p.terminal.modules.multiswap.support.SwapProviderSupport
import cash.p.terminal.modules.multiswap.support.support
import cash.p.terminal.modules.multiswap.providers.isOffChain
import cash.p.terminal.modules.multiswap.providers.requiredInput
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.multiswap.sendtransaction.services.SendTransactionServiceMonero
import cash.p.terminal.modules.multiswap.sendtransaction.SwapTransactionServiceFactory
import cash.p.terminal.modules.multiswap.sendtransaction.isBeforeBroadcast
import cash.p.terminal.modules.multiswap.ui.DataField
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.modules.send.BaseSendViewModel
import cash.p.terminal.modules.send.hardwareWalletErrorMessage
import cash.p.terminal.modules.send.hardwareWalletUserMessageRes
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.isInFlightOrSent
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.network.backendswap.data.entity.BackendSwapError
import cash.p.terminal.network.changenow.data.entity.BackendChangeNowResponseError
import cash.p.terminal.network.exolix.data.entity.BackendExolixResponseError
import cash.p.terminal.network.yifi.data.entity.BackendYiFiResponseError
import cash.p.terminal.resources.Error
import cash.p.terminal.resources.EthereumTransaction_Error_InsufficientBalance_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Swap_ErrorInsufficientBalance
import cash.p.terminal.resources.swap_card_scan_failed
import cash.p.terminal.resources.swap_provider_order_failed
import cash.p.terminal.resources.swap_yifi_memo_unsupported
import cash.p.terminal.resources.unexpected_error
import cash.p.terminal.resources.unsupported_address
import cash.p.terminal.resources.unsupported_refund_address
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import co.touchlab.kermit.Logger
import io.horizontalsystems.bitcoincore.managers.SendValueErrors
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc.ResponseError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import cash.p.terminal.resources.unsupported_token
import kotlin.reflect.KClass
import cash.p.terminal.core.HardwareWalletSupport
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.wallet.IWalletManager

private val logger = Logger.withTag("SwapConfirmViewModel")

class SwapConfirmViewModel(
    private val request: SwapConfirmRequest,
    currencyManager: CurrencyManager,
    private val fiatServices: SwapConfirmFiatServices,
    val sendTransactionService: ISendTransactionService<*>,
    private val timerService: TimerService,
    private val priceImpactService: PriceImpactService,
    wallet: Wallet,
    adapterManager: IAdapterManager,
    private val dispatcherProvider: DispatcherProvider,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : BaseSendViewModel<SwapConfirmUiState>(wallet, adapterManager) {
    private val swapProvider = request.provider
    private val swapQuote = request.quote
    private val swapSettings = request.settings
    private val fiatServiceIn = fiatServices.input
    private val fiatServiceOut = fiatServices.output
    private val fiatServiceOutMin = fiatServices.outputMinimum
    private val executionMode = request.executionMode
    private val direction = request.direction
    private val requestedAmountOut = request.requestedAmountOut
    private val multiSwapLegInfo = request.multiSwapLegInfo
    private val accountId: String = wallet.account.id
    private val localStorage: TransactionSettingsStorage by inject(TransactionSettingsStorage::class.java)
    private val pendingMultiSwapStorage: PendingMultiSwapStorage by inject(PendingMultiSwapStorage::class.java)
    private val swapProviderTransactionsStorage: SwapProviderTransactionsStorage by inject(
        SwapProviderTransactionsStorage::class.java
    )

    private val premiumSpendGuard: PremiumSpendGuard by inject(PremiumSpendGuard::class.java)
    private val balanceHiddenManager: IBalanceHiddenManager by inject(IBalanceHiddenManager::class.java)
    private val uptimeProvider: UptimeProvider by inject(UptimeProvider::class.java)

    val otherPremiumBalanceHidden: Boolean
        get() = tokenIn.isOtherPremiumBalanceHidden(balanceHiddenManager)

    var completedMultiSwapId by mutableStateOf<String?>(null)
        private set

    override fun getEstimatedFee(): BigDecimal? = sendTransactionState.networkFee?.primary?.value
    override fun onSendRequested() {
        if (canSendHeldOrder()) executeSwap()
    }

    private var sendTransactionSettings: SendTransactionSettings? = null
    private val currency = currencyManager.baseCurrency
    private val tokenIn = swapQuote.tokenIn
    private val tokenOut = swapQuote.tokenOut
    private var amountIn = swapQuote.amountIn
    private var fiatIn: FiatService.State? = null
    private var fiatOut: FiatService.State? = null
    private var fiatOutMin: FiatService.State? = null

    private var loading = true
    private var timerState = timerService.stateFlow.value
    private var sendTransactionState = sendTransactionService.stateFlow.value
    private var priceImpactState = priceImpactService.stateFlow.value

    private var amountOut: BigDecimal? = null
    private var amountOutMin: BigDecimal? = null
    private var amountInMax: BigDecimal? = swapQuote.amountInMax
    private var finalQuoteCautions: List<HSCaution> = emptyList()
    private var quoteFields: List<DataField> = listOf()
    private var criticalError: String? = null
    private var finalQuoteCancelled = false
    private var fetchingFinalQuote = false
    private var swapProviderTransaction: SwapProviderTransaction? = null
    private var swapRecipientAddress: String? = null
    private var orderDeadlineMillis: Long? = null
    private var quoteAge: OnChainQuoteAge? = null
    private var settingsChangedWhileSending = false
    private var isAdvancedSettingsAvailable: Boolean = sendTransactionService.hasSettings()
    private var fetchJob: Job? = null
    // Started with each final quote, so its network reads do not eat the quote lifetime at Send.
    @Volatile
    private var premiumCheck: StartedPremiumCheck? = null
    // The check behind the loss sheet on screen: "send anyway" sends only the quote it was computed for.
    private var shownPremiumCheck: StartedPremiumCheck? = null
    // The timer tracks quote freshness, so it starts once per new quote, not on fee/balance re-emissions.
    private val quoteAwaitingTimer = AtomicBoolean(false)
    private var amountInShrinkCount = 0
    // Shrink count the installed transaction was requested with; written by fetch jobs on IO.
    private val installedTransactionShrinkCount = AtomicInteger(0)
    // The send service still holds a transaction estimated for the amount before the latest shrink.
    private val amountInShrinkPending: Boolean
        get() = installedTransactionShrinkCount.get() < amountInShrinkCount
    private var moneroPreparationJob: Job? = null
    private var moneroPreparationAutoStarted = false
    private var moneroPreparationActivity = MoneroPreparationActivity.Idle
    private var moneroPreparationError: StringResource? = null
    private val mevProtectionAvailable =
        swapProvider.mevProtectionAvailable && sendTransactionService.mevProtectionAvailable
    private val isCardOrderSigning =
        swapProvider.signsOrderWithAccountKey && wallet.account.type is AccountType.HardwareCard

    init {
        fiatServiceIn.setUp(tokenIn, amountIn)
        addCloseable(fiatServiceIn)

        fiatServiceOut.setUp(tokenOut, amountOut)
        addCloseable(fiatServiceOut)

        fiatServiceOutMin.setUp(tokenOut, amountOutMin)
        addCloseable(fiatServiceOutMin)

        viewModelScope.launch {
            fiatServiceIn.stateFlow.collect {
                fiatIn = it
                emitState()
            }
        }

        viewModelScope.launch {
            fiatServiceOut.stateFlow.collect {
                fiatOut = it
                emitState()
            }
        }

        viewModelScope.launch {
            fiatServiceOutMin.stateFlow.collect {
                fiatOutMin = it
                emitState()
            }
        }

        viewModelScope.launch {
            sendTransactionService.sendTransactionSettingsFlow.collect {
                sendTransactionSettings = it
                refetchForNewSettings()
            }
        }

        viewModelScope.launch {
            sendTransactionService.stateFlow.collect { transactionState ->
                sendTransactionState = transactionState

                loading = transactionState.loading
                shrinkAmountInIfNeeded(transactionState.availableBalance)

                emitState()
                prepareMoneroSpendIfNeeded(transactionState.moneroSpendReadiness, automatic = true)

                if (needUseTimer() && isSendable() && quoteAwaitingTimer.compareAndSet(true, false)) {
                    timerService.start(10)
                }
            }
        }

        viewModelScope.launch {
            timerService.stateFlow.collect {
                timerState = it

                emitState()
            }
        }

        viewModelScope.launch {
            priceImpactService.stateFlow.collect {
                handleUpdatedPriceImpactState(it)
            }
        }

        sendTransactionService.start(viewModelScope)
    }

    private fun refetchForNewSettings() {
        // An order ignores fee settings, and a refetch would replace the one that is about to be paid
        // or restart its signature on the device.
        val orderIgnoresSettings = swapProvider.isOffChain
        when {
            orderIgnoresSettings && fetchJob != null -> Unit
            sendResult.isInFlightOrSent -> settingsChangedWhileSending = true
            else -> fetchFinalQuote()
        }
    }

    private fun shrinkAmountInIfNeeded(availableBalance: BigDecimal?) {
        if (availableBalance == null || !shouldShrinkAmountInTo(availableBalance)) return
        // First: setAmount publishes synchronously and its collector may emit UI state.
        amountInShrinkCount++
        amountIn = availableBalance
        clearFinalQuote()
        fiatServiceIn.setAmount(amountIn)
        refresh()
    }

    // A non-positive spendable cannot be quoted: keep the amount and let the balance caution show.
    // A withdrawn order may be what lowered the balance: only the user asks for another one.
    private fun shouldShrinkAmountInTo(availableBalance: BigDecimal) =
        direction == SwapAmountDirection.In &&
            !sendResult.isInFlightOrSent &&
            !finalQuoteCancelled &&
            availableBalance.signum() > 0 &&
            availableBalance < amountIn

    private fun handleUpdatedPriceImpactState(priceImpactState: PriceImpactService.State) {
        this.priceImpactState = priceImpactState

        emitState()
    }

    override fun createState(): SwapConfirmUiState {
        val cautions = buildCautions()
        val sending = sendResult.isInFlightOrSent
        val fiatAmountIn = fiatIn.fiatOf(amountIn)
        val fiatAmountOut = fiatOut.fiatOf(amountOut)
        val priceImpact = priceImpactState.priceImpact
            ?: PriceImpactService.fiatPriceImpact(fiatAmountOut, fiatAmountIn)

        return SwapConfirmUiState(
            // Expiry matters only until the send starts: a long signature may cross the deadline.
            expiresIn = timerState.remaining.takeIf { hasCountdown && !(sending && timerState.timeout) },
            expired = (timerState.timeout || quoteAge?.isOutdated == true) && !sending,
            sending = sending,
            fixedRate = request.fixedRate,
            support = swapProviderTransaction?.support,
            // The send service may still hold the previous quote's transaction while a new one is fetched,
            // and may still report loading after the final quote failed.
            loading = fetchingFinalQuote || loading && criticalError == null && !finalQuoteCancelled,
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = amountIn,
            amountInMax = amountInMax,
            amountOut = amountOut,
            amountOutMin = amountOutMin,
            fiatAmountIn = fiatAmountIn,
            fiatAmountOut = fiatAmountOut,
            fiatAmountOutMin = fiatOutMin.fiatOf(amountOutMin),
            currency = currency,
            networkFee = sendTransactionState.networkFee,
            cautions = cautions,
            feeCaution = sendTransactionState.feeCaution.takeUnless { amountInShrinkPending },
            validQuote = !amountInShrinkPending && isSendable(cautions),
            reapprovalRequired = finalQuoteCautions.any { it is InsufficientAllowanceCaution },
            priceImpact = priceImpact,
            priceImpactLevel = PriceImpactService.priceImpactLevel(priceImpact),
            quoteFields = quoteFields,
            transactionFields = sendTransactionState.fields,
            feeDetails = sendTransactionState.feeDetails,
            criticalError = criticalError,
            finalQuoteCancelled = finalQuoteCancelled,
            isAdvancedSettingsAvailable = isAdvancedSettingsAvailable,
            mevProtectionAvailable = mevProtectionAvailable,
            mevProtectionEnabled = localStorage.swapMevProtectionEnabled && mevProtectionAvailable,
            moneroSpendReadiness = sendTransactionState.moneroSpendReadiness,
            moneroPreparationInProgress = moneroPreparationActivity == MoneroPreparationActivity.InProgress,
            moneroPreparationError = moneroPreparationError,
            moneroPreparationRetryAvailable =
                sendTransactionState.moneroSpendReadiness?.requiresTrezorPreparation() == true &&
                    moneroPreparationActivity != MoneroPreparationActivity.InProgress,
            // The recipient is set only once the order for the current quote is placed.
            tapCardAgainHintVisible = isCardOrderSigning && swapRecipientAddress != null,
            totalDebit = swapTotalDebit(
                tokenIn = tokenIn,
                amountIn = amountIn,
                amountInMax = amountInMax,
                tokenInRate = fiatIn?.rate,
                networkFee = sendTransactionState.networkFee,
                totalNativeDebit = sendTransactionState.totalNativeDebit,
            ).takeUnless { amountInShrinkPending },
        )
    }

    private fun buildCautions(): List<CautionViewItem> {
        val transactionCautions = if (amountInShrinkPending) emptyList() else sendTransactionState.cautions
        val quoteCautions = finalQuoteCautions.map(HSCaution::toCautionViewItem)
        val priceImpactCaution = listOfNotNull(
            priceImpactState.priceImpactCaution?.toCautionViewItem()
        )
        val balanceCaution = if (!amountInShrinkPending && hasInsufficientInputBalance()) {
            val text = TranslatableString.ResString(Res.string.Swap_ErrorInsufficientBalance)
            listOf(HSCaution(text).toCautionViewItem())
        } else {
            emptyList()
        }
        val criticalErrorCaution = listOfNotNull(criticalError?.let(::criticalErrorCaution))
        val maybeSentCaution = listOfNotNull(sendCaution?.toCautionViewItem())
        return transactionCautions + quoteCautions + priceImpactCaution + balanceCaution +
            criticalErrorCaution + maybeSentCaution
    }

    private fun isSendable(cautions: List<CautionViewItem> = buildCautions()): Boolean {
        val transactionSendable =
            swapProvider.isOffChain && !sendTransactionService.requiresSendableState ||
                sendTransactionState.sendable
        return transactionSendable && cautions.none { it.type == CautionViewItem.Type.Error }
    }

    private fun hasInsufficientInputBalance(): Boolean {
        val availableBalance = sendTransactionState.availableBalance ?: return false
        return requiredInput(amountIn, amountInMax) > availableBalance
    }

    private fun needUseTimer() =
        !swapProvider.isOffChain

    private val hasCountdown get() = needUseTimer() || request.fixedRate

    /**
     * The fee warning can be confirmed after the order was replaced, failed or expired.
     * On-chain quotes stay sendable past their short timer, which tracks freshness, until they are outdated.
     */
    private fun canSendHeldOrder(): Boolean {
        if (!swapProvider.isOffChain) return quoteAge?.isOutdated != true
        val deadlinePassed = orderDeadlineMillis?.let { it <= Clock.System.now().toEpochMilliseconds() } == true
        val orderHeld = !fetchingFinalQuote && criticalError == null && !finalQuoteCancelled
        return orderHeld && !timerState.timeout && !deadlinePassed
    }

    private fun FiatService.setUp(token: Token, amount: BigDecimal?) {
        setCurrency(currency)
        setToken(token)
        setAmount(amount)
    }

    fun retryMoneroPreparation() {
        prepareMoneroSpendIfNeeded(sendTransactionState.moneroSpendReadiness, automatic = false)
    }

    private fun prepareMoneroSpendIfNeeded(
        readiness: MoneroSpendReadiness?,
        automatic: Boolean,
    ) {
        if (readiness?.requiresTrezorPreparation() != true) {
            moneroPreparationAutoStarted = false
            return
        }
        if (moneroPreparationJob?.isActive == true) return
        if (automatic && moneroPreparationAutoStarted) return
        val service = sendTransactionService as? SendTransactionServiceMonero ?: return
        moneroPreparationAutoStarted = true
        moneroPreparationError = null
        moneroPreparationActivity = MoneroPreparationActivity.InProgress
        moneroPreparationJob = viewModelScope.launch {
            try {
                service.updateWithTrezor()
            } catch (error: CancellationException) {
                moneroPreparationActivity = MoneroPreparationActivity.Cancelled
                throw error
            } catch (error: Exception) {
                moneroPreparationActivity = MoneroPreparationActivity.Failed
                if (!error.isHardwareWalletCancelled()) {
                    logger.e(error) { "Monero Live Refresh failed" }
                    moneroPreparationError = error.hardwareWalletUserMessageRes()
                }
            } finally {
                if (moneroPreparationActivity == MoneroPreparationActivity.InProgress) {
                    moneroPreparationActivity = MoneroPreparationActivity.Completed
                }
                emitState()
            }
        }
        emitState()
    }

    override fun onCleared() {
        timerService.stop()
    }

    fun refresh() {
        if (sendResult.isInFlightOrSent) return
        loading = true
        emitState()

        fetchFinalQuote()
    }

    private fun fetchFinalQuote() {
        fetchJob?.cancel()
        premiumCheck?.deferred?.cancel()
        premiumCheck = null
        swapRecipientAddress = null
        settingsChangedWhileSending = false
        fetchingFinalQuote = true
        emitState()
        val shrinkCount = amountInShrinkCount
        fetchJob = viewModelScope.launch(dispatcherProvider.io) {
            try {
                val age = if (swapProvider.isOffChain) null else OnChainQuoteAge(uptimeProvider)
                val finalQuote = fetchFinalQuoteByExecutionMode()
                // On main, so a request cancelled by a newer one cannot publish its order over it.
                withContext(dispatcherProvider.main) { applyFinalQuote(finalQuote, age) }
                sendTransactionService.setSendTransactionData(finalQuote.sendTransactionData)
                installedTransactionShrinkCount.accumulateAndGet(shrinkCount, ::maxOf)

                priceImpactService.setPriceImpact(finalQuote.priceImpact?.negate(), swapProvider.title)
                startDepositDeadlineTimer(finalQuote.validUntilMillis)
                premiumCheck = startPremiumCheck()

                fetchingFinalQuote = false
                emitState()
            } catch (e: BackendChangeNowResponseError) {
                setCriticalError(e.changeNowCriticalError)
            } catch (e: BackendExolixResponseError) {
                setCriticalError(criticalErrorOf(e.message, e.error))
            } catch (e: BackendYiFiResponseError) {
                logger.w { "YiFi final quote failed: code=${e.code}, status=${e.statusCode}" }
                setCriticalError(e.yiFiCriticalError)
            } catch (e: BackendSwapError) {
                setCriticalError(criticalErrorOf(e.message, e.code))
            } catch (_: SwapDepositMemoUnsupported) {
                setCriticalError(Translator.getString(Res.string.swap_yifi_memo_unsupported))
            } catch (_: CancellationException) {
                logger.w { "fetchFinalQuote was cancelled" }
            } catch (t: Throwable) {
                if (t.isHardwareWalletCancelled()) setFinalQuoteCancelled() else setCriticalError(finalQuoteCriticalError(t))
            }
        }
    }

    private fun applyFinalQuote(finalQuote: ISwapFinalQuote, age: OnChainQuoteAge?) {
        quoteAge = age
        amountIn = finalQuote.amountIn
        amountInMax = finalQuote.amountInMax
        amountOut = finalQuote.amountOut
        amountOutMin = finalQuote.amountOutMin
        quoteFields = finalQuote.fields
        finalQuoteCautions = finalQuote.cautions
        criticalError = null
        finalQuoteCancelled = false
        swapProviderTransaction = finalQuote.swapProviderTransaction
        orderDeadlineMillis = finalQuote.validUntilMillis
        swapRecipientAddress = finalQuote.sendTransactionData.recipientAddress
            ?.takeIf { swapProvider.isOffChain && it.isNotBlank() }

        fiatServiceIn.setAmount(amountIn)
        fiatServiceOut.setAmount(amountOut)
        fiatServiceOutMin.setAmount(amountOutMin)
        quoteAwaitingTimer.set(true)
    }

    /** What the previous quote promised belongs to an order or an amount that is gone. */
    private fun clearFinalQuote() {
        amountOut = null
        amountOutMin = null
        quoteFields = emptyList()
        finalQuoteCautions = emptyList()
        swapProviderTransaction = null
        orderDeadlineMillis = null
        swapRecipientAddress = null
        onFeeWarningCancelled()

        fiatServiceOut.setAmount(null)
        fiatServiceOutMin.setAmount(null)
        priceImpactService.setPriceImpact(null, swapProvider.title)
        timerService.reset()
    }

    private fun CoroutineScope.startPremiumCheck(): StartedPremiumCheck? {
        if (tokenIn.premiumCoin() == null) return null
        val amount = amountInMax ?: amountIn
        // Off-chain, nothing comes back to this address on BSC.
        val returned = amountOutMin.takeUnless { swapProvider.isOffChain }
        val recipient = swapQuote.activeRecipientHex()
        val deferred = async {
            premiumSpendGuard.swapLossSheet(wallet.account, tokenIn, amount, tokenOut, returned, recipient)
        }
        return StartedPremiumCheck(deferred, timeSource.markNow())
    }

    /** The loss sheet for the final quote on screen; retries stale off-chain or previously failed checks. */
    suspend fun premiumLossSheet(): PremiumLossSheetState? {
        var check = premiumCheck
        if (check == null) {
            shownPremiumCheck = null
            return null
        }
        if (check.shouldRetry()) {
            val refreshed = viewModelScope.startPremiumCheck()
            if (premiumCheck === check) {
                premiumCheck = refreshed
            }
            check = refreshed ?: return null
        }
        shownPremiumCheck = check
        val sheet = check.deferred.await() ?: return null
        val accepted = request.acceptedPremiumLoss
        val recipient = swapQuote.activeRecipientHex()
        return sheet.takeUnless { accepted?.covers(it, tokenOut.tokenQuery.id, recipient) == true }
    }

    private suspend fun StartedPremiumCheck.shouldRetry(): Boolean {
        if (!deferred.isCompleted) return false
        val previous = deferred.await()
        if (previous?.kind == PremiumLossKind.UNVERIFIED || previous?.kind == PremiumLossKind.UNKNOWN_PRICE) {
            return true
        }
        return swapProvider.isOffChain && startedAt.elapsedNow() > OFF_CHAIN_CHECK_STALE_AFTER
    }

    /** The quote can be replaced, expire or turn invalid during the Premium check or its sheet. */
    fun sendIfQuoteFresh() {
        if (premiumCheck !== shownPremiumCheck || !uiState.readyToSwap) return
        onClickSendWithWarningCheck()
    }

    // Off-chain deposit orders expire server-side; on-chain quotes keep their own short timer.
    private suspend fun startDepositDeadlineTimer(validUntilMillis: Long?) {
        if (!swapProvider.isOffChain) return
        withContext(dispatcherProvider.main) {
            if (validUntilMillis == null) {
                timerService.reset()
            } else {
                val remainingSeconds = (validUntilMillis - System.currentTimeMillis()) / 1000
                timerService.start(remainingSeconds.coerceAtLeast(0))
            }
        }
    }

    private fun finalQuoteCriticalError(error: Throwable): String =
        error.swapLimitText()?.toString() ?: when (val hardwareError = error.toHardwareWalletError()) {
            // A user cancel is handled before; this is any other error reported by the card SDK.
            HardwareWalletError.Cancelled -> Translator.getString(Res.string.swap_card_scan_failed)
            is HardwareWalletError.Failed -> hardwareError.message

            null -> {
                logger.e(error) { "fetchFinalQuote error" }
                Translator.getString(Res.string.unexpected_error)
            }
        }

    private suspend fun fetchFinalQuoteByExecutionMode(): ISwapFinalQuote =
        if (request.fixedRate) fetchFixedRateFinalQuote() else when (executionMode) {
            SwapExecutionMode.ExactIn -> swapProvider.fetchFinalQuote(
                tokenIn = tokenIn,
                tokenOut = tokenOut,
                amountIn = amountIn,
                swapSettings = swapSettings,
                sendTransactionSettings = sendTransactionSettings,
                swapQuote = swapQuote,
            )

            SwapExecutionMode.NativeExactOut -> {
                val exactOutProvider = swapProvider as IExactOutSwapProvider
                exactOutProvider.fetchFinalQuoteExactOut(
                    tokenIn = tokenIn,
                    tokenOut = tokenOut,
                    amountOut = checkNotNull(requestedAmountOut),
                    swapSettings = swapSettings,
                    sendTransactionSettings = sendTransactionSettings,
                    swapQuote = swapQuote,
                )
            }
        }

    private suspend fun fetchFixedRateFinalQuote(): ISwapFinalQuote {
        val provider = checkNotNull(swapProvider as? IFixedRateSwapProvider) { "No fixed rate in ${swapProvider.id}" }
        val amount = if (executionMode == SwapExecutionMode.ExactIn) amountIn else checkNotNull(requestedAmountOut)
        return provider.fetchFixedRateFinalQuote(tokenIn, tokenOut, amount, executionMode)
    }

    private suspend fun setCriticalError(error: String) = setFinalQuoteFailed(error, cancelled = false)

    private suspend fun setFinalQuoteCancelled() = setFinalQuoteFailed(error = null, cancelled = true)

    private suspend fun setFinalQuoteFailed(error: String?, cancelled: Boolean) = withContext(dispatcherProvider.main) {
        loading = false
        fetchingFinalQuote = false
        criticalError = error
        finalQuoteCancelled = cancelled
        swapRecipientAddress = null
        if (request.fixedRate) clearFinalQuote()
        emitState()
    }

    suspend fun swap() = withContext(dispatcherProvider.default) {
        sendTransactionService.send(uiState.mevProtectionEnabled)
    }

    fun toggleMevProtection(enabled: Boolean) {
        localStorage.swapMevProtectionEnabled = enabled

        emitState()
    }

    private fun executeSwap() {
        if (!startSending()) return
        // The order being paid: nothing that happens during the send may replace it.
        val transaction = swapProviderTransaction?.copy(date = Clock.System.now().toEpochMilliseconds())
        val recipientAddress = swapRecipientAddress
        transaction?.let(::withdrawOrder)
        emitState()

        viewModelScope.launch {
            val outcome = try {
                // Leaving the screen must not drop tracking of a transaction the node may already hold.
                withContext(NonCancellable) { sendAndRecord(transaction, recipientAddress) }
            } catch (t: Throwable) {
                t.toSendResult()
            }
            // MaybeSent is on screen already, and the bookkeeping after it must not turn it into a repeatable state.
            if (sendResult !is SendResult.MaybeSent) sendResult = outcome
            // The order may be paid already, so its deadline has nothing to count down to.
            if (finalQuoteCancelled && !sendResult.isInFlightOrSent) timerService.reset()
            emitState()
            if (settingsChangedWhileSending && !sendResult.isInFlightOrSent) fetchFinalQuote()
        }
    }

    /** Until the send is known not to have left, the order may be paid: neither side may offer it again. */
    private fun withdrawOrder(order: SwapProviderTransaction) {
        val provider = swapProvider as? OffChainSwapProvider ?: return
        finalQuoteCancelled = true
        provider.onDepositStarted(order)
    }

    private suspend fun sendAndRecord(transaction: SwapProviderTransaction?, recipientAddress: String?): SendResult {
        val order = transaction?.takeIf { swapProvider.isOffChain }
        val multiSwap = (multiSwapLegInfo as? MultiSwapLegInfo.Leg1)
            ?.toPendingMultiSwap(accountId, amountOut, swapProvider.isOffChain, transaction?.transactionId)
        // Before the send: if it fails after the deposit has left, the record is all that is known of the swap.
        if (order != null) {
            swapProviderTransactionsStorage.saveAsync(order)
            multiSwap?.let { pendingMultiSwapStorage.insert(it) }
        }
        val sent = try {
            swap()
        } catch (e: TransactionMaybeSentException) {
            onMaybeSent(e)
            emitState()
            // The history knows a TON transaction by another uid, so its message hash links only the deposit.
            val recordUid = e.transactionHash.takeUnless { tokenIn.blockchainType == BlockchainType.Ton }
            SendTransactionResult.Unconfirmed(recordUid, depositLinkUid = e.transactionHash)
        } catch (t: Throwable) {
            if (order != null && t.isBeforeBroadcast()) restoreOrder(order, multiSwap)
            throw t
        }
        try {
            // First: a route left behind would offer its paid leg again.
            completeMultiSwap(multiSwap, sent)
            onTransactionCompleted(transaction, sent)
            // An unconfirmed deposit does not prove the address.
            if (sendResult !is SendResult.MaybeSent) onSendSuccess(recipientAddress)
        } catch (e: Exception) {
            // The payment is out: a record that was not saved must not make it repeatable.
            logger.w(e) { "A sent swap is not recorded" }
        }
        return sent.queuedResult ?: SendResult.Sent()
    }

    private suspend fun restoreOrder(order: SwapProviderTransaction, multiSwap: PendingMultiSwap?) {
        swapProviderTransactionsStorage.delete(order)
        multiSwap?.let { pendingMultiSwapStorage.delete(it.id) }
        finalQuoteCancelled = false
    }

    /** Null for a cancel on the device or any other Tangem error: they just reset the state. */
    private fun Throwable.toSendResult(): SendResult? {
        if (this is ResponseError.RpcError) {
            return SendResult.Failed(HSCaution(TranslatableString.PlainString(error.message.orUnexpectedError())))
        }
        return when (val hardwareError = toHardwareWalletError()) {
            HardwareWalletError.Cancelled -> null
            is HardwareWalletError.Failed ->
                SendResult.Failed(HSCaution(TranslatableString.PlainString(hardwareError.message)))
            null -> SendResult.Failed(sendFailureCaution(this))
        }
    }

    private fun sendFailureCaution(error: Throwable): HSCaution =
        if (error.cause is SendValueErrors.InsufficientUnspentOutputs) {
            HSCaution(TranslatableString.ResString(Res.string.EthereumTransaction_Error_InsufficientBalance_Title))
        } else {
            val caution = sendTransactionService.sendFailureCaution(error)
            HSCaution(TranslatableString.PlainString(caution.text.ifBlank { caution.title }))
        }

    private suspend fun completeMultiSwap(leg1Swap: PendingMultiSwap?, result: SendTransactionResult) {
        when (val legInfo = multiSwapLegInfo) {
            is MultiSwapLegInfo.Leg1 -> leg1Swap?.let {
                pendingMultiSwapStorage.insert(
                    it.copy(
                        leg1TransactionId = result.getRecordUid(),
                        // The search for the payout starts here: a slow confirmation must not let older receipts in.
                        // An unknown outcome is known only after a lookup, when the payout may be there already.
                        createdAt = if (result is SendTransactionResult.Unconfirmed) {
                            it.createdAt
                        } else {
                            Clock.System.now().toEpochMilliseconds()
                        },
                    )
                )
                completedMultiSwapId = it.id
            }

            is MultiSwapLegInfo.Leg2 -> {
                pendingMultiSwapStorage.delete(legInfo.pendingMultiSwapId)
                completedMultiSwapId = legInfo.pendingMultiSwapId
            }

            null -> Unit
        }
    }

    /** [transaction] is the order that was paid. */
    fun onTransactionCompleted(transaction: SwapProviderTransaction?, result: SendTransactionResult) {
        swapProvider.onTransactionCompleted(result)
        transaction ?: return
        val offChainProvider = swapProvider as? OffChainSwapProvider
        if (offChainProvider != null) {
            offChainProvider.onTransactionCompleted(transaction, result)
        } else {
            // On-chain provider (Thorchain/Maya) has no completion hook: finalize the record here.
            // outgoingRecordUid matches the outgoing history record; transactionId = canonical hash for status polling.
            swapProviderTransactionsStorage.save(
                transaction.copy(
                    outgoingRecordUid = result.getRecordUid(),
                    transactionId = result.getCanonicalTxHash() ?: transaction.transactionId,
                    date = System.currentTimeMillis(),
                )
            )
        }
    }

    companion object {
        private val OFF_CHAIN_CHECK_STALE_AFTER = 60.seconds

        fun provideFactory(
            quote: SwapProviderQuote,
            settings: Map<String, Any?>,
            navigation: SwapConfirmNavigation,
            hud: HudMessenger,
            direction: SwapAmountDirection = SwapAmountDirection.In,
            requestedAmountOut: BigDecimal? = null,
            multiSwapLegInfo: MultiSwapLegInfo? = null,
            acceptedPremiumLoss: AcceptedPremiumLoss? = null,
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: KClass<T>,
                extras: CreationExtras
            ): T {
                val activeWallets = getKoinInstance<IWalletManager>().activeWallets
                val wallet = activeWallets.find { it.token == quote.tokenIn }
                val sendTransactionService = createSendTransactionService(quote, wallet, navigation, hud)

                // When wallet is null the dummy service above (sendable=false)
                // prevents any swap execution while the screen navigates back.
                val assetFiatRateService: AssetFiatRateService = getKoinInstance()
                val dispatcherProvider: DispatcherProvider = getKoinInstance()
                return SwapConfirmViewModel(
                    request = SwapConfirmRequest(
                        provider = quote.provider,
                        quote = quote.swapQuote,
                        settings = settings,
                        executionMode = quote.executionMode,
                        direction = direction,
                        requestedAmountOut = requestedAmountOut,
                        multiSwapLegInfo = multiSwapLegInfo,
                        acceptedPremiumLoss = acceptedPremiumLoss,
                    ),
                    currencyManager = getKoinInstance<CurrencyManager>(),
                    fiatServices = SwapConfirmFiatServices(
                        input = FiatService(assetFiatRateService),
                        output = FiatService(assetFiatRateService),
                        outputMinimum = FiatService(assetFiatRateService),
                    ),
                    sendTransactionService = sendTransactionService,
                    timerService = TimerService(getKoinInstance()),
                    priceImpactService = PriceImpactService(),
                    wallet = wallet ?: activeWallets.first(),
                    adapterManager = getKoinInstance<IAdapterManager>(),
                    dispatcherProvider = dispatcherProvider,
                    timeSource = getKoinInstance(),
                ) as T
            }
        }

        private fun createSendTransactionService(
            quote: SwapProviderQuote,
            wallet: Wallet?,
            navigation: SwapConfirmNavigation,
            hud: HudMessenger,
        ): ISendTransactionService<*> = try {
            checkNotNull(wallet) { "Wallet not found for ${quote.tokenIn}" }
            SwapTransactionServiceFactory.create(quote.tokenIn, quote.provider)
        } catch (e: Exception) {
            hud.showError(Translator.getString(Res.string.unsupported_token))
            navigation.exitFlow()
            unavailableSendTransactionService(quote.tokenIn)
        }

        // The dummy service keeps the ViewModel inoperable while the screen navigates back after
        // a missing or unsupported wallet is detected.
        private fun unavailableSendTransactionService(token: Token) =
            object : ISendTransactionService<Nothing>(token) {
                override fun start(coroutineScope: CoroutineScope) = Unit
                override suspend fun setSendTransactionData(data: SendTransactionData) = Unit
                override fun hasSettings(): Boolean = false

                @Composable
                override fun GetSettingsContent(navigation: HSNavigation) = Unit

                override suspend fun sendTransaction(
                    mevProtectionEnabled: Boolean,
                ): SendTransactionResult = SendTransactionResult.Solana(SendResult.Sending)

                override val sendTransactionSettingsFlow: StateFlow<SendTransactionSettings>
                    get() = MutableStateFlow(SendTransactionSettings.Common)

                override fun createState() = SendTransactionServiceState(
                    availableBalance = null,
                    networkFee = null,
                    cautions = emptyList(),
                    sendable = false,
                    loading = false,
                    fields = emptyList(),
                    extraFees = emptyMap(),
                )
            }
    }
}

data class SwapConfirmRequest(
    val provider: IMultiSwapProvider,
    val quote: ISwapQuote,
    val settings: Map<String, Any?>,
    val executionMode: SwapExecutionMode = SwapExecutionMode.ExactIn,
    val direction: SwapAmountDirection = SwapAmountDirection.In,
    val requestedAmountOut: BigDecimal? = null,
    val multiSwapLegInfo: MultiSwapLegInfo? = null,
    /** The terms whose Premium loss the user already accepted on the swap form: not asked again up to it. */
    val acceptedPremiumLoss: AcceptedPremiumLoss? = null,
) {
    val fixedRate: Boolean get() = quote.fixedRate
}

/** Null while the fiat service still holds the amount of another quote, and for a zero rate: the market has no price. */
private fun FiatService.State?.fiatOf(amount: BigDecimal?): BigDecimal? =
    this?.fiatAmount?.takeIf { this.amount == amount && rate?.signum() != 0 }

private fun criticalErrorCaution(error: String): CautionViewItem = HSCaution(
    s = TranslatableString.ResString(Res.string.Error),
    type = HSCaution.Type.Error,
    description = TranslatableString.PlainString(error),
).toCautionViewItem()

private val SendTransactionResult.queuedResult: SendResult.SentButQueued?
    get() = when (this) {
        is SendTransactionResult.Btc -> if (isQueued) SendResult.SentButQueued() else null
        is SendTransactionResult.Beam -> result as? SendResult.SentButQueued
        is SendTransactionResult.ZCash -> result as? SendResult.SentButQueued
        else -> null
    }

private val BackendChangeNowResponseError.changeNowCriticalError: String
    get() = when (error) {
        BackendChangeNowResponseError.NOT_VALID_REFUND_ADDRESS -> {
            Translator.getString(Res.string.unsupported_refund_address)
        }

        BackendChangeNowResponseError.NOT_VALID_ADDRESS -> {
            Translator.getString(Res.string.unsupported_address)
        }

        else -> {
            Translator.getString(Res.string.unexpected_error)
        }
    }

private fun criticalErrorOf(vararg candidates: String?): String =
    candidates.firstOrNull { !it.isNullOrBlank() } ?: Translator.getString(Res.string.unexpected_error)

private val BackendYiFiResponseError.yiFiCriticalError: String
    get() = when (code) {
        BackendYiFiResponseError.INVALID_RECEIVE_ADDRESS -> {
            Translator.getString(Res.string.unsupported_address)
        }

        BackendYiFiResponseError.INVALID_REFUND_ADDRESS -> {
            Translator.getString(Res.string.unsupported_refund_address)
        }

        else -> {
            Translator.getString(Res.string.swap_provider_order_failed)
        }
    }

private sealed interface HardwareWalletError {
    data object Cancelled : HardwareWalletError
    class Failed(val message: String) : HardwareWalletError
}

private fun Throwable.toHardwareWalletError(): HardwareWalletError? = when {
    isHardwareWalletCancelled() || HardwareWalletSupport.isReportedBySdk(this) -> HardwareWalletError.Cancelled
    else -> hardwareWalletErrorMessage()?.let(HardwareWalletError::Failed)
}

private class StartedPremiumCheck(
    val deferred: Deferred<PremiumLossSheetState?>,
    val startedAt: TimeMark,
)

data class SwapConfirmFiatServices(
    val input: FiatService,
    val output: FiatService,
    val outputMinimum: FiatService,
)

sealed class MultiSwapLegInfo {
    data class Leg1(
        val coinUidIn: String,
        val blockchainTypeIn: String,
        val tokenQueryIdIn: String?,
        val amountIn: BigDecimal,
        val coinUidIntermediate: String,
        val blockchainTypeIntermediate: String,
        val tokenQueryIdIntermediate: String?,
        val coinUidOut: String,
        val blockchainTypeOut: String,
        val tokenQueryIdOut: String?,
        val leg1ProviderId: String,
        val leg2ProviderId: String,
        val leg2IsOffChain: Boolean,
        val expectedAmountOut: BigDecimal,
    ) : MultiSwapLegInfo() {

        @OptIn(ExperimentalUuidApi::class)
        internal fun toPendingMultiSwap(
            accountId: String,
            amountOut: BigDecimal?,
            isOffChain: Boolean,
            orderId: String?,
        ) = PendingMultiSwap(
            id = Uuid.random().toString(),
            accountId = accountId,
            createdAt = Clock.System.now().toEpochMilliseconds(),
            coinUidIn = coinUidIn,
            blockchainTypeIn = blockchainTypeIn,
            tokenQueryIdIn = tokenQueryIdIn,
            amountIn = amountIn,
            coinUidIntermediate = coinUidIntermediate,
            blockchainTypeIntermediate = blockchainTypeIntermediate,
            tokenQueryIdIntermediate = tokenQueryIdIntermediate,
            coinUidOut = coinUidOut,
            blockchainTypeOut = blockchainTypeOut,
            tokenQueryIdOut = tokenQueryIdOut,
            leg1ProviderId = leg1ProviderId,
            leg1IsOffChain = isOffChain,
            leg1TransactionId = null,
            leg1AmountOut = amountOut,
            leg1Status = PendingMultiSwap.STATUS_EXECUTING,
            leg1ProviderTransactionId = orderId?.takeIf { it.isNotBlank() },
            leg2ProviderId = leg2ProviderId,
            leg2IsOffChain = leg2IsOffChain,
            leg2TransactionId = null,
            leg2AmountOut = null,
            leg2Status = PendingMultiSwap.STATUS_PENDING,
            expectedAmountOut = expectedAmountOut,
        )
    }

    data class Leg2(
        val pendingMultiSwapId: String,
    ) : MultiSwapLegInfo()
}

data class SwapConfirmUiState(
    val expiresIn: Long?,
    val expired: Boolean,
    val loading: Boolean,
    val tokenIn: Token,
    val tokenOut: Token,
    val amountIn: BigDecimal,
    val amountInMax: BigDecimal?,
    val amountOut: BigDecimal?,
    val amountOutMin: BigDecimal?,
    val fiatAmountIn: BigDecimal?,
    val fiatAmountOut: BigDecimal?,
    val fiatAmountOutMin: BigDecimal?,
    val currency: Currency,
    val networkFee: SendModule.AmountData?,
    val cautions: List<CautionViewItem>,
    val feeCaution: CautionViewItem?,
    val validQuote: Boolean,
    val reapprovalRequired: Boolean,
    val priceImpact: BigDecimal?,
    val priceImpactLevel: PriceImpactLevel?,
    val quoteFields: List<DataField>,
    val transactionFields: List<DataField>,
    val criticalError: String?,
    var isAdvancedSettingsAvailable: Boolean,
    val mevProtectionAvailable: Boolean,
    val mevProtectionEnabled: Boolean,
    val moneroSpendReadiness: MoneroSpendReadiness? = null,
    val moneroPreparationInProgress: Boolean = false,
    val moneroPreparationError: StringResource? = null,
    val moneroPreparationRetryAvailable: Boolean = false,
    val feeDetails: List<DataField> = emptyList(),
    val tapCardAgainHintVisible: Boolean = false,
    val finalQuoteCancelled: Boolean = false,
    val totalDebit: SwapTotalDebit? = null,
    val fixedRate: Boolean = false,
    /** Known once the order exists. */
    val support: SwapProviderSupport? = null,
    /** A send runs or has succeeded: the held quote must not be replaced any more. */
    val sending: Boolean = false,
) {
    /** Which confirm button the quote calls for. */
    val quoteStatus: SwapQuoteStatus
        get() = when {
            sending -> SwapQuoteStatus.Sending
            loading -> SwapQuoteStatus.Loading
            criticalError != null || finalQuoteCancelled -> SwapQuoteStatus.Failed
            moneroSpendReadiness != null && moneroSpendReadiness != MoneroSpendReadiness.Ready ->
                SwapQuoteStatus.MoneroNotReady
            !validQuote -> SwapQuoteStatus.Invalid
            expired -> SwapQuoteStatus.Expired
            else -> SwapQuoteStatus.Ready
        }

    val hasRequiredQuoteData: Boolean get() = amountOut != null && networkFee != null

    /** The quote conditions under which the screen shows an enabled Swap button. */
    val readyToSwap: Boolean get() = quoteStatus == SwapQuoteStatus.Ready && hasRequiredQuoteData
}

enum class SwapQuoteStatus { Sending, Loading, Failed, MoneroNotReady, Invalid, Expired, Ready }

private enum class MoneroPreparationActivity {
    Idle,
    InProgress,
    Completed,
    Failed,
    Cancelled,
}
