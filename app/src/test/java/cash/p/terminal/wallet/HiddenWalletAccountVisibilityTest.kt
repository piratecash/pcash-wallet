package cash.p.terminal.wallet

import android.content.Context
import cash.p.terminal.core.managers.DefaultUserManager
import cash.p.terminal.core.storage.AccountsDao
import cash.p.terminal.core.storage.AccountsStorage
import cash.p.terminal.core.storage.ActiveAccountDao
import cash.p.terminal.core.storage.AppDatabase
import cash.p.terminal.core.storage.SingleDatabaseStorageRouter
import cash.p.terminal.core.storage.StaticAppDatabaseProvider
import cash.p.terminal.entities.ActiveAccount
import cash.p.terminal.wallet.entities.AccountRecord
import cash.p.terminal.wallet.hardware.HardwareCardVerificationStorage
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.managers.UserManager
import cash.p.terminal.wallet.useCases.IGetMoneroWalletFilesNameUseCase
import cash.p.terminal.wallet.useCases.RemoveMoneroWalletFilesUseCase
import io.mockk.coEvery
import io.horizontalsystems.core.DefaultDispatcherProvider
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HiddenWalletAccountVisibilityTest {

    private val accountsDao = InMemoryAccountsDao()
    private val activeAccountDao = InMemoryActiveAccountDao()
    private val router = SingleDatabaseStorageRouter(
        StaticAppDatabaseProvider(FakeAppDatabase(accountsDao, activeAccountDao))
    )
    private val storage = AccountsStorage(router)
    private val getMoneroWalletFilesNameUseCase = mockk<IGetMoneroWalletFilesNameUseCase>()
    private val removeMoneroWalletFilesUseCase: RemoveMoneroWalletFilesUseCase =
        RemoveMoneroWalletFilesUseCase(
            appContext = mockk<Context>(relaxed = true),
            getMoneroWalletFilesNameUseCase = getMoneroWalletFilesNameUseCase
        )
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true)
    private val accountManager = AccountManager(
        storage = storage,
        getMoneroWalletFilesNameUseCase = getMoneroWalletFilesNameUseCase,
        removeMoneroWalletFilesUseCase = removeMoneroWalletFilesUseCase,
        balanceHiddenManager = balanceHiddenManager,
        deletionPreflight = mockk(relaxed = true),
        dispatcherProvider = DefaultDispatcherProvider(),
        hardwareCardVerificationStorage = mockk<HardwareCardVerificationStorage>(relaxed = true),
    )

    @Before
    fun setup() {
        accountsDao.reset()
        activeAccountDao.reset()
        listOf(
            testAccount(id = "regular", level = 0),
            testAccount(id = "duress", level = 1),
            testAccount(id = "hidden-1", level = -1),
            testAccount(id = "hidden-2", level = -2)
        ).forEach { storage.save(it) }
        coEvery { getMoneroWalletFilesNameUseCase.invoke(any()) } returns null
    }

    @Test
    fun `hidden wallets are excluded from regular level`() {
        accountManager.setLevel(0)

        val ids = accountManager.accounts.map { it.id }

        assertTrue(ids.contains("regular"))
        assertTrue(ids.contains("duress"))
        assertTrue(ids.none { it.startsWith("hidden") })
    }

    @Test
    fun `hidden wallets are excluded from duress level`() {
        accountManager.setLevel(1)

        val ids = accountManager.accounts.map { it.id }

        assertEquals(listOf("duress"), ids)
    }

    @Test
    fun `hidden level exposes only its own wallets`() {
        accountManager.setLevel(-2)

        val ids = accountManager.accounts.map { it.id }

        assertEquals(listOf("hidden-2"), ids)
    }

    @Test
    fun `accounts storage counts wallets per hidden level`() {
        assertEquals(1, storage.accountCount(-1))
        assertEquals(1, storage.accountCount(-2))
        assertEquals(0, storage.accountCount(-99))
    }

    @Test
    fun accountCount_mainLevel_hiddenAndDeletedAccountsAreNotCounted() {
        storage.save(testAccount(id = "deleted", level = 0))
        storage.delete("deleted")

        assertEquals(2, storage.accountCount(UserManager.MAIN_USER_LEVEL))
    }

    @Test
    fun setUserLevel_levelBelowRoot_opensItsWalletsAndItsActiveAccount() {
        storage.save(testAccount(id = "hidden-1-active", level = -1))
        storage.setActiveAccountId(-1, "hidden-1-active")

        DefaultUserManager(accountManager, router).setUserLevel(-1)

        assertEquals(setOf("hidden-1", "hidden-1-active"), accountManager.accounts.map { it.id }.toSet())
        assertEquals("hidden-1-active", accountManager.activeAccount?.id)
    }

    @Test
    fun accountsAtLevel_levelBelowRoot_theirLevelsResolveToAStore() {
        val hidden = accountManager.accountsAtLevel(-2).single()

        val level = checkNotNull(router.levelOf(hidden.id))

        assertEquals(-2, level)
        assertSame(router.level(router.rootLevel), router.level(level))
    }

    private fun testAccount(id: String, level: Int): Account {
        return Account(
            id = id,
            name = id,
            type = AccountType.EvmAddress(id),
            origin = AccountOrigin.Restored,
            level = level,
            isBackedUp = true
        )
    }
}

private class FakeAppDatabase(
    private val accountsDao: AccountsDao,
    private val activeAccountDao: ActiveAccountDao,
) : AppDatabase() {

    override fun accountsDao(): AccountsDao = accountsDao
    override fun activeAccountDao(): ActiveAccountDao = activeAccountDao

    override fun chartIndicatorSettingsDao() = unsupported()
    override fun walletsDao() = unsupported()
    override fun enabledWalletsCacheDao() = unsupported()
    override fun blockchainSettingDao() = unsupported()
    override fun evmSyncSourceDao() = unsupported()
    override fun restoreSettingDao() = unsupported()
    override fun logsDao() = unsupported()
    override fun marketFavoritesDao() = unsupported()
    override fun wcSessionDao() = unsupported()
    override fun addressLabelDao() = unsupported()
    override fun evmMethodLabelDao() = unsupported()
    override fun syncerStateDao() = unsupported()
    override fun tokenAutoEnabledBlockchainDao() = unsupported()
    override fun spamAddressDao() = unsupported()
    override fun pinDao() = unsupported()
    override fun swapProviderTransactionsDao() = unsupported()
    override fun hardwarePublicKeyDao() = unsupported()
    override fun recentAddressDao() = unsupported()
    override fun moneroFileDao() = unsupported()
    override fun pendingMultiSwapDao() = unsupported()
    override fun pendingTransactionDao() = unsupported()
    override fun locallyCreatedTransactionDao() = unsupported()
    override fun zcashSingleUseAddressDao() = unsupported()
    override fun userDeletedWalletDao() = unsupported()
    override fun poisonAddressDao() = unsupported()
    override fun offlineSignedTransactionDao() = unsupported()
    override fun offlineBlockchainDao() = unsupported()
    override fun stackingCacheDao() = unsupported()
    override fun nftItemDao() = unsupported()
    override fun nftCollectionPrefDao() = unsupported()
    override fun emergencyTransferDao() = unsupported()
    override fun excludedFromTotalWalletDao() = unsupported()

    private fun unsupported(): Nothing = throw NotImplementedError()
    override fun createInvalidationTracker() = unsupported()

    override fun clearAllTables() = unsupported()
}

private class InMemoryAccountsDao : AccountsDao {
    private val accounts = linkedMapOf<String, AccountRecord>()

    override fun getIds(): List<String> = accounts.keys.toList()

    override fun isAvailable(id: String): Boolean = accounts[id]?.deleted == false

    fun reset() {
        accounts.clear()
    }

    override fun insert(accountRow: AccountRecord) {
        accounts[accountRow.id] = accountRow.copy().also {
            it.deleted = accountRow.deleted
        }
    }

    override fun update(accountRow: AccountRecord) {
        insert(accountRow)
    }

    override fun loadAccount(id: String): AccountRecord? = accounts[id]?.copy()

    override fun loadVisibleAccount(id: String, accountsMinLevel: Int): AccountRecord? =
        getAll(accountsMinLevel).find { it.id == id }

    override fun delete(id: String) {
        accounts[id]?.let { accounts[id] = it.apply { deleted = true } }
    }

    override fun updateName(id: String, name: String) {
        accounts[id]?.let { accounts[id] = it.copy(name = name) }
    }

    override fun updateBackupFlags(id: String, isBackedUp: Boolean, isFileBackedUp: Boolean) {
        accounts[id]?.let { accounts[id] = it.copy(isBackedUp = isBackedUp, isFileBackedUp = isFileBackedUp) }
    }

    override fun updateLevels(accountIds: List<String>, level: Int) {
        accountIds.forEach { id ->
            accounts[id]?.let { record ->
                accounts[id] = record.copy(level = level)
            }
        }
    }

    override fun updateMaxLevel(level: Int) {
        accounts.values.forEach { record ->
            if (record.level > level) {
                accounts[record.id] = record.copy(level = level)
            }
        }
    }

    override fun getAll(accountsMinLevel: Int): List<AccountRecord> =
        accounts.values.filter { !it.deleted && it.level >= accountsMinLevel }.map { it.copy() }

    override fun getAccountForLevel(level: Int): List<AccountRecord> =
        accounts.values.filter { !it.deleted && it.level == level }.map { it.copy() }

    override fun getDeletedIds(): List<String> =
        accounts.values.filter { it.deleted }.map { it.id }

    override fun getTotalCount(): Int =
        accounts.values.count { !it.deleted }

    override fun deleteAll() {
        accounts.values.forEach { it.deleted = true }
    }

    override fun clearDeleted(accountIds: List<String>) {
        accountIds.forEach { id ->
            if (accounts[id]?.deleted == true) {
                accounts.remove(id)
            }
        }
    }

    override fun getCountByLevel(level: Int): Int =
        accounts.values.count { !it.deleted && it.level == level }

    override fun getCountMinLevel(level: Int): Int =
        accounts.values.count { !it.deleted && it.level >= level }

    override fun getLevel(id: String): Int? = accounts[id]?.takeUnless { it.deleted }?.level
}

private class InMemoryActiveAccountDao : ActiveAccountDao {
    private val active = mutableMapOf<Int, ActiveAccount>()

    fun reset() = active.clear()

    override fun getActiveAccount(level: Int): ActiveAccount? = active[level]

    override fun insertActiveAccount(activeAccount: ActiveAccount) {
        active[activeAccount.level] = activeAccount
    }

    override fun deleteActiveAccount(level: Int) {
        active.remove(level)
    }
}
