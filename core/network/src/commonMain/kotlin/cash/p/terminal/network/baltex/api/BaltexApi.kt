package cash.p.terminal.network.baltex.api

import cash.p.terminal.network.baltex.data.entity.BackendBaltexResponseError
import cash.p.terminal.network.baltex.data.entity.BaltexCurrencyDto
import cash.p.terminal.network.baltex.data.entity.BaltexExchangeDto
import cash.p.terminal.network.baltex.data.entity.BaltexRateDto
import cash.p.terminal.network.baltex.data.entity.request.CreateExchangeBaltexRequest
import cash.p.terminal.network.data.EncodedSecrets
import cash.p.terminal.network.data.setJsonBody
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.isSuccess
import java.math.BigDecimal

internal class BaltexApi(
    private val httpClient: HttpClient
) {
    private companion object {
        const val BASE_URL = "https://api.baltex.io/v1/cross-chain/"
    }

    suspend fun getCurrencies(): List<BaltexCurrencyDto> {
        return httpClient.get {
            url(BASE_URL + "available-currencies")
            authorize()
            accept(ContentType.Application.Json)
        }.parseBaltexResponse()
    }

    suspend fun getRate(
        fromCurrency: String,
        fromNetwork: String,
        toCurrency: String,
        toNetwork: String,
        amount: BigDecimal,
        flow: String? = null,
    ): BaltexRateDto {
        return httpClient.get {
            url(BASE_URL + "rate")
            authorize()
            accept(ContentType.Application.Json)
            parameter("fromCurrency", fromCurrency)
            parameter("fromNetwork", fromNetwork)
            parameter("toCurrency", toCurrency)
            parameter("toNetwork", toNetwork)
            parameter("amount", amount.toPlainString())
            parameter("flow", flow)
        }.parseBaltexResponse()
    }

    suspend fun createExchange(request: CreateExchangeBaltexRequest): BaltexExchangeDto {
        return httpClient.post {
            url(BASE_URL + "exchange")
            authorize()
            accept(ContentType.Application.Json)
            setJsonBody(request)
        }.parseBaltexResponse()
    }

    suspend fun getExchange(id: String): BaltexExchangeDto {
        return httpClient.get {
            url(BASE_URL + "exchange/status/standard")
            authorize()
            accept(ContentType.Application.Json)
            parameter("id", id)
        }.parseBaltexResponse()
    }

    private fun HttpRequestBuilder.authorize() {
        header("referrer_id", EncodedSecrets.BALTEX_REFERRER_ID)
    }
}

internal suspend inline fun <reified T : Any> HttpResponse.parseBaltexResponse(): T {
    return if (status.isSuccess()) {
        body<T>()
    } else {
        throw body<BackendBaltexResponseError>()
    }
}
