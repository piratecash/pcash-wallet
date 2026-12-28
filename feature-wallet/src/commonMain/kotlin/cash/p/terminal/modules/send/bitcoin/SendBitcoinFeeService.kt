package cash.p.terminal.modules.send.bitcoin

import cash.p.terminal.core.ISendBitcoinAdapter
import cash.p.terminal.core.adapters.BitcoinFeeInfo
import cash.p.terminal.entities.Address
import io.horizontalsystems.bitcoincore.core.IPluginData
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.bitcoincore.storage.UnspentOutputInfo
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.math.BigDecimal
import kotlin.concurrent.Volatile

class SendBitcoinFeeService(
    private val adapter: ISendBitcoinAdapter
) {
    private val _bitcoinFeeInfoFlow = MutableStateFlow<BitcoinFeeInfo?>(null)
    val bitcoinFeeInfoFlow = _bitcoinFeeInfoFlow.asStateFlow()

    private var bitcoinFeeInfo: BitcoinFeeInfo? = null
    @Volatile
    private var feeRate: FeeRate? = null

    private val paramsFlow = MutableStateFlow(Params())

    /** Everything the fee depends on besides the rate. */
    val params: Params get() = paramsFlow.value

    private fun refreshFeeInfo() {
        do {
            val usedFeeRate = feeRate
            val usedParams = params
            bitcoinFeeInfo = usedFeeRate?.let { feeInfo(it, usedParams) }
            // A balance update recalculates on another thread: its result must not outlive a newer choice.
        } while (usedFeeRate != feeRate || usedParams != params)
    }

    private fun emitState() {
        _bitcoinFeeInfoFlow.update { bitcoinFeeInfo }
    }

    /** Reads the database; pass [params] captured earlier when calling from another thread. */
    fun feeInfo(feeRate: FeeRate, params: Params): BitcoinFeeInfo? {
        val amount = params.amount ?: return null

        return adapter.bitcoinFeeInfo(
            amount,
            feeRate,
            params.validAddress?.hex,
            params.memo,
            params.customUnspentOutputs,
            params.pluginData,
            params.changeToFirstInput,
            params.utxoFilters
        )
    }

    /** Atomic: a swap sets its parameters on another thread than the amount and address. */
    private fun updateParams(change: (Params) -> Params, forceEmit: Boolean = true) {
        paramsFlow.update(change)

        refreshFeeInfo()
        if (forceEmit) {
            emitState()
        }
    }

    fun refresh() {
        refreshFeeInfo()
        emitState()
    }

    fun setAmount(amount: BigDecimal?) {
        updateParams({ it.copy(amount = amount) })
    }

    fun setValidAddress(validAddress: Address?) {
        updateParams({ it.copy(validAddress = validAddress) })
    }

    fun setPluginData(pluginData: Map<Byte, IPluginData>?) {
        updateParams({ it.copy(pluginData = pluginData) })
    }

    fun setFeeRate(feeRate: FeeRate?) {
        this.feeRate = feeRate

        refresh()
    }

    fun setCustomUnspentOutputs(customUnspentOutputs: List<UnspentOutputInfo>?) {
        updateParams({ it.copy(customUnspentOutputs = customUnspentOutputs) })
    }

    fun setMemo(memo: String?, forceEmit: Boolean = true) {
        updateParams({ it.copy(memo = memo) }, forceEmit)
    }

    fun setChangeToFirstInput(changeToFirstInput: Boolean, forceEmit: Boolean = true) {
        updateParams({ it.copy(changeToFirstInput = changeToFirstInput) }, forceEmit)
    }

    fun setUtxoFilters(utxoFilters: UtxoFilters) {
        updateParams({ it.copy(utxoFilters = utxoFilters) })
    }

    data class Params(
        val amount: BigDecimal? = null,
        val validAddress: Address? = null,
        val memo: String? = null,
        val customUnspentOutputs: List<UnspentOutputInfo>? = null,
        val pluginData: Map<Byte, IPluginData>? = null,
        val changeToFirstInput: Boolean = false,
        val utxoFilters: UtxoFilters = UtxoFilters(),
    )
}
