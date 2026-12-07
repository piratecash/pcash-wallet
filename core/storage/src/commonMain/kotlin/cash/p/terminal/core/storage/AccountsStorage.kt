package cash.p.terminal.core.storage

import cash.p.terminal.entities.ActiveAccount
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountsStorage
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.normalizedAccountName
import cash.p.terminal.wallet.entities.AccountRecord
import cash.p.terminal.wallet.entities.SecretList
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.managers.UserManager

class AccountsStorage(private val router: StorageRouter) : IAccountsStorage {

    companion object {
        // account type codes stored in db
        private const val MNEMONIC = "mnemonic"
        private const val MNEMONIC_LEDGER = "mnemonic_ledger"
        private const val MNEMONIC_MONERO = "mnemonic_monero"
        private const val SLIP39 = "slip39"
        private const val PRIVATE_KEY = "private_key"
        private const val SECRET_KEY = "secret_key"
        private const val ADDRESS = "address"
        private const val SOLANA_ADDRESS = "solana_address"
        private const val TRON_ADDRESS = "tron_address"
        private const val TON_ADDRESS = "ton_address"
        private const val BITCOIN_ADDRESS = "bitcoin_address"
        private const val HD_EXTENDED_KEY = "hd_extended_key"
        private const val UFVK = "ufvk"
        private const val ZCASH_SAPLING_KEY = "zcash_sapling_key"
        private const val HARDWARE_CARD = "hardware_card"
        private const val TREZOR_DEVICE = "trezor_device"
        private const val LEDGER_DEVICE = "ledger_device"
        private const val STELLAR_ADDRESS = "stellar_address"
        private const val THORCHAIN_ADDRESS = "thorchain_address"
        private const val MAYACHAIN_ADDRESS = "mayachain_address"
    }

    override fun getActiveAccountId(level: Int): String? {
        return router.level(level).activeAccountDao().getActiveAccount(level)?.accountId
    }

    override fun setActiveAccountId(level: Int, id: String?) {
        val dao = router.level(level).activeAccountDao()
        if (id == null) {
            dao.deleteActiveAccount(level)
        } else {
            dao.insertActiveAccount(ActiveAccount(level, id))
        }
    }

    override val isAccountsEmpty: Boolean
        get() = router.accounts.all { it.accountsDao().getTotalCount() == 0 }

    override val mainAccountCount: Int
        get() = router.accounts.sumOf { it.accountsDao().getCountMinLevel(UserManager.MAIN_USER_LEVEL) }

    override fun allAccounts(accountsMinLevel: Int): List<Account> {
        return if (accountsMinLevel < 0) { // hidden accounts level
            router.acrossAccounts { accountsDao().getAccountForLevel(accountsMinLevel) }
                .mapNotNull { record: AccountRecord ->
                    toAccount(record)
                }
        } else {
            router.acrossAccounts { accountsDao().getAll(accountsMinLevel) }
                .mapNotNull { record: AccountRecord ->
                    toAccount(record)
                }
        }
    }

    private fun toAccount(record: AccountRecord?): Account? {
        if (record == null) return null

        return try {
            val accountType = when (record.type) {
                MNEMONIC -> AccountType.Mnemonic(
                    words = record.words!!.list,
                    passphrase = record.passphrase?.value ?: "",
                    scheme = MnemonicScheme.Standard
                )

                MNEMONIC_LEDGER -> AccountType.Mnemonic(
                    words = requireNotNull(record.words).list,
                    passphrase = requireNotNull(record.passphrase).value,
                    scheme = MnemonicScheme.Ledger
                )

                SLIP39 -> AccountType.Slip39(
                    words = requireNotNull(record.words).list,
                    passphrase = record.passphrase?.value.orEmpty(),
                    seed = requireNotNull(record.key).value.hexToByteArray()
                )

                MNEMONIC_MONERO -> {
                    val parts = record.key!!.value.split("@")
                    AccountType.MnemonicMonero(
                        words = record.words!!.list,
                        password = record.passphrase!!.value,
                        height = parts.getOrNull(1)?.toLongOrNull() ?: 0L,
                        walletInnerName = parts.getOrNull(0) ?: "",
                    )
                }

                PRIVATE_KEY -> AccountType.EvmPrivateKey(record.key!!.value.toBigInteger())
                SECRET_KEY -> AccountType.StellarSecretKey(record.key!!.value)
                ADDRESS -> AccountType.EvmAddress(record.key!!.value)
                SOLANA_ADDRESS -> AccountType.SolanaAddress(record.key!!.value)
                TRON_ADDRESS -> AccountType.TronAddress(record.key!!.value)
                TON_ADDRESS -> AccountType.TonAddress(record.key!!.value)
                STELLAR_ADDRESS -> AccountType.StellarAddress(record.key!!.value)
                THORCHAIN_ADDRESS -> AccountType.ThorchainAddress(requireNotNull(record.key).value)
                MAYACHAIN_ADDRESS -> AccountType.MayachainAddress(requireNotNull(record.key).value)
                BITCOIN_ADDRESS -> AccountType.BitcoinAddress.fromSerialized(record.key!!.value)
                HD_EXTENDED_KEY -> AccountType.HdExtendedKey(record.key!!.value)
                UFVK -> AccountType.ZCashUfvKey(record.key!!.value)
                ZCASH_SAPLING_KEY -> AccountType.ZCashSaplingKey(record.key!!.value)
                HARDWARE_CARD -> {
                    val parts = record.key!!.value.split("@")
                    AccountType.HardwareCard(
                        cardId = parts.getOrElse(0) { "" },
                        backupCardsCount = parts.getOrNull(1)?.toIntOrNull() ?: 0,
                        walletPublicKey = record.passphrase!!.value,
                        signedHashes = parts.getOrNull(2)?.toIntOrNull() ?: 0
                    )
                }

                TREZOR_DEVICE -> {
                    val parts = requireNotNull(record.key).value.split("@")
                    AccountType.TrezorDevice(
                        deviceId = parts.getOrElse(0) { "" },
                        model = parts.getOrElse(1) { "" },
                        firmwareVersion = parts.getOrElse(2) { "" },
                        walletPublicKey = requireNotNull(record.passphrase).value
                    )
                }

                LEDGER_DEVICE -> {
                    val parts = requireNotNull(record.key).value.split("@")
                    AccountType.LedgerDevice(
                        deviceId = parts.getOrElse(0) { "" },
                        model = parts.getOrElse(1) { "" },
                        walletPublicKey = requireNotNull(record.passphrase).value
                    )
                }

                else -> null
            }
            Account(
                id = record.id,
                // Older versions saved names with line breaks; show them compact without a migration.
                name = record.name.normalizedAccountName(),
                type = accountType!!,
                origin = AccountOrigin.valueOf(record.origin),
                level = record.level,
                isBackedUp = record.isBackedUp,
                isFileBackedUp = record.isFileBackedUp
            )
        } catch (ex: Exception) {
            null
        }
    }

    override fun getDeletedAccountIds(): List<String> {
        return router.acrossAccounts { accountsDao().getDeletedIds() }
    }

    override fun clearDeleted(accountIds: List<String>) {
        router.forEachAccount { accountsDao().clearDeleted(accountIds) }
    }

    override fun save(account: Account) {
        router.prepareAccountStore(account.id)
        // Silently dropping a new account would lose its seed.
        checkNotNull(router.account(account.id)) { "No store for the account" }
            .accountsDao()
            .insert(getAccountRecord(account))
    }

    override fun update(account: Account) {
        router.account(account.id)?.accountsDao()?.update(getAccountRecord(account))
    }

    override fun updateName(id: String, name: String) {
        router.account(id)?.accountsDao()?.updateName(id, name)
    }

    override fun updateBackupFlags(id: String, isBackedUp: Boolean, isFileBackedUp: Boolean) {
        router.account(id)?.accountsDao()?.updateBackupFlags(id, isBackedUp, isFileBackedUp)
    }

    override fun loadAccount(id: String): Account? = toAccount(router.account(id)?.accountsDao()?.loadAccount(id))

    override fun activeAccount(accountsMinLevel: Int): Account? {
        val id = getActiveAccountId(accountsMinLevel) ?: return null
        return toAccount(router.account(id)?.accountsDao()?.loadVisibleAccount(id, accountsMinLevel))
    }

    override fun delete(id: String) {
        router.account(id)?.accountsDao()?.delete(id)
    }

    override fun clear() {
        router.forEachAccount { accountsDao().deleteAll() }
    }

    override fun getWalletsCountByLevel(level: Int): Int {
        return router.accounts.sumOf { it.accountsDao().getCountByLevel(level) }
    }

    private fun getAccountRecord(account: Account): AccountRecord {
        var words: SecretList? = null
        var passphrase: SecretString? = null
        var key: SecretString? = null
        val accountType: String

        when (account.type) {
            is AccountType.Mnemonic -> {
                val mnemonic = account.type as AccountType.Mnemonic
                words = SecretList(mnemonic.words)
                passphrase = SecretString(mnemonic.passphrase)
                accountType = when (mnemonic.scheme) {
                    MnemonicScheme.Standard -> MNEMONIC
                    MnemonicScheme.Ledger -> MNEMONIC_LEDGER
                }
            }

            is AccountType.Slip39 -> {
                val slip39 = account.type as AccountType.Slip39
                words = SecretList(slip39.words)
                passphrase = SecretString(slip39.passphrase)
                key = SecretString(slip39.seed.toHexString())
                accountType = SLIP39
            }

            is AccountType.MnemonicMonero -> {
                val mnemonicMonero = (account.type as AccountType.MnemonicMonero)
                words = SecretList(mnemonicMonero.words)
                passphrase = SecretString(mnemonicMonero.password)
                key = SecretString(mnemonicMonero.walletInnerName + "@" + mnemonicMonero.height)
                accountType = MNEMONIC_MONERO
            }

            is AccountType.EvmPrivateKey -> {
                key = SecretString((account.type as AccountType.EvmPrivateKey).key.toString())
                accountType = PRIVATE_KEY
            }

            is AccountType.StellarSecretKey -> {
                key = SecretString((account.type as AccountType.StellarSecretKey).key)
                accountType = SECRET_KEY
            }

            is AccountType.EvmAddress -> {
                key = SecretString((account.type as AccountType.EvmAddress).address)
                accountType = ADDRESS
            }

            is AccountType.SolanaAddress -> {
                key = SecretString((account.type as AccountType.SolanaAddress).address)
                accountType = SOLANA_ADDRESS
            }

            is AccountType.TronAddress -> {
                key = SecretString((account.type as AccountType.TronAddress).address)
                accountType = TRON_ADDRESS
            }

            is AccountType.TonAddress -> {
                key = SecretString((account.type as AccountType.TonAddress).address)
                accountType = TON_ADDRESS
            }

            is AccountType.StellarAddress -> {
                key = SecretString((account.type as AccountType.StellarAddress).address)
                accountType = STELLAR_ADDRESS
            }

            is AccountType.ThorchainAddress -> {
                key = SecretString((account.type as AccountType.ThorchainAddress).address)
                accountType = THORCHAIN_ADDRESS
            }

            is AccountType.MayachainAddress -> {
                key = SecretString((account.type as AccountType.MayachainAddress).address)
                accountType = MAYACHAIN_ADDRESS
            }

            is AccountType.BitcoinAddress -> {
                key = SecretString((account.type as AccountType.BitcoinAddress).serialized)
                accountType = BITCOIN_ADDRESS
            }

            is AccountType.HdExtendedKey -> {
                key = SecretString((account.type as AccountType.HdExtendedKey).keySerialized)
                accountType = HD_EXTENDED_KEY
            }

            is AccountType.ZCashUfvKey -> {
                key = SecretString((account.type as AccountType.ZCashUfvKey).key)
                accountType = UFVK
            }

            is AccountType.ZCashSaplingKey -> {
                key = SecretString((account.type as AccountType.ZCashSaplingKey).key)
                accountType = ZCASH_SAPLING_KEY
            }

            is AccountType.HardwareCard -> {
                val accountTypeCard = account.type as AccountType.HardwareCard
                key = SecretString(
                    listOf(
                        accountTypeCard.cardId,
                        accountTypeCard.backupCardsCount,
                        accountTypeCard.signedHashes
                    ).joinToString("@")
                )
                passphrase = SecretString(accountTypeCard.walletPublicKey)
                accountType = HARDWARE_CARD
            }

            is AccountType.TrezorDevice -> {
                val trezorDevice = account.type as AccountType.TrezorDevice
                key = SecretString(
                    listOf(
                        trezorDevice.deviceId,
                        trezorDevice.model,
                        trezorDevice.firmwareVersion
                    ).joinToString("@")
                )
                passphrase = SecretString(trezorDevice.walletPublicKey)
                accountType = TREZOR_DEVICE
            }

            is AccountType.LedgerDevice -> {
                val ledgerDevice = account.type as AccountType.LedgerDevice
                key = SecretString(listOf(ledgerDevice.deviceId, ledgerDevice.model).joinToString("@"))
                passphrase = SecretString(ledgerDevice.walletPublicKey)
                accountType = LEDGER_DEVICE
            }
        }

        return AccountRecord(
            id = account.id,
            name = account.name,
            type = accountType,
            origin = account.origin.value,
            isBackedUp = account.isBackedUp,
            isFileBackedUp = account.isFileBackedUp,
            words = words,
            passphrase = passphrase,
            key = key,
            level = account.level
        )
    }

}
