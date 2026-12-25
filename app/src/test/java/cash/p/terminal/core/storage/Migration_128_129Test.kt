package cash.p.terminal.core.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.entities.NftItemRecord
import cash.p.terminal.entities.NftTrust
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@Suppress("ClassName")
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class Migration_128_129Test {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun tearDown() {
        context.deleteDatabase(APP_DATABASE_NAME)
    }

    @Test
    fun migrate128To129_tablesAbsent_createsTablesAndKeepsOtherRows() = runBlocking {
        seedVersion128(dropNewTables = true)

        withDatabase { database ->
            assertEquals(listOf(NFT_ITEM), database.nftItemDao().observe(DEST_A, listOf(OWNER)).first())
            assertEquals(emptyList<EmergencyTransferWithDetails>(), database.emergencyTransferDao().getUnfinished())
        }
    }

    @Test
    fun migrate128To129_tablesAlreadyExist_succeeds() = runBlocking {
        seedVersion128(dropNewTables = false)

        withDatabase { database ->
            assertEquals(emptyList<EmergencyTransferWithDetails>(), database.emergencyTransferDao().getUnfinished())
        }
    }

    @Test
    fun getBySourceAccountId_afterMigration_returnsTransferWithAssetsAndAttempts() = runBlocking {
        seedVersion128(dropNewTables = true)

        withDatabase { database ->
            val dao = database.emergencyTransferDao()
            dao.insert(transfer(TRANSFER_A, DEST_A), listOf(asset(TRANSFER_A)))
            dao.insertAttempt(attempt(TRANSFER_A))

            val expected = EmergencyTransferWithDetails(
                transfer(TRANSFER_A, DEST_A),
                listOf(asset(TRANSFER_A)),
                listOf(attempt(TRANSFER_A)),
            )
            assertEquals(listOf(expected), dao.getBySourceAccountId(SOURCE))
        }
    }

    @Test
    fun delete_twoTransfers_removesOnlyThatTransferWithChildren() = runBlocking {
        seedVersion128(dropNewTables = true)

        withDatabase { database ->
            val dao = database.emergencyTransferDao()
            listOf(TRANSFER_A to DEST_A, TRANSFER_B to DEST_B).forEach { (id, destination) ->
                dao.insert(transfer(id, destination), listOf(asset(id)))
                dao.insertAttempt(attempt(id))
            }

            dao.delete(listOf(TRANSFER_A))

            assertEquals(listOf(TRANSFER_B), dao.getUnfinished().map { it.transfer.id })
            assertEquals(0, database.count("EmergencyTransferAsset WHERE transferId = '$TRANSFER_A'"))
            assertEquals(0, database.count("EmergencyTransferAttempt WHERE transferId = '$TRANSFER_A'"))
            assertEquals(1, database.count("EmergencyTransferAttempt WHERE transferId = '$TRANSFER_B'"))
        }
    }

    @Test
    fun getUnfinished_engineFinishedSet_skipsThatTransfer() = runBlocking {
        seedVersion128(dropNewTables = true)

        withDatabase { database ->
            val dao = database.emergencyTransferDao()
            dao.insert(transfer(TRANSFER_A, DEST_A), emptyList())
            dao.insert(transfer(TRANSFER_B, DEST_A), emptyList())

            dao.setEngineFinished(TRANSFER_A, true)

            assertEquals(listOf(TRANSFER_B), dao.getUnfinished().map { it.transfer.id })
        }
    }

    private suspend fun seedVersion128(dropNewTables: Boolean) {
        val database = buildAppDatabase(context)
        database.nftItemDao().replace(DEST_A, BlockchainType.Ton, OWNER, listOf(NFT_ITEM))
        val sqlite = database.openHelper.writableDatabase
        if (dropNewTables) NEW_TABLES.forEach { sqlite.execSQL("DROP TABLE $it") }
        sqlite.execSQL("ALTER TABLE SwapProviderTransaction DROP COLUMN fixedRate")
        sqlite.version = 128
        database.close()
    }

    /** Room validates the schema against the entities when the database opens. */
    private suspend fun withDatabase(block: suspend (AppDatabase) -> Unit) {
        val database = buildAppDatabase(context)
        try {
            block(database)
        } finally {
            database.close()
        }
    }

    private fun AppDatabase.count(tableAndFilter: String): Int =
        openHelper.readableDatabase.query("SELECT COUNT(*) FROM $tableAndFilter").use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private fun transfer(id: String, destination: String) = EmergencyTransfer(
        id = id,
        accountId = destination,
        sourceAccountId = SOURCE,
        createdAt = 1L,
        feeLevel = "Normal",
        engineFinished = false,
        dismissedAt = null,
    )

    private fun asset(transferId: String) = EmergencyTransferAsset(
        transferId = transferId,
        tokenQueryId = TOKEN,
        destinationAddress = "dest-address",
        sourceAddress = "source-address",
        skipReason = null,
        destinationTokenQueryId = "dest-token",
        plannedAt = 3L,
    )

    private fun attempt(transferId: String) = EmergencyTransferAttempt(
        id = "$transferId-1",
        transferId = transferId,
        tokenQueryId = TOKEN,
        attempt = 1,
        txHashes = listOf("hash-1", "hash-2"),
        amount = BigDecimal("1.23456789"),
        fee = BigDecimal("0.0001"),
        feeTokenQueryId = TOKEN,
        feeFiat = null,
        state = "Sent",
        reason = null,
        startedAt = 2L,
    )

    private companion object {
        const val SOURCE = "source"
        const val DEST_A = "dest-a"
        const val DEST_B = "dest-b"
        const val TRANSFER_A = "transfer-a"
        const val TRANSFER_B = "transfer-b"
        const val TOKEN = "monero|native"
        const val OWNER = "owner-a"
        // A pre-release build reached 128 without ExcludedFromTotalWallet.
        val NEW_TABLES = listOf(
            "EmergencyTransfer", "EmergencyTransferAsset", "EmergencyTransferAttempt", "ExcludedFromTotalWallet",
        )

        val NFT_ITEM = NftItemRecord(
            accountId = DEST_A,
            blockchainType = BlockchainType.Ton,
            ownerAddress = OWNER,
            address = "nft-1",
            position = 0,
            name = "Name",
            description = null,
            realOwnerAddress = OWNER,
            collectionAddress = "collection-a",
            collectionName = "Collection",
            collectionDescription = null,
            trust = NftTrust.Whitelist,
            verified = true,
            imageUrl = null,
            largeImageUrl = null,
        )
    }
}
