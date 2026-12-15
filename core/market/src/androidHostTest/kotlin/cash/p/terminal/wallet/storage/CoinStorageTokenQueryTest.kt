package cash.p.terminal.wallet.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class CoinStorageTokenQueryTest {

    private lateinit var database: MarketDatabase
    private lateinit var storage: CoinStorage

    private val blockchain = BlockchainRecord(
        uid = BlockchainType.BinanceSmartChain.uid,
        name = "BSC",
        eip3091url = null,
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, MarketDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storage = CoinStorage(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun getToken_referenceSuffixAlsoExact_returnsExactToken() {
        val exactReference = "abc"
        val suffixReference = "0xabc"
        val exactCoin = coin("exact-coin", marketCapRank = 2)
        val suffixCoin = coin("suffix-coin", marketCapRank = 1)

        storage.replaceAll(
            CoinsData(
                coins = listOf(suffixCoin, exactCoin),
                blockchains = listOf(blockchain),
                tokens = listOf(
                    tokenRecord(suffixCoin, suffixReference),
                    tokenRecord(exactCoin, exactReference),
                ),
            )
        )

        val token = storage.getToken(tokenQuery(exactReference))

        assertEquals(exactCoin.uid, checkNotNull(token).coin.uid)
    }

    @Test
    fun getToken_referenceSuffixWithoutExact_returnsLegacySuffixToken() {
        val queryReference = "abc"
        val storedReference = "0xabc"
        val coin = coin("coin", marketCapRank = 1)

        storage.replaceAll(
            CoinsData(
                coins = listOf(coin),
                blockchains = listOf(blockchain),
                tokens = listOf(tokenRecord(coin, storedReference)),
            )
        )

        val token = storage.getToken(tokenQuery(queryReference))

        assertEquals(coin.uid, checkNotNull(token).coin.uid)
    }

    @Test
    fun getTokens_mixedExactAndLegacySuffix_returnsBothTokens() {
        val exactCoin = coin("exact-coin", marketCapRank = 2)
        val suffixCoin = coin("suffix-coin", marketCapRank = 1)

        storage.replaceAll(
            CoinsData(
                coins = listOf(suffixCoin, exactCoin),
                blockchains = listOf(blockchain),
                tokens = listOf(
                    tokenRecord(exactCoin, "exact"),
                    tokenRecord(suffixCoin, "0xsuffix"),
                ),
            )
        )

        val tokens = storage.getTokens(
            listOf(
                tokenQuery("exact"),
                tokenQuery("suffix"),
            )
        )

        assertEquals(listOf(exactCoin.uid, suffixCoin.uid), tokens.map { it.coin.uid })
    }

    @Test
    fun getToken_parsedRawTonJettonId_doesNotMatchCatalogTokenEndingWithZero() {
        val tonBlockchain = BlockchainRecord(
            uid = BlockchainType.Ton.uid,
            name = "TON",
            eip3091url = null,
        )
        val unrelatedCoin = coin("durev", marketCapRank = 1)
        val unrelatedJetton = TokenRecord(
            coinUid = unrelatedCoin.uid,
            blockchainUid = tonBlockchain.uid,
            type = "the-open-network",
            decimals = 9,
            reference = "EQB02DJ0cdUD4iQDRbBv4aYG3htePHBRK1tGeRtCnatescK0",
        )
        storage.replaceAll(
            CoinsData(
                coins = listOf(unrelatedCoin),
                blockchains = listOf(tonBlockchain),
                tokens = listOf(unrelatedJetton),
            )
        )
        val rawAddress = "0:b113a994b5024a16719f69139328eb759596c38a25f59028b146fecdc3621dfe"
        val rawId = "the-open-network|the-open-network:$rawAddress"
        val parsedQuery = checkNotNull(TokenQuery.fromId(rawId))

        assertNull(storage.getToken(parsedQuery))
    }

    private fun coin(uid: String, marketCapRank: Int) = CoinRecord(
        uid = uid,
        name = uid,
        code = uid.uppercase(),
        marketCapRank = marketCapRank,
    )

    private fun tokenRecord(coin: CoinRecord, reference: String) = TokenRecord(
        coinUid = coin.uid,
        blockchainUid = blockchain.uid,
        type = "eip20",
        decimals = 18,
        reference = reference,
    )

    private fun tokenQuery(reference: String) = TokenQuery(
        blockchainType = BlockchainType.BinanceSmartChain,
        tokenType = TokenType.Eip20(reference),
    )
}
