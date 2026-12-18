package cash.p.terminal.ledger.bitcoin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import cash.p.terminal.ledger.domain.LedgerConnector
import cash.p.terminal.ledgerkit.apdu.Apdu
import cash.p.terminal.ledgerkit.apdu.send
import cash.p.terminal.ledgerkit.device.LedgerModel
import cash.p.terminal.ledgerkit.transport.LedgerTransport
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Remembers the Bitcoin app version and physical model last seen with an account key. */
class LedgerTaprootSafety(
    private val dataStore: DataStore<Preferences>,
    private val connector: LedgerConnector,
) {
    private val latestObserved = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Minimum fixed Bitcoin app version to update to, or null once the last seen device is safe. */
    fun requiredVersion(accountKey: String, accountModel: String): Flow<String?> {
        val key = observedPreferenceKey(accountKey)
        val persisted = dataStore.data.catch { emit(emptyPreferences()) }.map { it[key] }
        val inMemory = latestObserved.map { it[key.name] }
        return combine(persisted, inMemory) { stored, recent -> recent ?: stored }
            .map { requiredVersionFor(it, accountModel) }
            .distinctUntilChanged()
    }

    /** Call with the Bitcoin app holding [accountKey] open. Never fails the operation it is a part of. */
    suspend fun refresh(transport: LedgerTransport, query: TokenQuery, accountKey: String) {
        if (!query.isBitcoinTaproot) return
        val info = try {
            transport.send(Apdu(cla = 0xB0, ins = 0x01, p1 = 0, p2 = 0))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logger.w(error) { "Bitcoin app version stays as last seen" }
            return
        }
        val decoded = decodeAppVersion(info)
        val validVersion = decoded?.takeIf { parseVersion(it) != null }
        if (validVersion == null) {
            logger.w { "Unsupported Bitcoin app info payload or version: ${decoded ?: "malformed"}" }
        }
        val observed = "${connector.model.name}:${validVersion.orEmpty()}"
        persistObserved(accountKey, observed)
    }

    fun minFixedVersion(model: String): String =
        if (model == LedgerModel.NanoS.name) NANO_S_MIN_VERSION else DEFAULT_MIN_VERSION

    private suspend fun persistObserved(accountKey: String, observed: String) {
        val key = observedPreferenceKey(accountKey)
        latestObserved.update { it + (key.name to observed) }
        try {
            dataStore.edit { prefs ->
                prefs[key] = observed
                prefs.remove(legacySafePreferenceKey(accountKey))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logger.w(error) { "Bitcoin app version could not be persisted" }
        }
    }

    private fun requiredVersionFor(stored: String?, accountModel: String): String? {
        if (stored == null) return minFixedVersion(accountModel)
        val separator = stored.indexOf(':')
        if (separator <= 0) return minFixedVersion(accountModel)
        val model = stored.substring(0, separator)
        val minVersion = minFixedVersion(model)
        val observed = parseVersion(stored.substring(separator + 1)) ?: return minVersion
        val required = checkNotNull(parseVersion(minVersion))
        return if (observed >= required) null else minVersion
    }

    private fun decodeAppVersion(info: ByteArray): String? {
        if (info.size < 2 || info[0].toInt() != APP_AND_VERSION_FORMAT) return null
        val nameLength = info[1].toInt() and 0xFF
        val versionLengthIndex = 2 + nameLength
        if (versionLengthIndex >= info.size) return null
        val versionLength = info[versionLengthIndex].toInt() and 0xFF
        val versionStart = versionLengthIndex + 1
        if (versionStart + versionLength > info.size) return null
        return info.decodeToString(versionStart, versionStart + versionLength)
    }

    private fun parseVersion(version: String): AppVersion? {
        val parts = version.split('.')
        if (parts.size !in 2..3) return null
        val numbers = parts.map { part ->
            if (part.isEmpty() || !part.all(Char::isDigit)) return null
            part.toIntOrNull() ?: return null
        }
        return AppVersion(numbers[0], numbers[1], numbers.getOrElse(2) { 0 })
    }

    // Hashed: the entry outlives the wallet, and an account key reveals all its addresses.
    private fun accountKeyHash(accountKey: String): String =
        Utils.sha256(accountKey.encodeToByteArray()).toHexString()

    private fun observedPreferenceKey(accountKey: String) =
        stringPreferencesKey("taprootApp:" + accountKeyHash(accountKey))

    private fun legacySafePreferenceKey(accountKey: String) =
        booleanPreferencesKey("taprootSafe:" + accountKeyHash(accountKey))

    private data class AppVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<AppVersion> {
        override fun compareTo(other: AppVersion): Int =
            compareValuesBy(this, other, AppVersion::major, AppVersion::minor, AppVersion::patch)
    }

    private companion object {
        const val APP_AND_VERSION_FORMAT = 1
        const val NANO_S_MIN_VERSION = "2.2.10"
        const val DEFAULT_MIN_VERSION = "2.6.0"
        val logger = Logger.withTag("LedgerTaprootSafety")
    }
}

val TokenQuery.isBitcoinTaproot: Boolean
    get() = blockchainType == BlockchainType.Bitcoin && tokenType == TokenType.Derived(TokenType.Derivation.Bip86)
