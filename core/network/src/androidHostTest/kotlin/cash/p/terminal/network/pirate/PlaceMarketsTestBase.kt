package cash.p.terminal.network.pirate

import cash.p.terminal.network.pirate.data.mapper.PlaceMarketsMapper
import cash.p.terminal.network.pirate.data.repository.PlaceMarketsRepositoryImpl
import io.ktor.client.request.HttpRequestData

/** Repository over a mocked server; every request it sends lands in [requests]. */
abstract class PlaceMarketsTestBase {

    protected val requests = mutableListOf<HttpRequestData>()

    internal fun repository(handler: RequestHandler): PlaceMarketsRepositoryImpl {
        val api = marketsApi { request -> requests += request; handler(request) }
        return PlaceMarketsRepositoryImpl(api, PlaceMarketsMapper())
    }

    protected fun coinJson(id: String) =
        """{"rank":1,"id":"$id","name":"$id","symbol":"$id","price":{"usd":2.5,"btc":0.5},"volume_24h":{"usd":10}}"""

    protected fun page(coins: List<String>, total: Int = coins.size) =
        """{"coins":[${coins.joinToString(",")}],"meta":{"total_count":$total}}"""

    protected fun cardJson(id: String) =
        """{"rank":1,"id":"$id","name":"$id","symbol":"$id","is_active":true,"is_currency":true,""" +
            """"is_real_currency":false,"updated_at":"2026-12-19T09:55:01Z"}"""
}
