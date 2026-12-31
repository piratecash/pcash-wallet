package cash.p.terminal.modules.send.bitcoin

import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.providers.FeeRates
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.core.providers.FeeSpeedRates
import cash.p.terminal.core.providers.feeRatesAttempts
import cash.p.terminal.modules.send.SendErrorFetchFeeRateFailed
import cash.p.terminal.modules.send.SendErrorLowFee
import cash.p.terminal.modules.send.SendWarningRiskOfGettingStuck
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update

/** With [speedsEnabled] off the rate starts at the recommended whole number even where speeds exist. */
class SendBitcoinFeeRateService(
    private val feeRateProvider: IFeeRateProvider,
    private val dispatcherProvider: DispatcherProvider,
    private val speedsEnabled: Boolean,
) {
    val feeRateChangeable = feeRateProvider.feeRateChangeable

    private var feeRates: FeeRates? = null
    private var feeRate: FeeRate? = null
    private var loadFailed = false

    /** Null while the rate is typed by hand or there is nothing to choose from. */
    private var selectedSpeed: FeeSpeed? = null

    private val _stateFlow = MutableStateFlow(
        State(
            feeRate = null,
            feeRateCaution = null,
            canBeSend = false,
            isRecommended = true,
            speeds = null,
            selectedSpeed = null,
        )
    )
    val stateFlow = _stateFlow.asStateFlow()

    suspend fun start() {
        feeRateProvider.feeRatesAttempts(dispatcherProvider.io)
            // A swap may have set its own rates meanwhile.
            .takeWhile { feeRates == null }
            .collect { loaded ->
                if (loaded != null) setLoaded(loaded) else loadFailed = true
                // A rate typed while the network ones were loading stays.
                if (feeRate == null) reset() else emitState()
            }
    }

    fun setRecommendedAndMin(recommended: FeeRate, minimum: FeeRate) {
        setLoaded(FeeRates(recommended, minimum))
        reset()
    }

    fun setSpeed(speed: FeeSpeed) {
        feeRate = feeRates?.speeds?.get(speed) ?: return
        selectedSpeed = speed

        emitState()
    }

    fun setFeeRate(v: FeeRate) {
        feeRate = v
        selectedSpeed = null

        emitState()
    }

    fun reset() {
        selectedSpeed = defaultSpeed()
        feeRate = defaultFeeRate()

        emitState()
    }

    private fun setLoaded(rates: FeeRates) {
        feeRates = if (speedsEnabled) rates else rates.copy(speeds = null)
    }

    private fun defaultSpeed() = FeeSpeed.Standard.takeIf { feeRates?.speeds != null }

    private fun defaultFeeRate() = feeRates?.let { it.speeds?.standard ?: it.recommended }

    private fun emitState() {
        _stateFlow.update {
            State(
                feeRate = feeRate,
                feeRateCaution = feeRateCaution(),
                canBeSend = feeRate != null,
                isRecommended = feeRate == defaultFeeRate() && selectedSpeed == defaultSpeed(),
                speeds = feeRates?.speeds,
                selectedSpeed = selectedSpeed,
            )
        }
    }

    private fun feeRateCaution(): HSCaution? {
        val feeRate = feeRate ?: return SendErrorFetchFeeRateFailed.takeIf { loadFailed }
        return feeRates?.cautionFor(feeRate)
    }

    /** @property feeRate null while it is being loaded, failed attempts included */
    data class State(
        val feeRate: FeeRate?,
        val feeRateCaution: HSCaution?,
        val canBeSend: Boolean,
        val isRecommended: Boolean,
        val speeds: FeeSpeedRates?,
        val selectedSpeed: FeeSpeed?,
    )
}

internal fun FeeRates.cautionFor(feeRate: FeeRate): HSCaution? = when {
    feeRate < minimum -> SendErrorLowFee
    feeRate < (speeds?.slow ?: recommended) -> SendWarningRiskOfGettingStuck
    else -> null
}
