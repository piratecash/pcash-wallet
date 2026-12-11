package cash.p.terminal.premium.domain.usecase

import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.data.database.sessionDatabase
import cash.p.terminal.premium.data.model.DemoPremiumUser
import cash.p.terminal.wallet.IAccountManager
import co.touchlab.kermit.Logger

internal class ActivateTrialPremiumUseCase(
    private val premiumDatabaseRouter: PremiumDatabaseRouter,
    private val piratePlaceRepository: PiratePlaceRepository,
    private val accountManager: IAccountManager,
    private val getBnbAddressUseCase: GetBnbAddressUseCase
) {
    private val logger = Logger.withTag("ActivateTrialPremiumUseCase")
    private val demoPremiumUserDao get() = premiumDatabaseRouter.sessionDatabase.demoPremiumUserDao()

    suspend fun activateTrialPremium(accountId: String): TrialPremiumResult {
        val account = accountManager.account(accountId) ?: return TrialPremiumResult.DemoError()

        var walletAddressLog: String? = null
        return try {
            val walletAddress = getBnbAddressUseCase.getAddress(account, true)
                ?: throw IllegalStateException("Wallet address not found")
            walletAddressLog = walletAddress
            val premiumStatus = piratePlaceRepository.activateTrialPremium(walletAddress)

            when (premiumStatus) {
                // Also without a row: one deleted before the upgrade must still read as "trial used".
                is TrialPremiumResult.DemoExpired -> demoPremiumUserDao.insert(DemoPremiumUser.expired(walletAddress))

                is TrialPremiumResult.DemoNotFound -> {
                    if (demoPremiumUserDao.getByAddress(walletAddress) != null) {
                        demoPremiumUserDao.insert(DemoPremiumUser.expired(walletAddress))
                    }
                }

                is TrialPremiumResult.DemoActive -> {
                    // Update cache with new active status
                    demoPremiumUserDao.insert(
                        DemoPremiumUser(
                            address = walletAddress,
                            daysLeft = premiumStatus.daysLeft,
                            lastCheckDate = System.currentTimeMillis()
                        )
                    )
                }

                else -> Unit
            }
            premiumStatus ?: TrialPremiumResult.DemoError()
        } catch (e: Exception) {
            logger.e(e) { "Error activating premium for wallet $walletAddressLog" }
            TrialPremiumResult.DemoError()
        }
    }
}
