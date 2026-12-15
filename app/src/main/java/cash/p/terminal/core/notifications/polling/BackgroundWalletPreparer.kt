package cash.p.terminal.core.notifications.polling

import cash.p.terminal.core.managers.EffectiveMonitoredChains
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.core.managers.UserLevelChangeLock
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.managers.UserManager
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IPinComponent
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

enum class BackgroundWalletState {
    READY,

    /** Worth another try on the next cycle. */
    NOT_READY,
    NOTHING_TO_MONITOR,
}

/** Brings the wallet up in a process started by the system, where nobody has entered the PIN. */
class BackgroundWalletPreparer(
    private val pinComponent: IPinComponent,
    private val userManager: UserManager,
    private val accountManager: IAccountManager,
    private val walletManager: IWalletManager,
    private val transactionAdapterManager: TransactionAdapterManager,
    private val effectiveMonitoredChains: EffectiveMonitoredChains,
    private val checkPremiumUseCase: CheckPremiumUseCase,
    private val levelChangeLock: UserLevelChangeLock,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val logger = Logger.withTag("BackgroundWalletPreparer")

    suspend fun prepare(): BackgroundWalletState = withContext(dispatcherProvider.io) {
        val state = levelChangeLock.withLock { lockedState() } ?: awaitWallet()
        logger.d { "Wallet state: $state" }
        state
    }

    /** Null when the app is unlocked: the session owns the level. */
    private fun lockedState(): BackgroundWalletState? {
        val isLocked = userManager.getUserLevel() == UserManager.DEFAULT_USER_LEVEL && pinComponent.isPinSet
        return when {
            !isLocked -> null
            hasOtherWalletPin() -> BackgroundWalletState.NOTHING_TO_MONITOR
            !loadMainLevel() -> BackgroundWalletState.NOT_READY
            else -> null
        }
    }

    /** A duress or hidden-wallet PIN may open another wallet: until the unlock nothing may hint at the main one. */
    private fun hasOtherWalletPin(): Boolean =
        pinComponent.getAllPinLevels().any { it != UserManager.MAIN_USER_LEVEL }

    /** The app stays locked. */
    private fun loadMainLevel(): Boolean {
        val loaded = try {
            userManager.initUserLevel(UserManager.MAIN_USER_LEVEL)
            accountManager.accounts.size >= accountManager.accountCountAtLevel(UserManager.MAIN_USER_LEVEL)
        } catch (e: Exception) {
            logger.w(e) { "Failed to load the wallet in background" }
            false
        }
        if (!loaded) {
            // Unlocking does not reload a level that is already set: the user would see an incomplete wallet list.
            accountManager.unload()
            userManager.resetUserLevel()
        }
        return loaded
    }

    private suspend fun awaitWallet(): BackgroundWalletState {
        withTimeoutOrNull(READY_TIMEOUT) {
            userManager.currentUserLevelFlow.first { it != UserManager.DEFAULT_USER_LEVEL }
        } ?: return BackgroundWalletState.NOT_READY

        val accountId = accountManager.activeAccount?.id ?: return BackgroundWalletState.NOTHING_TO_MONITOR
        withTimeoutOrNull(READY_TIMEOUT) {
            walletManager.activeWalletsAccountIdFlow.first { it == accountId }
        } ?: return BackgroundWalletState.NOT_READY

        val chains = effectiveMonitoredChains.chains()
        if (chains.isEmpty()) return BackgroundWalletState.NOTHING_TO_MONITOR

        val premiumType = awaitPremiumType() ?: return BackgroundWalletState.NOT_READY
        if (!premiumType.isPremium()) return BackgroundWalletState.NOTHING_TO_MONITOR

        awaitAdapters(chains)
        return BackgroundWalletState.READY
    }

    /** Null when the check did not finish in time. */
    private suspend fun awaitPremiumType(): PremiumType? =
        checkPremiumUseCase.getPremiumType().takeIf { it.isPremium() }
            ?: withTimeoutOrNull(READY_TIMEOUT) { checkPremiumUseCase.update() }

    /** A chain that is late must not silence the others: the next cycle picks it up. */
    private suspend fun awaitAdapters(chains: Set<BlockchainType>) {
        val sources = walletManager.activeWallets
            .filter { it.token.blockchainType in chains }
            .map { it.transactionSource }
        withTimeoutOrNull(READY_TIMEOUT) {
            transactionAdapterManager.adaptersReadyFlow.first { it.keys.containsAll(sources) }
        }
    }

    private companion object {
        val READY_TIMEOUT = 30.seconds
    }
}
