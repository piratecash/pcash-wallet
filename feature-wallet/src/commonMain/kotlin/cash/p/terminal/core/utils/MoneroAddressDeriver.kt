package cash.p.terminal.core.utils

import cash.p.terminal.core.hexToByteArray
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.SeedAccountType
import java.math.BigInteger

/** Mainnet primary address of the Monero wallet an account restores, computed without opening that wallet. */
object MoneroAddressDeriver {
    private const val MAINNET_ADDRESS_PREFIX: Byte = 0x12
    private const val CHECKSUM_SIZE = 4

    /** Null when the account type has no Monero keys. Words are picked exactly as MoneroKitManager restores them. */
    fun address(accountType: AccountType): String? {
        val words = when (accountType) {
            is AccountType.MnemonicMonero -> accountType.words
            is SeedAccountType -> MoneroWalletSeedConverter.getLegacySeed(accountType)
            else -> return null
        }
        val keys = MoneroWalletSeedConverter.getSecretKeys(words)
        return primaryAddress(keys.spendKey.hexToByteArray(), keys.viewKey.hexToByteArray())
    }

    fun primaryAddress(spendSecret: ByteArray, viewSecret: ByteArray): String {
        val payload = byteArrayOf(MAINNET_ADDRESS_PREFIX) +
            Ed25519.publicKey(spendSecret) +
            Ed25519.publicKey(viewSecret)
        return MoneroBase58.encode(payload + keccak256(payload).copyOf(CHECKSUM_SIZE))
    }
}

internal expect fun keccak256(data: ByteArray): ByteArray

/** Monero public keys are secret·G with no clamping or hashing, unlike EdDSA key generation. */
internal object Ed25519 {
    private const val KEY_SIZE = 32
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255) - BigInteger.valueOf(19)
    private val D: BigInteger = BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P) % P
    private val D2: BigInteger = D.shiftLeft(1) % P
    private val IDENTITY = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
    private val BASE = BigInteger("15112221349535400772501151409588531511454012693041857206046113283949847762202")
        .let { x ->
            val y = BigInteger("46316835694926478169428394003475163141307993866256225615783033603165251855960")
            Point(x, y, BigInteger.ONE, x * y % P)
        }

    private class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    fun publicKey(secret: ByteArray): ByteArray {
        require(secret.size == KEY_SIZE) { "Secret key must be $KEY_SIZE bytes" }
        return encode(multiply(BigInteger(1, secret.reversedArray())))
    }

    private fun multiply(scalar: BigInteger): Point {
        var result = IDENTITY
        var addend = BASE
        for (bit in 0 until scalar.bitLength()) {
            if (scalar.testBit(bit)) result = add(result, addend)
            addend = add(addend, addend)
        }
        return result
    }

    // Unified extended-coordinate addition (add-2008-hwcd-3); complete on ed25519, so it also doubles.
    private fun add(a: Point, b: Point): Point {
        val aa = (a.y - a.x) * (b.y - b.x) % P
        val bb = (a.y + a.x) * (b.y + b.x) % P
        val c = a.t * D2 % P * b.t % P
        val d = a.z.shiftLeft(1) * b.z % P
        val e = bb - aa
        val f = d - c
        val g = d + c
        val h = bb + aa
        return Point(e * f % P, g * h % P, f * g % P, e * h % P)
    }

    private fun encode(point: Point): ByteArray {
        val zInverse = point.z.mod(P).modInverse(P)
        val x = (point.x * zInverse).mod(P)
        val y = (point.y * zInverse).mod(P)
        val encoded = ByteArray(KEY_SIZE)
        var rest = y
        for (i in 0 until KEY_SIZE) {
            encoded[i] = rest.toByte()
            rest = rest.shiftRight(8)
        }
        if (x.testBit(0)) encoded[KEY_SIZE - 1] = (encoded[KEY_SIZE - 1].toInt() or 0x80).toByte()
        return encoded
    }
}

/** Monero's block base58: 8-byte blocks, each encoded to a fixed width. */
internal object MoneroBase58 {
    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private const val FULL_BLOCK_SIZE = 8
    private val ENCODED_BLOCK_SIZES = intArrayOf(0, 2, 3, 5, 6, 7, 9, 10, 11)
    private val RADIX = BigInteger.valueOf(ALPHABET.length.toLong())

    fun encode(data: ByteArray): String = buildString {
        for (start in data.indices step FULL_BLOCK_SIZE) {
            append(encodeBlock(data.copyOfRange(start, minOf(start + FULL_BLOCK_SIZE, data.size))))
        }
    }

    private fun encodeBlock(block: ByteArray): String {
        val chars = CharArray(ENCODED_BLOCK_SIZES[block.size]) { ALPHABET[0] }
        var value = BigInteger(1, block)
        var index = chars.lastIndex
        while (value.signum() > 0) {
            val (quotient, remainder) = value.divideAndRemainder(RADIX)
            chars[index--] = ALPHABET[remainder.toInt()]
            value = quotient
        }
        return chars.concatToString()
    }
}
