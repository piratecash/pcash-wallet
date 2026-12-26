package cash.p.terminal.core.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.network.swaprepository.SwapProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.test.runTest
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
class Migration_129_130Test {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun tearDown() {
        context.deleteDatabase(APP_DATABASE_NAME)
    }

    @Test
    fun migrate129To130_existingSwap_keptAsFloating() = runTest {
        seedVersion129(dropFixedRate = true)

        val database = buildAppDatabase(context)
        try {
            val dao = database.swapProviderTransactionsDao()
            dao.insert(swap(NEW_DATE, fixedRate = true))

            assertEquals(swap(OLD_DATE, fixedRate = false), dao.getByDate(OLD_DATE))
            assertEquals(swap(NEW_DATE, fixedRate = true), dao.getByDate(NEW_DATE))
        } finally {
            database.close()
        }
    }

    @Test
    fun migrate129To130_columnAlreadyExists_keepsStoredRate() = runTest {
        seedVersion129(dropFixedRate = false)

        val database = buildAppDatabase(context)
        try {
            assertEquals(
                swap(OLD_DATE, fixedRate = true),
                database.swapProviderTransactionsDao().getByDate(OLD_DATE),
            )
        } finally {
            database.close()
        }
    }

    private fun seedVersion129(dropFixedRate: Boolean) {
        buildAppDatabase(context).run {
            swapProviderTransactionsDao().insert(swap(OLD_DATE, fixedRate = true))
            openHelper.writableDatabase.run {
                if (dropFixedRate) execSQL("ALTER TABLE SwapProviderTransaction DROP COLUMN fixedRate")
                version = 129
            }
            close()
        }
    }

    private fun swap(date: Long, fixedRate: Boolean) = SwapProviderTransaction(
        date = date,
        outgoingRecordUid = "outgoing-$date",
        transactionId = "tx-$date",
        status = "finished",
        provider = SwapProvider.CHANGENOW,
        coinUidIn = "ethereum",
        blockchainTypeIn = BlockchainType.Ethereum.uid,
        amountIn = BigDecimal.ONE,
        addressIn = "0xIn",
        coinUidOut = "tron",
        blockchainTypeOut = BlockchainType.Tron.uid,
        amountOut = BigDecimal("18159.295232"),
        addressOut = "TAddressOut",
        fixedRate = fixedRate,
    )

    private companion object {
        const val OLD_DATE = 1_000L
        const val NEW_DATE = 2_000L
    }
}
