package cash.p.terminal.modules.send.ton

import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_encrypt_comment_check_failed
import cash.p.terminal.resources.send_encrypt_comment_not_activated
import cash.p.terminal.resources.send_encrypt_comment_unavailable
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.tonkit.models.RecipientCommentKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import org.ton.kotlin.crypto.PublicKeyEd25519
import java.math.BigDecimal

private val logger = Logger.withTag("TonRecipientCommentKeyService")

/** The "encrypt comment" switch of a TON send and the recipient key it needs. */
class TonRecipientCommentKeyService(
    private val adapter: ISendTonAdapter,
    private val scope: CoroutineScope,
    private val dispatcherProvider: DispatcherProvider,
) {
    sealed interface KeyResult {
        data object Loading : KeyResult
        data class Available(val key: PublicKeyEd25519) : KeyResult
        data object NotActivated : KeyResult
        data object Unsupported : KeyResult
        data object Failed : KeyResult
    }

    data class State(
        val address: FriendlyAddress? = null,
        val key: KeyResult? = null,
        val encrypt: Boolean = false,
    )

    // The id ties a lookup result to the request that started it: A -> B -> A never applies the first A.
    private data class Snapshot(val lookupId: Int, val state: State)

    private val snapshot = MutableStateFlow(Snapshot(lookupId = 0, state = State()))
    private var lookupJob: Job? = null

    val canEncrypt: Boolean
        get() = adapter.canEncryptComments

    val state: State
        get() = snapshot.value.state

    val stateFlow: Flow<State> = snapshot.map { it.state }

    val uiState: EncryptCommentUiState?
        get() {
            if (!canEncrypt) return null
            val state = state
            return EncryptCommentUiState(
                checked = state.encrypt,
                unavailableReason = state.key?.unavailableReason,
                notice = Res.string.send_encrypt_comment_check_failed.takeIf { state.lookupFailed && !state.encrypt },
                checkFailed = state.lookupFailed && state.encrypt,
            )
        }

    fun setAddress(address: FriendlyAddress?) {
        if (!canEncrypt || state.address.sameAs(address)) return
        restartLookup(address)
    }

    fun setEncrypt(enabled: Boolean) {
        if (!canEncrypt) return
        snapshot.update { it.copy(state = it.state.copy(encrypt = enabled && it.state.key?.unavailableReason == null)) }
        if (enabled) retry()
    }

    fun retry() {
        val state = state
        if (state.lookupFailed && state.address != null) restartLookup(state.address)
    }

    private fun restartLookup(address: FriendlyAddress?) {
        lookupJob?.cancel()
        val request = snapshot.updateAndGet {
            Snapshot(it.lookupId + 1, it.state.copy(address = address, key = address?.let { KeyResult.Loading }))
        }
        if (address == null) return
        lookupJob = scope.launch(dispatcherProvider.io) {
            val key = lookUp(address)
            snapshot.update { if (it.lookupId == request.lookupId) it.copy(state = it.state.withKey(key)) else it }
        }
    }

    /** A key looked up for another address than [address] never counts; an empty [memo] has nothing to encrypt. */
    fun encryption(address: FriendlyAddress?, memo: String?): CommentEncryption {
        val state = state
        if (!state.encrypt || memo == null) return CommentEncryption.Plain
        val key = state.key
        return if (address != null && key is KeyResult.Available && state.address.sameAs(address)) {
            CommentEncryption.Encrypted(key.key)
        } else {
            CommentEncryption.Pending
        }
    }

    /** [quote] only when it was computed for exactly these inputs and the current switch. */
    fun matchingQuote(quote: TonFeeQuote?, amount: BigDecimal, address: FriendlyAddress, memo: String?): TonFeeQuote? {
        val encryption = encryption(address, memo)
        if (encryption == CommentEncryption.Pending) return null
        return quote?.takeIf { it.matches(amount, address, memo, encryption.encryptFor) }
    }

    /** Withholds the address while the key is pending, so a plain comment is never quoted for an encrypted send. */
    fun syncFeeRecipient(feeService: SendTonFeeService, address: FriendlyAddress?, memo: String?) {
        val encryption = encryption(address, memo)
        feeService.setEncryptFor(encryption.encryptFor)
        feeService.setTonAddress(address.takeIf { encryption != CommentEncryption.Pending })
    }

    private suspend fun lookUp(address: FriendlyAddress): KeyResult = try {
        when (val key = adapter.recipientCommentKey(address)) {
            is RecipientCommentKey.Available -> KeyResult.Available(key.key)
            RecipientCommentKey.NotActivated -> KeyResult.NotActivated
            RecipientCommentKey.Unsupported -> KeyResult.Unsupported
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.w(e) { "Recipient comment key lookup failed" }
        KeyResult.Failed
    }
}

sealed interface CommentEncryption {
    val encryptFor: PublicKeyEd25519?
        get() = null

    data object Plain : CommentEncryption

    /** The switch is on but the key is not known yet or its lookup failed: nothing may be estimated or sent. */
    data object Pending : CommentEncryption

    data class Encrypted(override val encryptFor: PublicKeyEd25519) : CommentEncryption
}

// A failed lookup keeps the switch on: only the user may turn a chosen encryption off.
private fun TonRecipientCommentKeyService.State.withKey(key: TonRecipientCommentKeyService.KeyResult) =
    copy(key = key, encrypt = encrypt && key.unavailableReason == null)

private val TonRecipientCommentKeyService.State.lookupFailed
    get() = key == TonRecipientCommentKeyService.KeyResult.Failed

private val TonRecipientCommentKeyService.KeyResult.unavailableReason
    get() = when (this) {
        TonRecipientCommentKeyService.KeyResult.NotActivated -> Res.string.send_encrypt_comment_not_activated
        TonRecipientCommentKeyService.KeyResult.Unsupported -> Res.string.send_encrypt_comment_unavailable
        TonRecipientCommentKeyService.KeyResult.Failed,
        TonRecipientCommentKeyService.KeyResult.Loading,
        is TonRecipientCommentKeyService.KeyResult.Available -> null
    }
