package cash.p.terminal.modules.transactionInfo

import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.RebroadcastOutcome
import cash.p.terminal.core.RescannedRecord
import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.TransactionExplorerData
import cash.p.terminal.core.TransactionRescanAdapter
import cash.p.terminal.core.adapters.BeamAdapter
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.adapters.TonTransactionsAdapter
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.core.managers.OfflineKey
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.PendingTransactionMatcher
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.core.usecase.UpdateSwapProviderTransactionsStatusUseCase
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.entities.transactionrecords.beam.BeamTransactionRecord
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.transactionrecords.monero.MoneroTransactionRecord
import cash.p.terminal.entities.transactionrecords.solana.SolanaTransactionRecord
import cash.p.terminal.entities.transactionrecords.stellar.StellarTransactionRecord
import cash.p.terminal.entities.transactionrecords.thorchain.ThorchainTransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.isUnfinishedTonEvent
import cash.p.terminal.entities.transactionrecords.tron.TronTransactionRecord
import cash.p.terminal.modules.paycore.PayCoreAssetResolver
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.modules.transactions.positiveOrNull
import cash.p.terminal.modules.transactions.toUniversalStatus
import cash.p.terminal.modules.swapprogress.progressSummary
import cash.p.terminal.modules.swapprogress.supportContacts
import cash.p.terminal.network.changenow.domain.entity.toStatus
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.network.unstoppable.domain.repository.UnstoppableRepository
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.core.DispatcherProvider
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

class TransactionInfoService(
    initialTransactionRecord: TransactionRecord,
    val walletUid: String?,
    private val adapter: ITransactionsAdapter?,
    private val marketKit: MarketKitWrapper,
    private val currencyManager: CurrencyManager,
    private val updateSwapProviderTransactionsStatusUseCase: UpdateSwapProviderTransactionsStatusUseCase,
    private val swapProviderTransactionsStorage: SwapProviderTransactionsStorage,
    private val unstoppableRepository: UnstoppableRepository,
    private val dispatcherProvider: DispatcherProvider,
    private val userSwapTransactionId: String? = null,
    transactionStatusUrl: Pair<String, String>? = null,
    offlineStatus: ColoredValue? = null,
) {
    private val balanceHiddenManager: IBalanceHiddenManager by inject(IBalanceHiddenManager::class.java)
    private val pendingTransactionMatcher: PendingTransactionMatcher by inject(
        PendingTransactionMatcher::class.java
    )
    private val amlStatusManager: AmlStatusManager by inject(AmlStatusManager::class.java)
    private val poisonAddressManager: PoisonAddressManager by inject(PoisonAddressManager::class.java)
    private val offlineModeManager: OfflineModeManager = getKoinInstance()

    private val mutex = Mutex()
    private val deliveryMutex = Mutex()

    private val logger = Logger.withTag("TransactionInfoService")
    private var detailsScope: CoroutineScope? = null
    private var detailsJob: Job? = null

    // Captured once from the initial DB lookup so observers keep tracking the
    // same swap row while status fields are refreshed.
    private var userSwapDate: Long? = null

    @Volatile
    private var _transactionRecord = initialTransactionRecord
    val transactionRecord: TransactionRecord get() = _transactionRecord

    private val recordUid = MutableStateFlow(initialTransactionRecord.uid)

    // A Monero payment dropped from history (reorg) must keep its stored confirmations, not advance with the chain.
    @Volatile
    private var recordListed = true

    val transactionHash: String get() = transactionRecord.transactionHash
    val source: TransactionSource get() = transactionRecord.source

    private val rescanAdapter = adapter as? TransactionRescanAdapter
    private val isNetworkPaused: Boolean
        get() = offlineModeManager.isNetworkPaused(OfflineKey(source.account.id, source.blockchain.type))

    // Not a StateFlow: record equality is uid-only, so a re-emitted record with new fields would be dropped.
    private val _transactionInfoItemFlow = MutableSharedFlow<TransactionInfoItem>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val transactionInfoItemFlow: Flow<TransactionInfoItem> = _transactionInfoItemFlow

    private fun getCoinCode(coinUid: String): String? {
        return PayCoreAssetResolver.coinCode(coinUid)
            ?: marketKit.allCoins().find { it.uid == coinUid }?.code
    }

    var transactionInfoItem = TransactionInfoItem(
        record = transactionRecord,
        externalStatus = null,
        lastBlockInfo = adapter?.lastBlockInfo,
        explorerData = adapter?.getTransactionExplorerData(transactionRecord)?.map { it.toExplorerData() }
            ?: emptyList(),
        rates = mapOf(),
        hideAmount = balanceHiddenManager.isTransactionInfoHidden(transactionRecord.uid, walletUid),
        transactionStatusUrl = transactionStatusUrl,
        swapAmountOut = null,
        swapAmountOutReal = null,
        swapAmountIn = null,
        swapCoinCodeOut = null,
        swapCoinCodeIn = null,
        poisonStatus = PoisonStatus.BLOCKCHAIN,
        offlineStatus = offlineStatus,
        rescanState = rescanStateOf(transactionRecord),
    )
        private set(value) {
            field = value
            _transactionInfoItemFlow.tryEmit(value)
        }

    private fun TransactionExplorerData.toExplorerData() =
        TransactionInfoModule.ExplorerData(title, url)

    private val coinUidsForRates: List<String>
        get() {
            val coinUids = mutableListOf<String?>()

            val txCoinTypes = when (val tx = transactionRecord) {
                is StellarTransactionRecord -> listOf(
                    tx.mainValue?.coinUid,
                    (tx.type as? StellarTransactionRecord.Type.Swap)?.valueIn?.coinUid,
                    tx.fee?.coinUid,
                )
                is TonTransactionRecord -> buildList {
                    add(tx.mainValue?.coinUid)
                    add(tx.fee?.coinUid)

                    tx.actions.forEach { action ->
                        when (val actionType = action.type) {
                            is TonTransactionRecord.Action.Type.Burn -> {
                                add(actionType.value.coinUid)
                            }

                            is TonTransactionRecord.Action.Type.ContractCall -> {
                                add(actionType.value.coinUid)
                            }

                            is TonTransactionRecord.Action.Type.Mint -> {
                                add(actionType.value.coinUid)
                            }

                            is TonTransactionRecord.Action.Type.Receive -> {
                                add(actionType.value.coinUid)
                            }

                            is TonTransactionRecord.Action.Type.Send -> {
                                add(actionType.value.coinUid)
                            }

                            is TonTransactionRecord.Action.Type.Swap -> {
                                add(actionType.valueIn.coinUid)
                                add(actionType.valueOut.coinUid)
                            }

                            is TonTransactionRecord.Action.Type.LiquidityDeposit -> {
                                actionType.deposits.forEach { add(it.value.coinUid) }
                            }

                            is TonTransactionRecord.Action.Type.ContractDeploy,
                            is TonTransactionRecord.Action.Type.Unsupported -> Unit
                        }
                    }
                }

                is EvmTransactionRecord -> {
                    when (transactionRecord.transactionRecordType) {
                        TransactionRecordType.EVM_INCOMING -> {
                            listOf(tx.value!!.coinUid)
                        }

                        TransactionRecordType.EVM_APPROVE,
                        TransactionRecordType.EVM_OUTGOING -> {
                            listOf(tx.fee?.coinUid, tx.value!!.coinUid)
                        }

                        TransactionRecordType.EVM_UNKNOWN_SWAP,
                        TransactionRecordType.EVM_SWAP -> {
                            listOf(
                                tx.fee,
                                tx.valueIn,
                                tx.valueOut
                            ).map { it?.coinUid }
                        }

                        TransactionRecordType.EVM_CONTRACT_CALL,
                        TransactionRecordType.EVM_EXTERNAL_CONTRACT_CALL -> {
                            val tempCoinUidList = mutableListOf<String>()
                            tempCoinUidList.addAll(tx.incomingEvents!!.map { it.value.coinUid })
                            tempCoinUidList.addAll(tx.outgoingEvents!!.map { it.value.coinUid })
                            tempCoinUidList
                        }

                        else -> emptyList()
                    }
                }

                is BitcoinTransactionRecord -> {
                    when (transactionRecord.transactionRecordType) {
                        TransactionRecordType.BITCOIN_INCOMING -> {
                            listOf(tx.mainValue.coinUid)
                        }

                        TransactionRecordType.BITCOIN_OUTGOING -> {
                            listOf(
                                tx.fee,
                                tx.mainValue
                            ).map { it?.coinUid }
                        }

                        else -> emptyList()
                    }
                }

                is BeamTransactionRecord -> listOf(tx.mainValue.coinUid, tx.fee.coinUid)

                is MoneroTransactionRecord -> {
                    when (transactionRecord.transactionRecordType) {
                        TransactionRecordType.MONERO_INCOMING -> {
                            listOf(tx.mainValue.coinUid)
                        }

                        TransactionRecordType.MONERO_OUTGOING -> {
                            listOf(
                                tx.fee,
                                tx.mainValue
                            ).map { it.coinUid }
                        }

                        else -> emptyList()
                    }
                }

                is SolanaTransactionRecord -> {
                    when (transactionRecord.transactionRecordType) {
                        TransactionRecordType.SOLANA_INCOMING -> {
                            listOf(tx.mainValue?.coinUid)
                        }

                        TransactionRecordType.SOLANA_OUTGOING -> {
                            listOf(tx.fee?.coinUid, tx.mainValue?.coinUid)
                        }

                        TransactionRecordType.SOLANA_UNKNOWN -> {
                            val tempCoinUidList = mutableListOf<String>()
                            tx.incomingSolanaTransfers?.map { it.value.coinUid }
                                ?.let { tempCoinUidList.addAll(it) }
                            tx.outgoingSolanaTransfers?.map { it.value.coinUid }
                                ?.let { tempCoinUidList.addAll(it) }
                            tempCoinUidList
                        }

                        else -> emptyList()
                    }
                }

                is TronTransactionRecord -> {
                    when (transactionRecord.transactionRecordType) {
                        TransactionRecordType.TRON_APPROVE,
                        TransactionRecordType.TRON_OUTGOING ->
                            listOf(tx.value?.coinUid, tx.fee?.coinUid)

                        TransactionRecordType.TRON_INCOMING ->
                            listOf(tx.value?.coinUid)

                        TransactionRecordType.TRON_CONTRACT_CALL,
                        TransactionRecordType.TRON_EXTERNAL_CONTRACT_CALL -> {
                            val tempCoinUidList = mutableListOf<String>()
                            tempCoinUidList.addAll(tx.incomingEvents!!.map { it.value.coinUid })
                            tempCoinUidList.addAll(tx.outgoingEvents!!.map { it.value.coinUid })
                            tempCoinUidList
                        }

                        else -> emptyList()
                    }
                }

                is PendingTransactionRecord -> {
                    listOf(tx.mainValue.coinUid)
                }

                is ThorchainTransactionRecord -> listOf(tx.mainValue.coinUid, tx.fee?.coinUid)

                else -> emptyList()
            }

            (transactionRecord as? EvmTransactionRecord)?.let { transactionRecord ->
                if (!transactionRecord.foreignTransaction) {
                    coinUids.add(transactionRecord.fee?.coinUid)
                }
            }

            (transactionRecord as? TronTransactionRecord)?.let { transactionRecord ->
                if (!transactionRecord.foreignTransaction) {
                    coinUids.add(transactionRecord.fee?.coinUid)
                }
            }

            coinUids.addAll(txCoinTypes)

            // Add swap coin UIDs for ChangeNow and similar swap providers
            transactionInfoItem.swapCoinUidIn?.let { coinUids.add(it) }
            transactionInfoItem.swapCoinUidOut?.let { coinUids.add(it) }

            return coinUids.filterNotNull().filter { it.isNotBlank() }.distinct()
        }

    suspend fun updateRecord(newRecord: TransactionRecord) {
        handleRecordUpdate(newRecord)
    }

    suspend fun cancelBeam(transactionId: String): Boolean = withContext(dispatcherProvider.io) {
        checkNotNull(adapter as? BeamAdapter) { "BEAM adapter unavailable" }.cancelTransaction(transactionId)
    }

    private fun rescanStateOf(record: TransactionRecord): TransactionRescanState? = when {
        rescanAdapter == null -> null
        // A failed record without a block (replaced by a speed-up, never broadcast) will not be confirmed.
        !rescanAdapter.canRescan(record) -> TransactionRescanState.AwaitingConfirmation.takeUnless { record.failed }
        isNetworkPaused -> TransactionRescanState.Offline
        else -> TransactionRescanState.Available
    }

    suspend fun rescan(): TransactionRescanResult = withContext(dispatcherProvider.io) {
        val rescanned = rescannedRecordOrNull() ?: return@withContext TransactionRescanResult.Failed
        handleRecordUpdate(rescanned.record)
        if (rescanned.changed) TransactionRescanResult.Updated else TransactionRescanResult.Unchanged
    }

    private suspend fun rescannedRecordOrNull(): RescannedRecord? {
        if (rescanAdapter == null || isNetworkPaused) return null
        return try {
            rescanAdapter.rescanTransaction(transactionRecord)
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            logger.w { "Transaction rescan failed: ${e::class.simpleName}" }
            null
        }
    }

    suspend fun refreshDelivery() {
        deliveryMutex.withLock {
            val delivery = readDelivery() ?: return
            updateItem { it.copy(delivery = delivery) }
        }
    }

    suspend fun rebroadcast(): RebroadcastOutcome {
        val adapter = checkNotNull(deliveryAdapter()) { "Bitcoin adapter unavailable" }
        try {
            return withContext(dispatcherProvider.io) { adapter.rebroadcast(transactionHash) }
        } finally {
            refreshDelivery()
        }
    }

    // Only bitcoin-kit records report a delivery state, so the cast meets bitcoin adapters only.
    private fun deliveryAdapter(): BitcoinBaseAdapter? =
        (adapter as? BitcoinBaseAdapter)?.takeIf {
            (transactionRecord as? BitcoinTransactionRecord)?.hasDeliveryStatus == true
        }

    private suspend fun readDelivery(): TransactionDeliveryInfo? {
        val adapter = deliveryAdapter() ?: return null
        val hash = transactionHash
        return try {
            withContext(dispatcherProvider.io) { adapter.deliveryInfo(hash) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Failed to read transaction delivery state" }
            null
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun start() = withContext(dispatcherProvider.io) {
        detailsScope = this
        requestMissingDetails(transactionRecord)
        val poisonStatus = computePoisonStatus(transactionRecord)
        val delivery = readDelivery()
        updateItem { it.copy(poisonStatus = poisonStatus, delivery = delivery) }

        // Before the swap-provider request below, so a relay or deletion meanwhile still reaches the page.
        adapter?.let { launchRecordUpdates(it) }

        // Resolve once and capture the stable PK so the observer and periodic
        // refresh keep reading the same swap row.
        userSwapDate = userSwapTransactionId?.let { id ->
            swapProviderTransactionsStorage.getTransaction(id)?.let { swapTransaction ->
                applySwapTransaction(swapTransaction)
                swapTransaction.date
            }
        }

        handleLastBlockUpdate(getUserSwapTransactionStatus())
        _transactionInfoItemFlow.tryEmit(transactionInfoItem)

        userSwapDate?.let { date ->
            launch {
                swapProviderTransactionsStorage.observeByDate(date)
                    .distinctUntilChanged()
                    .collect { swapTransaction ->
                        if (swapTransaction != null) {
                            applySwapTransaction(swapTransaction)
                        }
                    }
            }
        }

        launchUnstoppableSwapProgress()
        launchFixedRateDelayUpdate()

        adapter?.let { adapter ->
            launch {
                adapter.lastBlockUpdatedFlowable.asFlow()
                    .collect {
                        val currentStatus = transactionInfoItem.externalStatus
                        val swapStatus = currentStatus as? TransactionStatus.Completed
                            ?: getUserSwapTransactionStatus()
                        handleLastBlockUpdate(swapStatus)
                    }
            }
        }

        launchHiddenUpdates()

        launch {
            offlineModeManager.effectiveFlow.collect {
                updateItem { it.copy(rescanState = rescanStateOf(it.record)) }
            }
        }

        launch {
            amlStatusManager.statusUpdates.collect { update ->
                if (update.uid == transactionRecord.uid) {
                    handleAmlStatusUpdate(update.status)
                }
            }
        }

        launchRatesUpdates()
        fetchAmlStatus()
    }

    // A replaced or richer record may name other coins or another time; a request for the old ones is cancelled.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun CoroutineScope.launchRatesUpdates() {
        launch {
            transactionInfoItemFlow
                .map { coinUidsForRates to transactionRecord.timestamp }
                .distinctUntilChanged()
                .collectLatest { fetchRates() }
        }
    }

    // Follows the record uid: a pending record is replaced by the matched real one.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun CoroutineScope.launchHiddenUpdates() {
        launch {
            recordUid.flatMapLatest { balanceHiddenManager.transactionInfoHiddenFlow(it, walletUid) }
                .collect {
                    mutex.withLock {
                        transactionInfoItem = transactionInfoItem.copy(hideAmount = it)
                    }
                }
        }
    }

    private fun CoroutineScope.launchRecordUpdates(adapter: ITransactionsAdapter) {
        launch {
            adapter.getTransactionRecordsFlow(null, FilterTransactionType.All, null)
                .collect { page ->
                    val transactionRecords = adapter.coveringAwaitingMonero(page)
                    val record = transactionRecords.find { it == transactionRecord }

                    if (record != null) {
                        handleRecordUpdate(record)
                    }

                    (_transactionRecord as? PendingTransactionRecord)
                        ?.let { findMatchingRealTransaction(pending = it, allRecords = transactionRecords) }
                        ?.let { updateRecord(it) }
                    updateRecordListed(transactionRecords.contains(transactionRecord))
                    refreshDelivery()
                }
        }

        launch {
            adapter.getTransactionsReloadSignalFlow().collect { refreshDelivery() }
        }

        (adapter as? TonTransactionsAdapter)?.let { launch { followFinishedTonEvent(it) } }
    }

    // The finished event has another uid and may be stored without a record batch, so it is read by the message hash.
    private suspend fun followFinishedTonEvent(adapter: TonTransactionsAdapter) {
        merge(adapter.getTransactionsReloadSignalFlow(), adapter.rescannedFlow, flowOf(Unit)).collect {
            val current = transactionRecord
            if (current !is PendingTransactionRecord && !current.isUnfinishedTonEvent) return@collect
            adapter.getTransactionsByMessageHash(listOf(current.transactionHash))
                .firstOrNull { !it.isUnfinishedTonEvent }
                ?.let { updateRecord(it) }
        }
    }

    private fun CoroutineScope.launchUnstoppableSwapProgress() {
        val item = transactionInfoItem
        val uuid = item.swapTransactionId?.takeIf { item.swapProvider == SwapProvider.UNSTOPPABLE } ?: return
        launch {
            unstoppableRepository.observeTrack(uuid).collect { track ->
                updateItem { it.copy(swapProgress = track?.progressSummary()) }
            }
        }
        launch {
            val contacts = unstoppableRepository.supportContacts(item.swapSubProviderId)
            updateItem { it.copy(swapSupportContacts = contacts) }
        }
    }

    private fun CoroutineScope.launchFixedRateDelayUpdate() {
        val delayedFrom = transactionInfoItem.fixedRateDelayedFrom ?: return
        launch {
            // The page compares wall-clock time; the spare second covers its drift from the delay's clock.
            delay(delayedFrom - Clock.System.now() + 1.seconds)
            updateItem { it }
        }
    }

    private suspend fun updateItem(transform: (TransactionInfoItem) -> TransactionInfoItem) {
        mutex.withLock { transactionInfoItem = transform(transactionInfoItem) }
    }

    private fun findMatchingRealTransaction(
        pending: PendingTransactionRecord,
        allRecords: List<TransactionRecord>
    ): TransactionRecord? {
        // A known Monero hash is decisive: the fuzzy match could take another payment of the same amount.
        if (pending.blockchainType == BlockchainType.Monero && pending.transactionHash.isNotEmpty()) {
            return allRecords.firstOrNull { it.transactionHash.equals(pending.transactionHash, ignoreCase = true) }
        }
        return allRecords.firstOrNull { real ->
            // The finished event has another uid: a card switched to this one would never see it.
            !real.isUnfinishedTonEvent && pendingTransactionMatcher.isMatchingRealRecord(pending, real)
        }
    }

    private suspend fun getUserSwapTransactionStatus(): TransactionStatus? =
        userSwapDate?.let { date ->
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(date)
                .toUniversalStatus()
        }

    suspend fun fetchRates() = withContext(dispatcherProvider.io) {
        val originalUids = coinUidsForRates
        val timestamp = transactionRecord.timestamp

        val rates = originalUids.mapNotNull { uid ->
            try {
                marketKit
                    .coinHistoricalPriceSingle(
                        uid,
                        currencyManager.baseCurrency.code,
                        timestamp
                    ).takeIf { it != BigDecimal.ZERO }?.let {
                        Pair(uid, CurrencyValue(currencyManager.baseCurrency, it))
                    }
            } catch (error: Exception) {
                null
            }
        }.toMap()

        handleRates(rates)
    }

    private suspend fun applySwapTransaction(swapTransaction: SwapProviderTransaction) {
        val swapStatus = swapTransaction.status.toStatus()
        mutex.withLock {
            transactionInfoItem = transactionInfoItem.copy(
                swapAmountOut = swapTransaction.amountOut,
                swapAmountOutReal = swapTransaction.amountOutReal.positiveOrNull(),
                swapAmountIn = swapTransaction.amountIn,
                swapCoinCodeOut = getCoinCode(swapTransaction.coinUidOut),
                swapCoinCodeIn = getCoinCode(swapTransaction.coinUidIn),
                swapCoinUidOut = swapTransaction.coinUidOut,
                swapCoinUidIn = swapTransaction.coinUidIn,
                swapBlockchainTypeOut = BlockchainType.fromUid(swapTransaction.blockchainTypeOut),
                swapProvider = swapTransaction.provider,
                swapSubProviderId = swapTransaction.subProviderId,
                swapTransactionId = swapTransaction.transactionId,
                swapExternalId = swapTransaction.providerExternalId,
                fixedRate = swapTransaction.fixedRate,
                swapTransactionStatus = swapStatus,
                swapDuration = swapTransaction.swapDuration(),
                swapDate = swapTransaction.date,
                externalStatus = swapStatus.toUniversalStatus(),
            )
        }
    }

    private suspend fun updateRecordListed(listed: Boolean) {
        if (listed == recordListed) return
        recordListed = listed
        updateItem { it.copy(lastBlockInfo = currentLastBlockInfo()) }
    }

    // The refreshed page holds only the newest records; a busy wallet can push an awaiting one past it.
    private suspend fun ITransactionsAdapter.coveringAwaitingMonero(
        page: List<TransactionRecord>,
    ): List<TransactionRecord> {
        val record = transactionRecord
        val covered = if (record is PendingTransactionRecord && record.blockchainType == BlockchainType.Monero) {
            page.any { it.transactionHash.equals(record.transactionHash, ignoreCase = true) }
        } else {
            !record.isAwaitingMonero() || record in page
        }
        if (covered) return page
        return getTransactions(null, null, Int.MAX_VALUE, FilterTransactionType.All, null)
    }

    // Only an awaiting record can drop out of history; the chain height is not withheld for the rest.
    private fun currentLastBlockInfo(): LastBlockInfo? =
        adapter?.lastBlockInfo?.takeUnless { !recordListed && transactionRecord.isAwaitingMonero() }

    private fun TransactionRecord.isAwaitingMonero() =
        this is MoneroTransactionRecord && confirmations < confirmationsThreshold

    private suspend fun handleLastBlockUpdate(externalStatus: TransactionStatus?) {
        mutex.withLock {
            transactionInfoItem = transactionInfoItem.copy(
                lastBlockInfo = currentLastBlockInfo(),
                externalStatus = externalStatus
            )
        }
    }

    private suspend fun handleRecordUpdate(transactionRecord: TransactionRecord) {
        val poisonStatus = computePoisonStatus(transactionRecord)
        mutex.withLock {
            _transactionRecord = transactionRecord
            recordUid.value = transactionRecord.uid
            transactionInfoItem = transactionInfoItem.copy(
                record = transactionRecord,
                recordRevision = transactionInfoItem.recordRevision + 1,
                hideAmount = balanceHiddenManager.isTransactionInfoHidden(transactionRecord.uid, walletUid),
                poisonStatus = poisonStatus,
                rescanState = rescanStateOf(transactionRecord),
                // An offline-signed status describes the pending record, not the Monero one that replaced it.
                offlineStatus = transactionInfoItem.offlineStatus
                    .takeUnless { transactionRecord is MoneroTransactionRecord },
            )
        }
        requestMissingDetails(transactionRecord)
    }

    private fun requestMissingDetails(record: TransactionRecord) {
        val adapter = adapter ?: return
        if (detailsJob?.isActive == true) return
        detailsJob = detailsScope?.launch {
            try {
                adapter.fetchMissingDetails(record)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(e) { "Failed to fetch missing transaction details" }
            }
        }
    }

    val detailsServer: String get() = (adapter as? ZcashAdapter)?.detailsServer.orEmpty()

    /** Asks in public for what a private lookup left out; the record comes back through the usual updates. */
    suspend fun fetchDetailsPublicly(server: String) = withContext(dispatcherProvider.io) {
        val adapter = checkNotNull(adapter as? ZcashAdapter) { "Zcash adapter unavailable" }
        adapter.fetchDetailsPublicly(transactionHash, server)
    }

    private suspend fun handleRates(rates: Map<String, CurrencyValue>) {
        mutex.withLock {
            // A rescan and the opening of the screen ask for rates on their own and may finish in any order.
            transactionInfoItem = transactionInfoItem.copy(rates = transactionInfoItem.rates + rates)
        }
    }

    fun getRawTransaction(): String? {
        return adapter?.getRawTransaction(transactionRecord.transactionHash)
    }

    private fun fetchAmlStatus() {
        amlStatusManager.fetchStatusIfNeeded(transactionRecord.uid, transactionRecord)
        // Apply cached status immediately if available
        amlStatusManager.getStatus(transactionRecord.uid)?.let { status ->
            transactionInfoItem = transactionInfoItem.copy(amlStatus = status)
        }
    }

    private suspend fun handleAmlStatusUpdate(status: cash.p.terminal.modules.transactions.AmlStatus?) {
        mutex.withLock {
            transactionInfoItem = transactionInfoItem.copy(amlStatus = status)
        }
    }

    suspend fun computePoisonStatus(record: TransactionRecord): PoisonStatus {
        return poisonAddressManager.getPoisonStatus(record)
    }

}
