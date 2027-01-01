package cash.p.terminal.wallet.di

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit

internal const val MARKET_OK_HTTP_CLIENT = "marketOkHttpClient"
internal const val MARKET_HTTP_CLIENT = "marketHttpClient"

/** Qualifier of the desktop HTTP [Cache], exposed so the app-cache screen can evict it. */
const val MARKET_HTTP_CACHE = "marketHttpCache"

/** Shared by both platform modules so the market timeouts and logging stay in one place. */
internal fun marketOkHttpClient(cache: Cache?): OkHttpClient {
    val loggingInterceptor = HttpLoggingInterceptor().apply {
        setLevel(HttpLoggingInterceptor.Level.BASIC)
    }

    return OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor(loggingInterceptor)
        .cache(cache)
        .build()
}

internal fun marketHttpClient(engine: HttpClientEngine) = HttpClient(engine) {
    expectSuccess = true
    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        })
    }
}
