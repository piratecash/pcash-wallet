package cash.p.terminal.core.providers

import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.network.feerate.api.BitcoinFeeRates
import cash.p.terminal.network.feerate.api.FeeRateApi
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.reactivex.Single
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.time.Duration.Companion.seconds

private val FEE_RATES_RETRY_DELAY = 5.seconds

class FeeRateProvider(
    private val feeRateApi: FeeRateApi,
    private val networkSettings: NetworkSettingsStorage,
) {

    suspend fun bitcoinFeeRate(): BitcoinFeeRates = feeRateApi.bitcoinFeeRates(networkSettings.torEnabled)

    fun dogecoinFeeRate(): Single<BigInteger> {
        return Single.just(BigInteger("51000"))
    }

    suspend fun litecoinFeeRate(): BigDecimal = feeRateApi.litecoinFeeRate(networkSettings.torEnabled)

    suspend fun dashFeeRate(): Int = feeRateApi.dashFeeRate(networkSettings.torEnabled)

    fun pirateCashFeeRate(): Single<BigInteger> {
        return Single.just(BigInteger("7000"))
    }

}

/** Asks again until the rates arrive; null stands for a failed attempt. */
internal fun IFeeRateProvider.feeRatesAttempts(dispatcher: CoroutineDispatcher): Flow<FeeRates?> = flow {
    do {
        val rates = tryOrNull { withContext(dispatcher) { getFeeRates() } }
        emit(rates)
        if (rates == null) delay(FEE_RATES_RETRY_DELAY)
    } while (rates == null)
}

class BitcoinFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override val feeRateChangeable = true

    override suspend fun getFeeRates(): FeeRates {
        val rates = feeRateProvider.bitcoinFeeRate()
        val speeds = FeeSpeedRates(
            fast = rates.fast.toFeeRate(),
            standard = rates.standard.toFeeRate(),
            slow = rates.slow.toFeeRate(),
        )
        return FeeRates(
            recommended = FeeRate.perVByte(speeds.standard.ceilSatPerVByte),
            minimum = rates.minimum.toFeeRate(),
            speeds = speeds,
        )
    }
}

class LitecoinFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        return FeeRates(feeRateProvider.litecoinFeeRate().toFeeRate())
    }
}

class DogecoinFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        val feeRate = feeRateProvider.dogecoinFeeRate().await()
        return FeeRates(FeeRate.perVByte(feeRate.toInt()))
    }
}

class BitcoinCashFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        return FeeRates(FeeRate.perVByte(3))
    }
}

class DashFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        return FeeRates(FeeRate.perVByte(feeRateProvider.dashFeeRate()))
    }
}

class CosantaFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        return FeeRates(FeeRate.perVByte(feeRateProvider.dashFeeRate()))
    }
}

class PirateCashFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        val feeRate = feeRateProvider.pirateCashFeeRate().await()
        return FeeRates(FeeRate.perVByte(feeRate.toInt()))
    }
}

class ECashFeeRateProvider : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        return FeeRates(FeeRate.perVByte(2))
    }
}
