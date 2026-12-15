package cash.p.terminal.core.storage

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.entities.ExcludedFromTotalWallet
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.ActiveAccountState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class ExcludedFromTotalWalletStorageTest {

    @Test
    fun observeTokenQueryIds_missingAccountStore_returnsEmptySet() = runTest {
        val router = mockk<StorageRouter> {
            every { account("missing") } returns null
        }
        val storage = storage(router)

        assertEquals(emptySet<String>(), storage.observeTokenQueryIds("missing").first())
    }

    @Test
    fun observeTokenQueryIds_knownAccount_mapsToDistinctSets() = runTest {
        val rawFlow = flowOf(
            listOf("btc", "eth"),
            // Same elements in different order must be deduplicated by distinctUntilChanged().
            listOf("eth", "btc"),
            listOf("btc", "eth", "ton"),
        )
        val excludedDao = mockk<ExcludedFromTotalWalletDao> {
            every { observeTokenQueryIds("acc-1") } returns rawFlow
        }
        val accountDaos = mockk<AccountDaos> {
            every { excludedFromTotalWalletDao() } returns excludedDao
        }
        val router = mockk<StorageRouter> {
            every { account("acc-1") } returns accountDaos
        }
        val storage = storage(router)

        val result = storage.observeTokenQueryIds("acc-1").toList()

        assertEquals(
            listOf(setOf("btc", "eth"), setOf("btc", "eth", "ton")),
            result,
        )
    }

    @Test
    fun observeForActiveAccount_notLoadedAndNullAccount_emitsNullAndEmptySet() = runTest {
        val router = mockk<StorageRouter>()
        val storage = storage(router)
        val activeFlow = MutableStateFlow<ActiveAccountState>(ActiveAccountState.NotLoaded)

        assertEquals(null to emptySet<String>(), storage.observeForActiveAccount(activeFlow).first())

        activeFlow.value = ActiveAccountState.ActiveAccount(null)
        assertEquals(null to emptySet<String>(), storage.observeForActiveAccount(activeFlow).first())
    }

    @Test
    fun observeForActiveAccount_switchesActiveAccount_emitsAccountScopedExclusions() = runTest {
        val flowA = MutableStateFlow(listOf("btc"))
        val flowB = MutableStateFlow(listOf("ton", "sol"))
        val daoA = mockk<ExcludedFromTotalWalletDao> {
            every { observeTokenQueryIds("acc-a") } returns flowA
        }
        val daoB = mockk<ExcludedFromTotalWalletDao> {
            every { observeTokenQueryIds("acc-b") } returns flowB
        }
        val accountA = mockk<AccountDaos> { every { excludedFromTotalWalletDao() } returns daoA }
        val accountB = mockk<AccountDaos> { every { excludedFromTotalWalletDao() } returns daoB }
        val router = mockk<StorageRouter> {
            every { account("acc-a") } returns accountA
            every { account("acc-b") } returns accountB
        }
        val storage = storage(router)
        val activeFlow = MutableStateFlow<ActiveAccountState>(ActiveAccountState.ActiveAccount(account("acc-a")))
        val emitted = mutableListOf<Pair<String?, Set<String>>>()

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            storage.observeForActiveAccount(activeFlow).collect { emitted += it }
        }
        advanceUntilIdle()
        assertEquals(listOf("acc-a" to setOf("btc")), emitted)

        activeFlow.value = ActiveAccountState.ActiveAccount(account("acc-b"))
        advanceUntilIdle()
        flowA.value = listOf("btc", "eth")
        advanceUntilIdle()

        assertEquals(
            listOf("acc-a" to setOf("btc"), "acc-b" to setOf("ton", "sol")),
            emitted,
        )
    }

    @Test
    fun setExcluded_missingAccountStore_returnsFalse() = runTest {
        val router = mockk<StorageRouter> {
            every { account("acc-1") } returns null
        }
        val storage = storage(router)

        assertFalse(storage.setExcluded("acc-1", "btc", excluded = true))
    }

    @Test
    fun setExcluded_true_insertsRecordAndReturnsTrue() = runTest {
        val excludedDao = mockk<ExcludedFromTotalWalletDao> {
            coEvery { insert(any()) } just runs
        }
        val accountDaos = mockk<AccountDaos> {
            every { excludedFromTotalWalletDao() } returns excludedDao
        }
        val router = mockk<StorageRouter> {
            every { account("acc-1") } returns accountDaos
        }
        val storage = storage(router)

        val persisted = storage.setExcluded("acc-1", "btc", excluded = true)

        assertTrue(persisted)
        coVerify(exactly = 1) { excludedDao.insert(ExcludedFromTotalWallet("acc-1", "btc")) }
    }

    @Test
    fun setExcluded_false_deletesViaWalletsDaoAndReturnsTrue() = runTest {
        val walletsDao = mockk<EnabledWalletsDao> {
            every { deleteExcludedByTokenQueryId("acc-1", "btc") } just runs
        }
        val accountDaos = mockk<AccountDaos> {
            every { walletsDao() } returns walletsDao
        }
        val router = mockk<StorageRouter> {
            every { account("acc-1") } returns accountDaos
        }
        val storage = storage(router)

        val persisted = storage.setExcluded("acc-1", "btc", excluded = false)

        assertTrue(persisted)
        verify(exactly = 1) { walletsDao.deleteExcludedByTokenQueryId("acc-1", "btc") }
    }

    @Test
    fun setExcluded_daoThrows_propagatesException() = runTest {
        val excludedDao = mockk<ExcludedFromTotalWalletDao> {
            coEvery { insert(any()) } throws IOException("disk full")
        }
        val accountDaos = mockk<AccountDaos> {
            every { excludedFromTotalWalletDao() } returns excludedDao
        }
        val router = mockk<StorageRouter> {
            every { account("acc-1") } returns accountDaos
        }
        val storage = storage(router)

        assertFailsWith<IOException> {
            storage.setExcluded("acc-1", "btc", excluded = true)
        }
    }

    @Test
    fun setExcluded_concurrentWrites_serializedByMutex() = runTest {
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val excludedDao = mockk<ExcludedFromTotalWalletDao> {
            coEvery { insert(any()) } coAnswers {
                events += "insert-start"
                firstEntered.complete(Unit)
                releaseFirst.await()
                events += "insert-end"
            }
        }
        val walletsDao = mockk<EnabledWalletsDao> {
            every { deleteExcludedByTokenQueryId(any(), any()) } answers {
                events += "delete"
            }
        }
        val accountDaos = mockk<AccountDaos> {
            every { excludedFromTotalWalletDao() } returns excludedDao
            every { walletsDao() } returns walletsDao
        }
        val router = mockk<StorageRouter> {
            every { account("acc-1") } returns accountDaos
        }
        val storage = storage(router)

        val firstJob = async { storage.setExcluded("acc-1", "btc", excluded = true) }
        firstEntered.await()
        val secondJob = async { storage.setExcluded("acc-1", "btc", excluded = false) }
        assertEquals(listOf("insert-start"), events)

        releaseFirst.complete(Unit)
        assertTrue(firstJob.await())
        assertTrue(secondJob.await())
        assertEquals(listOf("insert-start", "insert-end", "delete"), events)
    }

    @Test
    fun deleteByAccountIds_emptyList_doesNotQueryAccounts() = runTest {
        val router = mockk<StorageRouter>()
        val storage = storage(router)

        storage.deleteByAccountIds(emptyList())

        verify(exactly = 0) { router.accounts }
    }

    @Test
    fun deleteByAccountIds_over500Ids_chunksBy500AcrossAllStores() = runTest {
        val chunksStoreA = mutableListOf<List<String>>()
        val chunksStoreB = mutableListOf<List<String>>()
        val daoA = mockk<ExcludedFromTotalWalletDao> {
            coEvery { deleteByAccountIds(capture(chunksStoreA)) } just runs
        }
        val daoB = mockk<ExcludedFromTotalWalletDao> {
            coEvery { deleteByAccountIds(capture(chunksStoreB)) } just runs
        }
        val storeA = mockk<AccountDaos> { every { excludedFromTotalWalletDao() } returns daoA }
        val storeB = mockk<AccountDaos> { every { excludedFromTotalWalletDao() } returns daoB }
        val router = mockk<StorageRouter> {
            every { accounts } returns listOf(storeA, storeB)
        }
        val storage = storage(router)
        val ids = List(1_200) { "acc-$it" }

        storage.deleteByAccountIds(ids)

        assertEquals(listOf(500, 500, 200), chunksStoreA.map { it.size })
        assertEquals(listOf(500, 500, 200), chunksStoreB.map { it.size })
        assertEquals(ids, chunksStoreA.flatten())
        assertEquals(ids, chunksStoreB.flatten())
    }

    private fun TestScope.storage(router: StorageRouter): ExcludedFromTotalWalletStorage {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        return ExcludedFromTotalWalletStorage(
            router = router,
            dispatcherProvider = TestDispatcherProvider(dispatcher, backgroundScope),
        )
    }

    private fun account(id: String) = Account(
        id = id,
        name = id,
        type = AccountType.EvmAddress("0x1"),
        origin = AccountOrigin.Created,
        level = 0,
    )
}
