package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.isNative
import cash.p.terminal.modules.balance.adapterChanges
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.getMaxSendableBalance
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.nativeTokenQuery
import cash.p.terminal.wallet.tokenQueryId
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import kotlin.time.Duration.Companion.seconds

/** Quotes every funded wallet of the source against the destination, from the balances of this moment. */
class EmergencyTransferPlanner(
    private val walletManager: IWalletManager,
    private val adapterManager: IAdapterManager,
    private val resolver: DestinationAddressResolver,
    private val offlineGate: OfflineOperationGate,
    private val senders: List<EmergencyAssetSender>,
    private val marketKit: MarketKitWrapper,
    private val currencyManager: CurrencyManager,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val logger = Logger.withTag("EmergencyTransferPlanner")

    // A burst of quotes on one network is what makes its API refuse them all: the limit outlives a plan,
    // because a kit's request keeps running after the plan that asked for it is gone.
    private val limitsLock = Mutex()
    private val limits = mutableMapOf<BlockchainType, Semaphore>()
    private val pendingLock = Mutex()
    private val pendingQuotes = mutableMapOf<Wallet, PendingQuote>()

    /**
     * The plan as quotes come back, first with every wallet still quoting. A wallet whose network does not answer
     * is asked again until it does: the flow completes only when every wallet has a quote.
     * [stored] are the assets of an earlier run: their destination addresses are reused.
     * [isNewDestination]: the account is not saved yet, so addresses that need its stored wallet are read later.
     * [earlier]: the quotes of the previous round, shown until the new ones come.
     * [upToDate]: the wallets whose [earlier] quote still holds: they are not asked again.
     * [stillAsked]: the wallets asked by an earlier round and unchanged since: a request still running is taken over.
     */
    fun plan(
        source: Account,
        destination: Account,
        feeLevel: FeeLevel,
        stored: Map<String, EmergencyTransferAsset> = emptyMap(),
        isNewDestination: Boolean = false,
        earlier: Map<Wallet, PlannedAsset> = emptyMap(),
        upToDate: Set<Wallet> = emptySet(),
        stillAsked: Set<Wallet> = emptySet(),
    ): Flow<PlanProgress> = channelFlow {
        // A just-switched account starts its kits first: its coins are listed while that takes its time.
        if (adapterManager.initializationInProgressFlow.value) {
            send(QuoteRound().progress(sourceWallets(source).map { unanswered(it, stored) }, emptyMap()))
            adapterManager.initializationInProgressFlow.first { !it }
        }
        val sourceEnabled = resolver.enabledWallets(source)
        val destinationEnabled = resolver.enabledWallets(destination)
        val wallets = sourceWallets(source).filter { it.isFundedOrUnknown() }
        val shown = wallets.toSet() + earlier.keys
        val kept = earlier.filter { (wallet, asset) -> wallet in wallets && asset.holds(upToDate, shown) }
        val quotes = MutableStateFlow(QuoteRound(answered = kept))
        val unchanged = upToDate + stillAsked
        wallets.filter { it !in kept }.forEach { wallet ->
            launch {
                val target = Target(destination, isNewDestination, stored[wallet.tokenQueryId], destinationEnabled)
                val request = QuoteRequest(wallet, destination to feeLevel, wallet.unchangedIn(unchanged, shown))
                val asset = untilAnswered(request, quotes) {
                    planAsset(wallet, source, sourceEnabled, target, feeLevel)
                }
                quotes.update { it.copy(answered = it.answered + (wallet to asset)) }
            }
        }
        val placeholders = wallets.map { unanswered(it, stored) }
        // Earlier quotes may leave nothing quoting before this round has its own answers: it ends with the last.
        quotes.transformWhile { round ->
            emit(round.progress(placeholders, earlier).withNativeBudgets())
            round.answered.size < wallets.size
        }.collect { send(it) }
    }.flowOn(dispatcherProvider.io)

    // Only a failed request is asked again: any other refusal is the network's answer.
    private suspend fun untilAnswered(
        request: QuoteRequest,
        quotes: MutableStateFlow<QuoteRound>,
        planAsset: suspend () -> PlannedAsset,
    ): PlannedAsset {
        var retryDelay = FIRST_RETRY_DELAY
        while (true) {
            val asset = reportingSlowness(request.wallet, quotes) { shared(request, planAsset) }
            if ((asset.state as? AssetState.Skipped)?.reason != SkipReason.Error) return asset
            quotes.update { it.copy(unanswered = it.unanswered + request.wallet) }
            delay(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(MAX_RETRY_DELAY)
        }
    }

    // A slow request is reported and awaited, not sent twice.
    private suspend fun reportingSlowness(
        wallet: Wallet,
        quotes: MutableStateFlow<QuoteRound>,
        planAsset: suspend () -> PlannedAsset,
    ): PlannedAsset = coroutineScope {
        val slow = launch {
            delay(SLOW_QUOTE)
            quotes.update { it.copy(unanswered = it.unanswered + wallet) }
        }
        planAsset().also { slow.cancel() }
    }

    // A kit's request blocks its thread and cannot be cut short: it runs apart from the plan, so a plan that is
    // replaced or left ends at once. A change elsewhere replaces the round every few seconds, while one network may
    // take half a minute to answer: the next round takes the request over, or it is dropped.
    private suspend fun shared(request: QuoteRequest, planAsset: suspend () -> PlannedAsset): PlannedAsset {
        val wallet = request.wallet
        val pending = pendingLock.withLock {
            val running = pendingQuotes[wallet]?.takeIf { request.unchanged && it.key == request.key }
            (running ?: detached(request, planAsset).also { pendingQuotes.put(wallet, it)?.call?.cancel() })
                .apply { waiting++ }
        }
        try {
            return pending.answer.await()
        } catch (e: CancellationException) {
            release(wallet, pending)
            throw e
        }
    }

    private fun detached(request: QuoteRequest, planAsset: suspend () -> PlannedAsset): PendingQuote {
        val answer = CompletableDeferred<PlannedAsset>()
        val call = dispatcherProvider.applicationScope.launch(dispatcherProvider.io) {
            answer.completeWith(runCatching { planAsset() })
            pendingLock.withLock {
                if (pendingQuotes[request.wallet]?.answer === answer) pendingQuotes.remove(request.wallet)
            }
        }
        return PendingQuote(request.key, answer, call)
    }

    private fun release(wallet: Wallet, pending: PendingQuote) {
        dispatcherProvider.applicationScope.launch {
            pendingLock.withLock { pending.waiting-- }
            delay(TAKEOVER_WINDOW)
            pendingLock.withLock {
                if (pending.waiting > 0 || pendingQuotes[wallet] !== pending) return@withLock
                pendingQuotes.remove(wallet)
                pending.call.cancel()
            }
        }
    }

    private suspend fun networkLimit(wallet: Wallet) = limitsLock.withLock {
        limits.getOrPut(wallet.token.blockchainType) { Semaphore(QUOTES_PER_NETWORK) }
    }

    private fun unanswered(wallet: Wallet, stored: Map<String, EmergencyTransferAsset>): PlannedAsset {
        val earlier = stored[wallet.tokenQueryId]
        return PlannedAsset(
            wallet = wallet,
            destinationAddress = earlier?.destinationAddress,
            destinationTokenQueryId = earlier?.destinationTokenQueryId,
            destinationToken = earlier?.destinationTokenQueryId?.let(wallet.token::variantOf),
            sourceAddress = earlier?.sourceAddress,
            state = NO_RESPONSE,
            lockedAmount = BigDecimal.ZERO,
        )
    }

    private data class QuoteRound(
        val answered: Map<Wallet, PlannedAsset> = emptyMap(),
        val unanswered: Set<Wallet> = emptySet(),
    ) {
        // An earlier quote stands in until this round's comes: a row once quoted does not go back to quoting.
        // A native coin waits only for a token whose cost no earlier quote of its own reserved yet.
        fun progress(placeholders: List<PlannedAsset>, earlier: Map<Wallet, PlannedAsset>): PlanProgress {
            val shown = placeholders.mapNotNull { answered[it.wallet] ?: earlier[it.wallet] }.associateBy { it.wallet }
            val waitingNetworks = placeholders.map { it.wallet }
                .filter { it !in answered && !it.token.type.isNative && earlier[it]?.state !is AssetState.Planned }
                .map { it.token.nativeTokenQuery }
                .toSet()
            val held = shown.values
                .filter { it.paysOwnFee && it.wallet.token.nativeTokenQuery in waitingNetworks }
                .map { it.wallet }
                .toSet()
            val assets = placeholders.map { placeholder ->
                val asset = shown[placeholder.wallet] ?: return@map placeholder
                if (asset.wallet in held) asset.copy(state = NO_RESPONSE, lockedAmount = BigDecimal.ZERO) else asset
            }
            val quoting = placeholders.map { it.wallet }.filter { it !in shown || it in held }
                .associateWith { it in unanswered && it !in answered }
            return PlanProgress(assets, quoting, answered.keys)
        }
    }

    /**
     * Emits when a source wallet's balance, fee coin balance or sync state changes, or its adapters are rebuilt:
     * a plan may no longer hold.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun changes(source: Account): Flow<Set<Wallet>> = flow {
        // Kits coming up are not a change: the plan itself waits for them.
        adapterManager.initializationInProgressFlow.first { !it }
        var previous: Map<Wallet, Any?>? = null
        adapterManager.adapterChanges().flatMapLatest { balanceSnapshots(source) }.collect { current ->
            val changed = previous?.let { last -> (last.keys + current.keys).filter { last[it] != current[it] } }
            previous = current
            if (!changed.isNullOrEmpty()) emit(changed.toSet())
        }
    }

    /** Every sync step of the source's wallets, progress included: the skipped rows show it, the plan does not. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun syncProgress(source: Account): Flow<Unit> =
        adapterManager.adapterChanges().flatMapLatest {
            sourceWallets(source).balanceAdapters().map { it.balanceStateUpdatedFlow }.merge()
        }

    // The adapters are read anew on each call: those of a plan made before they were built would never report.
    private fun balanceSnapshots(source: Account): Flow<Map<Wallet, Any?>> {
        val wallets = sourceWallets(source)
        val adapters = wallets.mapNotNull { w -> adapterManager.getBalanceAdapterForWallet(w)?.let { w to it } }.toMap()
        // A token's fee coin may be a disabled wallet: no balance adapter reports it.
        val feeCoins = wallets.mapNotNull { w ->
            (adapterManager.getAdapterForWallet<IAdapter>(w) as? INativeBalanceProvider)?.let { w to it }
        }.toMap()
        // Adapters report progress all the time: only a new balance or a new kind of state counts.
        val snapshot = {
            wallets.associateWith { wallet ->
                val adapter = adapters[wallet]
                val state = adapter?.balanceState?.let { it::class }
                Triple(adapter?.balanceData, state, feeCoins[wallet]?.nativeBalanceData)
            }
        }
        val updates = adapters.values.flatMap { listOf(it.balanceUpdatedFlow, it.balanceStateUpdatedFlow) } +
            feeCoins.values.map { it.nativeBalanceUpdatedFlow }
        return updates.merge()
            .map { snapshot() }
            .onStart { emit(snapshot()) }
    }

    private fun sourceWallets(source: Account) = walletManager.activeWallets.filter { it.account.id == source.id }

    private fun List<Wallet>.balanceAdapters() = mapNotNull(adapterManager::getBalanceAdapterForWallet)

    // A busy wallet's wait runs out with time, not with an event.
    private fun PlannedAsset.holds(upToDate: Set<Wallet>, shown: Set<Wallet>): Boolean =
        (state as? AssetState.Skipped)?.reason != SkipReason.Busy && wallet.unchangedIn(upToDate, shown)

    // A native coin's quote is capped by its tokens' fees: any change on its network changes it too.
    private fun Wallet.unchangedIn(unchanged: Set<Wallet>, shown: Set<Wallet>): Boolean {
        if (this !in unchanged) return false
        val network = shown.filter { it.token.nativeTokenQuery == token.nativeTokenQuery }
        return !token.type.isNative || unchanged.containsAll(network)
    }

    // The engine sends the native coin after the tokens it pays for: until a balance refresh shows their real
    // debits, only what their estimated costs leave. Tokens are never dropped here: each goes by its own quote.
    private fun PlanProgress.withNativeBudgets(): PlanProgress {
        val capped = assets.filter { it.state is AssetState.Planned }.groupBy { it.wallet.token.nativeTokenQuery }
            .values
            .mapNotNull(::cappedNative)
            .associateBy { it.wallet }
        return copy(assets = assets.map { capped[it.wallet] ?: it })
    }

    private fun cappedNative(group: List<PlannedAsset>): PlannedAsset? {
        val (natives, tokens) = group.partition { it.paysOwnFee }
        val native = natives.firstOrNull()?.takeIf { tokens.isNotEmpty() } ?: return null
        val planned = native.state as? AssetState.Planned ?: return null
        val balance = adapterManager.feeBalance(native)?.read() ?: return null
        val costs = tokens.mapNotNull { (it.state as? AssetState.Planned)?.nativeCost }
        val amount = nativeCap(planned.amount, planned.fee, costs.fold(balance, BigDecimal::subtract))
        val state = amount?.let { planned.copy(amount = it) } ?: AssetState.Skipped(SkipReason.BelowFee)
        return native.copy(state = state)
    }

    private class QuoteRequest(val wallet: Wallet, val key: Any, val unchanged: Boolean)

    private class PendingQuote(val key: Any, val answer: CompletableDeferred<PlannedAsset>, val call: Job) {
        var waiting = 0
    }

    private class Target(
        val account: Account,
        val isNew: Boolean,
        val stored: EmergencyTransferAsset?,
        val enabled: List<Wallet>,
    )

    fun sender(wallet: Wallet): EmergencyAssetSender? = senders.firstOrNull { it.supports(wallet) }

    suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams? = null): Quote {
        if (offlineGate.isBlocked(wallet)) return AssetState.Skipped(SkipReason.Offline)
        val sender = sender(wallet) ?: return AssetState.Skipped(SkipReason.Unsupported)
        val quote = outcomeOf {
            networkLimit(wallet).withPermit { sender.quote(wallet, address, feeLevel, confirmed) }
        }.getOrElse { e ->
            logger.w(e) { "Quote failed for ${wallet.token.blockchainType.uid}" }
            return AssetState.Skipped(SkipReason.Error)
        }
        return if (quote is Quote.Ready) quote.withoutPendingSends() else quote
    }

    // The kit's balance may still hold the app's own sends that are not in a block yet: they must not go twice.
    private fun Quote.Ready.withoutPendingSends(): Quote {
        val ownFee = if (feeToken == wallet.token) fee else BigDecimal.ZERO
        val cap = adapterManager.getMaxSendableBalance(wallet, amount + ownFee) - ownFee
        return if (cap.signum() > 0) copy(amount = amount.min(cap)) else AssetState.Skipped(SkipReason.Locked)
    }

    fun feeFiat(quote: Quote.Ready): BigDecimal? =
        marketKit.coinPrice(quote.feeToken.coin.uid, currencyManager.baseCurrency.code)?.value?.multiply(quote.fee)

    private fun Wallet.isFundedOrUnknown(): Boolean {
        val adapter = adapterManager.getBalanceAdapterForWallet(this) ?: return true
        return adapter.balanceData.total.signum() > 0 || adapter.balanceState !is AdapterState.Synced
    }

    private suspend fun planAsset(
        wallet: Wallet,
        source: Account,
        sourceEnabled: List<Wallet>,
        target: Target,
        feeLevel: FeeLevel,
    ): PlannedAsset {
        val stored = target.stored
        val deferred = target.isNew && wallet.token.blockchainType == BlockchainType.Beam
        val lookup = if (deferred) {
            null
        } else {
            sender(wallet)?.let { resolver.destination(target.account, wallet.token, target.enabled) }
        }
        val resolved = lookup as? DestinationAddress
        // A retry sends to the address the first run recorded, and enables the wallet that address belongs to.
        val address = stored?.destinationAddress ?: resolved?.address
        val destinationToken = stored?.destinationTokenQueryId?.let(wallet.token::variantOf)
            ?: resolved?.token ?: wallet.token.takeIf { deferred }
        val sourceAddress = stored?.sourceAddress ?: resolver.resolve(source, wallet.token, sourceEnabled)
        val quote = if (deferred) {
            estimate(wallet, sourceAddress, feeLevel)
        } else {
            quoteTo(wallet, address, sourceAddress, lookup, feeLevel)
        }
        return PlannedAsset(
            wallet = wallet,
            destinationAddress = address,
            destinationTokenQueryId = destinationToken?.tokenQuery?.id,
            destinationToken = destinationToken,
            sourceAddress = sourceAddress,
            state = quote.toPlanState(),
            lockedAmount = (quote as? Quote.Ready)?.lockedAmount ?: BigDecimal.ZERO,
            confirmedParams = (quote as? Quote.Ready)?.params,
            heldReason = (quote as? Quote.Ready)?.heldReason,
        )
    }

    private fun Quote.toPlanState(): AssetState = when (this) {
        is Quote.Ready -> AssetState.Planned(amount, fee, feeToken, feeFiat(this), nativeCost)
        is AssetState.Skipped -> this
    }

    private suspend fun quoteTo(
        wallet: Wallet,
        address: String?,
        sourceAddress: String?,
        lookup: DestinationLookup?,
        feeLevel: FeeLevel,
    ): Quote = when {
        address == null && lookup == DestinationUnavailable -> AssetState.Skipped(SkipReason.AddressUnavailable)
        sender(wallet) == null || address == null -> AssetState.Skipped(SkipReason.Unsupported)
        address == sourceAddress -> AssetState.Skipped(SkipReason.SameAddress)
        else -> quote(wallet, address, feeLevel)
    }

    // The BEAM wallet DB of a new account is created on saving: until then the fee is estimated against the
    // source's own address, and the engine reads the real one before sending.
    private suspend fun estimate(wallet: Wallet, ownAddress: String?, feeLevel: FeeLevel): Quote =
        ownAddress?.let { quote(wallet, it, feeLevel) } ?: AssetState.Skipped(SkipReason.AddressUnavailable)
}

// The same coin under another derivation or address type: the query id stored by an earlier run.
private fun Token.variantOf(queryId: String): Token? =
    TokenQuery.fromId(queryId)?.takeIf { it.blockchainType == blockchainType }?.let { copy(type = it.tokenType) }

private val NO_RESPONSE = AssetState.Skipped(SkipReason.NoResponse)
private const val QUOTES_PER_NETWORK = 2
private val SLOW_QUOTE = 30.seconds
private val FIRST_RETRY_DELAY = 5.seconds
private val MAX_RETRY_DELAY = 30.seconds
private val TAKEOVER_WINDOW = 5.seconds
