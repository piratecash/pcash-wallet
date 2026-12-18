package cash.p.terminal.wallet.useCases

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.IDeletedWalletRestorer
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.OneTimeReceiveAdapter
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.latestAccountOr
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.expandedZcashAddressSpecTokens
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

class WalletUseCase(
    private val walletManager: IWalletManager,
    private val accountManager: IAccountManager,
    private val adapterManager: IAdapterManager,
    private val getHardwarePublicKeyForWalletUseCase: GetHardwarePublicKeyForWalletUseCase,
    private val scanToAddUseCase: ScanToAddUseCase,
    private val walletFactory: WalletFactory,
    private val marketKit: MarketKitWrapper,
    private val deletedWalletRestorer: IDeletedWalletRestorer
) {
    fun getWallet(token: Token): Wallet? = walletManager.activeWallets.find {
        it.token == token
    }

    fun getWallet(coinUid: String, blockchainType: String): Wallet? =
        walletManager.activeWallets.find {
            it.token.coin.uid == coinUid && it.token.blockchainType.uid == blockchainType
        }

    /** Any active wallet of the chain can host its adapter; the native token is preferred. */
    fun getWalletForBlockchain(blockchainType: BlockchainType): Wallet? {
        val wallets = walletManager.activeWallets.filter { it.token.blockchainType == blockchainType }
        return wallets.firstOrNull { it.token.type is TokenType.Native } ?: wallets.firstOrNull()
    }

    suspend fun createWallets(tokensToAdd: Set<Token>): Boolean {
        val account = accountManager.activeAccount ?: return false
        return createWallets(account, tokensToAdd)
    }

    /** Wallets of an inactive [account] are only stored: the active wallet list keeps the active account's. */
    suspend fun createWallets(account: Account, tokensToAdd: Set<Token>): Boolean {
        val expandedTokensToAdd = tokensToAdd.expandedZcashAddressSpecTokens(marketKit, account.type)
            .toSet()
        return if (account.isHardwareWalletAccount) {
            createWalletsForHardwareWallet(
                account = account,
                tokensToAdd = expandedTokensToAdd
            )
        } else {
            val wallets = expandedTokensToAdd.mapNotNull {
                walletFactory.create(
                    it,
                    account,
                    null
                )
            }
            deletedWalletRestorer.unmarkAsDeleted(account.id, wallets.map { it.tokenQueryId })
            walletManager.saveSuspended(wallets)
            true
        }
    }

    private suspend fun createWalletsForHardwareWallet(
        account: Account,
        tokensToAdd: Set<Token>
    ): Boolean {
        var hardwarePublicKeys =
            tokensToAdd.mapNotNull { token ->
                getHardwarePublicKeyForWalletUseCase(
                    account = account,
                    blockchainType = token.blockchainType,
                    tokenType = token.type
                )?.let { hardwarePublicKey ->
                    token to hardwarePublicKey
                }
            }
        if (tokensToAdd.size == hardwarePublicKeys.size) {
            val wallets = hardwarePublicKeys.mapNotNull { (token, hardwarePublicKey) ->
                walletFactory.create(token, account, hardwarePublicKey)
            }
            deletedWalletRestorer.unmarkAsDeleted(account.id, wallets.map { it.tokenQueryId })
            walletManager.save(wallets)
            return true
        }
        val queryList = tokensToAdd.map {
            TokenQuery(
                blockchainType = it.blockchainType,
                tokenType = it.type
            )
        }
        val hardwareId = when (val type = account.type) {
            is AccountType.HardwareCard -> type.cardId
            is AccountType.HardwareDevice -> type.deviceId
            else -> error("Not a hardware wallet account")
        }
        val allKeysCreated = scanToAddUseCase.addTokensByScan(
            blockchainsToDerive = queryList,
            cardId = hardwareId,
            accountId = account.id
        )
        hardwarePublicKeys =
            tokensToAdd.mapNotNull { token ->
                getHardwarePublicKeyForWalletUseCase(
                    account = account,
                    blockchainType = token.blockchainType,
                    tokenType = token.type
                )?.let { hardwarePublicKey ->
                    token to hardwarePublicKey
                }
            }
        // The scan above may have healed a legacy Trezor model; re-read so walletFactory.create
        // sees the healed model instead of the stale pre-scan snapshot.
        val refreshedAccount = accountManager.latestAccountOr(account)
        val wallets = hardwarePublicKeys.mapNotNull { (token, hardwarePublicKey) ->
            walletFactory.create(token, refreshedAccount, hardwarePublicKey)
        }
        deletedWalletRestorer.unmarkAsDeleted(account.id, wallets.map { it.tokenQueryId })
        walletManager.save(wallets)
        return allKeysCreated
    }

    suspend fun createWalletIfNotExists(token: Token): Wallet? =
        getWallet(token) ?: if (createWallets(setOf(token))) getWallet(token) else null

    suspend fun awaitWallets(tokens: Set<Token>) {
        val account = accountManager.activeAccount ?: return
        val expandedTokens = tokens.expandedZcashAddressSpecTokens(marketKit, account.type).toSet()
        if (expandedTokens.all { getWallet(it) != null }) return

        walletManager.activeWalletsFlow
            .filter { wallets ->
                expandedTokens.all { token ->
                    wallets.any { it.token == token }
                }
            }
            .first()
    }

    fun getReceiveAddress(token: Token): String {
        val adapter = getReceiveAdapter(token)
        requireNotNull(adapter) { "WalletUseCase: adapter for $token is not found" }

        return adapter.receiveAddress
    }

    fun getReceiveAdapter(token: Token): IReceiveAdapter? {
        val wallet = getWallet(token)
        requireNotNull(wallet) { "WalletUseCase: wallet for $token is not found" }
        return adapterManager.getReceiveAdapterForWallet(wallet)
    }

    /** `null` when no single-use address could be issued: the regular address must not stand in for it. */
    suspend fun getOneTimeReceiveAddress(token: Token): String? {
        val adapter = getReceiveAdapter(token)
        requireNotNull(adapter) { "WalletUseCase: adapter for $token is not found" }

        return (adapter as? OneTimeReceiveAdapter)?.generateOneTimeAddress()
    }
}
