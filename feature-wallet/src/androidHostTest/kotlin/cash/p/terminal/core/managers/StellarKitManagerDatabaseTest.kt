package cash.p.terminal.core.managers

import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.ledger.account.LedgerStellarSigner
import cash.p.terminal.ledger.domain.LedgerAppAccess
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.HardwarePublicKeyType
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.BackgroundManagerState
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.sqlcipher.room.DatabaseMigrationConflictException
import io.horizontalsystems.sqlcipher.room.DatabaseMigrationResult
import io.horizontalsystems.stellarkit.Network
import io.horizontalsystems.stellarkit.Signer
import io.horizontalsystems.stellarkit.StellarKit
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.stellar.sdk.KeyPair
import kotlin.test.assertFailsWith

class StellarKitManagerDatabaseTest {

    private val account = watchAccount(ACCOUNT_ID)
    private val databaseKey = ByteArray(32) { it.toByte() }
    private val keyProvider = mockk<StellarKitDatabaseKeyProvider>()
    private val hardwarePublicKeyStorage = mockk<IHardwarePublicKeyStorage>()
    private val stellarKit = mockk<StellarKit>(relaxed = true)
    private val backgroundManager = mockk<IBackgroundManager> {
        every { stateFlow } returns MutableStateFlow(BackgroundManagerState.Unknown)
    }

    private var createdManager: StellarKitManager? = null

    @Before
    fun setUp() {
        startKoin { modules(module { single { mockk<LedgerAppAccess>(relaxed = true) } }) }
        mockkObject(StellarKit.Companion)
        coEvery { StellarKit.migrateDatabase(any(), any(), any(), any()) } returns DatabaseMigrationResult(0, 1)
        every { StellarKit.clear(any(), any(), any()) } returns Unit
        every {
            StellarKit.getInstance(
                stellarWallet = any(),
                network = any(),
                context = any(),
                walletId = any(),
                databaseKey = any(),
                eventListenerFactory = any(),
            )
        } returns stellarKit
        coEvery { keyProvider.awaitKey(any()) } returns databaseKey
        every { keyProvider.remove(any()) } returns Unit
    }

    @After
    fun tearDown() {
        createdManager?.let { manager ->
            val scopeField = StellarKitManager::class.java.getDeclaredField("scope").apply {
                isAccessible = true
            }
            (scopeField.get(manager) as CoroutineScope).cancel()
        }
        unmockkAll()
        stopKoin()
    }

    @Test
    fun getStellarKitWrapper_watchAccount_migratesBeforeCreatingKitWithSameKey() = runTest {
        val wrapper = createManager().getStellarKitWrapper(account)

        assertSame(stellarKit, wrapper.stellarKit)
        coVerifyOrder {
            StellarKit.migrateDatabase(any(), Network.MainNet, ACCOUNT_ID, databaseKey)
            StellarKit.getInstance(
                stellarWallet = any(),
                network = Network.MainNet,
                context = any(),
                walletId = ACCOUNT_ID,
                databaseKey = databaseKey,
                eventListenerFactory = any(),
            )
        }
    }

    @Test
    fun getStellarKitWrapper_migrationFails_propagatesWithoutCreatingKit() = runTest {
        coEvery { StellarKit.migrateDatabase(any(), any(), any(), any()) } throws
            DatabaseMigrationConflictException("migration conflict")
        val manager = createManager()

        assertFailsWith<DatabaseMigrationConflictException> { manager.getStellarKitWrapper(account) }

        verifyNoKitCreated()
        assertNull(manager.stellarKitWrapper)
        assertNull(manager.currentAccount)
    }

    @Test
    fun getStellarKitWrapper_unsupportedAccount_throwsWithoutTouchingKey() = runTest {
        val tonAccount = account.copy(type = AccountType.TonAddress("UQD5mxRgCuRNLxKxeOjG6r14iSroLF5FtomPnet-sgP5xNJb"))

        assertFailsWith<UnsupportedAccountException> { createManager().getStellarKitWrapper(tonAccount) }

        coVerify(exactly = 0) { keyProvider.awaitKey(any()) }
        coVerify(exactly = 0) { StellarKit.migrateDatabase(any(), any(), any(), any()) }
    }

    @Test
    fun getStellarKitWrapper_otherAccount_destroysOldKitOnceAfterStartJobCancelled() = runTest {
        val startEntered = CompletableDeferred<Unit>()
        val startCancelled = CompletableDeferred<Unit>()
        coEvery { stellarKit.start() } coAnswers {
            startEntered.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                startCancelled.complete(Unit)
            }
        }
        var startCancelledBeforeDestroy = false
        coEvery { stellarKit.destroy() } coAnswers { startCancelledBeforeDestroy = startCancelled.isCompleted }
        val manager = createManager()
        manager.getStellarKitWrapper(account)
        startEntered.await()

        manager.getStellarKitWrapper(watchAccount("other-account-id"))

        coVerify(exactly = 1) { stellarKit.destroy() }
        assertTrue(startCancelledBeforeDestroy)
    }

    @Test
    fun getAddress_hardwareCard_returnsAccountIdWithoutCreatingKit() = runTest {
        val publicKey = KeyPair.random().publicKey
        val hardwarePublicKey = mockk<HardwarePublicKey> {
            every { derivedPublicKey } returns publicKey
        }
        coEvery {
            hardwarePublicKeyStorage.getKeyByBlockchain(ACCOUNT_ID, BlockchainType.Stellar)
        } returns hardwarePublicKey
        val hardwareAccount = account.copy(
            type = AccountType.HardwareCard(
                cardId = "card-id",
                backupCardsCount = 0,
                walletPublicKey = "wallet-public-key",
                signedHashes = 0,
            )
        )

        val address = createManager().getAddress(hardwareAccount)

        assertEquals(KeyPair.fromPublicKey(publicKey).accountId, address)
        verifyNoKitCreated()
    }

    @Test
    fun getStellarKitWrapper_ledgerAccount_createsKitWithLedgerSigner() = runTest {
        val signer = slot<Signer>()
        every {
            StellarKit.getInstance(
                signer = capture(signer),
                network = any(),
                context = any(),
                walletId = any(),
                databaseKey = any(),
                eventListenerFactory = any(),
            )
        } returns stellarKit
        coEvery {
            hardwarePublicKeyStorage.getKeyByBlockchain(ACCOUNT_ID, BlockchainType.Stellar)
        } returns HardwarePublicKey(
            accountId = ACCOUNT_ID,
            blockchainType = BlockchainType.Stellar.uid,
            type = HardwarePublicKeyType.PUBLIC_KEY,
            tokenType = TokenType.Native,
            key = SecretString(STELLAR_ACCOUNT),
            derivationPath = "m/44'/148'/0'",
            publicKey = byteArrayOf(),
            derivedPublicKey = byteArrayOf(),
        )
        val ledgerAccount = account.copy(type = AccountType.LedgerDevice("device", "NanoSPlus", "wallet-key"))

        createManager().getStellarKitWrapper(ledgerAccount)

        assertTrue(signer.captured is LedgerStellarSigner)
        assertTrue(signer.captured.publicKey.contentEquals(KeyPair.fromAccountId(STELLAR_ACCOUNT).publicKey))
    }

    @Test
    fun clear_currentAccount_destroysKitAndClearsEveryNetworkBeforeRemovingKey() = runTest {
        val manager = createManager()
        manager.getStellarKitWrapper(account)

        manager.clear(ACCOUNT_ID)

        coVerifyOrder {
            stellarKit.destroy()
            StellarKit.clear(any(), Network.MainNet, ACCOUNT_ID)
            StellarKit.clear(any(), Network.TestNet, ACCOUNT_ID)
            keyProvider.remove(ACCOUNT_ID)
        }
        coVerify(exactly = 1) { stellarKit.destroy() }
        assertNull(manager.stellarKitWrapper)
    }

    @Test
    fun clear_fileClearFails_keepsKey() = runTest {
        every { StellarKit.clear(any(), any(), any()) } throws DatabaseMigrationConflictException("clear conflict")

        assertFailsWith<DatabaseMigrationConflictException> { createManager().clear(ACCOUNT_ID) }

        verify(exactly = 0) { keyProvider.remove(any()) }
    }

    @Test
    fun clear_keyRemovalFails_propagates() = runTest {
        every { keyProvider.remove(any()) } throws KitDatabaseKeyException("remove failed")

        assertFailsWith<KitDatabaseKeyException> { createManager().clear(ACCOUNT_ID) }

        verify(exactly = 1) { StellarKit.clear(any(), Network.MainNet, ACCOUNT_ID) }
    }

    private fun verifyNoKitCreated() {
        verify(exactly = 0) {
            StellarKit.getInstance(
                stellarWallet = any(),
                network = any(),
                context = any(),
                walletId = any(),
                databaseKey = any(),
                eventListenerFactory = any(),
            )
        }
        verify(exactly = 0) {
            StellarKit.getInstance(
                signer = any(),
                network = any(),
                context = any(),
                walletId = any(),
                databaseKey = any(),
                eventListenerFactory = any(),
            )
        }
    }

    private fun createManager() = StellarKitManager(
        backgroundManager = backgroundManager,
        hardwarePublicKeyStorage = hardwarePublicKeyStorage,
        hardwareSigners = AndroidStellarHardwareSigners(
            TrezorHardwareSigners(mockk(), mockk(relaxed = true), mockk(), mockk()),
        ),
        deviceSigners = DeviceSignerFactory(mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true)),
        platformContexts = mockk(relaxed = true),
        storageNaming = IdentityKitStorageNaming,
        backgroundKeepAliveManager = mockk(relaxed = true),
        networkErrorTracker = mockk(relaxed = true),
        offlineModeManager = mockk(relaxed = true),
        stellarKitDatabaseKeyProvider = keyProvider,
    ).also { createdManager = it }

    private fun watchAccount(id: String) = Account(
        id = id,
        name = "Stellar",
        type = AccountType.StellarAddress("GBRPYHIL2CI3FNQ4BXLFMNDLFJUNPU2HY3ZMFSHONUCEOASW7QC7OX2H"),
        origin = AccountOrigin.Created,
        level = 0,
    )

    private companion object {
        const val ACCOUNT_ID = "account-id"
        const val STELLAR_ACCOUNT = "GBRPYHIL2CI3FNQ4BXLFMNDLFJUNPU2HY3ZMFSHONUCEOASW7QC7OX2H"
    }
}
