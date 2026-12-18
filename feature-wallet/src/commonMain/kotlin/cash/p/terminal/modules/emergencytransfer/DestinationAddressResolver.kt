package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.adapters.BitcoinAdapter
import cash.p.terminal.core.adapters.BitcoinCashAdapter
import cash.p.terminal.core.adapters.CosantaAdapter
import cash.p.terminal.core.adapters.DashAdapter
import cash.p.terminal.core.adapters.DogecoinAdapter
import cash.p.terminal.core.adapters.ECashAdapter
import cash.p.terminal.core.adapters.LitecoinAdapter
import cash.p.terminal.core.adapters.PirateCashAdapter
import cash.p.terminal.core.managers.BeamSessionOwner
import cash.p.terminal.core.managers.EvmSignerFactory
import cash.p.terminal.core.managers.SolanaKitManager
import cash.p.terminal.core.managers.StellarKitManager
import cash.p.terminal.core.managers.ThorchainKitManagers
import cash.p.terminal.core.managers.TronKitManager
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.core.utils.MoneroAddressDeriver
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.FallbackAddressProvider
import cash.p.terminal.wallet.IWalletStorage
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.evmChain
import cash.p.terminal.wallet.isLitecoinMweb
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.litecoinkit.LitecoinKit
import kotlinx.coroutines.withContext

/** Receive address of any own account for a token, derived from its keys without starting its kits. */
class DestinationAddressResolver(
    private val walletStorage: IWalletStorage,
    private val walletFactory: WalletFactory,
    private val evmSignerFactory: EvmSignerFactory,
    private val kitManagerAddresses: KitManagerAddresses,
    private val fallbackAddressProvider: FallbackAddressProvider,
    private val beamSessionOwner: BeamSessionOwner,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val logger = Logger.withTag("DestinationAddressResolver")

    /**
     * Null when [account] cannot receive [token]. The account's own enabled wallet of the same coin decides the
     * derivation, address type and TON version; UTXO coins use the first address of that wallet.
     */
    suspend fun resolve(account: Account, token: Token, enabled: List<Wallet>? = null): String? =
        (destination(account, token, enabled) as? DestinationAddress)?.address

    /**
     * Like [resolve], plus the token whose address it is: the account's enabled variant when it has one.
     * [enabled]: the account's [enabledWallets], when many lookups share one read.
     */
    suspend fun destination(
        account: Account,
        token: Token,
        enabled: List<Wallet>? = null,
    ): DestinationLookup = withContext(dispatcherProvider.io) {
        val wallet = sameCoinWallet(enabled ?: enabledWallets(account), token)
        val addressToken = wallet?.token ?: token
        if (token.blockchainType == BlockchainType.Beam) return@withContext beamDestination(account, addressToken)
        val address = outcomeOf { address(account, addressToken, wallet) }.getOrElse { error ->
            logger.w(error) { "No ${token.blockchainType.uid} address for the account" }
            null
        }
        address?.let { DestinationAddress(it, addressToken) } ?: DestinationUnsupported
    }

    // Each read rebuilds every wallet of the account: parallel lookups must not repeat it.
    suspend fun enabledWallets(account: Account): List<Wallet> =
        withContext(dispatcherProvider.io) { walletStorage.wallets(account) }

    private fun sameCoinWallet(enabled: List<Wallet>, token: Token): Wallet? {
        val sameCoin = enabled.filter {
            it.token.blockchainType == token.blockchainType &&
                it.token.coin.uid == token.coin.uid &&
                it.token.isLitecoinMweb == token.isLitecoinMweb
        }
        return sameCoin.find { it.token == token } ?: sameCoin.firstOrNull()
    }

    private suspend fun address(account: Account, token: Token, wallet: Wallet?): String? {
        val type = account.type
        val blockchainType = token.blockchainType
        blockchainType.evmChain?.let { chain ->
            return evmSignerFactory.resolveAddress(account, blockchainType, chain)?.eip55
        }
        return when (blockchainType) {
            BlockchainType.Bitcoin, BlockchainType.BitcoinCash, BlockchainType.Litecoin, BlockchainType.Dash,
            BlockchainType.Dogecoin, BlockchainType.ECash, BlockchainType.PirateCash, BlockchainType.Cosanta,
                -> utxoFirstAddress(type, token)

            BlockchainType.Tron, BlockchainType.Solana, BlockchainType.Stellar, BlockchainType.Thorchain,
            BlockchainType.Mayachain,
                -> kitManagerAddresses.address(account, blockchainType)

            BlockchainType.Ton, BlockchainType.Zcash ->
                (wallet ?: walletFactory.create(token, account, null))?.let { fallbackAddressProvider.getAddress(it) }

            BlockchainType.Monero -> MoneroAddressDeriver.address(type)
            else -> null
        }
    }

    private fun utxoFirstAddress(type: AccountType, token: Token): String? = when (token.blockchainType) {
        BlockchainType.Bitcoin -> BitcoinAdapter.firstAddress(type, token.type)
        BlockchainType.BitcoinCash -> BitcoinCashAdapter.firstAddress(type, token.type)
        BlockchainType.Litecoin ->
            if (token.isLitecoinMweb) mwebAddress(type) else LitecoinAdapter.firstAddress(type, token.type)

        BlockchainType.Dash -> DashAdapter.firstAddress(type)
        BlockchainType.Dogecoin -> DogecoinAdapter.firstAddress(type)
        BlockchainType.ECash -> ECashAdapter.firstAddress(type)
        BlockchainType.PirateCash -> PirateCashAdapter.firstAddress(type)
        BlockchainType.Cosanta -> CosantaAdapter.firstAddress(type)
        else -> null
    }

    private fun mwebAddress(type: AccountType): String? =
        (type as? SeedAccountType)?.let { LitecoinKit.mwebReceiveAddress(it.seed) }

    // BeamSessionFactory opens only mnemonic accounts; any other type must not reach the native layer.
    // The running session's own address is read from it: a peek of its account would be refused.
    private suspend fun beamDestination(account: Account, token: Token): DestinationLookup {
        if (account.type !is AccountType.Mnemonic) return DestinationUnsupported
        beamSessionOwner.current?.takeIf { it.accountId == account.id }?.let { session ->
            val own = tryOrNull { session.receiveAddress.token } ?: return DestinationUnavailable
            return DestinationAddress(own, token)
        }
        return when (val result = beamSessionOwner.peekReceiveAddress(account)) {
            is BeamSessionOwner.PeekResult.Address -> DestinationAddress(result.address.token, token)
            is BeamSessionOwner.PeekResult.Unavailable -> DestinationUnavailable
        }
    }
}

sealed interface DestinationLookup

data class DestinationAddress(val address: String, val token: Token) : DestinationLookup

/** The account cannot hold the token. */
data object DestinationUnsupported : DestinationLookup

/** The account can hold the token, but its address cannot be read right now. */
data object DestinationUnavailable : DestinationLookup

/** Addresses the account-level chains' kit managers derive from keys alone, without building a kit. */
class KitManagerAddresses(
    private val solanaKitManager: SolanaKitManager,
    private val stellarKitManager: StellarKitManager,
    private val tronKitManager: TronKitManager,
    private val thorchainKitManagers: ThorchainKitManagers,
) {
    suspend fun address(account: Account, blockchainType: BlockchainType): String? = when (blockchainType) {
        BlockchainType.Tron -> tronKitManager.address(account).base58
        BlockchainType.Solana -> solanaKitManager.getAddress(account)
        BlockchainType.Stellar -> stellarKitManager.getAddress(account)
        BlockchainType.Thorchain, BlockchainType.Mayachain -> thorchainAddress(account, blockchainType)
        else -> null
    }

    private suspend fun thorchainAddress(account: Account, blockchainType: BlockchainType): String? {
        val type = account.type
        if (type !is SeedAccountType && type !is AccountType.LedgerDevice) return null
        return thorchainKitManagers.forType(blockchainType).getAddress(account)
    }
}
