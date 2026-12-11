package cash.p.terminal.core.adapters

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.ITokenTransferCostEstimator
import cash.p.terminal.core.OfflineSignRequest
import cash.p.terminal.core.OfflineTonSignRequest
import cash.p.terminal.core.SignedOfflineTonTransaction
import cash.p.terminal.core.TokenTransferCost
import cash.p.terminal.core.TonFeeEstimate
import cash.p.terminal.core.managers.TonKitWrapper
import cash.p.terminal.core.managers.toAdapterState
import cash.p.terminal.core.toRawHexString
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.nativeTokenQuery
import io.horizontalsystems.tonkit.Address
import io.horizontalsystems.tonkit.FriendlyAddress
import io.reactivex.BackpressureStrategy
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import org.ton.block.AddrStd
import org.ton.kotlin.crypto.PublicKeyEd25519
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.random.Random

class JettonAdapter(
    coinManager: ICoinManager,
    tonKitWrapper: TonKitWrapper,
    addressStr: String,
    wallet: Wallet,
) : BaseTonAdapter(tonKitWrapper, wallet.decimal), ISendTonAdapter, INativeBalanceProvider,
    ITokenTransferCostEstimator {

    private val address = Address.parse(addressStr)
    private var jettonBalance = tonKit.jettonBalanceMap[address]

    private val balanceUpdatedSubject: PublishSubject<Unit> = PublishSubject.create()

    private val balance: BigDecimal
        get() = jettonBalance?.balance?.toBigDecimal()?.movePointLeft(decimals)
            ?: BigDecimal.ZERO

    private val _balanceState = MutableStateFlow(tonKit.jettonSyncStateFlow.value.toAdapterState())
    override val balanceState: AdapterState get() = _balanceState.value
    override val balanceStateUpdatedFlow: Flow<Unit>
        get() = _balanceState.map { }
    override val balanceData: BalanceData
        get() = BalanceData(balance)
    override val balanceUpdatedFlow: Flow<Unit>
        get() = balanceUpdatedSubject.toFlowable(BackpressureStrategy.BUFFER).asFlow()

    private val coroutineScope = CoroutineScope(Dispatchers.Default)

    private val nativeToken: Token =
        requireNotNull(coinManager.getToken(wallet.token.nativeTokenQuery))

    override fun attachLocalData() {
        coroutineScope.launch {
            tonKit.jettonBalanceMapFlow.collect { jettonBalanceMap ->
                jettonBalance = jettonBalanceMap[address]
                balanceUpdatedSubject.onNext(Unit)
            }
        }
        coroutineScope.launch {
            tonKit.jettonSyncStateFlow.collect {
                _balanceState.value = it.toAdapterState()
            }
        }
    }

    override fun pauseNetwork() = Unit

    override fun resumeNetwork() = Unit

    override fun stop() {
        coroutineScope.cancel()
    }

    override suspend fun refresh() {
    }

    override val fee: StateFlow<BigDecimal> = MutableStateFlow(BigDecimal.ZERO)

    // INativeBalanceProvider

    override val nativeBalanceData: BalanceData
        get() = BalanceData(
            tonKit.account?.balance?.toBigDecimal()?.movePointLeft(nativeToken.decimals) ?: BigDecimal.ZERO
        )

    override val nativeBalanceUpdatedFlow: Flow<Unit>
        get() = tonKit.accountFlow.map { }

    override val nativeBalanceLoaded: Boolean
        get() = tonKit.account != null

    // ITokenTransferCostEstimator

    // A fresh recipient: its jetton wallet gets deployed, the most expensive transfer.
    override suspend fun estimateTransferCost(): TokenTransferCost {
        val recipient = FriendlyAddress(AddrStd(0, Random.nextBytes(32)), isBounceable = false)
        val estimate = estimateFee(BigDecimal.ONE.movePointLeft(decimals), recipient, memo = null)
        return TokenTransferCost(fee = estimate.fee, requiredBalance = estimate.requiredTon)
    }

    override suspend fun send(
        amount: BigDecimal,
        address: FriendlyAddress,
        memo: String?,
        encryptFor: PublicKeyEd25519?,
    ) {
        tonKit.send(
            requireJettonWalletAddress(),
            address,
            amount.movePointRight(decimals).toBigInteger(),
            memo,
            encryptFor,
        )
    }

    override suspend fun signOffline(request: OfflineSignRequest): SignedOfflineTonTransaction {
        val tonRequest = requireNotNull(request as? OfflineTonSignRequest) {
            "OfflineTonSignRequest is required"
        }
        val signed = tonKit.signedJettonTransaction(
            jettonWallet = requireJettonWalletAddress(),
            recipient = tonRequest.address,
            amount = tonRequest.amount.movePointRight(decimals).toBigInteger(),
            comment = tonRequest.memo,
            seqno = tonRequest.seqno,
            validUntil = tonRequest.validUntil,
            fee = tonRequest.fee.movePointRight(nativeToken.decimals).toBigInteger(),
            encryptCommentFor = tonRequest.encryptFor,
        )
        return SignedOfflineTonTransaction(
            rawHex = signed.raw.toRawHexString(),
            txHash = signed.messageHash,
            fee = signed.fee.toBigDecimal(nativeToken.decimals).stripTrailingZeros(),
            validUntil = signed.validUntil,
            senderAddress = signed.senderAddress,
            seqno = signed.seqno,
        )
    }

    override suspend fun sendWithPayload(amount: BigInteger, address: String, payload: String) {
        sendWithPayloadBoc(amount, address, payload)
    }

    override suspend fun estimateFee(
        amount: BigDecimal,
        address: FriendlyAddress,
        memo: String?,
        encryptFor: PublicKeyEd25519?,
    ): TonFeeEstimate = tonKit.estimateFee(
        jettonWallet = requireJettonWalletAddress(),
        recipient = address,
        amount = amount.movePointRight(decimals).toBigInteger(),
        comment = memo,
        encryptCommentFor = encryptFor,
    ).toAppEstimate()

    private fun requireJettonWalletAddress(): Address =
        checkNotNull(jettonBalance?.walletAddress) { "Jetton wallet is not available" }
}
