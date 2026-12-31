package cash.p.terminal.vault

import java.io.File
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * `[version 2][24 erase-contacts tags][24 secure-reset tags]`, always the same size; an unset tag holds random bytes.
 * A version 1 file (`[1][24 erase-contacts tags]`) still erases contacts until [ensure] migrates it.
 * A file of any other shape holds no tags.
 */
internal class EraseTags(file: File, private val crypto: VaultCrypto = DefaultVaultCrypto) {
    private val storage = AtomicFile(file)
    private val secureRandom = SecureRandom()

    fun ensure() {
        val bytes = storage.read()
        if (bytes?.size == FILE_SIZE && bytes[0] == VERSION) return
        storage.replace(encode(bytes?.let(::decode) ?: randomTags()))
    }

    fun publish(action: VaultAction, slot: Int, tag: ByteArray) {
        require(tag.size == TAG_SIZE) { "An erase tag is $TAG_SIZE bytes" }
        update { it[action.ordinal][slot] = tag }
    }

    fun clear(action: VaultAction, slot: Int) = update { it[action.ordinal][slot] = randomTag() }

    fun clearAll(slot: Int) = update { tags -> tags.forEach { it[slot] = randomTag() } }

    fun equalsAt(action: VaultAction, slot: Int, expected: ByteArray): Boolean =
        read()?.let { crypto.tagEquals(it[action.ordinal][slot], expected) } == true

    /** Compares every tag of every action without an early exit, so the time does not reveal which one matched. */
    fun matchesAny(kek: ByteArray): VaultAction? {
        val tags = read() ?: randomTags()
        var matched: VaultAction? = null
        VaultAction.entries.forEach { action ->
            tags[action.ordinal].forEachIndexed { slot, stored ->
                if (crypto.tagEquals(stored, tag(action, kek, slot))) matched = moreSevere(matched, action)
            }
        }
        return matched
    }

    private inline fun update(change: (List<MutableList<ByteArray>>) -> Unit) {
        val tags = (read() ?: randomTags()).map { it.toMutableList() }
        change(tags)
        storage.replace(encode(tags))
    }

    private fun read(): List<List<ByteArray>>? = storage.read()?.let(::decode)

    private fun decode(bytes: ByteArray): List<List<ByteArray>>? = when {
        bytes.size == FILE_SIZE && bytes[0] == VERSION -> VaultAction.entries.map { tagsAt(bytes, it.ordinal) }
        bytes.size == V1_FILE_SIZE && bytes[0] == V1 -> listOf(tagsAt(bytes, 0), randomSlots())
        else -> null
    }

    private fun tagsAt(bytes: ByteArray, block: Int): List<ByteArray> = List(PasswordVault.SLOT_COUNT) {
        val start = 1 + (block * PasswordVault.SLOT_COUNT + it) * TAG_SIZE
        bytes.copyOfRange(start, start + TAG_SIZE)
    }

    private fun encode(tags: List<List<ByteArray>>): ByteArray {
        val buffer = ByteBuffer.allocate(FILE_SIZE).put(VERSION)
        tags.forEach { block -> block.forEach(buffer::put) }
        return buffer.array()
    }

    private fun randomTags(): List<List<ByteArray>> = VaultAction.entries.map { randomSlots() }

    private fun randomSlots(): List<ByteArray> = List(PasswordVault.SLOT_COUNT) { randomTag() }

    private fun randomTag(): ByteArray = ByteArray(TAG_SIZE).also(secureRandom::nextBytes)

    // One password can match tags of both kinds only across levels; the reset already erases the contacts.
    private fun moreSevere(current: VaultAction?, found: VaultAction): VaultAction =
        if (current == VaultAction.SECURE_RESET) current else found

    companion object {
        const val TAG_SIZE = 32
        const val FILE_SIZE = 1 + 2 * PasswordVault.SLOT_COUNT * TAG_SIZE
        const val V1_FILE_SIZE = 1 + PasswordVault.SLOT_COUNT * TAG_SIZE

        private const val VERSION: Byte = 2
        private const val V1: Byte = 1

        fun tag(action: VaultAction, kek: ByteArray, slot: Int): ByteArray =
            hmacSha256(kek, action.label.toByteArray(Charsets.US_ASCII), byteArrayOf(slot.toByte()))
    }
}
