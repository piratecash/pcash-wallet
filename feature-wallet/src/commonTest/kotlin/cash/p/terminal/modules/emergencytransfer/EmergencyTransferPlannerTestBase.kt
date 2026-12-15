package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Flowable
import java.math.BigDecimal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

internal abstract class EmergencyTransferPlannerTestBase {

    protected val dispatcher = StandardTestDispatcher()
    protected val source = testAccount("source")
    protected val destination = testAccount("destination")
    protected val btcWallet = testWallet(testToken(BlockchainType.Bitcoin, code = "BTC"), source)
    protected val walletManager = mockk<IWalletManager> { every { activeWallets } returns listOf(btcWallet) }
    protected val initializing = MutableStateFlow(false)
    protected val adapterManager = mockk<IAdapterManager> {
        every { getAdapterForWallet<IAdapter>(any()) } returns null
        every { getAdjustedBalanceData(any()) } returns null
        every { initializationInProgressFlow } returns initializing
        every { adaptersReadyObservable } returns Flowable.never()
    }
    protected val resolver = mockk<DestinationAddressResolver> {
        coEvery { enabledWallets(any()) } returns emptyList()
        coEvery { destination(destination, any(), any()) } returns DestinationAddress(DEST_ADDRESS, btcWallet.token)
        coEvery { resolve(source, any(), any()) } returns SOURCE_ADDRESS
    }
    protected val offlineGate = mockk<OfflineOperationGate> { every { isBlocked(any<Wallet>()) } returns false }
    protected val sender = mockk<EmergencyAssetSender> {
        every { supports(any()) } returns true
        coEvery { quote(any(), any(), any(), any()) } returns AssetState.Skipped(SkipReason.BelowFee)
    }

    protected fun planner(senders: List<EmergencyAssetSender> = listOf(sender)) = EmergencyTransferPlanner(
        walletManager = walletManager,
        adapterManager = adapterManager,
        resolver = resolver,
        offlineGate = offlineGate,
        senders = senders,
        marketKit = mockk { every { coinPrice(any(), any()) } returns null },
        currencyManager = mockk(relaxed = true),
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
    )

    protected fun plannedAsset(wallet: Wallet) = PlannedAsset(
        wallet = wallet,
        destinationAddress = DEST_ADDRESS,
        destinationTokenQueryId = wallet.tokenQueryId,
        destinationToken = wallet.token,
        sourceAddress = SOURCE_ADDRESS,
        state = AssetState.Planned(BigDecimal.ONE, BigDecimal("0.0001"), wallet.token, null),
        lockedAmount = BigDecimal.ZERO,
    )

    protected fun syncedAdapter(balance: BigDecimal) = mockk<IBalanceAdapter> {
        every { balanceData } returns BalanceData(balance)
        every { balanceState } returns AdapterState.Synced
        every { balanceUpdatedFlow } returns emptyFlow()
        every { balanceStateUpdatedFlow } returns emptyFlow()
    }

    protected fun readyQuote() = Quote.Ready(
        btcWallet, DEST_ADDRESS, BigDecimal("0.9"), BigDecimal("0.0001"), btcWallet.token, BigDecimal.ZERO,
        object : SendParams {},
    )

    protected suspend fun EmergencyTransferPlanner.planAll(
        source: Account,
        destination: Account,
        feeLevel: FeeLevel,
        stored: Map<String, EmergencyTransferAsset> = emptyMap(),
        isNewDestination: Boolean = false,
    ) = plan(source, destination, feeLevel, stored, isNewDestination).last().assets

    protected fun balance(total: String, state: AdapterState) {
        val adapter = mockk<IBalanceAdapter> {
            every { balanceData } returns BalanceData(BigDecimal(total))
            every { balanceState } returns state
        }
        every { adapterManager.getBalanceAdapterForWallet(btcWallet) } returns adapter
    }

    protected companion object {
        const val DEST_ADDRESS = "bc1-destination"
        const val SOURCE_ADDRESS = "bc1-source"
        const val USDT = "0xdac17f958d2ee523a2206206994597c13d831ec7"
        const val CREDENTIAL_URL = "https://user:secret@rpc.example/v1"
    }
}
