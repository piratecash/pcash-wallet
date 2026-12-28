package cash.p.terminal.modules.backuplocal

import androidx.annotation.Keep
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.RestoreSettingType
import cash.p.terminal.core.managers.WordsManager
import cash.p.terminal.core.toPrivateKeyBytes
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.core.managers.MoneroKitManager
import cash.p.terminal.core.usecase.MoneroWalletUseCase
import cash.p.terminal.modules.address.AddressHandlerThorchain
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.slip39.Slip39AccountTypeFactory
import cash.p.terminal.wallet.slip39.Slip39Shamir
import com.google.gson.annotations.SerializedName
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Base58
import io.horizontalsystems.tronkit.toBigInteger

object BackupLocalModule {
    const val BACKUP_VERSION = 3
    const val BACKUP_VERSION_V4 = 4

    // Part of the file format: every backup ever written is keyed with it.
    private const val BACKUP_FILE_SALT = "pcash"

    // V3 backup wrapper - entire content encrypted
    @Keep
    data class BackupV3(
        val version: Int,
        val encrypted: String // Base64 encoded BackupCrypto JSON
    )

    /**
     * V4 Binary format for more efficient storage.
     * File structure: [4B magic][1B version][container bytes]
     *
     * Benefits over JSON+Hex format:
     * - 50% smaller files (no hex encoding overhead)
     * - Faster parsing (no JSON/hex conversion)
     */
    object BackupV4Binary {
        // Magic bytes: "PW4B" (PCash Wallet V4 Binary)
        val MAGIC = byteArrayOf(0x50, 0x57, 0x34, 0x42)
        const val VERSION: Byte = 0x04
        const val HEADER_SIZE = 5 // 4 magic + 1 version

        /**
         * Creates binary backup from container bytes.
         * @param container Raw deniable encryption container
         * @return Complete binary backup file contents
         */
        fun create(container: ByteArray): ByteArray {
            val result = ByteArray(HEADER_SIZE + container.size)
            System.arraycopy(MAGIC, 0, result, 0, MAGIC.size)
            result[4] = VERSION
            System.arraycopy(container, 0, result, HEADER_SIZE, container.size)
            return result
        }

        /**
         * Checks if data starts with V4 binary magic bytes.
         */
        fun isBinaryFormat(data: ByteArray): Boolean {
            if (data.size < HEADER_SIZE) return false
            return data[0] == MAGIC[0] &&
                   data[1] == MAGIC[1] &&
                   data[2] == MAGIC[2] &&
                   data[3] == MAGIC[3]
        }

        /**
         * Extracts container bytes from binary backup.
         * @param data Complete binary backup file contents
         * @return Container bytes, or null if invalid format
         */
        fun extractContainer(data: ByteArray): ByteArray? {
            if (!isBinaryFormat(data)) return null
            if (data[4] != VERSION) return null
            return data.copyOfRange(HEADER_SIZE, data.size)
        }

        /**
         * Gets version byte from binary backup.
         */
        fun getVersion(data: ByteArray): Byte? {
            if (data.size < HEADER_SIZE) return null
            if (!isBinaryFormat(data)) return null
            return data[4]
        }
    }

    private const val MNEMONIC = "mnemonic"
    private const val MNEMONIC_LEDGER = "mnemonic_ledger"

    /** Written by v0.60.0 only; read as a plain mnemonic, never written again. */
    private const val MNEMONIC_BIP39 = "mnemonic_bip39"
    private const val MNEMONIC_MONERO = "mnemonic_monero"
    private const val SLIP39 = "slip39"
    private const val PRIVATE_KEY = "private_key"
    private const val SECRET_KEY = "secret_key"
    private const val ADDRESS = "evm_address"
    private const val SOLANA_ADDRESS = "solana_address"
    private const val TRON_ADDRESS = "tron_address"
    private const val TON_ADDRESS = "ton_address"
    private const val STELLAR_ADDRESS = "stellar_address"
    private const val THORCHAIN_ADDRESS = "thorchain_address"
    private const val MAYACHAIN_ADDRESS = "mayachain_address"
    private const val BITCOIN_ADDRESS = "bitcoin_address"
    private const val HD_EXTENDED_KEY = "hd_extended_key"
    private const val UFVK = "ufvk"
    private const val ZCASH_SAPLING_KEY = "zcash_sapling_key"
    private const val HARDWARE_CARD = "hardware_card"
    private const val TREZOR_DEVICE = "trezor_device"
    private const val LEDGER_DEVICE = "ledger_device"

    //Backup Json file data structure

    @Keep
    data class WalletBackup(
        val crypto: BackupCrypto,
        val id: String,
        val type: String,
        @SerializedName("enabled_wallets")
        val enabledWallets: List<EnabledWalletBackup>?,
        @SerializedName("manual_backup")
        val manualBackup: Boolean,
        @SerializedName("file_backup")
        val fileBackup: Boolean,
        val timestamp: Long,
        val version: Int
    )

    @Keep
    data class BackupCrypto(
        val cipher: String,
        val cipherparams: CipherParams,
        val ciphertext: String,
        val kdf: String,
        val kdfparams: KdfParams,
        val mac: String
    )

    @Keep
    data class EnabledWalletBackup(
        @SerializedName("token_query_id")
        val tokenQueryId: String,
        @SerializedName("coin_name")
        val coinName: String? = null,
        @SerializedName("coin_code")
        val coinCode: String? = null,
        val decimals: Int? = null,
        val settings: Map<RestoreSettingType, String>?
    )

    @Keep
    data class CipherParams(
        val iv: String
    )

    @Keep
    class KdfParams(
        val dklen: Int,
        val n: Int,
        val p: Int,
        val r: Int,
        val salt: String
    )

    fun getAccountTypeString(accountType: AccountType): String = when (accountType) {
        is AccountType.Mnemonic -> when (accountType.scheme) {
            MnemonicScheme.Standard -> MNEMONIC
            MnemonicScheme.Ledger -> MNEMONIC_LEDGER
        }
        is AccountType.MnemonicMonero -> MNEMONIC_MONERO
        is AccountType.Slip39 -> SLIP39
        is AccountType.EvmPrivateKey -> PRIVATE_KEY
        is AccountType.StellarSecretKey -> SECRET_KEY
        is AccountType.EvmAddress -> ADDRESS
        is AccountType.SolanaAddress -> SOLANA_ADDRESS
        is AccountType.TronAddress -> TRON_ADDRESS
        is AccountType.TonAddress -> TON_ADDRESS
        is AccountType.StellarAddress -> STELLAR_ADDRESS
        is AccountType.ThorchainAddress -> THORCHAIN_ADDRESS
        is AccountType.MayachainAddress -> MAYACHAIN_ADDRESS
        is AccountType.BitcoinAddress -> BITCOIN_ADDRESS
        is AccountType.HdExtendedKey -> HD_EXTENDED_KEY
        is AccountType.ZCashUfvKey -> UFVK
        is AccountType.ZCashSaplingKey -> ZCASH_SAPLING_KEY
        is AccountType.HardwareCard -> HARDWARE_CARD
        is AccountType.TrezorDevice -> TREZOR_DEVICE
        is AccountType.LedgerDevice -> LEDGER_DEVICE
    }

    @Throws(IllegalStateException::class)
    suspend fun getAccountTypeFromData(accountType: String, data: ByteArray): AccountType? {
        return when (accountType) {
            MNEMONIC, MNEMONIC_BIP39 -> {
                val (phrase, passphrase) = phraseAndPassphrase(data)
                //check for nonstandard mnemonic from iOs app
                if (phrase.split("&").size > 1)
                    throw IllegalStateException("Non standard mnemonic")
                AccountType.Mnemonic(phrase.split(" "), passphrase, MnemonicScheme.Standard)
            }

            MNEMONIC_LEDGER -> ledgerMnemonicOrNull(data)

            SLIP39 -> slip39AccountType(data)

            MNEMONIC_MONERO -> {
                val parts = String(data, Charsets.UTF_8).split("@", limit = 3)
                if (parts.size != 2) {
                    throw IllegalStateException("Wrong monero backup format")
                }
                val words = parts[0].split(" ")
                val height = parts[1].toLong()
                val generateMoneroWalletUseCase: MoneroWalletUseCase = getKoinInstance()
                return getKoinInstance<MoneroKitManager>().replaceNativeWallet {
                    generateMoneroWalletUseCase.restore(words, height)
                } ?: throw IllegalStateException("Wallet is empty")
            }

            PRIVATE_KEY -> AccountType.EvmPrivateKey(data.toBigInteger())
            SECRET_KEY -> AccountType.StellarSecretKey(String(data, Charsets.UTF_8))
            ADDRESS -> AccountType.EvmAddress(String(data, Charsets.UTF_8))
            SOLANA_ADDRESS -> AccountType.SolanaAddress(String(data, Charsets.UTF_8))
            TRON_ADDRESS -> AccountType.TronAddress(String(data, Charsets.UTF_8))
            TON_ADDRESS -> AccountType.TonAddress(String(data, Charsets.UTF_8))
            STELLAR_ADDRESS -> AccountType.StellarAddress(String(data, Charsets.UTF_8))
            THORCHAIN_ADDRESS ->
                data.thorchainAddressOrNull(BlockchainType.Thorchain)?.let(AccountType::ThorchainAddress)

            MAYACHAIN_ADDRESS ->
                data.thorchainAddressOrNull(BlockchainType.Mayachain)?.let(AccountType::MayachainAddress)

            BITCOIN_ADDRESS -> AccountType.BitcoinAddress.fromSerialized(
                String(
                    data,
                    Charsets.UTF_8
                )
            )

            HD_EXTENDED_KEY -> AccountType.HdExtendedKey(Base58.encode(data))
            UFVK -> AccountType.ZCashUfvKey(String(data, Charsets.UTF_8))
            ZCASH_SAPLING_KEY -> AccountType.ZCashSaplingKey(String(data, Charsets.UTF_8))
            HARDWARE_CARD -> null

            // A type written by a newer app version: skipped rather than aborting a full-backup restore.
            else -> null
        }
    }

    private fun phraseAndPassphrase(data: ByteArray): Pair<String, String> {
        val parts = String(data, Charsets.UTF_8).split("@", limit = 2)
        return parts[0] to parts.getOrElse(1) { "" }
    }

    /** Null, not a throw: only a strict BIP39 phrase is ever written under this type. */
    private fun ledgerMnemonicOrNull(data: ByteArray): AccountType.Mnemonic? {
        val (phrase, passphrase) = phraseAndPassphrase(data)
        val words = phrase.split(" ")
        val wordsManager: WordsManager = getKoinInstance()
        tryOrNull { wordsManager.validateChecksumStrict(words) } ?: return null
        return AccountType.Mnemonic(words, passphrase, MnemonicScheme.Ledger)
    }

    /** Null for anything but a valid 1-of-1 share: only that form is ever written. */
    private suspend fun slip39AccountType(data: ByteArray): AccountType.Slip39? {
        val (phrase, passphrase) = phraseAndPassphrase(data)
        val share = tryOrNull { Slip39Shamir.parseShare(phrase) }?.takeIf { it.isSingleShare } ?: return null
        return getKoinInstance<Slip39AccountTypeFactory>().create(share.words(), passphrase)
    }

    /** Null, not a throw: an invalid entry is skipped instead of aborting the whole full-backup restore. */
    private fun ByteArray.thorchainAddressOrNull(blockchainType: BlockchainType): String? =
        String(this, Charsets.UTF_8)
            .takeIf { AddressHandlerThorchain.forBlockchainType(blockchainType).isSupported(it) }

    fun getDataForEncryption(accountType: AccountType): ByteArray? = when (accountType) {
        // Mnemonic flows reject a blank passphrase, so a blank one was always dropped; SLIP-39 keeps it exactly.
        is AccountType.Mnemonic -> wordsWithPassphrase(accountType.words, accountType.passphrase.ifBlank { "" })
        is AccountType.Slip39 -> wordsWithPassphrase(accountType.words, accountType.passphrase)

        is AccountType.MnemonicMonero -> {
            val combined = listOf(
                accountType.words.joinToString(" "),
                accountType.height.toString()
            ).joinToString("@")
            combined.toByteArray(Charsets.UTF_8)
        }

        is AccountType.EvmPrivateKey -> accountType.key.toPrivateKeyBytes()
        is AccountType.StellarSecretKey -> accountType.key.toByteArray(Charsets.UTF_8)
        is AccountType.EvmAddress -> accountType.address.toByteArray(Charsets.UTF_8)
        is AccountType.SolanaAddress -> accountType.address.toByteArray(Charsets.UTF_8)
        is AccountType.TronAddress -> accountType.address.toByteArray(Charsets.UTF_8)
        is AccountType.TonAddress -> accountType.address.toByteArray(Charsets.UTF_8)
        is AccountType.StellarAddress -> accountType.address.toByteArray(Charsets.UTF_8)
        is AccountType.ThorchainAddress -> accountType.address.toByteArray(Charsets.UTF_8)
        is AccountType.MayachainAddress -> accountType.address.toByteArray(Charsets.UTF_8)
        is AccountType.BitcoinAddress -> accountType.serialized.toByteArray(Charsets.UTF_8)
        is AccountType.HdExtendedKey -> Base58.decode(accountType.keySerialized)
        is AccountType.ZCashUfvKey -> accountType.key.toByteArray(Charsets.UTF_8)
        is AccountType.ZCashSaplingKey -> accountType.key.toByteArray(Charsets.UTF_8)
        is AccountType.HardwareCard,
        is AccountType.HardwareDevice -> null
    }

    private fun wordsWithPassphrase(words: List<String>, passphrase: String): ByteArray {
        val passphrasePart = if (passphrase.isNotEmpty()) "@$passphrase" else ""
        return (words.joinToString(" ") + passphrasePart).toByteArray(Charsets.UTF_8)
    }

    val kdfDefault = KdfParams(
        dklen = 32,
        n = 16384,
        p = 4,
        r = 8,
        salt = BACKUP_FILE_SALT
    )
}
