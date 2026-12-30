package cash.p.terminal.core.adapters

import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.ITokenTransferCostEstimator
import cash.p.terminal.core.OfflineSignRequest
import cash.p.terminal.core.OfflineSolanaSignRequest
import cash.p.terminal.core.SignedOfflineSolanaTransaction
import cash.p.terminal.core.TokenTransferCost
import cash.p.terminal.core.managers.SolanaKitWrapper
import cash.p.terminal.core.toRawHexString
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import io.horizontalsystems.core.SafeSuspendedCall
import io.horizontalsystems.solanakit.SolanaKit
import io.horizontalsystems.solanakit.models.Address
import io.horizontalsystems.solanakit.models.FullTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.math.BigDecimal

class SplAdapter(
    private val solanaKitWrapper: SolanaKitWrapper,
    wallet: Wallet,
    private val mintAddressString: String
) : BaseSolanaAdapter(solanaKitWrapper, wallet.decimal),
    INativeBalanceProvider,
    ITokenTransferCostEstimator {

    private val mintAddress = Address(mintAddressString)

    // IAdapter

    override fun attachLocalData() {
        // started via EthereumKitManager
    }

    override fun pauseNetwork() = Unit

    override fun resumeNetwork() = Unit

    override fun stop() {
        // stopped via EthereumKitManager
    }

    override suspend fun refresh() {
        solanaKitWrapper.solanaKit.refresh()
    }

    // IBalanceAdapter

    override val balanceState: AdapterState
        get() = convertToAdapterState(solanaKit.tokenBalanceSyncState)

    override val balanceStateUpdatedFlow: Flow<Unit>
        get() = solanaKit.tokenBalanceSyncStateFlow.map { }

    override val balanceData: BalanceData
        get() = BalanceData(
                solanaKit.tokenAccount(mintAddressString)?.let {
                    it.tokenAccount.balance.movePointLeft(it.tokenAccount.decimals)
                } ?: BigDecimal.ZERO
        )

    override val balanceUpdatedFlow: Flow<Unit>
        get() = solanaKit.tokenAccountFlow(mintAddressString).map { }

    override val maxSpendableBalance: BigDecimal
        get() = balanceData.available

    // INativeBalanceProvider

    override val nativeBalanceData: BalanceData
        get() = BalanceData(SolanaAdapter.balanceInBigDecimal(solanaKit.balance, SolanaAdapter.decimal))

    override val nativeBalanceUpdatedFlow: Flow<Unit>
        get() = solanaKit.balanceFlow.map { }

    override val nativeBalanceLoaded: Boolean
        get() = solanaKit.balance != null

    // ITokenTransferCostEstimator

    override suspend fun estimateTransferCost() =
        TokenTransferCost(fee = SolanaKit.fee, requiredBalance = TRANSFER_REQUIRED_BALANCE)

    override suspend fun send(amount: BigDecimal, to: Address): FullTransaction {
        val signer = signer ?: throw SolanaSignerNotInitializedException()

        return translatingUnconfirmed {
            SafeSuspendedCall.executeSuspendable {
                solanaKit.sendSpl(mintAddress, to, amount.movePointRight(decimal).toLong(), signer)
            }
        }
    }

    override suspend fun signOffline(request: OfflineSignRequest): SignedOfflineSolanaTransaction {
        val solanaRequest = requireNotNull(request as? OfflineSolanaSignRequest) {
            "OfflineSolanaSignRequest is required"
        }
        val signer = offlineSigner ?: throw SolanaSignerNotInitializedException()
        val signed = solanaKitWrapper.solanaKit.signedSplTransaction(
            mintAddress = mintAddress,
            toAddress = Address(solanaRequest.address),
            amount = solanaRequest.amount.movePointRight(decimal).toLong(),
            signer = signer,
        )
        return SignedOfflineSolanaTransaction(
            rawHex = signed.raw.toRawHexString(),
            txHash = signed.signature,
            fee = signed.fee,
            blockHash = signed.blockHash,
            lastValidBlockHeight = signed.lastValidBlockHeight,
        )
    }

    private fun convertToAdapterState(syncState: SolanaKit.SyncState): AdapterState = when (syncState) {
        is SolanaKit.SyncState.Synced -> AdapterState.Synced
        is SolanaKit.SyncState.NotSynced -> AdapterState.NotSynced(syncState.error)
        is SolanaKit.SyncState.Syncing -> AdapterState.Syncing()
    }

    companion object {
        /** Rent-exempt minimum of an SPL token account (165 bytes). */
        private val TOKEN_ACCOUNT_RENT = BigDecimal("0.00203928")

        // The sender pays the rent when the recipient has no account for this token yet.
        val TRANSFER_REQUIRED_BALANCE: BigDecimal = SolanaKit.fee + TOKEN_ACCOUNT_RENT
    }
}
