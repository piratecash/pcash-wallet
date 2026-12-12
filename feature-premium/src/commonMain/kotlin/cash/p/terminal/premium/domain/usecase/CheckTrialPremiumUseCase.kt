package cash.p.terminal.premium.domain.usecase

import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.data.database.sessionDatabase
import cash.p.terminal.premium.data.model.DemoPremiumUser
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.eligibleForPremium
import co.touchlab.kermit.Logger

internal class CheckTrialPremiumUseCase(
    private val piratePlaceRepository: PiratePlaceRepository,
    private val premiumDatabaseRouter: PremiumDatabaseRouter,
    private val getBnbAddressUseCase: GetBnbAddressUseCaseImpl,
    private val isDebug: Boolean
) {
    private val logger = Logger.withTag("CheckTrialPremiumUseCase")
    private val demoPremiumUserDao get() = premiumDatabaseRouter.sessionDatabase.demoPremiumUserDao()

    suspend fun checkTrialPremiumStatus(account: Account): TrialPremiumResult = status(account, trustStaleRow = true)

    /** For spend protection: without a server answer only a running local countdown counts, never a stale row. */
    suspend fun isTrialProvenActive(account: Account): Boolean =
        status(account, trustStaleRow = false) is TrialPremiumResult.DemoActive

    private suspend fun status(account: Account, trustStaleRow: Boolean): TrialPremiumResult {
        if (!account.eligibleForPremium()) {
            return TrialPremiumResult.DemoNotFound
        }

        var cachedUser: DemoPremiumUser? = null
        return try {
            val walletAddress = getBnbAddressUseCase.getAddress(account)
                ?: throw IllegalStateException("Wallet address not found")

            cachedUser = findCachedUser(walletAddress) ?: return TrialPremiumResult.NeedPremium

            // Debug builds skip the local countdown and always ask the server, so testers
            // see server-side status changes immediately. Release builds trust the local
            // countdown and only hit the network once it has run out.
            if (!isDebug) {
                resolveFromCache(cachedUser)?.let { return it }
            }

            // Check network for updated status
            val premiumStatus = piratePlaceRepository.checkTrialPremiumStatus(walletAddress)
            when (premiumStatus) {
                is TrialPremiumResult.DemoNotFound,
                is TrialPremiumResult.DemoExpired -> {
                    // A zero-day row, not a deletion: "trial used" must survive.
                    demoPremiumUserDao.insert(DemoPremiumUser.expired(walletAddress))
                }

                is TrialPremiumResult.DemoActive -> {
                    // Update cache with new active status
                    demoPremiumUserDao.insert(
                        cachedUser.copy(
                            daysLeft = premiumStatus.daysLeft,
                            lastCheckDate = System.currentTimeMillis()
                        )
                    )
                }

                else -> Unit
            }
            premiumStatus ?: when {
                trustStaleRow -> cachedUser.withoutServerAnswer()
                else -> resolveFromCache(cachedUser) ?: TrialPremiumResult.DemoError()
            }
        } catch (e: Exception) {
            logger.d(e) { "Error checking premium status for wallet ${cachedUser?.address}" }
            TrialPremiumResult.DemoError()
        }
    }

    private suspend fun findCachedUser(walletAddress: String): DemoPremiumUser? {
        return demoPremiumUserDao.getByAddress(walletAddress)
    }

    /**
     * Resolves the trial status from the local countdown without hitting the network.
     * Returns null when the cache can no longer be trusted and the server must be queried.
     */
    private fun resolveFromCache(cachedUser: DemoPremiumUser): TrialPremiumResult? {
        // Checked first: a clock set back would otherwise count an expired marker as days left.
        if (cachedUser.isExpiredMarker) return TrialPremiumResult.DemoExpired
        val daysPassed = (System.currentTimeMillis() - cachedUser.lastCheckDate) / (24 * 60 * 60 * 1000)
        val remainingDays = cachedUser.daysLeft - daysPassed.toInt()
        return if (remainingDays > 0) TrialPremiumResult.DemoActive(daysLeft = remainingDays) else null
    }

    private fun DemoPremiumUser.withoutServerAnswer(): TrialPremiumResult =
        if (isExpiredMarker) TrialPremiumResult.DemoExpired else TrialPremiumResult.DemoActive(daysLeft = daysLeft)
}
