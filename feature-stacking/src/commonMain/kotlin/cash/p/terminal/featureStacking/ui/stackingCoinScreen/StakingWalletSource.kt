package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.featureStacking.ui.staking.stackingType
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.useCases.GetHardwarePublicKeyForWalletUseCase
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.withContext

private const val ADDRESS_WAIT_MS = 15_000L

/** Finds or creates the BSC wallet of a staking coin and waits for its receive address. */
internal class StakingWalletSource(
    private val walletManager: IWalletManager,
    private val adapterManager: IAdapterManager,
    private val accountManager: IAccountManager,
    private val marketKitWrapper: MarketKitWrapper,
    private val walletFactory: WalletFactory,
    private val getHardwarePublicKey: GetHardwarePublicKeyForWalletUseCase,
    private val networkGate: PremiumNetworkGate,
    private val dispatcherProvider: DispatcherProvider,
) {
    /** A hardware account without a stored BSC key gets no wallet: it could never show an address. */
    suspend fun resolve(type: StackingType): Wallet? {
        findWallet(type)?.let { return it }
        val account = accountManager.activeAccount ?: return null
        val token = withContext(dispatcherProvider.io) {
            marketKitWrapper.token(TokenQuery.eip20(BlockchainType.BinanceSmartChain, type.contract))
        } ?: return null
        val hardwareKey = getHardwarePublicKey(account, token)
        if (account.isHardwareWalletAccount && hardwareKey == null) return null
        return walletFactory.create(token, account, hardwareKey)?.also { walletManager.save(listOf(it)) }
    }

    suspend fun awaitReceiveAddress(wallet: Wallet): String? =
        adapterManager.awaitAdapterForWallet<IReceiveAdapter>(wallet, ADDRESS_WAIT_MS)
            ?.receiveAddress?.takeIf { it.isNotBlank() }

    fun isNetworkOffline(wallet: Wallet): Boolean = networkGate.isBscPaused(wallet.account.id)

    fun refreshBalance(wallet: Wallet) = adapterManager.refreshByWallet(wallet)

    fun balanceAdapter(wallet: Wallet): IBalanceAdapter? = adapterManager.getBalanceAdapterForWallet(wallet)

    private fun findWallet(type: StackingType): Wallet? = walletManager.activeWallets.find { it.stackingType() == type }
}
