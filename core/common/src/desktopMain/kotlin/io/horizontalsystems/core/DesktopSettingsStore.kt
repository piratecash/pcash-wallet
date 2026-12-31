package io.horizontalsystems.core

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import cash.p.terminal.modules.settings.security.autolock.AutoLockInterval
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** A hint only: says that an empty password is worth trying silently before the unlock screen. */
interface PasswordlessMarkStorage {
    var mainPasswordEmpty: Boolean
}

/** Both contracts are synchronous, so reads and writes block on DataStore (a small local file). */
class DesktopSettingsStore(
    file: File,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : MarketSettingsStore, BaseCurrencyStorage, ILockoutStorage, PasswordlessMarkStorage {

    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        scope = scope,
        produceFile = { file }
    )

    private val _marketsTabEnabledFlow = MutableStateFlow(marketsTabEnabledStored())
    override val marketsTabEnabledFlow: StateFlow<Boolean> = _marketsTabEnabledFlow.asStateFlow()

    private val _autoLockIntervalFlow = MutableStateFlow(autoLockIntervalStored())
    val autoLockIntervalFlow: StateFlow<AutoLockInterval> = _autoLockIntervalFlow.asStateFlow()

    override var marketFavoritesPeriod: String?
        get() = read(FAVORITES_PERIOD)
        set(value) = write(FAVORITES_PERIOD, value)

    override var chartIndicatorsEnabled: Boolean
        get() = read(CHART_INDICATORS_ENABLED) ?: false
        set(value) = write(CHART_INDICATORS_ENABLED, value)

    override var marketsTabEnabled: Boolean
        get() = marketsTabEnabledStored()
        set(value) {
            write(MARKETS_TAB_ENABLED, value)
            _marketsTabEnabledFlow.value = value
        }

    override var launchPage: String?
        get() = read(LAUNCH_PAGE)
        set(value) = write(LAUNCH_PAGE, value)

    override var currentMarketTab: String?
        get() = read(CURRENT_MARKET_TAB)
        set(value) = write(CURRENT_MARKET_TAB, value)

    override var marketCollectionsEnabled: Boolean
        get() = read(MARKET_COLLECTIONS_ENABLED) ?: true
        set(value) = write(MARKET_COLLECTIONS_ENABLED, value)

    override var marketSparklinesEnabled: Boolean
        get() = read(MARKET_SPARKLINES_ENABLED) ?: true
        set(value) = write(MARKET_SPARKLINES_ENABLED, value)

    override var marketPageSize: Int
        get() = read(MARKET_PAGE_SIZE) ?: DEFAULT_MARKET_PAGE_SIZE
        set(value) = write(MARKET_PAGE_SIZE, value)

    override var marketMetricsPreset: String?
        get() = read(MARKET_METRICS_PRESET)
        set(value) = write(MARKET_METRICS_PRESET, value)

    override var marketCustomMetrics: List<String>
        get() = read(MARKET_CUSTOM_METRICS)?.split(SEPARATOR)?.filter { it.isNotEmpty() }.orEmpty()
        set(value) = write(MARKET_CUSTOM_METRICS, value.joinToString(SEPARATOR))

    override var marketPeriod: String?
        get() = read(MARKET_PERIOD)
        set(value) = write(MARKET_PERIOD, value)

    override var marketCoinsSorting: String?
        get() = read(MARKET_COINS_SORTING)
        set(value) = write(MARKET_COINS_SORTING, value)

    override var baseCurrencyCode: String?
        get() = read(BASE_CURRENCY_CODE)
        set(value) = write(BASE_CURRENCY_CODE, value)

    override var failedAttempts: Int?
        get() = read(FAILED_ATTEMPTS)
        set(value) = write(FAILED_ATTEMPTS, value)

    override var lockoutUptime: Long?
        get() = read(LOCKOUT_UPTIME)
        set(value) = write(LOCKOUT_UPTIME, value)

    override var mainPasswordEmpty: Boolean
        get() = read(MAIN_PASSWORD_EMPTY) ?: false
        set(value) = write(MAIN_PASSWORD_EMPTY, value.takeIf { it })

    var languageTag: String?
        get() = read(LANGUAGE_TAG)
        set(value) = write(LANGUAGE_TAG, value)

    var autoLockInterval: AutoLockInterval
        get() = autoLockIntervalStored()
        set(value) {
            write(AUTO_LOCK_INTERVAL, value.raw)
            _autoLockIntervalFlow.value = value
        }

    private val cachedFlows = ConcurrentHashMap<String, CachedFlow<*>>()

    /** Values of features this module cannot depend on; cleared with everything else. */
    fun flag(name: String): Boolean? = read(booleanPreferencesKey(name))

    fun setFlag(name: String, value: Boolean) {
        write(booleanPreferencesKey(name), value)
        cachedFlows[name]?.refresh()
    }

    fun string(name: String): String? = read(stringPreferencesKey(name))

    fun setString(name: String, value: String?) {
        write(stringPreferencesKey(name), value)
        cachedFlows[name]?.refresh()
    }

    /** One flow per [name]: later calls get the first one, so the decoder must not differ between callers. */
    fun <T> stringFlow(name: String, decode: (String?) -> T): StateFlow<T> =
        cachedFlow(name) { decode(string(name)) }

    fun flagFlow(name: String, default: Boolean): StateFlow<Boolean> =
        cachedFlow(name) { flag(name) ?: default }

    /** One unit: a count past the threshold without its timestamp locks out from every new check. */
    val lockoutKeys: Set<String>
        get() = setOf(FAILED_ATTEMPTS.name, LOCKOUT_UPTIME.name)

    /** Drops every stored value but those named in [keep], the cached ones included, in one write. */
    fun clearAll(keep: Set<String> = emptySet()) {
        runBlocking {
            dataStore.edit { preferences ->
                preferences.asMap().keys.filter { it.name !in keep }.forEach { preferences.remove(it) }
            }
        }
        _marketsTabEnabledFlow.value = marketsTabEnabledStored()
        _autoLockIntervalFlow.value = autoLockIntervalStored()
        cachedFlows.values.forEach(CachedFlow<*>::refresh)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> cachedFlow(name: String, readValue: () -> T): StateFlow<T> =
        (cachedFlows.getOrPut(name) { CachedFlow(readValue) } as CachedFlow<T>).flow

    private fun marketsTabEnabledStored() = read(MARKETS_TAB_ENABLED) ?: true

    private fun autoLockIntervalStored() =
        read(AUTO_LOCK_INTERVAL)?.let(AutoLockInterval::fromRaw) ?: AutoLockInterval.AFTER_1_MIN

    private fun <T> read(key: Preferences.Key<T>): T? =
        runBlocking { dataStore.data.first()[key] }

    private fun <T> write(key: Preferences.Key<T>, value: T?) = runBlocking {
        dataStore.edit { if (value == null) it.remove(key) else it[key] = value }
        Unit
    }

    private class CachedFlow<T>(private val readValue: () -> T) {
        private val _flow = MutableStateFlow(readValue())
        val flow: StateFlow<T> = _flow.asStateFlow()

        fun refresh() {
            _flow.value = readValue()
        }
    }

    private companion object {
        const val SEPARATOR = ","
        const val DEFAULT_MARKET_PAGE_SIZE = 10

        val FAVORITES_PERIOD = stringPreferencesKey("marketFavoritesPeriod")
        val CHART_INDICATORS_ENABLED = booleanPreferencesKey("chartIndicatorsEnabled")
        val MARKETS_TAB_ENABLED = booleanPreferencesKey("marketsTabEnabled")
        val LAUNCH_PAGE = stringPreferencesKey("launchPage")
        val CURRENT_MARKET_TAB = stringPreferencesKey("currentMarketTab")
        val MARKET_COLLECTIONS_ENABLED = booleanPreferencesKey("marketCollectionsEnabled")
        val MARKET_SPARKLINES_ENABLED = booleanPreferencesKey("marketSparklinesEnabled")
        val MARKET_PAGE_SIZE = intPreferencesKey("marketPageSize")
        val MARKET_METRICS_PRESET = stringPreferencesKey("marketMetricsPreset")
        val MARKET_CUSTOM_METRICS = stringPreferencesKey("marketCustomMetrics")
        val MARKET_PERIOD = stringPreferencesKey("marketPeriod")
        val MARKET_COINS_SORTING = stringPreferencesKey("marketCoinsSorting")
        val BASE_CURRENCY_CODE = stringPreferencesKey("baseCurrencyCode")
        val FAILED_ATTEMPTS = intPreferencesKey("failedAttempts")
        val LOCKOUT_UPTIME = longPreferencesKey("lockoutUptime")
        val LANGUAGE_TAG = stringPreferencesKey("languageTag")
        val MAIN_PASSWORD_EMPTY = booleanPreferencesKey("mainPasswordEmpty")
        val AUTO_LOCK_INTERVAL = stringPreferencesKey("autoLockInterval")
    }
}
