package cash.p.terminal.ledger.bitcoin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import cash.p.terminal.ledgerkit.apdu.Apdu
import cash.p.terminal.ledgerkit.apdu.send
import cash.p.terminal.ledgerkit.transport.LedgerTransport
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Remembers whether the Bitcoin app last seen with an account key signs Taproot safely. */
class LedgerTaprootSafety(private val dataStore: DataStore<Preferences>) {

    /** Null until the key has been used with a Ledger, or when the record cannot be read. */
    fun isSafe(accountKey: String): Flow<Boolean?> {
        val key = preferenceKey(accountKey)
        return dataStore.data.catch { emit(emptyPreferences()) }.map { it[key] }.distinctUntilChanged()
    }

    /** Call with the Bitcoin app holding [accountKey] open. Never fails the operation it is a part of. */
    suspend fun refresh(transport: LedgerTransport, query: TokenQuery, accountKey: String) {
        if (!query.isBitcoinTaproot) return
        try {
            val isSafe = isFixed(transport.openAppVersion())
            dataStore.edit { it[preferenceKey(accountKey)] = isSafe }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logger.w(error) { "Bitcoin app version stays as last seen" }
        }
    }

    /** The answer is a format byte, then the length-prefixed name and version. */
    private suspend fun LedgerTransport.openAppVersion(): String {
        val info = send(Apdu(cla = 0xB0, ins = 0x01, p1 = 0, p2 = 0))
        val versionLength = 2 + info[1]
        val versionStart = versionLength + 1
        return info.decodeToString(versionStart, versionStart + info[versionLength])
    }

    // Before 2.6.0 the app leaks the key through repeated Schnorr signatures.
    private fun isFixed(version: String): Boolean {
        val (major, minor) = version.split('.').take(2).map(String::toInt)
        return major > 2 || major == 2 && minor >= 6
    }

    // Hashed: the entry outlives the wallet, and an account key reveals all its addresses.
    private fun preferenceKey(accountKey: String) =
        booleanPreferencesKey("taprootSafe:" + Utils.sha256(accountKey.encodeToByteArray()).toHexString())

    private companion object {
        val logger = Logger.withTag("LedgerTaprootSafety")
    }
}

val TokenQuery.isBitcoinTaproot: Boolean
    get() = blockchainType == BlockchainType.Bitcoin && tokenType == TokenType.Derived(TokenType.Derivation.Bip86)
