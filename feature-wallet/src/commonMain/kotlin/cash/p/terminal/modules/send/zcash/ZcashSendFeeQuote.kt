package cash.p.terminal.modules.send.zcash

import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.ZcashMaxSendable
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.modules.amount.SendAmountService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.zcash_error_tx_too_large
import cash.p.terminal.strings.helpers.TranslatableString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** Fee and maximum of the send being composed, as the SDK would plan them right now. */
class ZcashSendFeeQuote(private val adapter: ISendZcashAdapter) {

    data class Quote(
        val fee: BigDecimal,
        val isCurrent: Boolean,
        val insufficientBalance: Boolean = false,
        val refusal: Exception? = null,
    ) {
        /** Why the send would be refused, as its plan already shows; null when it would go through. */
        val planCaution: HSCaution?
            get() = if (insufficientBalance) zcashInsufficientBalanceCaution() else refusal?.let(::zcashSendCaution)
    }

    private data class Request(
        val amount: BigDecimal? = null,
        val address: String? = null,
        val memo: String = "",
        val allowPublicOutput: Boolean = false,
        val opReturn: String? = null,
    )

    private val request = MutableStateFlow(Request())
    private val _quote = MutableStateFlow(Quote(adapter.fee.value, isCurrent = true))
    private val _maxSendable = MutableStateFlow(balanceMax())

    val quote = _quote.asStateFlow()
    val maxSendable = _maxSendable.asStateFlow()

    // The flow is hot: a change published before the subscription would be lost.
    private val balanceChanges: Flow<Unit>
        get() = adapter.balanceUpdatedFlow.onStart { emit(Unit) }

    private val saplingClosedChanges: Flow<Boolean>
        get() = adapter.saplingPoolClosedFlow
            .onStart { emit(adapter.saplingPoolClosedFlow.value) }
            .distinctUntilChanged()

    fun start(scope: CoroutineScope) {
        scope.launch { quoteFee() }
        scope.launch { quoteAvailableBalance() }
    }

    fun update(
        amount: SendAmountService.State,
        address: SendZCashAddressService.State,
        memo: String,
        opReturn: String? = null,
    ) {
        val next = Request(
            amount = amount.amount?.takeIf { amount.canBeSend },
            address = address.address?.hex?.takeIf { address.canBeSend },
            memo = memo,
            allowPublicOutput = address.paysPublicly,
            opReturn = opReturn,
        )
        if (next == request.value) return
        _quote.update { it.copy(isCurrent = false) }
        request.value = next
    }

    private suspend fun quoteFee() {
        combine(request, adapter.fee, balanceChanges, saplingClosedChanges) { request, adapterFee, _, _ ->
            request to adapterFee
        }
            .collectLatest { (current, adapterFee) ->
                val amount = current.amount
                val address = current.address
                if (amount == null || address == null) {
                    _quote.value = Quote(adapterFee, isCurrent = true)
                    return@collectLatest
                }
                _quote.update { it.copy(isCurrent = false) }
                delay(DEBOUNCE_MS)
                publishUntilAvailable(
                    fallback = { Quote(adapterFee, isCurrent = current.isCoveredByGenericFee(address)) },
                    publish = { if (request.value == current) _quote.value = it },
                    // Sync can finish without changing any input, so only asking again lifts it.
                    isFinal = { it.refusal != ZcashAdapter.ZcashError.TexNotReady },
                ) {
                    val estimate = with(current) {
                        adapter.estimateFee(amount, address, memo, allowPublicOutput, opReturn)
                    }
                    when (estimate) {
                        is ZcashFeeEstimate.Planned -> Quote(estimate.fee, isCurrent = true)
                        ZcashFeeEstimate.InsufficientBalance ->
                            Quote(adapterFee, isCurrent = true, insufficientBalance = true)
                        is ZcashFeeEstimate.Refused -> Quote(adapterFee, isCurrent = true, refusal = estimate.reason)
                        ZcashFeeEstimate.Unavailable -> null
                    }
                }
            }
    }

    private suspend fun quoteAvailableBalance() {
        val recipient = request.map { it.copy(amount = null) }.distinctUntilChanged()
        combine(recipient, adapter.fee, balanceChanges, saplingClosedChanges) { current, _, _, _ -> current }
            .collectLatest { current ->
                val address = current.address
                if (address == null) {
                    _maxSendable.value = balanceMax()
                    return@collectLatest
                }
                delay(DEBOUNCE_MS)
                publishUntilAvailable(
                    fallback = { AvailableQuote.Value(balanceMax()) },
                    publish = { if (it is AvailableQuote.Value) _maxSendable.value = it.max },
                    isFinal = { true },
                ) {
                    try {
                        adapter.maxSendable(address, current.memo, current.allowPublicOutput, current.opReturn)
                            ?.let(AvailableQuote::Value)
                    } catch (_: ZcashAdapter.ZcashError) {
                        // validate() reports the same refusal; the last maximum stays on screen.
                        AvailableQuote.TerminalRefusal
                    }
                }
            }
    }

    /** The generic fee is far below that of the payments excluded here, so it must not enable Send for them. */
    private fun Request.isCoveredByGenericFee(address: String): Boolean =
        opReturn == null && !adapter.paysInTwoSteps(address) && !adapter.spendsPostQuantum

    private fun balanceMax() = ZcashMaxSendable(adapter.maxSpendableBalance, limitedBySize = false)

    private sealed interface AvailableQuote {
        data class Value(val max: ZcashMaxSendable) : AvailableQuote
        data object TerminalRefusal : AvailableQuote
    }

    /** Recovery with an unchanged input emits nothing, so only asking again ends a transient failure. */
    private suspend fun <T : Any> publishUntilAvailable(
        fallback: () -> T,
        publish: (T) -> Unit,
        isFinal: (T) -> Boolean,
        load: suspend () -> T?,
    ) {
        while (true) {
            val result = load()
            publish(result ?: fallback())
            if (result != null && isFinal(result)) return
            delay(RETRY_MS)
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
        const val RETRY_MS = 15_000L
    }
}

/** Publishes [max] as the amount limit, explaining a size cap instead of calling it a balance shortfall. */
fun SendAmountService.updateAvailableBalance(max: ZcashMaxSendable) = updateAvailableBalance(
    newBalance = max.amount,
    overBalanceCaution = HSCaution(TranslatableString.ResString(Res.string.zcash_error_tx_too_large))
        .takeIf { max.limitedBySize },
)
