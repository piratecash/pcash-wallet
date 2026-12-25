package cash.p.terminal.modules.evmfee.eip1559

import cash.p.terminal.data.repository.Eip1559FeeHistory.BLOCKS_COUNT
import cash.p.terminal.data.repository.Eip1559FeeHistory.REWARD_PERCENTILE
import cash.p.terminal.data.repository.Eip1559FeeHistory.recommendedBaseFee
import cash.p.terminal.data.repository.Eip1559FeeHistory.recommendedGasPrice
import cash.p.terminal.data.repository.Eip1559FeeHistory.recommendedPriorityFee
import cash.p.terminal.data.repository.hasOptionalPriorityFee
import cash.p.terminal.wallet.Warning
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.modules.evmfee.Bound
import cash.p.terminal.modules.evmfee.FeeSettingsError
import cash.p.terminal.modules.evmfee.FeeSettingsWarning
import cash.p.terminal.modules.evmfee.GasPriceInfo
import cash.p.terminal.modules.evmfee.IEvmGasPriceService
import io.horizontalsystems.ethereumkit.core.eip1559.Eip1559GasPriceProvider
import io.horizontalsystems.ethereumkit.core.eip1559.FeeHistory
import io.horizontalsystems.ethereumkit.models.Chain
import io.horizontalsystems.ethereumkit.models.DefaultBlockParameter
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.reactivex.Flowable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.rx2.await
import java.math.BigDecimal
import kotlin.math.max
import kotlin.math.min

class Eip1559GasPriceService(
    private val gasProvider: Eip1559GasPriceProvider,
    private val refreshSignalFlowable: Flowable<Long>,
    private val chain: Chain,
    minGasPrice: GasPrice.Eip1559? = null,
    private val initialGasPrice: GasPrice.Eip1559? = null
) : IEvmGasPriceService() {

    private val coroutineScope = CoroutineScope(Dispatchers.Default)
    private var syncJob: Job? = null

    private val minBaseFee: Long? = minGasPrice?.let { it.maxFeePerGas - it.maxPriorityFeePerGas }
    private val minPriorityFee: Long? = minGasPrice?.maxPriorityFeePerGas

    private val overpricingBound = Bound.Multiplied(BigDecimal(1.5))
    private val optionalTipOverpricingBound = Bound.Multiplied(BigDecimal(10))
    private val riskOfStuckBound = Bound.Multiplied(BigDecimal(1))

    private var recommendedGasPrice: GasPrice.Eip1559? = null

    private var state: DataState<GasPriceInfo> = DataState.Loading

    override fun createState() = state

    private var recommendedGasPriceSelected = true

    var currentBaseFee: Long? = null
        private set

    var currentPriorityFee: Long? = null
        private set

    override fun start() {
        if (initialGasPrice != null) {
            setGasPrice(initialGasPrice.maxFeePerGas, initialGasPrice.maxPriorityFeePerGas)
        } else {
            setRecommended()
        }

        coroutineScope.launch {
            refreshSignalFlowable.asFlow().collect {
                launchSyncRecommended()
            }
        }
    }

    override fun setRecommended() {
        recommendedGasPriceSelected = true

        val recommendedGasPrice = recommendedGasPrice

        if (recommendedGasPrice == null) {
            reloadRecommended()
        } else {
            state = DataState.Success(
                GasPriceInfo(
                    gasPrice = recommendedGasPrice,
                    gasPriceDefault = recommendedGasPrice,
                    default = true,
                    warnings = listOf(),
                    errors = listOf()
                )
            )

            emitState()
        }
    }

    // An Error state carries no price any more, so the recommended one is the only value to recover to.
    override fun retry() {
        if (state !is DataState.Error) return

        recommendedGasPriceSelected = true
        reloadRecommended()
    }

    private fun reloadRecommended() {
        state = DataState.Loading
        emitState()
        launchSyncRecommended()
    }

    fun setGasPrice(maxFee: Long, priorityFee: Long) {
        recommendedGasPriceSelected = false

        val newGasPrice = GasPrice.Eip1559(maxFee, priorityFee)
        state = validatedGasPriceInfoState(newGasPrice)

        emitState()
    }

    fun setPriorityFee(maxFee: Long, priorityFee: Long) {
        // The kit encodes a negative value as a huge positive fee.
        val tip = priorityFee.coerceAtLeast(0)
        setGasPrice(if (chain.hasOptionalPriorityFee) maxFeeWithTip(maxFee, tip) else maxFee, tip)
    }

    // A dApp price comes without a recommendation: its cap grows only when the tip does not fit in.
    private fun maxFeeWithTip(currentMaxFee: Long, tip: Long): Long =
        recommendedGasPrice?.let { it.maxFeePerGas + tip }
            ?: max(initialGasPrice?.maxFeePerGas ?: currentMaxFee, tip)

    private fun validatedGasPriceInfoState(gasPrice: GasPrice): DataState<GasPriceInfo> {
        return try {
            DataState.Success(validatedGasPriceInfo(gasPrice))
        } catch (error: Throwable) {
            DataState.Error(error)
        }
    }

    @Throws
    private fun validatedGasPriceInfo(gasPrice: GasPrice): GasPriceInfo {
        val gasPriceEip1559 = (gasPrice as? GasPrice.Eip1559)
            ?: throw FeeSettingsError.InvalidGasPriceType("Expected EIP1559, received Legacy")

        val recommendedGasPrice = recommendedGasPrice
        val warnings = mutableListOf<Warning>()
        val errors = mutableListOf<Throwable>()

        if (recommendedGasPrice != null) {
            val recommendedBaseFee = recommendedGasPrice.maxFeePerGas - recommendedGasPrice.maxPriorityFeePerGas
            val tip = min(gasPriceEip1559.maxFeePerGas - recommendedBaseFee, gasPriceEip1559.maxPriorityFeePerGas)

            when {
                tip < riskOfStuckBound.calculate(recommendedGasPrice.maxPriorityFeePerGas) -> {
                    warnings.add(FeeSettingsWarning.RiskOfGettingStuck)
                }

                tip > overpricingLimit(recommendedBaseFee, recommendedGasPrice.maxPriorityFeePerGas) -> {
                    warnings.add(FeeSettingsWarning.Overpricing)
                }
            }
        }

        return GasPriceInfo(
            gasPrice = gasPriceEip1559,
            gasPriceDefault = recommendedGasPrice ?: gasPriceEip1559,
            default = recommendedGasPriceSelected,
            warnings = warnings,
            errors = errors
        )
    }

    private fun overpricingLimit(recommendedBaseFee: Long, recommendedPriorityFee: Long) =
        if (chain.hasOptionalPriorityFee) {
            optionalTipOverpricingBound.calculate(recommendedBaseFee)
        } else {
            overpricingBound.calculate(recommendedPriorityFee)
        }

    // A newer fetch supersedes the previous one, so a slower stale result cannot overwrite it.
    private fun launchSyncRecommended() {
        syncJob?.cancel()
        syncJob = coroutineScope.launch { syncRecommended() }
    }

    private suspend fun syncRecommended() {
        try {
            val feeHistory =
                gasProvider.feeHistorySingle(BLOCKS_COUNT, DefaultBlockParameter.Latest, REWARD_PERCENTILE).await()
            currentCoroutineContext().ensureActive()
            handle(feeHistory)
        } catch (e: CancellationException) {
            throw e
        } catch (error: Throwable) {
            currentCoroutineContext().ensureActive()
            handle(error)
        }
    }

    private fun handle(error: Throwable) {
        currentBaseFee = null
        currentPriorityFee = null
        state = DataState.Error(error)

        emitState()
    }

    private fun handle(feeHistory: FeeHistory) {
        val baseFee = recommendedBaseFee(feeHistory, minBaseFee)
        currentBaseFee = baseFee

        val priorityFee = recommendedPriorityFee(chain, feeHistory, minPriorityFee)
        currentPriorityFee = priorityFee

        val newRecommendGasPrice = recommendedGasPrice(baseFee, priorityFee)

        recommendedGasPrice = newRecommendGasPrice

        if (recommendedGasPriceSelected) {
            state = validatedGasPriceInfoState(newRecommendGasPrice)
        } else {
            state.dataOrNull?.let {
                state = validatedGasPriceInfoState(it.gasPrice)
            }
        }

        emitState()
    }
}
