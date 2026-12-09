package cash.p.terminal.shared.desktop.vault

import cash.p.terminal.core.managers.RestoreSettings
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.TrezorMoneroHeight
import cash.p.terminal.core.storage.RestoreSettingsStorage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DesktopTrezorMoneroHeightStoreTest {
    private val fixture = VaultLevelsFixture()
    private val store get() = DesktopTrezorMoneroHeightStore(fixture.vault)
    private val manager
        get() = RestoreSettingsManager(RestoreSettingsStorage(fixture.router), mockk(), mockk(), mockk(), store)

    @AfterTest
    fun tearDown() = runBlocking { fixture.tearDown() }

    @Test
    fun trezorMoneroRestoreHeight_reAddedAfterDeleteAndCleanup_offersTheSavedHeight() = runBlocking<Unit> {
        fixture.create()
        val deleted = addTrezor("first")
        manager.save(RestoreSettings().apply { birthdayHeight = HEIGHT }, deleted, BlockchainType.Monero)

        fixture.accountsStorage.delete(deleted.id)
        fixture.accountsStorage.clearDeleted(listOf(deleted.id))

        assertEquals(HEIGHT, manager.trezorMoneroRestoreHeight(trezor("second", level = 0)))
    }

    @Test
    fun savePendingMoneroRescan_fromTheParentLogin_storesTheHeightInTheAccountsLevel() = runBlocking<Unit> {
        fixture.mainWithDuress()
        val duressTrezor = addTrezor("duress-trezor", level = 1)

        manager.savePendingMoneroRescan(duressTrezor, HEIGHT)

        assertEquals(HEIGHT, manager.trezorMoneroRestoreHeight(duressTrezor))
        assertNull(manager.trezorMoneroRestoreHeight(trezor("main-trezor", level = 0)))
        // Levels count from the login's root: the duress level is 0 when entered with its password.
        fixture.reloginOk(DURESS_PASSWORD)
        assertEquals(HEIGHT, manager.trezorMoneroRestoreHeight(trezor("re-added", level = 0)))
    }

    @Test
    fun put_sameWallet_keepsTheLowestHeight() = runBlocking<Unit> {
        fixture.create()
        val owner = addTrezor("trezor")

        store.put(TrezorMoneroHeight(owner, WALLET_KEY, HEIGHT))
        store.put(TrezorMoneroHeight(owner, WALLET_KEY, HEIGHT + 100))
        assertEquals(HEIGHT, store.get(owner, WALLET_KEY))

        store.put(TrezorMoneroHeight(owner, WALLET_KEY, HEIGHT - 100))
        assertEquals(HEIGHT - 100, store.get(owner, WALLET_KEY))
    }

    // Warm narrowing keeps the session and its absolute levels; the release is held so the main store is still open.
    @Test
    fun put_sessionNarrowedInPlaceAfterTheHeightWasRead_writesNothing() = runBlocking<Unit> {
        fixture.mainWithDuress()
        val mainTrezor = addTrezor("main-trezor")
        val height = TrezorMoneroHeight(mainTrezor, WALLET_KEY, HEIGHT)
        val session = fixture.session
        val released = CompletableDeferred<Unit>()
        fixture.walletLayer.onReleased = { released.await() }
        fixture.vault.lock()
        assertEquals(UnlockOutcome.Success, fixture.vault.unlock(password(DURESS_PASSWORD)))
        assertNotNull(session.account(mainTrezor.id))
        assertNull(session.levelOf(mainTrezor.id))

        store.put(height)
        released.complete(Unit)
        fixture.vault.awaitLevelRelease()

        assertNull(store.get(trezor("duress-view", level = 1), WALLET_KEY))
        fixture.reloginOk()
        assertNull(store.get(trezor("main-view", level = 0), WALLET_KEY))
    }

    @Test
    fun trezorMoneroRestoreHeight_deletedAtTheChildLevelReAddedFromTheParent_ignoresTheChildsHeight() =
        runBlocking<Unit> {
            fixture.mainWithDuress()
            val childTrezor = addTrezor("child-trezor", level = 1)
            manager.save(RestoreSettings().apply { birthdayHeight = HEIGHT }, childTrezor, BlockchainType.Monero)
            fixture.accountsStorage.delete(childTrezor.id)
            val parentTrezor = trezor("parent-trezor", level = 0)

            assertNull(manager.trezorMoneroRestoreHeight(parentTrezor))
            assertFalse(store.sharesLevel(childTrezor, parentTrezor))
        }

    private fun addTrezor(id: String, level: Int = 0): Account {
        fixture.accountsStorage.save(trezor(id, level = 0))
        if (level != 0) fixture.router.setLevel(listOf(id), level)
        return checkNotNull(fixture.accountsStorage.loadAccount(id))
    }

    private fun trezor(id: String, level: Int) = Account(
        id = id,
        name = id,
        type = AccountType.TrezorDevice("device-id", "T3T1", "2.8.10", WALLET_KEY),
        origin = AccountOrigin.Created,
        level = level,
    )

    private companion object {
        const val WALLET_KEY = "wallet-key"
        const val HEIGHT = 3_529_956L
    }
}
