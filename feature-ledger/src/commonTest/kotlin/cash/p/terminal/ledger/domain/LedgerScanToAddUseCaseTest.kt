package cash.p.terminal.ledger.domain

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.ledger.FakeKeyFetcher
import cash.p.terminal.ledger.FakeLedgerDevice
import cash.p.terminal.ledger.taprootSafety
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.ledgerkit.apdu.LedgerException
import cash.p.terminal.ledgerkit.transport.LedgerTransport
import cash.p.terminal.ledgerkit.transport.LedgerTransportProvider
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwarePublicKeySpecs
import cash.p.terminal.wallet.hardware.HardwareVendor
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerScanToAddUseCaseTest {

    private val ethereum = TokenQuery(BlockchainType.Ethereum, TokenType.Native)
    private val solana = TokenQuery(BlockchainType.Solana, TokenType.Native)
    private val zcash = TokenQuery(BlockchainType.Zcash, TokenType.AddressSpecTyped(TokenType.AddressSpecType.Transparent))
    private val account = mockk<Account> {
        every { id } returns ACCOUNT_ID
        every { type } returns AccountType.LedgerDevice("device", "NanoX", "eth-key")
        every { isHardwareWalletAccount } returns true
    }
    private val accountManager = mockk<IAccountManager> { every { account(ACCOUNT_ID) } returns account }
    private val storage = mockk<IHardwarePublicKeyStorage> { coEvery { save(any()) } just runs }
    private val userOperations = LedgerUserOperations()

    @Test
    fun addTokensByScan_requestedAppHoldsStoredKey_readsProvenAppFirstAndSavesKeys() = runTest {
        val device = FakeLedgerDevice(
            installedApps = mapOf("Ethereum" to "1.12.0", "Solana" to "1.9.0", LedgerAppRequirements.ZCASH_APP to "4.0.0"),
        )
        storeKeys(ethereum to "eth-key", solana to "sol-key")
        val zcashApp = FakeKeyFetcher(LedgerAppRequirements.ZCASH_APP, device, mapOf(zcash to "zec-key"))
        val fetchers = LedgerAppKeyFetchers(
            listOf(
                FakeKeyFetcher("Ethereum", device, mapOf(ethereum to "eth-key")),
                FakeKeyFetcher("Solana", device, mapOf(solana to "sol-key")),
                zcashApp,
            ),
        )
        val session = LedgerSession(device.provider)
        val useCase = LedgerScanToAddUseCase(
            accountManager,
            LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety()),
            LedgerKeyReader(session, fetchers, userOperations, taprootSafety()),
            storage,
            TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope),
            userOperations,
        )

        val allAdded = useCase.addTokensByScan(listOf(zcash, solana), cardId = "", accountId = ACCOUNT_ID)

        assertTrue(allAdded)
        // The same-device re-check runs in the first app read, so Zcash is opened once.
        assertEquals(listOf(LedgerAppRequirements.ZCASH_APP), zcashApp.openAppOnFetch)
        coVerify { storage.save(match { saved -> saved.map { it.key.value } == listOf("sol-key", "zec-key") }) }
    }

    @Test
    fun scan_appNotInstalled_returnsSkippedReasonAndSavesFoundKeys() = runTest {
        val device = FakeLedgerDevice(installedApps = mapOf("Ethereum" to "1.12.0"))
        storeKeys(ethereum to "eth-key")
        val useCase = useCase(device, FakeKeyFetcher("Ethereum", device, mapOf(ethereum to "eth-key")), solanaFetcher(device))

        val read = useCase.scan(listOf(ethereum, solana), ACCOUNT_ID)

        assertEquals(listOf("eth-key"), read.keys.map { it.key })
        assertEquals("Solana", assertIs<LedgerAppMissingException>(read.skipped.single().reason).appName)
        coVerify { storage.save(match { saved -> saved.map { it.key.value } == listOf("eth-key") }) }
    }

    @Test
    fun addTokensByScan_appNotInstalled_returnsFalse() = runTest {
        val device = FakeLedgerDevice(installedApps = mapOf("Ethereum" to "1.12.0"))
        storeKeys(ethereum to "eth-key")
        val useCase = useCase(device, FakeKeyFetcher("Ethereum", device, mapOf(ethereum to "eth-key")), solanaFetcher(device))

        assertFalse(useCase.addTokensByScan(listOf(ethereum, solana), cardId = "", accountId = ACCOUNT_ID))
    }

    @Test
    fun addTokensByScan_unsupportedQueryWithoutSkip_returnsFalse() = runTest {
        val device = FakeLedgerDevice(installedApps = mapOf("Ethereum" to "1.12.0"))
        storeKeys(ethereum to "eth-key")
        val useCase = useCase(device, FakeKeyFetcher("Ethereum", device, mapOf(ethereum to "eth-key")))

        assertFalse(useCase.addTokensByScan(listOf(ethereum, solana), cardId = "", accountId = ACCOUNT_ID))
    }

    @Test
    fun scan_running_userOperationSpansAccountLookupToSave() = runTest {
        val device = FakeLedgerDevice(installedApps = mapOf("Ethereum" to "1.12.0", "Solana" to "1.9.0"))
        storeKeys(ethereum to "eth-key")
        val activity = mutableListOf<Boolean>()
        every { accountManager.account(ACCOUNT_ID) } answers { activity += userOperations.isActive; account }
        coEvery { storage.save(any()) } answers { activity += userOperations.isActive }
        val useCase = useCase(device, FakeKeyFetcher("Ethereum", device, mapOf(ethereum to "eth-key")), solanaFetcher(device))

        useCase.scan(listOf(ethereum, solana), ACCOUNT_ID)

        assertEquals(listOf(true, true), activity)
        assertFalse(userOperations.isActive)
    }

    @Test
    fun scan_connectionProvenByEarlierScan_readsWithoutOpeningIdentityApp() = runTest {
        val device = FakeLedgerDevice(installedApps = mapOf("Ethereum" to "1.12.0", "Solana" to "1.9.0"))
        storeKeys(ethereum to "eth-key", solana to "sol-key")
        val ethApp = CountingHoldsKeyFetcher(FakeKeyFetcher("Ethereum", device, mapOf(ethereum to "eth-key")))
        val solApp = CountingHoldsKeyFetcher(solanaFetcher(device))
        val fetchers = LedgerAppKeyFetchers(listOf(ethApp, solApp))
        val session = LedgerSession(device.provider)
        val appAccess = LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety())
        appAccess.withLedgerApp(account, solana) {}
        val useCase = useCase(session, appAccess, fetchers)
        val solChecksBefore = solApp.holdsKeyCalls

        // Staying in the already-open app causes no reconnect, so no identity re-check runs.
        val sameAppRead = useCase.scan(listOf(solana), ACCOUNT_ID)
        assertEquals(listOf("sol-key"), sameAppRead.keys.map { it.key })
        assertEquals(solChecksBefore, solApp.holdsKeyCalls)
        assertEquals(0, ethApp.holdsKeyCalls)

        // Switching to a new app increments transportGeneration and triggers the closing identity check.
        val switchedRead = useCase.scan(listOf(ethereum), ACCOUNT_ID)
        assertEquals(listOf("eth-key"), switchedRead.keys.map { it.key })
        assertEquals(1, ethApp.holdsKeyCalls)
    }

    @Test
    fun scan_connectionChangesDuringRead_provesNewConnectionAndSavesRepeatedRead() = runTest {
        val device = FakeLedgerDevice(installedApps = mapOf("Ethereum" to "1.12.0", "Solana" to "1.9.0"))
        storeKeys(ethereum to "eth-key")
        val session = LedgerSession(device.provider)
        val ethKey = FakeKeyFetcher("Ethereum", device, mapOf(ethereum to "eth-key"))
        val ethApp = ConnectionDroppingFetcher(ethKey, session, drops = 1)
        val fetchers = LedgerAppKeyFetchers(listOf(ethApp, solanaFetcher(device)))
        val appAccess = LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety())
        appAccess.withLedgerApp(account, ethereum) {}
        val warmConnection = session.connectionId

        val read = useCase(session, appAccess, fetchers).scan(listOf(ethereum, solana), ACCOUNT_ID)

        assertEquals(listOf("eth-key", "sol-key"), read.keys.map { it.key })
        coVerify(exactly = 1) { storage.save(any()) }
        val proof = appAccess.verifyIdentity(account, emptyList())
        assertNull(proof.app)
        assertNotEquals(warmConnection, proof.connectionId)
    }

    @Test
    fun scan_connectionChangesDuringRepeatedRead_throwsTransportClosedAndSavesNothing() = runTest {
        val device = FakeLedgerDevice(installedApps = mapOf("Ethereum" to "1.12.0", "Solana" to "1.9.0"))
        storeKeys(ethereum to "eth-key")
        val session = LedgerSession(device.provider)
        val ethKey = FakeKeyFetcher("Ethereum", device, mapOf(ethereum to "eth-key"))
        val ethApp = ConnectionDroppingFetcher(ethKey, session, drops = 2)
        val fetchers = LedgerAppKeyFetchers(listOf(ethApp, solanaFetcher(device)))
        val appAccess = LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety())
        appAccess.withLedgerApp(account, ethereum) {}

        assertFailsWith<LedgerException.TransportClosed> {
            useCase(session, appAccess, fetchers).scan(listOf(ethereum, solana), ACCOUNT_ID)
        }
        coVerify(exactly = 0) { storage.save(any()) }
    }

    @Test
    fun scan_anotherLedgerAnswersAfterAppSwitch_savesNothingAndDropsProof() = runTest {
        val apps = mapOf("Ethereum" to "1.12.0", "Solana" to "1.9.0")
        val deviceA = FakeLedgerDevice(installedApps = apps)
        val deviceB = FakeLedgerDevice(installedApps = apps, keyPrefix = "B-")
        var opens = 0
        // Device A serves the proof and the first read; the reconnect of the app switch reaches device B.
        val swapped = LedgerTransportProvider { (if (opens++ < 2) deviceA else deviceB).provider.open() }
        val session = LedgerSession(swapped)
        storeKeys(ethereum to "eth-key")
        val fetchers = LedgerAppKeyFetchers(
            listOf(FakeKeyFetcher("Ethereum", deviceA, mapOf(ethereum to "eth-key")), solanaFetcher(deviceB)),
        )
        val appAccess = LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety())
        appAccess.withLedgerApp(account, ethereum) {}

        assertFailsWith<LedgerIdentityMismatchException> {
            useCase(session, appAccess, fetchers).scan(listOf(ethereum, solana), ACCOUNT_ID)
        }
        coVerify(exactly = 0) { storage.save(any()) }
        assertFailsWith<LedgerIdentityMismatchException> { appAccess.verifyIdentity(account, emptyList()) }
    }

    @Test
    fun scan_singleNewApp_anotherLedgerAnswersAfterAppSwitch_savesNothingAndDropsProof() = runTest {
        val apps = mapOf("Ethereum" to "1.12.0", "Solana" to "1.9.0")
        val deviceA = FakeLedgerDevice(installedApps = apps)
        val deviceB = FakeLedgerDevice(installedApps = apps, keyPrefix = "B-")
        var opens = 0
        val session = LedgerSession { (if (opens++ < 2) deviceA else deviceB).provider.open() }
        storeKeys(ethereum to "eth-key")
        val fetchers = LedgerAppKeyFetchers(
            listOf(FakeKeyFetcher("Ethereum", deviceA, mapOf(ethereum to "eth-key")), solanaFetcher(deviceB)),
        )
        val appAccess = LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety())
        appAccess.withLedgerApp(account, ethereum) {}

        assertFailsWith<LedgerIdentityMismatchException> {
            useCase(session, appAccess, fetchers).scan(listOf(solana), ACCOUNT_ID)
        }
        coVerify(exactly = 0) { storage.save(any()) }
        assertFailsWith<LedgerIdentityMismatchException> { appAccess.verifyIdentity(account, emptyList()) }
    }

    @Test
    fun scan_declinedExportAfterAnotherLedgerAnswered_forgetsProofAndRejectsRetry() = runTest {
        val apps = mapOf("Ethereum" to "1.12.0", LedgerAppRequirements.ZCASH_APP to "4.0.0")
        val deviceA = FakeLedgerDevice(installedApps = apps)
        val deviceB = FakeLedgerDevice(installedApps = apps, keyPrefix = "B-")
        var opens = 0
        val session = LedgerSession { (if (opens++ < 2) deviceA else deviceB).provider.open() }
        storeKeys(ethereum to "eth-key")
        val zcashFetcher = DecliningOnceFetcher(
            FakeKeyFetcher(LedgerAppRequirements.ZCASH_APP, deviceB, mapOf(zcash to "zec-key")),
        )
        val fetchers = LedgerAppKeyFetchers(
            listOf(FakeKeyFetcher("Ethereum", deviceA, mapOf(ethereum to "eth-key")), zcashFetcher),
        )
        val appAccess = LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety())
        appAccess.withLedgerApp(account, ethereum) {}
        val useCase = useCase(session, appAccess, fetchers)

        val firstRead = useCase.scan(listOf(zcash), ACCOUNT_ID)
        assertEquals(emptyList(), firstRead.keys)
        assertEquals(listOf(LedgerAppRequirements.ZCASH_APP), firstRead.skippedApps)

        assertFailsWith<LedgerIdentityMismatchException> { useCase.scan(listOf(zcash), ACCOUNT_ID) }
        coVerify(exactly = 0) { storage.save(match { it.isNotEmpty() }) }
    }

    @Test
    fun scan_partialScanWithSkippedAppAfterAnotherLedgerAnswered_savesNothingAndDropsProof() = runTest {
        val polygon = TokenQuery(BlockchainType.Polygon, TokenType.Native)
        val apps = mapOf("Ethereum" to "1.12.0", LedgerAppRequirements.ZCASH_APP to "4.0.0")
        val deviceA = FakeLedgerDevice(installedApps = apps)
        val deviceB = FakeLedgerDevice(installedApps = apps, keyPrefix = "B-")
        var opens = 0
        val session = LedgerSession { (if (opens++ < 2) deviceA else deviceB).provider.open() }
        storeKeys(ethereum to "eth-key", polygon to "pol-key")
        val zcashFetcher = DecliningOnceFetcher(
            FakeKeyFetcher(LedgerAppRequirements.ZCASH_APP, deviceB, mapOf(zcash to "zec-key")),
        )
        val fetchers = LedgerAppKeyFetchers(
            listOf(
                FakeKeyFetcher("Ethereum", deviceA, mapOf(ethereum to "eth-key", polygon to "pol-key")),
                zcashFetcher,
            ),
        )
        val appAccess = LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety())
        appAccess.withLedgerApp(account, ethereum) {}

        assertFailsWith<LedgerIdentityMismatchException> {
            useCase(session, appAccess, fetchers).scan(listOf(polygon, zcash), ACCOUNT_ID)
        }
        coVerify(exactly = 0) { storage.save(any()) }
        assertFailsWith<LedgerIdentityMismatchException> { appAccess.verifyIdentity(account, emptyList()) }
    }

    @Test
    fun scan_otherAccountSwappedDeviceBeforeScan_reVerifiesAndSavesNothing() = runTest {
        val apps = mapOf("Ethereum" to "1.12.0", "Solana" to "1.9.0")
        val deviceA = FakeLedgerDevice(installedApps = apps)
        val deviceB = FakeLedgerDevice(installedApps = apps, keyPrefix = "B-")
        var opens = 0
        val session = LedgerSession { (if (opens++ < 2) deviceA else deviceB).provider.open() }
        val accountBId = "ledger-account-b"
        val accountB = mockk<Account> {
            every { id } returns accountBId
            every { type } returns AccountType.LedgerDevice("device-b", "NanoX", "B-sol-key")
            every { isHardwareWalletAccount } returns true
        }
        storeKeys(ethereum to "eth-key")
        val storedB = storedKey(solana, "B-sol-key", accountBId)
        coEvery { storage.getKey(accountBId, solana.blockchainType, solana.tokenType) } returns storedB
        val fetchers = LedgerAppKeyFetchers(
            listOf(FakeKeyFetcher("Ethereum", deviceA, mapOf(ethereum to "eth-key")), solanaFetcher(deviceB)),
        )
        val appAccess = LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety())
        appAccess.withLedgerApp(account, ethereum) {}
        appAccess.withLedgerApp(accountB, solana) {}

        assertFailsWith<LedgerIdentityMismatchException> {
            useCase(session, appAccess, fetchers).scan(listOf(solana), ACCOUNT_ID)
        }
        coVerify(exactly = 0) { storage.save(any()) }
    }

    @Test
    fun scan_interveningOperationSwapsDeviceBetweenVerifyAndFirstRead_savesNothingAndDropsProof() = runTest {
        val apps = mapOf("Ethereum" to "1.12.0", "Solana" to "1.9.0")
        val deviceA = FakeLedgerDevice(installedApps = apps)
        val deviceB = FakeLedgerDevice(installedApps = apps, keyPrefix = "B-")
        var useDeviceB = false
        val session = LedgerSession { (if (useDeviceB) deviceB else deviceA).provider.open() }
        storeKeys(ethereum to "eth-key")
        var spawned = false
        val ethApp = object : LedgerAppKeyFetcher by FakeKeyFetcher("Ethereum", deviceA, mapOf(ethereum to "eth-key")) {
            override suspend fun holdsKey(
                transport: LedgerTransport,
                query: TokenQuery,
                expectedKey: String,
                expectedPublicKey: ByteArray,
            ): Boolean {
                val base = FakeKeyFetcher("Ethereum", deviceA, mapOf(ethereum to "eth-key"))
                val matches = base.holdsKey(transport, query, expectedKey, expectedPublicKey)
                if (!spawned && matches) {
                    spawned = true
                    useDeviceB = true
                    // Queues behind verifyIdentity's mutex so it runs before keyReader.read acquires it.
                    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                        session.withApp("Solana", "1.9.0") {}
                    }
                }
                return matches
            }
        }
        val fetchers = LedgerAppKeyFetchers(listOf(ethApp, solanaFetcher(deviceB)))
        val appAccess = LedgerAppAccess(session, fetchers, storage, userOperations, taprootSafety())

        assertFailsWith<LedgerIdentityMismatchException> {
            useCase(session, appAccess, fetchers).scan(listOf(ethereum, solana), ACCOUNT_ID)
        }
        coVerify(exactly = 0) { storage.save(any()) }
        assertFailsWith<LedgerIdentityMismatchException> { appAccess.verifyIdentity(account, emptyList()) }
    }

    private fun solanaFetcher(device: FakeLedgerDevice) = FakeKeyFetcher("Solana", device, mapOf(solana to "sol-key"))

    private fun TestScope.useCase(device: FakeLedgerDevice, vararg fetchers: LedgerAppKeyFetcher): LedgerScanToAddUseCase {
        val appFetchers = LedgerAppKeyFetchers(fetchers.toList())
        val session = LedgerSession(device.provider)
        val appAccess = LedgerAppAccess(session, appFetchers, storage, userOperations, taprootSafety())
        return useCase(session, appAccess, appFetchers)
    }

    private fun TestScope.useCase(
        session: LedgerSession,
        appAccess: LedgerAppAccess,
        fetchers: LedgerAppKeyFetchers,
    ) = LedgerScanToAddUseCase(
        accountManager,
        appAccess,
        LedgerKeyReader(session, fetchers, userOperations, taprootSafety()),
        storage,
        TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope),
        userOperations,
    )

    /** Drops the session's connection after each of its first [drops] key reads, as an unnoticed replug would. */
    private class ConnectionDroppingFetcher(
        private val inner: LedgerAppKeyFetcher,
        private val session: LedgerSession,
        private var drops: Int,
    ) : LedgerAppKeyFetcher by inner {
        override suspend fun fetchKeys(transport: LedgerTransport, queries: List<TokenQuery>): List<LedgerKey> =
            inner.fetchKeys(transport, queries).also { if (drops-- > 0) session.close() }
    }

    private class CountingHoldsKeyFetcher(private val inner: LedgerAppKeyFetcher) : LedgerAppKeyFetcher by inner {
        var holdsKeyCalls = 0

        override suspend fun holdsKey(
            transport: LedgerTransport,
            query: TokenQuery,
            expectedKey: String,
            expectedPublicKey: ByteArray,
        ): Boolean {
            holdsKeyCalls++
            return inner.holdsKey(transport, query, expectedKey, expectedPublicKey)
        }
    }

    private class DecliningOnceFetcher(private val inner: LedgerAppKeyFetcher) : LedgerAppKeyFetcher by inner {
        private var declined = false

        override suspend fun fetchKeys(transport: LedgerTransport, queries: List<TokenQuery>): List<LedgerKey> {
            if (!declined) {
                declined = true
                throw LedgerException.UserRejected()
            }
            return inner.fetchKeys(transport, queries)
        }
    }

    private fun storeKeys(vararg keys: Pair<TokenQuery, String>) {
        val stored = keys.map { (query, key) -> query to storedKey(query, key) }
        coEvery { storage.getAllPublicKeys(ACCOUNT_ID) } returns stored.map { it.second }
        stored.forEach { (query, key) ->
            coEvery { storage.getKey(ACCOUNT_ID, query.blockchainType, query.tokenType) } returns key
        }
    }

    private fun storedKey(query: TokenQuery, key: String, accountId: String = ACCOUNT_ID): HardwarePublicKey {
        val spec = checkNotNull(HardwarePublicKeySpecs.specFor(query, HardwareVendor.Ledger))
        return LedgerKey(spec, key, byteArrayOf(1)).toHardwarePublicKey(accountId)
    }

    private companion object {
        const val ACCOUNT_ID = "ledger-account"
    }
}
