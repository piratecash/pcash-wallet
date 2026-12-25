package cash.p.terminal.network.pirate

import cash.p.terminal.network.pirate.domain.enity.PayoutStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant

class PiratePlaceMapperTest {

    private val api = PirateApiFixture()

    private val txId = "0x" + "ab".repeat(32)

    private fun stake(id: Long, payout: String?, type: String = "withdrawal") =
        """{"id":$id,"type":"$type","balance":347.69239653,"amount":0.06042786,
            "created_at":"2026-12-18T12:03:02Z","balance_price":null,"amount_price":null,
            "payout":${payout ?: "null"}}"""

    private fun payout(
        status: String,
        txid: String? = txId,
        sent: String? = "2026-12-17T20:56:55Z",
        confirmed: String? = "2026-12-17T20:57:24Z",
    ) =
        """{"status":"$status","txid":${txid?.let { "\"$it\"" }},"sent_at":${sent?.let { "\"$it\"" }},
            "confirmed_at":${confirmed?.let { "\"$it\"" }},"sender":"0x1","recipient":"0x2"}"""

    private suspend fun loadStake(stakes: List<String>, meta: String = """"meta":{"total_count":35},""") =
        api.repository.also { api.body = """{$meta"stakes":[${stakes.joinToString(",")}]}""" }
            .getStakeData("dash", "0xaddr", 2, 50)

    private suspend fun loadStake(stake: String, meta: String = """"meta":{"total_count":35},""") =
        loadStake(listOf(stake), meta)

    @Test
    fun getStakeData_request_sendsPageAndPerPage() = runTest {
        loadStake(stake(1, null))

        assertEquals(
            "https://p.cash/api/invest/dash/0xaddr/stake?page=2&per_page=50",
            api.requestedUrls.single(),
        )
    }

    @Test
    fun getStakeData_eightDecimalAmounts_keepsPrecision() = runTest {
        val item = loadStake(stake(1, null)).items.single()

        assertEquals(BigDecimal("0.06042786"), item.amount)
        assertEquals(BigDecimal("347.69239653"), item.balance)
    }

    @Test
    fun getStakeData_metaPresent_returnsTotalCount() = runTest {
        assertEquals(35, loadStake(stake(1, null)).totalCount)
    }

    @Test
    fun getStakeData_oldResponseWithoutMeta_totalCountIsNull() = runTest {
        assertNull(loadStake(stake(1, null), meta = "").totalCount)
    }

    @Test
    fun getStakeData_noPayoutObject_payoutIsNull() = runTest {
        assertNull(loadStake(stake(1, null, type = "income")).items.single().payout)
    }

    @Test
    fun getStakeData_payoutKeyOmitted_payoutIsNull() = runTest {
        val old = """{"id":1,"type":"withdrawal","balance":1,"amount":1,"created_at":"2026-12-18T12:03:02Z",
            "balance_price":null,"amount_price":null}"""

        assertNull(loadStake(old).items.single().payout)
    }

    @Test
    fun getStakeData_everyKnownStatus_isMapped() = runTest {
        val statuses = listOf("queued", "processing", "sent", "confirmed", "legacy")

        val result = loadStake(statuses.mapIndexed { i, s -> stake(i.toLong(), payout(s)) })

        assertEquals(
            listOf(
                PayoutStatus.QUEUED, PayoutStatus.PROCESSING, PayoutStatus.SENT,
                PayoutStatus.CONFIRMED, PayoutStatus.LEGACY,
            ),
            result.items.map { it.payout?.status },
        )
    }

    @Test
    fun getStakeData_unrecognisedStatus_isUnknown() = runTest {
        val result = loadStake(stake(1, payout("teleported")))

        assertEquals(PayoutStatus.UNKNOWN, result.items.single().payout?.status)
    }

    @Test
    fun getStakeData_confirmedPayout_keepsTxIdAndBothTimes() = runTest {
        val payout = loadStake(stake(1, payout("confirmed"))).items.single().payout

        assertEquals(txId, payout?.txId)
        assertEquals(Instant.parse("2026-12-17T20:56:55Z").toEpochMilli(), payout?.sentAt)
        assertEquals(Instant.parse("2026-12-17T20:57:24Z").toEpochMilli(), payout?.confirmedAt)
    }

    @Test
    fun getStakeData_confirmedWithoutSentAt_sentAtIsNullAndRestKept() = runTest {
        val payout = loadStake(stake(1, payout("confirmed", sent = null))).items.single().payout

        assertNull(payout?.sentAt)
        assertEquals(txId, payout?.txId)
        assertEquals(Instant.parse("2026-12-17T20:57:24Z").toEpochMilli(), payout?.confirmedAt)
    }

    @Test
    fun getStakeData_invalidTxHash_txIdIsNull() = runTest {
        val payout = loadStake(stake(1, payout("sent", txid = "0x1234"))).items.single().payout

        assertNull(payout?.txId)
        assertEquals(PayoutStatus.SENT, payout?.status)
    }

    @Test
    fun getStakeData_unparsableTimestamp_becomesNull() = runTest {
        val payout = loadStake(stake(1, payout("confirmed", sent = "yesterday"))).items.single().payout

        assertNull(payout?.sentAt)
    }

    @Test
    fun getStakeData_unknownStatusCarryingForeignData_dropsTxIdAndTimes() = runTest {
        val payout = loadStake(stake(1, payout("teleported"))).items.single().payout

        assertNull(payout?.txId)
        assertNull(payout?.sentAt)
        assertNull(payout?.confirmedAt)
    }

    @Test
    fun getStakeData_queuedCarryingTxId_dropsTxIdAndTimes() = runTest {
        val payout = loadStake(stake(1, payout("queued"))).items.single().payout

        assertNull(payout?.txId)
        assertNull(payout?.sentAt)
        assertNull(payout?.confirmedAt)
    }
}
