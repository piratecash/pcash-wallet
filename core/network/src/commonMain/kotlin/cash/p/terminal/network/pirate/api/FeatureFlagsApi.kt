package cash.p.terminal.network.pirate.api

import cash.p.terminal.network.api.parseResponse
import cash.p.terminal.network.data.AppHeadersProvider
import cash.p.terminal.network.data.appHeaders
import io.ktor.client.HttpClient
import io.ktor.client.request.get

class FeatureFlagsApi internal constructor(
    private val httpClient: HttpClient,
    private val appHeadersProvider: AppHeadersProvider,
    private val premiumApiBaseUrl: String,
) {
    /** The answer as is: a stored copy must keep the fields only a newer app version reads. */
    suspend fun getFeatureFlags(): String =
        httpClient.get(premiumApiBaseUrl + "mobile/feature-flags") { appHeaders(appHeadersProvider) }.parseResponse()
}
