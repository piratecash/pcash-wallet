package cash.p.terminal.modules.createaccount.humanentropy

import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.hdwalletkit.Mnemonic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

class HumanEntropyPasswordDeriver(
    private val dispatcherProvider: DispatcherProvider,
) {
    suspend fun derive(
        password: String,
        salt: String,
        strength: Mnemonic.EntropyStrength,
    ): ByteArray {
        require(password.isNotEmpty()) { "Password must not be empty" }
        return withContext(dispatcherProvider.default) {
            val passwordBytes = password.encodeToByteArray()
            val saltBytes = salt.encodeToByteArray()
            try {
                val derived = pbkdf2HmacSha256(
                    password = passwordBytes,
                    salt = saltBytes,
                    iterations = PBKDF2_ITERATIONS,
                    keyLengthBytes = strength.entropyLength / 8,
                )
                if (!currentCoroutineContext().isActive) {
                    derived.fill(0)
                    throw CancellationException()
                }
                derived
            } finally {
                passwordBytes.fill(0)
                saltBytes.fill(0)
            }
        }
    }

    companion object {
        const val PBKDF2_ITERATIONS = 20_480_000
    }
}

internal expect suspend fun pbkdf2HmacSha256(
    password: ByteArray,
    salt: ByteArray,
    iterations: Int,
    keyLengthBytes: Int,
): ByteArray
