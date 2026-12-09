package cash.p.terminal.entities

/** Decrypted text is built in memory for every record and never stored. */
sealed interface TransactionMemo {
    val text: String? get() = null

    data class Plain(override val text: String) : TransactionMemo

    data class Decrypted(override val text: String) : TransactionMemo

    data object Undecryptable : TransactionMemo

    /** This wallet has no private key to read it. */
    data object Encrypted : TransactionMemo
}
