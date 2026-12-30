package cash.p.terminal.core.managers

import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.network.pirate.data.entity.ZcashFlags
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Instant

/**
 * @property day midnight UTC of the calendar day the pause may start on
 * @property keyOnly the account has no seed phrase to move the coins within
 */
data class SaplingPauseWarning(val accountId: String, val day: Instant, val keyOnly: Boolean)

/** The network may pause Sapling withdrawals, so an account that still has coins there is warned until they leave. */
class SaplingPauseWarningProvider(
    private val featureFlagsRepository: FeatureFlagsRepository,
    private val adapterManager: IAdapterManager,
) {
    /** The warning for the account of [wallets]; the adapter is re-read on every emission because a rescan replaces it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun warningFlow(wallets: Flow<List<Wallet>>): Flow<SaplingPauseWarning?> = wallets
        .map(::zcashAdapterOf)
        .distinctUntilChanged()
        .flatMapLatest { source ->
            val (wallet, adapter) = source ?: return@flatMapLatest flowOf(null)
            combine(pauseDayFlow, adapter.hasSaplingBalanceFlow) { day, hasBalance ->
                day?.takeIf { hasBalance }?.let {
                    SaplingPauseWarning(wallet.account.id, it, keyOnly = wallet.account.type.isZcashKey)
                }
            }
        }
        .distinctUntilChanged()

    private val pauseDayFlow: Flow<Instant?>
        get() = featureFlagsRepository.flags.map { flags ->
            flags.sdk.zcash.saplingPauseDate?.let { it.toUtcDay() ?: ZcashFlags().saplingPauseDate?.toUtcDay() }
        }

    private fun zcashAdapterOf(wallets: List<Wallet>): Pair<Wallet, ZcashAdapter>? = wallets
        .filter { it.token.blockchainType == BlockchainType.Zcash }
        .firstNotNullOfOrNull { wallet ->
            adapterManager.getAdapterForWallet<ZcashAdapter>(wallet)?.let { wallet to it }
        }

    private fun String.toUtcDay(): Instant? = Instant.parseOrNull("${this}T00:00:00Z")

    private val AccountType.isZcashKey: Boolean
        get() = this is AccountType.ZCashSaplingKey || this is AccountType.ZCashUfvKey
}
