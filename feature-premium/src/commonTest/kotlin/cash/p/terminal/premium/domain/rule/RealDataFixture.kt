package cash.p.terminal.premium.domain.rule

import java.math.BigDecimal
import java.math.BigInteger

internal const val CHECKPOINT = "checkpoint"
internal const val FINALIZED = "finalized"

/** What premium_reference.py reported for one address at one point; status uses its names. */
internal data class Outcome(
    val status: String,
    val pirate: BigInteger,
    val cosa: BigInteger,
    val activatedDay: Long?,
    val legacyLost: Boolean,
    val legacyPirateOk: Boolean,
    val legacyCosaOk: Boolean,
)

internal class RealAddress(val label: String, val address: String, val transfers: List<TokenTransfer>)

/** Day prices exactly as recorded; a day the oracle never asked for has none. */
internal class RecordedPrices(val table: Map<Pair<PremiumCoin, Long>, BigDecimal>) : DailyPriceSource {
    override suspend fun price(coin: PremiumCoin, dayEpochSeconds: Long): BigDecimal? = table[coin to dayEpochSeconds]
}

/** Public BSC data of real addresses with the oracle's results, see resources/premium/real_data_fixture.txt. */
internal class RealDataFixture(
    val snapshot: ChainMoment,
    val points: Map<String, ChainMoment>,
    val addresses: List<RealAddress>,
    val balances: Map<Pair<String, String>, Holdings>,
    val prices: RecordedPrices,
    val expected: Map<Pair<String, String>, Outcome>,
) {
    companion object {
        fun load(path: String): RealDataFixture {
            val stream = requireNotNull(RealDataFixture::class.java.classLoader.getResourceAsStream(path)) { path }
            val lines = stream.bufferedReader().use { it.readLines() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { it.split(" ") }
            val rows = lines.groupBy { it.first() }
            fun kind(name: String) = rows[name].orEmpty().map { it.drop(1) }
            return RealDataFixture(
                snapshot = moment(kind("snapshot").single()),
                points = listOf(CHECKPOINT, FINALIZED).associateWith { moment(kind(it).single()) },
                addresses = addresses(lines),
                balances = kind("balance").associate {
                    (it[0] to it[1]) to Holdings(BigInteger(it[2]), BigInteger(it[3]))
                },
                prices = RecordedPrices(
                    kind("price").associate { (coin, day, price) ->
                        (PremiumCoin.valueOf(coin) to day.toLong()) to BigDecimal(price)
                    },
                ),
                expected = kind("expect").associate { (it[0] to it[1]) to outcome(it) },
            )
        }

        // A transfer between two fixture addresses is listed under each of them, so rows belong to the address above.
        private fun addresses(lines: List<List<String>>): List<RealAddress> {
            val owners = mutableListOf<Pair<List<String>, MutableList<TokenTransfer>>>()
            for (row in lines) {
                when (row.first()) {
                    "address" -> owners += row to mutableListOf()
                    "transfer" -> owners.last().second += transfer(row.drop(1))
                }
            }
            return owners.map { (row, transfers) -> RealAddress(row[1], row[2], transfers) }
        }

        private fun moment(fields: List<String>) = ChainMoment(fields[0].toLong(), fields[1].toLong())

        private fun transfer(fields: List<String>) = TokenTransfer(
            block = fields[1].toLong(),
            timestamp = fields[2].toLong(),
            coin = PremiumCoin.valueOf(fields[0]),
            from = fields[3],
            to = fields[4],
            units = BigInteger(fields[5]),
        )

        private fun outcome(fields: List<String>) = Outcome(
            status = fields[2],
            pirate = BigInteger(fields[3]),
            cosa = BigInteger(fields[4]),
            activatedDay = fields[5].toLongOrNull(),
            legacyLost = fields[6].toBooleanStrict(),
            legacyPirateOk = fields[7].toBooleanStrict(),
            legacyCosaOk = fields[8].toBooleanStrict(),
        )
    }
}
