package cash.p.terminal.modules.send.ton

import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.TonFeeEstimate
import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.tonkit.core.TonKit
import io.tonapi.infrastructure.ClientException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.ton.kotlin.crypto.PublicKeyEd25519
import java.io.Closeable
import java.math.BigDecimal

interface TonFeeEstimator {
    suspend fun estimate(
        amount: BigDecimal,
        address: FriendlyAddress,
        memo: String?,
        encryptFor: PublicKeyEd25519?,
    ): TonFeeEstimate
}

class AdapterTonFeeEstimator(private val adapter: ISendTonAdapter) : TonFeeEstimator {
    override suspend fun estimate(
        amount: BigDecimal,
        address: FriendlyAddress,
        memo: String?,
        encryptFor: PublicKeyEd25519?,
    ) = adapter.estimateFee(amount, address, memo, encryptFor)
}

class NftTransferFeeEstimator(
    private val adapter: ISendTonAdapter,
    private val nftAddress: String,
) : TonFeeEstimator {
    override suspend fun estimate(
        amount: BigDecimal,
        address: FriendlyAddress,
        memo: String?,
        encryptFor: PublicKeyEd25519?,
    ) = adapter.estimateNftTransferFee(nftAddress, address, memo, encryptFor)
}

class SendTonFeeService(
    private val estimator: TonFeeEstimator,
    private val externalScope: CoroutineScope? = null
) : Closeable {
    constructor(adapter: ISendTonAdapter, externalScope: CoroutineScope? = null) :
        this(AdapterTonFeeEstimator(adapter), externalScope)

    private var memo: String? = null
    private var encryptFor: PublicKeyEd25519? = null
    private var address: FriendlyAddress? = null
    private var amount: BigDecimal? = null

    private var fee: FeeStatus? = null
    private var quote: TonFeeQuote? = null
    private var inProgress = false
    private val _stateFlow = MutableStateFlow(
        State(
            feeStatus = fee,
            inProgress = inProgress
        )
    )
    val stateFlow = _stateFlow.asStateFlow()
    private val coroutineScope = externalScope ?: CoroutineScope(Dispatchers.Default)
    private var estimateFeeJob: Job? = null

    private fun refreshFeeAndEmitState() {
        val amount = amount
        val address = address
        val memo = memo
        val memoBytes = memo?.encodeToByteArray()?.size ?: 0
        // An oversized comment fails the same way on every retry, so it is never estimated.
        val memoFits = memoBytes <= TonKit.MAX_COMMENT_BYTES
        val encryptFor = encryptFor
        // The fee depends only on the comment size; a plain draft must not reach the emulation server.
        val estimatedMemo = if (encryptFor == null) memo?.let { "x".repeat(memoBytes) } else memo

        estimateFeeJob?.cancel()
        estimateFeeJob = coroutineScope.launch {
            if (amount != null && address != null && memoFits) {
                inProgress = true
                emitState()

                delay(1000)
                ensureActive()
                try {
                    val estimated = estimator.estimate(amount, address, estimatedMemo, encryptFor)
                    fee = FeeStatus.Success(estimated.fee, estimated.requiredTon)
                    quote = TonFeeQuote(
                        fee = estimated.fee,
                        amount = amount,
                        address = address,
                        memo = memo,
                        nftNotTransferred = estimated.nftNotTransferred,
                        encryptFor = encryptFor,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // A success computed for the previous inputs must not stay usable for the current ones.
                    fee = if (e is ClientException) FeeStatus.NoEnoughBalance else null
                    quote = null
                    e.printStackTrace()
                    delay(500)
                    refreshFeeAndEmitState()
                }
            } else {
                fee = null
                quote = null
            }

            inProgress = false
            emitState()
        }
    }

    fun setAmount(amount: BigDecimal?) {
        this.amount = amount

        refreshFeeAndEmitState()
    }

    fun setTonAddress(address: FriendlyAddress?) {
        if (this.address.sameAs(address)) return
        this.address = address

        refreshFeeAndEmitState()
    }

    fun setMemo(memo: String?) {
        if (this.memo == memo) return
        this.memo = memo

        refreshFeeAndEmitState()
    }

    fun setEncryptFor(key: PublicKeyEd25519?) {
        if (encryptFor == key) return
        encryptFor = key

        refreshFeeAndEmitState()
    }

    private fun emitState() {
        _stateFlow.update {
            State(
                feeStatus = fee,
                inProgress = inProgress,
                quote = quote
            )
        }
    }


    data class State(
        val feeStatus: FeeStatus?,
        val inProgress: Boolean,
        val quote: TonFeeQuote? = null
    )

    override fun close() {
        if (externalScope != null) return // external scope should be closed externally
        coroutineScope.cancel()
    }
}

/**
 * A successful fee estimate together with the exact inputs it was computed for.
 * Offline signing reuses the fee only when the current inputs still match.
 */
data class TonFeeQuote(
    val fee: BigDecimal,
    val amount: BigDecimal,
    val address: FriendlyAddress,
    val memo: String?,
    val nftNotTransferred: Boolean = false,
    val encryptFor: PublicKeyEd25519? = null,
) {
    fun matches(amount: BigDecimal, address: FriendlyAddress, memo: String?, encryptFor: PublicKeyEd25519?): Boolean =
        this.amount.compareTo(amount) == 0 &&
                this.address.matches(address) &&
                this.memo == memo &&
                this.encryptFor == encryptFor
}

// FriendlyAddress has no equals; compare the canonical raw form plus bounceability.
internal fun FriendlyAddress.matches(other: FriendlyAddress): Boolean =
    isBounceable == other.isBounceable &&
            addrStd.toString(userFriendly = false) == other.addrStd.toString(userFriendly = false)

internal fun FriendlyAddress?.sameAs(other: FriendlyAddress?): Boolean =
    if (this == null || other == null) this === other else matches(other)
