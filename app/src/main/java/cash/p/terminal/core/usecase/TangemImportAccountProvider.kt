package cash.p.terminal.core.usecase

import cash.p.terminal.modules.balance.BalanceCache
import cash.p.terminal.tangem.domain.TangemConfig
import cash.p.terminal.tangem.domain.usecase.ITangemImportAccountProvider
import cash.p.terminal.tangem.domain.usecase.SourceWalletData
import cash.p.terminal.tangem.domain.usecase.SourceWalletLoadResult
import cash.p.terminal.tangem.domain.usecase.Step4WalletSnapshot
import cash.p.terminal.tangem.domain.usecase.UnsupportedAssetItem
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.usesChainKey
import cash.p.terminal.wallet.isEligibleForTangemImport
import cash.p.terminal.wallet.tokenQueryId
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import java.math.BigDecimal

class TangemImportAccountProvider(
    private val accountManager: IAccountManager,
    private val walletManager: IWalletManager,
    private val adapterManager: IAdapterManager,
    private val balanceCache: BalanceCache,
    private val dispatcherProvider: DispatcherProvider,
) : ITangemImportAccountProvider {

    override suspend fun loadSourceWallet(accountId: String): SourceWalletLoadResult =
        withContext(dispatcherProvider.io) {
            val account = accountManager.account(accountId) ?: return@withContext SourceWalletLoadResult.NotVisible
            val mnemonic = account.type as? AccountType.Mnemonic
            if (!account.isEligibleForTangemImport() || !account.hasAnyBackup || mnemonic == null) {
                return@withContext SourceWalletLoadResult.Ineligible
            }
            val snapshot = buildSnapshot(account)
            SourceWalletLoadResult.Loaded(
                SourceWalletData(
                    accountId = account.id,
                    accountName = account.name,
                    words = mnemonic.words,
                    passphrase = mnemonic.passphrase,
                    derivationQueries = snapshot.derivationQueries,
                    verificationTargets = snapshot.verificationTargets,
                    unsupportedAssets = snapshot.unsupportedAssets,
                ),
            )
        }

    override suspend fun loadStep4Snapshot(accountId: String): Step4WalletSnapshot? =
        withContext(dispatcherProvider.io) {
            val account = accountManager.account(accountId) ?: return@withContext null
            buildSnapshot(account)
        }

    override fun observeSourceAccountAvailability(accountId: String): Flow<Boolean> =
        accountManager.accountsFlow
            .map { accountManager.account(accountId) != null }
            .onStart { emit(accountManager.account(accountId) != null) }
            .distinctUntilChanged()

    override suspend fun retireResetHardwareAccount(cardId: String) = withContext(dispatcherProvider.io) {
        accountManager.accounts
            .filter { (it.type as? AccountType.HardwareCard)?.cardId == cardId }
            .forEach { account ->
                try {
                    accountManager.delete(account.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.withTag("TangemImportAccountProvider")
                        .w(e) { "Failed to retire reset hardware account ${account.id}" }
                }
            }
    }

    private suspend fun buildSnapshot(account: Account): Step4WalletSnapshot {
        val wallets = walletManager.getWallets(account)
        val (unsupportedWallets, supportedWallets) = wallets.partition {
            TangemConfig.isExcludedForSoftwareImport(it.token)
        }
        val baseQueries = supportedWallets
            .map { it.token.tokenQuery }
            .ifEmpty { TangemConfig.getDefaultTokens }

        return Step4WalletSnapshot(
            unsupportedTokenQueryIds = unsupportedWallets.map { it.tokenQueryId }.toSet(),
            derivationQueries = normalizeKeyQueries(baseQueries),
            verificationTargets = normalizeVerificationTargets(baseQueries),
            unsupportedAssets = unsupportedWallets.map(::toUnsupportedAssetItem),
        )
    }

    private fun toUnsupportedAssetItem(wallet: Wallet): UnsupportedAssetItem =
        UnsupportedAssetItem(
            tokenQueryId = wallet.tokenQueryId,
            blockchainName = wallet.token.blockchain.name,
            coinName = wallet.token.coin.name,
            coinCode = wallet.token.coin.code,
            coinUid = wallet.token.coin.uid,
            badge = wallet.badge,
            balanceTotal = resolveBalanceTotal(wallet),
        )

    private fun resolveBalanceTotal(wallet: Wallet): BigDecimal? {
        val adapter = adapterManager.getBalanceAdapterForWallet(wallet)
        val syncedBalance = adapter
            ?.takeIf { it.balanceState is AdapterState.Synced }
            ?.let { adapterManager.getAdjustedBalanceData(wallet) ?: it.balanceData }
        return (syncedBalance ?: balanceCache.getCache(wallet))?.total
    }
}

internal fun normalizeKeyQueries(tokenQueries: List<TokenQuery>): List<TokenQuery> =
    tokenQueries.map { query ->
        if (query.tokenType.usesChainKey) {
            TokenQuery(query.blockchainType, TokenType.Native)
        } else {
            query
        }
    }.distinct()

internal fun normalizeVerificationTargets(tokenQueries: List<TokenQuery>): List<TokenQuery> =
    tokenQueries.map { query ->
        if (query.blockchainType == BlockchainType.Ton) {
            when (query.tokenType) {
                TokenType.TonW5Native,
                is TokenType.TonW5Jetton,
                -> TokenQuery(BlockchainType.Ton, TokenType.TonW5Native)

                TokenType.Native,
                is TokenType.Jetton,
                -> TokenQuery(BlockchainType.Ton, TokenType.Native)

                else -> query
            }
        } else if (query.tokenType.usesChainKey) {
            TokenQuery(query.blockchainType, TokenType.Native)
        } else {
            query
        }
    }.distinct()
