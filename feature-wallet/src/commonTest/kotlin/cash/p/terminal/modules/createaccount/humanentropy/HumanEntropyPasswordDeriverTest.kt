package cash.p.terminal.modules.createaccount.humanentropy

import cash.p.terminal.core.TestDispatcherProvider
import io.horizontalsystems.core.DefaultDispatcherProvider
import io.horizontalsystems.hdwalletkit.Mnemonic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class HumanEntropyPasswordDeriverTest {

    @Test
    fun pbkdf2HmacSha256_rfc7914Vectors_match64ByteOutputs() = runTest {
        val vector1 = pbkdf2HmacSha256(
            password = "passwd".encodeToByteArray(),
            salt = "salt".encodeToByteArray(),
            iterations = 1,
            keyLengthBytes = 64,
        )
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc" +
                "49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783",
            vector1.toHex(),
        )

        val vector2 = pbkdf2HmacSha256(
            password = "Password".encodeToByteArray(),
            salt = "NaCl".encodeToByteArray(),
            iterations = 80_000,
            keyLengthBytes = 64,
        )
        assertEquals(
            "4ddcd8f60b98be21830cee5ef22701f9641a4418d04c0414aeff08876b34ab56" +
                "a1d425a1225833549adb841b51c9b3176a272bdebba1d078478f62b397f33c8d",
            vector2.toHex(),
        )
    }

    @Test
    fun pbkdf2HmacSha256_edgeCasesAndBip39Lengths_matchReferenceVectors() = runTest {
        assertEquals(
            "ae40ea1368bac03d5319ea3005af0daf",
            pbkdf2HmacSha256(
                password = "test-passphrase-1".encodeToByteArray(),
                salt = ByteArray(0),
                iterations = 1_000,
                keyLengthBytes = 16,
            ).toHex(),
        )

        assertEquals(
            "edfc3daaa1aafeafc3e99afb120c88c79a85d1b4",
            pbkdf2HmacSha256(
                password = "пароль🔐".encodeToByteArray(),
                salt = "соль🧂".encodeToByteArray(),
                iterations = 1_000,
                keyLengthBytes = 20,
            ).toHex(),
        )

        assertEquals(
            "5046f1cd6aed794b75823f7e77d83621716a7227e13b8054",
            pbkdf2HmacSha256(
                password = ("a".repeat(65) + "XYZ").encodeToByteArray(),
                salt = "salt-65".encodeToByteArray(),
                iterations = 1_000,
                keyLengthBytes = 24,
            ).toHex(),
        )

        assertEquals(
            "e9da90adf706763cd76b7cb4a7e0ef72baf0b1554a93f88f46e2e220",
            pbkdf2HmacSha256(
                password = "exact-len-28-input".encodeToByteArray(),
                salt = "s28".encodeToByteArray(),
                iterations = 1_000,
                keyLengthBytes = 28,
            ).toHex(),
        )

        assertEquals(
            "e206c8753945afbc25aa96cd47192f26dd7b44f0cac8db64397fd72272e0c29b",
            pbkdf2HmacSha256(
                password = "exact-len-32-input".encodeToByteArray(),
                salt = "s32".encodeToByteArray(),
                iterations = 1_000,
                keyLengthBytes = 32,
            ).toHex(),
        )
    }

    @Test
    fun pbkdf2HmacSha256_rawUtf8PreservesWhitespaceAndDecomposedForms() = runTest {
        assertEquals(
            "0d1a6c66ca05a20500ebdb05b0e60a40",
            pbkdf2HmacSha256(
                password = "  pw  ".encodeToByteArray(),
                salt = " s ".encodeToByteArray(),
                iterations = 1_000,
                keyLengthBytes = 16,
            ).toHex(),
        )
        val precomposed = pbkdf2HmacSha256(
            password = "\u00e9".encodeToByteArray(),
            salt = ByteArray(0),
            iterations = 1_000,
            keyLengthBytes = 16,
        ).toHex()
        val decomposed = pbkdf2HmacSha256(
            password = "e\u0301".encodeToByteArray(),
            salt = ByteArray(0),
            iterations = 1_000,
            keyLengthBytes = 16,
        ).toHex()
        assertEquals("6ad2d344e53678be88cf57f12045eb86", precomposed)
        assertEquals("59dffc25c073ccf751b0f058986c6d25", decomposed)
        assertNotEquals(precomposed, decomposed)
    }

    @Test
    fun pbkdf2HmacSha256_invalidParameters_throwIllegalArgumentException() = runTest {
        assertFailsWith<IllegalArgumentException> {
            pbkdf2HmacSha256(ByteArray(1), ByteArray(0), iterations = 0, keyLengthBytes = 32)
        }
        assertFailsWith<IllegalArgumentException> {
            pbkdf2HmacSha256(ByteArray(1), ByteArray(0), iterations = 1, keyLengthBytes = 0)
        }
    }

    @Test
    fun derive_emptyPassword_throwsIllegalArgumentException() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val deriver = HumanEntropyPasswordDeriver(
            TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
        )
        assertFailsWith<IllegalArgumentException> {
            deriver.derive(password = "", salt = "", strength = Mnemonic.EntropyStrength.Default)
        }
    }

    @Test
    fun derive_full20480000Iterations_matchesReferenceVector() = runBlocking {
        val deriver = HumanEntropyPasswordDeriver(DefaultDispatcherProvider())
        val derived = deriver.derive(
            password = "correct horse battery staple",
            salt = "pcash-salt",
            strength = Mnemonic.EntropyStrength.VeryHigh,
        )
        assertEquals(32, derived.size)
        assertEquals(
            "f442c576961bcc0f955e6ac848c5c37061ce3cee129cd45efae99cd5741c1391",
            derived.toHex(),
        )
    }

    @Test
    fun derive_cancelledMidRun_throwsCancellationExceptionPromptly() = runBlocking {
        val deriver = HumanEntropyPasswordDeriver(DefaultDispatcherProvider())
        val failure = CompletableDeferred<Throwable?>()
        val job = launch {
            try {
                deriver.derive(
                    password = "correct horse battery staple",
                    salt = "pcash-salt",
                    strength = Mnemonic.EntropyStrength.VeryHigh,
                )
                failure.complete(null)
            } catch (t: Throwable) {
                failure.complete(t)
            }
        }
        delay(20)
        job.cancel()
        withTimeout(3_000) {
            job.join()
        }
        assertTrue(failure.await() is CancellationException)
    }

    private fun ByteArray.toHex(): String = joinToString("") { byte -> "%02x".format(byte) }
}
