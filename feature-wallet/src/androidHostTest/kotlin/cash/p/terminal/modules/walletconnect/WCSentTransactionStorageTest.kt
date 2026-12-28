package cash.p.terminal.modules.walletconnect

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.core.storage.AppDatabase
import cash.p.terminal.core.storage.SingleDatabaseStorageRouter
import cash.p.terminal.core.storage.StaticAppDatabaseProvider
import cash.p.terminal.modules.walletconnect.storage.WCSentTransactionStorage
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Clock
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class WCSentTransactionStorageTest {

    private val database =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    private val storage = createStorage()

    private fun createStorage() =
        WCSentTransactionStorage(SingleDatabaseStorageRouter(StaticAppDatabaseProvider(database)))

    @After
    fun tearDown() {
        unmockkObject(Clock.System)
        database.close()
    }

    @Test
    fun setBroadcastAccepted_recordedRequest_isReadBackAfterRestart() {
        val request = wcRequest()
        storage.insert(wcSentTransaction())

        storage.setBroadcastAccepted(request)

        assertEquals(wcSentTransaction(broadcastAccepted = true), createStorage().find(request))
    }

    @Test
    fun isFromPreviousVersion_requestIds_areComparedWithTheFirstStart() {
        val firstStart = 1_700_000_000_000L
        mockkObject(Clock.System)
        every { Clock.System.now() } returns Instant.fromEpochMilliseconds(firstStart)
        assertEquals(firstStart, storage.firstStartMillis())
        every { Clock.System.now() } returns Instant.fromEpochMilliseconds(firstStart + 1)
        fun isOld(id: Long) = createStorage().isFromPreviousVersion(wcRequest(wcSessionRequest(id = id)))

        assertEquals("recorded once", firstStart, createStorage().firstStartMillis())
        // Clients append 3 or 6 random digits to the time.
        assertTrue(isOld((firstStart - 1) * 1_000 + 999))
        assertTrue(isOld((firstStart - 1) * 1_000_000))
        assertFalse(isOld(firstStart * 1_000))
        assertFalse("no time in the id", isOld(1))
    }

    @Test
    fun find_storeClosed_isNotReportedAsAbsent() {
        val closed = WCSentTransactionStorage(mockk { every { account(any()) } returns null })

        assertThrows(IllegalStateException::class.java) { closed.find(wcRequest()) }
        assertThrows(IllegalStateException::class.java) { closed.insert(wcSentTransaction()) }
    }
}
