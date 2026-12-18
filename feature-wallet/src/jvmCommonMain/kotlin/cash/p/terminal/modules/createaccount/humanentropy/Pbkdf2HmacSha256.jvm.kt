package cash.p.terminal.modules.createaccount.humanentropy

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.bouncycastle.crypto.digests.SHA256Digest
import kotlin.coroutines.CoroutineContext

private const val SHA256_BLOCK_BYTES = 64
private const val SHA256_DIGEST_BYTES = 32
private const val IPAD_BYTE = 0x36
private const val OPAD_BYTE = 0x5C
private const val CANCELLATION_CHECK_MASK = 0xFFFF

private class Pbkdf2Scratch {
    val keyBlock = ByteArray(SHA256_BLOCK_BYTES)
    val ipad = ByteArray(SHA256_BLOCK_BYTES)
    val opad = ByteArray(SHA256_BLOCK_BYTES)
    val u = ByteArray(SHA256_DIGEST_BYTES)
    val t = ByteArray(SHA256_DIGEST_BYTES)
    val blockIndex = ByteArray(4)
    val innerBase = SHA256Digest()
    val outerBase = SHA256Digest()
    val inner = SHA256Digest()
    val outer = SHA256Digest()

    fun clear() {
        keyBlock.fill(0)
        ipad.fill(0)
        opad.fill(0)
        u.fill(0)
        t.fill(0)
        blockIndex.fill(0)
        innerBase.reset()
        outerBase.reset()
        inner.reset()
        outer.reset()
    }
}

internal actual suspend fun pbkdf2HmacSha256(
    password: ByteArray,
    salt: ByteArray,
    iterations: Int,
    keyLengthBytes: Int,
): ByteArray {
    require(iterations >= 1) { "Iterations must be >= 1" }
    require(keyLengthBytes >= 1) { "Key length must be >= 1" }

    val scratch = Pbkdf2Scratch()
    val output = ByteArray(keyLengthBytes)

    try {
        prepareHmacPads(password, scratch)
        scratch.innerBase.update(scratch.ipad, 0, SHA256_BLOCK_BYTES)
        scratch.outerBase.update(scratch.opad, 0, SHA256_BLOCK_BYTES)

        val context = currentCoroutineContext()
        val blockCount = (keyLengthBytes + SHA256_DIGEST_BYTES - 1) / SHA256_DIGEST_BYTES
        for (blockNumber in 1..blockCount) {
            writeBigEndianInt(blockNumber, scratch.blockIndex)
            computePbkdf2Block(
                context = context,
                scratch = scratch,
                salt = salt,
                iterations = iterations,
            )
            val destOffset = (blockNumber - 1) * SHA256_DIGEST_BYTES
            val copyLength = minOf(SHA256_DIGEST_BYTES, keyLengthBytes - destOffset)
            scratch.t.copyInto(output, destinationOffset = destOffset, startIndex = 0, endIndex = copyLength)
        }
        return output
    } catch (t: Throwable) {
        output.fill(0)
        throw t
    } finally {
        scratch.clear()
    }
}

private fun prepareHmacPads(password: ByteArray, scratch: Pbkdf2Scratch) {
    if (password.size > SHA256_BLOCK_BYTES) {
        scratch.innerBase.update(password, 0, password.size)
        scratch.innerBase.doFinal(scratch.keyBlock, 0)
        scratch.innerBase.reset()
    } else {
        password.copyInto(scratch.keyBlock)
    }
    for (i in 0 until SHA256_BLOCK_BYTES) {
        val keyByte = scratch.keyBlock[i].toInt()
        scratch.ipad[i] = (keyByte xor IPAD_BYTE).toByte()
        scratch.opad[i] = (keyByte xor OPAD_BYTE).toByte()
    }
}

private fun computePbkdf2Block(
    context: CoroutineContext,
    scratch: Pbkdf2Scratch,
    salt: ByteArray,
    iterations: Int,
) {
    val innerBase = scratch.innerBase
    val outerBase = scratch.outerBase
    val inner = scratch.inner
    val outer = scratch.outer
    val u = scratch.u
    val t = scratch.t

    context.ensureActive()
    inner.reset(innerBase)
    inner.update(salt, 0, salt.size)
    inner.update(scratch.blockIndex, 0, scratch.blockIndex.size)
    inner.doFinal(u, 0)
    outer.reset(outerBase)
    outer.update(u, 0, SHA256_DIGEST_BYTES)
    outer.doFinal(u, 0)
    u.copyInto(t)

    for (round in 2..iterations) {
        if ((round and CANCELLATION_CHECK_MASK) == 0) {
            context.ensureActive()
        }
        inner.reset(innerBase)
        inner.update(u, 0, SHA256_DIGEST_BYTES)
        inner.doFinal(u, 0)
        outer.reset(outerBase)
        outer.update(u, 0, SHA256_DIGEST_BYTES)
        outer.doFinal(u, 0)
        for (i in 0 until SHA256_DIGEST_BYTES) {
            t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
        }
    }
}

private fun writeBigEndianInt(value: Int, target: ByteArray) {
    target[0] = (value ushr 24).toByte()
    target[1] = (value ushr 16).toByte()
    target[2] = (value ushr 8).toByte()
    target[3] = value.toByte()
}
