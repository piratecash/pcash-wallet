package cash.p.terminal.modules.send.offline

import androidx.lifecycle.viewModelScope
import cash.p.beam.BeamNetwork
import cash.p.beam.BeamRelayOutcome
import cash.p.terminal.core.BroadcastRawTransactionResult
import cash.p.terminal.core.BroadcastRawTransactionStatus
import cash.p.terminal.core.EvmError
import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.OfflineBroadcastMetadata
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.UnsupportedException
import cash.p.terminal.core.adapters.BeamAdapter
import cash.p.terminal.core.convertedError
import cash.p.terminal.core.hexToByteArray
import cash.p.terminal.core.isZcashAlreadyCommittedToBestChainError
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder.DecodeResult
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.RawTransactionHex
import cash.p.terminal.core.managers.broadcasting
import cash.p.terminal.core.nativeTokenQueries
import cash.p.terminal.core.order
import cash.p.terminal.core.supported
import cash.p.terminal.core.supports
import cash.p.terminal.core.toResString
import cash.p.terminal.entities.DecodedOfflineTransaction
import cash.p.terminal.entities.OfflineSolanaRetryMetadata
import cash.p.terminal.entities.OfflineStellarRetryMetadata
import cash.p.terminal.entities.OfflineTonRetryMetadata
import cash.p.terminal.entities.OfflineTronRetryMetadata
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.modules.send.zcash.zcashPendingDraft
import cash.p.terminal.resources.EthereumTransaction_Error_CannotEstimate
import cash.p.terminal.resources.EthereumTransaction_Error_ExecutionReverted
import cash.p.terminal.resources.EthereumTransaction_Error_InsufficientBalanceWithFee
import cash.p.terminal.resources.EthereumTransaction_Error_InsufficientLiquidity
import cash.p.terminal.resources.EthereumTransaction_Error_LowerThanBaseGasLimit
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.offline_broadcast_error_already_sent
import cash.p.terminal.resources.offline_broadcast_error_low_fee
import cash.p.terminal.resources.offline_broadcast_error_nonce_used
import cash.p.terminal.resources.offline_broadcast_error_rejected
import cash.p.terminal.resources.offline_broadcast_error_send_failed
import cash.p.terminal.resources.offline_broadcast_error_timeout
import cash.p.terminal.resources.offline_broadcast_unsupported_blockchain
import cash.p.terminal.resources.source_blocked_by_provider_error
import cash.p.terminal.strings.helpers.TranslatableString
import io.horizontalsystems.core.Translator
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.useCases.WalletUseCase
import cash.p.zcash.ZcashSdk
import cash.p.zcash.transactionId
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InterruptedIOException
import java.math.BigDecimal
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import cash.p.terminal.resources.offline_broadcast_enable_network_failed
import cash.p.terminal.resources.offline_broadcast_error_outcome_unknown
import cash.p.terminal.resources.offline_broadcast_error_seqno_consumed
import cash.p.terminal.resources.offline_broadcast_invalid_input
import cash.p.terminal.resources.offline_broadcast_no_wallet
import cash.p.terminal.resources.offline_broadcast_watch_only_unavailable
import cash.p.terminal.resources.offline_mode_operation_blocked
import cash.p.terminal.resources.zcash_error_raw_tx_too_large
import org.jetbrains.compose.resources.StringResource

class OfflineBroadcastViewModel(
    private val payloadEncoder: OfflineTransactionPayloadEncoder,
    private val offlineSignedTransactionRepository: OfflineSignedTransactionRepository,
    private val accountManager: IAccountManager,
    private val adapterManager: IAdapterManager,
    private val walletUseCase: WalletUseCase,
    private val marketKit: MarketKitWrapper,
    private val offlineBroadcastTokenResolver: OfflineBroadcastTokenResolver,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val dispatcherProvider: DispatcherProvider,
    private val beamRelay: BeamOfflineTransactionRelay,
) : ViewModelUiState<OfflineBroadcastUiState>() {

    private var step = OfflineBroadcastStep.Loading
    private var rawHex = ""
    private var networkSelectable = false
    private var selectableBlockchains: List<Blockchain> = emptyList()
    private var selectedBlockchain: Blockchain? = null
    private var targetWallet: Wallet? = null
    private var confirmAction: OfflineBroadcastConfirmAction = OfflineBroadcastConfirmAction.Send
    private var tokenToEnable: Token? = null
    private var pendingImport: PendingImport? = null
    private var importJob: Job? = null
    private var broadcasting = false
    private var result: OfflineBroadcastResult? = null
    private var dismissError: String? = null
    private var errorMessage: String? = null
    private var prefilled = false
    private var offlineRecordKey: OfflineRecordKey? = null
    private var broadcastMetadata: OfflineBroadcastMetadata? = null
    private var registration: OfflineRegistration? = null
    private var beamPrepared: BeamOfflineTransactionRelay.Prepared? = null
    private var beamPreparationJob: Job? = null
    private var zcashValidationJob: Job? = null
    private var selectionGeneration = 0L
    private var zcashValidationGeneration = 0L

    override fun createState() = OfflineBroadcastUiState(
        step = step,
        confirm = confirmState(),
        selectableBlockchains = selectableBlockchains,
        selectedBlockchain = selectedBlockchain,
        broadcasting = broadcasting,
        result = result,
        dismissError = dismissError,
        errorMessage = errorMessage,
    )

    private fun confirmState(): OfflineBroadcastConfirm? =
        rawHex.takeIf { it.isNotEmpty() }?.let {
            OfflineBroadcastConfirm(
                rawHex = it,
                selectable = networkSelectable,
                blockchainName = selectedBlockchain?.name,
                action = confirmAction,
                validated = selectedBlockchain?.type != BlockchainType.Beam || beamPrepared != null,
            )
        }

    // Envelopes fix the network; plain RAW HEX requires an explicit network selection.
    fun prefillAndAdvance(value: String) {
        if (prefilled) return
        prefilled = true

        val text = value.trim()
        if (text.isEmpty()) {
            dismissWithError(Res.string.offline_broadcast_invalid_input)
            return
        }
        when (val decoded = payloadEncoder.decodeResult(text)) {
            DecodeResult.NotEnvelope -> prepareFromRawHex(text)
            DecodeResult.Invalid -> dismissWithError(Res.string.offline_broadcast_invalid_input)
            is DecodeResult.Decoded -> prepareFromDecoded(decoded.transaction, text)
        }
    }

    fun onPickNetwork() {
        if (!canSelectNetwork()) return
        step = OfflineBroadcastStep.SelectBlockchain
        emitState()
    }

    fun onSelectBlockchain(blockchain: Blockchain) {
        if (!canSelectNetwork() || blockchain !in selectableBlockchains) return
        zcashValidationGeneration++
        zcashValidationJob?.cancel()
        result = null
        if (blockchain.type == BlockchainType.Zcash) {
            prepareZcashRawHex(blockchain)
            return
        }
        applySelectedBlockchain(blockchain)
    }

    private fun prepareZcashRawHex(blockchain: Blockchain) {
        val generation = selectionGeneration
        val zcashGeneration = ++zcashValidationGeneration
        val candidateHex = rawHex
        zcashValidationJob = viewModelScope.launch {
            val rejection = zcashRawHexRejection(candidateHex, dispatcherProvider)
            currentCoroutineContext().ensureActive()
            if (generation != selectionGeneration || zcashGeneration != zcashValidationGeneration) return@launch
            if (rejection != null) {
                dismissWithError(rejection)
                return@launch
            }
            applySelectedBlockchain(blockchain)
        }
    }

    private fun applySelectedBlockchain(blockchain: Blockchain) {
        selectionGeneration++
        beamPreparationJob?.cancel()
        beamPrepared = null
        if (blockchain.type == BlockchainType.Beam) {
            prepareBeam(blockchain, null)
            return
        }
        val wallet = walletUseCase.getWalletForBlockchain(blockchain.type)
        selectedBlockchain = blockchain
        targetWallet = wallet
        tokenToEnable = null
        confirmAction = selectedBlockchainAction(blockchain, wallet)
        step = OfflineBroadcastStep.Confirm
        emitState()
    }

    private fun canSelectNetwork() = networkSelectable && !broadcasting &&
        confirmAction !is OfflineBroadcastConfirmAction.PreparingNetwork

    // Single entry point for the confirm screen's primary button. The button's meaning follows the
    // current action, so the ViewModel — not the UI — decides whether to enable or broadcast.
    fun onPrimaryAction() {
        if (step != OfflineBroadcastStep.Confirm || broadcasting) return
        when (confirmAction) {
            is OfflineBroadcastConfirmAction.EnableNetwork -> onEnableNetwork()
            is OfflineBroadcastConfirmAction.PreparingNetwork -> Unit
            OfflineBroadcastConfirmAction.Send -> onBroadcast()
        }
    }

    // Enables the network whose wallet is missing, waits until the wallet and its broadcast adapter
    // are ready, then arms the explicit Send action. It never auto-broadcasts.
    private fun onEnableNetwork() {
        if (confirmAction is OfflineBroadcastConfirmAction.PreparingNetwork) return
        val blockchain = selectedBlockchain ?: return
        val token = tokenToEnable ?: return

        val generation = selectionGeneration
        confirmAction = OfflineBroadcastConfirmAction.PreparingNetwork(blockchain.name)
        emitState()

        viewModelScope.launch {
            val wallet = enableWalletAndAwaitAdapter(token, blockchain.type)
            if (generation != selectionGeneration || selectedBlockchain != blockchain) return@launch
            if (wallet == null) {
                confirmAction = OfflineBroadcastConfirmAction.EnableNetwork(blockchain.name)
                errorMessage = Translator.getString(
                    Res.string.offline_broadcast_enable_network_failed,
                    blockchain.name,
                )
                emitState()
                return@launch
            }
            targetWallet = wallet
            savePendingImport(wallet)
            confirmAction = OfflineBroadcastConfirmAction.Send
            emitState()
        }
    }

    private suspend fun enableWalletAndAwaitAdapter(token: Token, type: BlockchainType): Wallet? {
        val account = accountManager.activeAccount ?: return null
        try {
            walletUseCase.createWallets(setOf(token))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Creation can fail or only partially succeed (e.g. a hardware enable that derives some
            // keys), so fall through: the wallet/adapter lookup below is authoritative and decides
            // whether the network became usable.
        }

        // Hardware enables persist the wallet asynchronously, so a freshly derived wallet may surface a
        // moment later; bound the wait so it cannot strand the UI in "Preparing". Other account types
        // persist synchronously, so the lookup is already authoritative and an absent wallet means the
        // enable failed — fail fast instead of waiting on a wallet that will never appear.
        if (account.isHardwareWalletAccount && walletUseCase.getWalletForBlockchain(type) == null) {
            withTimeoutOrNull(WALLET_WAIT_TIMEOUT_MS) {
                walletUseCase.awaitWallets(setOf(token))
            }
        }
        val wallet = walletUseCase.getWalletForBlockchain(type) ?: return null
        return wallet.takeIf { awaitOfflineTransactionAdapter(it) != null }
    }

    // awaitAdapterForWallet's type parameter is erased, so requesting it as OfflineTransactionAdapter
    // cannot actually verify the adapter type and would let a non-broadcast adapter through, crashing
    // at the call site. Await the wallet's adapter as its real base type, then perform a genuine
    // checked cast: a non-broadcast adapter yields null instead of crashing.
    private suspend fun awaitOfflineTransactionAdapter(wallet: Wallet): OfflineTransactionAdapter<*>? =
        adapterManager.awaitAdapterForWallet<IAdapter>(
            wallet,
            ADAPTER_WAIT_TIMEOUT_MS,
        ) as? OfflineTransactionAdapter<*>

    private fun onBroadcast() {
        // A second tap while the first broadcast is still running could re-attempt the send and roll a
        // freshly broadcasted record back to pending, so ignore re-entrant taps.
        if (broadcasting) return
        if (selectedBlockchain?.type == BlockchainType.Beam) {
            onBeamBroadcast()
            return
        }
        if (rejectWatchOnlyIfUnsupported(selectedBlockchain)) return
        val wallet = targetWallet
        if (wallet == null) {
            selectedBlockchain?.let { showUnsupportedBlockchainError(it.name) }
                ?: dismissWithError(Res.string.offline_broadcast_no_wallet)
            return
        }
        broadcasting = true
        emitState()
        viewModelScope.launch {
            // Wait for the imported record to be persisted so the broadcast status UPDATEs target an
            // existing row.
            importJob?.join()
            // The wallet may be active while its adapter is still starting, so wait instead of
            // treating a not-yet-created adapter as an unsupported blockchain.
            val adapter = awaitOfflineTransactionAdapter(wallet)
            if (adapter == null) {
                broadcasting = false
                showUnsupportedBlockchainError(wallet.token.blockchain.name)
                return@launch
            }
            result = broadcast(wallet, adapter)
            broadcasting = false
            step = OfflineBroadcastStep.Result
            emitState()
        }
    }

    /**
     * A Zcash spend stays invisible until the block carrying it is scanned, so the pending row is
     * the only record of it in the meantime. It is registered with the hash the payload claims and
     * reconciled to the txid the network assigned once the bytes are out.
     */
    private suspend fun broadcastRaw(
        wallet: Wallet,
        adapter: OfflineTransactionAdapter<*>,
    ): BroadcastRawTransactionResult {
        val draft = zcashDraft(wallet)
            ?: return adapter.broadcastRawTransaction(rawHex, broadcastMetadata)

        var outcome: BroadcastRawTransactionResult? = null
        pendingRegistrar.broadcasting(draft) {
            adapter.broadcastRawTransaction(rawHex, broadcastMetadata)
                .also { outcome = it }
                .txHash
        }
        return checkNotNull(outcome)
    }

    private fun zcashDraft(wallet: Wallet): PendingTransactionDraft? {
        if (wallet.token.blockchainType != BlockchainType.Zcash) return null
        val snapshot = registration ?: return null
        return adapterManager.zcashPendingDraft(
            wallet = wallet,
            amount = snapshot.amount,
            fee = snapshot.fee,
            toAddress = snapshot.toAddress,
            txHash = snapshot.txHash,
        )
    }

    private suspend fun broadcast(wallet: Wallet, adapter: OfflineTransactionAdapter<*>): OfflineBroadcastResult {
        val networkName = wallet.token.blockchain.name

        val broadcastResult = try {
            withContext(dispatcherProvider.io) {
                broadcastRaw(wallet, adapter)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.e(throwable = e, tag = "OfflineBroadcast") { "Broadcast failed network=$networkName" }
            recordBroadcastAttempt()
            val message = e.offlineBroadcastErrorMessage(wallet.token.coin.code)
            offlineRecordKey?.let {
                offlineSignedTransactionRepository.markBroadcastFailed(it.accountId, it.txHash, message)
            }
            return OfflineBroadcastResult.Error(networkName, rawHex, message)
        }

        // The network already has this transaction; we did not send it. Report it as such and do
        // NOT mutate the local record: it may be an imported (someone else's) transaction, and the
        // record's terminal status is owned by the Signed-offline reconciliation, not by this call.
        if (broadcastResult.status == BroadcastRawTransactionStatus.AlreadyKnown) {
            return OfflineBroadcastResult.Error(
                networkName = networkName,
                rawHex = rawHex,
                message = Translator.getString(Res.string.offline_broadcast_error_already_sent),
            )
        }

        // The account seqno moved past this transaction's, but its hash was not found on-chain —
        // it may still be the one that consumed the seqno (hash not indexed yet). Report the
        // ambiguity and, like AlreadyKnown, leave the record to the Signed-offline reconciliation.
        if (broadcastResult.status == BroadcastRawTransactionStatus.SeqnoConsumed) {
            return OfflineBroadcastResult.Error(
                networkName = networkName,
                rawHex = rawHex,
                message = Translator.getString(Res.string.offline_broadcast_error_seqno_consumed),
            )
        }

        recordBroadcastAttempt()

        val queued = broadcastResult.status == BroadcastRawTransactionStatus.Queued
        val outcomeUnknown = broadcastResult.status == BroadcastRawTransactionStatus.OutcomeUnknown
        persistSendOutcome(wallet, broadcastResult.txHash, staysPending = queued || outcomeUnknown)
        if (outcomeUnknown) {
            return OfflineBroadcastResult.Error(
                networkName = networkName,
                rawHex = rawHex,
                message = Translator.getString(Res.string.offline_broadcast_error_outcome_unknown),
            )
        }
        return OfflineBroadcastResult.Success(
            networkName = networkName,
            txHash = broadcastResult.txHash,
            queued = queued,
            explorerUrl = transactionUrl(wallet, broadcastResult.txHash),
        )
    }

    // Only an actually submitted transaction is "broadcasted". A queued result means the P2P
    // send did not go through and the kit only accepted it for later retry, and an unknown
    // outcome means the node may have received nothing, so the record stays Pending ("awaiting
    // send") instead of falsely reporting "Sent". Once the transaction reaches the network it
    // surfaces in wallet history and the reconciliation in OfflineSignedTransactionsViewModel
    // promotes it to Broadcasted.
    private suspend fun persistSendOutcome(wallet: Wallet, txHash: String, staysPending: Boolean) {
        val recordKey = offlineRecordKey
        if (recordKey == null) {
            persistRawBroadcast(wallet, txHash, staysPending)
        } else if (!staysPending) {
            // The adapter derives the real txid from the raw bytes, so reconcile the record to
            // it and drop the imported payload's claimed hash.
            offlineSignedTransactionRepository.markBroadcasted(
                recordKey.accountId,
                recordKey.txHash,
                txHash.ifBlank { recordKey.txHash },
            )
        }
        if (!staysPending) {
            val confirmedTxHash = txHash.ifBlank { recordKey?.txHash.orEmpty() }
            if (confirmedTxHash.isNotBlank()) {
                offlineSignedTransactionRepository.markBroadcastedByRawHex(rawHex, confirmedTxHash)
            }
        }
    }

    // Records a broadcast attempt on the local record when one exists. Called only for real send
    // outcomes (Submitted/Queued/OutcomeUnknown and failures) and never for AlreadyKnown, so an
    // already-in-network transaction leaves the local record untouched.
    private suspend fun recordBroadcastAttempt() {
        offlineRecordKey?.let {
            offlineSignedTransactionRepository.markBroadcastAttempt(it.accountId, it.txHash)
        }
    }

    private suspend fun persistRawBroadcast(wallet: Wallet, txHash: String, staysPending: Boolean) {
        if (txHash.isBlank()) return
        val recordKey = OfflineRecordKey(wallet.account.id, txHash)
        offlineRecordKey = recordKey
        offlineSignedTransactionRepository.saveRawImported(
            wallet = wallet,
            rawHex = rawHex,
            txHash = txHash,
        )
        offlineSignedTransactionRepository.markBroadcastAttempt(recordKey.accountId, recordKey.txHash)
        if (!staysPending) {
            offlineSignedTransactionRepository.markBroadcasted(
                recordKey.accountId,
                recordKey.txHash,
                recordKey.txHash,
            )
        }
    }

    fun onRetry() {
        if (broadcasting || result !is OfflineBroadcastResult.Error) return
        result = null
        step = OfflineBroadcastStep.Confirm
        onBroadcast()
    }

    fun onDismissErrorShown() {
        dismissError = null
        emitState()
    }

    fun onErrorMessageShown() {
        errorMessage = null
        emitState()
    }

    // Returns true when back was consumed by stepping from the network picker back to confirm.
    // Confirm and Result have nothing before them, so the host pops the screen.
    fun onBack(): Boolean =
        if (step == OfflineBroadcastStep.SelectBlockchain) {
            zcashValidationJob?.cancel()
            zcashValidationGeneration++
            step = OfflineBroadcastStep.Confirm
            emitState()
            true
        } else {
            false
        }

    private fun prepareFromDecoded(decoded: DecodedOfflineTransaction, payload: String) {
        val blockchain = marketKit.blockchain(decoded.blockchainUid)
        if (decoded.blockchainUid == BlockchainType.Beam.uid) {
            if (blockchain?.type != BlockchainType.Beam) {
                dismissWithError(Res.string.offline_broadcast_invalid_input)
            } else {
                rawHex = decoded.rawHex
                prepareBeam(blockchain, PendingImport(decoded, payload))
            }
            return
        }
        val account = accountManager.activeAccount
        // Gate on broadcast capability before arming Send: a crafted payload may target a blockchain
        // whose active wallet cannot relay (e.g. an EVM chain), and proceeding would later cast a
        // non-broadcast adapter and crash. The resolver returning a token proves the chain can relay.
        if (blockchain == null || account == null) {
            dismissWithError(Res.string.offline_broadcast_no_wallet)
            return
        }
        if (rejectWatchOnlyIfUnsupported(blockchain)) return
        when {
            !canRelay(blockchain.type, account) -> dismissWithError(Res.string.offline_broadcast_no_wallet)
            blockchain.type == BlockchainType.Zcash -> prepareZcashDecoded(blockchain, decoded, payload)
            else -> finishDecodedPreparation(viewModelScope, blockchain, decoded, payload)
        }
    }

    private fun prepareZcashDecoded(
        blockchain: Blockchain,
        decoded: DecodedOfflineTransaction,
        payload: String,
    ) {
        zcashValidationJob?.cancel()
        val generation = ++selectionGeneration
        val zcashGeneration = ++zcashValidationGeneration
        zcashValidationJob = viewModelScope.launch {
            val rejection = zcashRawHexRejection(decoded.rawHex, dispatcherProvider)
            currentCoroutineContext().ensureActive()
            if (generation != selectionGeneration || zcashGeneration != zcashValidationGeneration) return@launch
            if (rejection != null) {
                dismissWithError(rejection)
                return@launch
            }
            finishDecodedPreparation(this, blockchain, decoded, payload)
        }
    }

    private fun finishDecodedPreparation(
        scope: CoroutineScope,
        blockchain: Blockchain,
        decoded: DecodedOfflineTransaction,
        payload: String,
    ) {
        applyDecodedMetadata(blockchain, decoded)
        val wallet = walletUseCase.getWalletForBlockchain(blockchain.type)
        if (wallet != null) {
            armReadyToSend(wallet, decoded, payload)
            importJob = scope.launch { savePendingImport(wallet) }
        } else {
            prepareEnableNetwork(blockchain, decoded, payload)
        }
    }

    private fun applyDecodedMetadata(blockchain: Blockchain, decoded: DecodedOfflineTransaction) {
        rawHex = decoded.rawHex
        broadcastMetadata = decoded.broadcastMetadata()
        registration = decoded.registration()
        networkSelectable = false
        selectedBlockchain = blockchain
    }

    private fun armReadyToSend(wallet: Wallet, decoded: DecodedOfflineTransaction, payload: String) {
        targetWallet = wallet
        confirmAction = OfflineBroadcastConfirmAction.Send
        // Persist the imported record through the same path as the enable flow, and keep the job so
        // broadcasting waits for the insert: arming Send while the insert is still in flight would
        // let the best-effort status UPDATEs miss the not-yet-saved row.
        pendingImport = PendingImport(decoded, payload)
        offlineRecordKey = null
        step = OfflineBroadcastStep.Confirm
        emitState()
    }

    private fun prepareEnableNetwork(blockchain: Blockchain, decoded: DecodedOfflineTransaction, payload: String) {
        val account = accountManager.activeAccount
        val token = account?.let {
            offlineBroadcastTokenResolver.resolveTokenToEnable(blockchain.type, it)
        }
        if (token == null) {
            // No active account, unsupported blockchain, or account type that cannot build a
            // broadcasting adapter: do not offer the enable action.
            dismissWithError(Res.string.offline_broadcast_no_wallet)
            return
        }
        tokenToEnable = token
        // The repository requires wallet metadata, so keep the scanned record in memory and persist
        // it only once the wallet exists.
        pendingImport = PendingImport(decoded, payload)
        offlineRecordKey = null
        confirmAction = OfflineBroadcastConfirmAction.EnableNetwork(blockchain.name)
        step = OfflineBroadcastStep.Confirm
        emitState()
    }

    private suspend fun savePendingImport(wallet: Wallet) {
        val pending = pendingImport ?: return
        offlineRecordKey = OfflineRecordKey(wallet.account.id, pending.decoded.txHash)
        offlineSignedTransactionRepository.saveImported(wallet, pending.decoded, pending.payload)
        pendingImport = null
    }

    private fun prepareFromRawHex(text: String) {
        val normalized = text.lowercase()
        if (!OfflineTransactionPayloadEncoder.isRawTransactionHex(normalized)) {
            dismissWithError(Res.string.offline_broadcast_invalid_input)
            return
        }
        selectableBlockchains = supportedBlockchains()
        if (selectableBlockchains.isEmpty()) {
            dismissWithError(Res.string.offline_broadcast_no_wallet)
            return
        }
        rawHex = normalized
        broadcastMetadata = null
        registration = null
        networkSelectable = true
        offlineRecordKey = null
        step = OfflineBroadcastStep.Confirm
        emitState()
    }

    private fun transactionUrl(wallet: Wallet, txHash: String): String? =
        (adapterManager.getAdapterForWalletOld(wallet) as? ITransactionsAdapter)
            ?.getTransactionUrl(txHash)
            ?.takeIf { it.isNotBlank() }

    private fun supportedBlockchains(): List<Blockchain> {
        val beam = marketKit.blockchain(BlockchainType.Beam.uid)?.takeIf { it.type == BlockchainType.Beam }
        val accountType = accountManager.activeAccount?.type ?: return listOfNotNull(beam)
        val tokenQueries = BlockchainType.supported
            .filter { it.supports(accountType) }
            .flatMap { it.nativeTokenQueries }

        val compatible = marketKit.tokens(tokenQueries)
            .filter { it.supports(accountType) && it.blockchainType.supports(accountType) }
            .map { it.blockchain }
        return (compatible + listOfNotNull(beam)).distinctBy { it.uid }
            .sortedBy { it.type.order }
    }

    private fun selectedBlockchainAction(blockchain: Blockchain, wallet: Wallet?): OfflineBroadcastConfirmAction {
        if (wallet != null) return OfflineBroadcastConfirmAction.Send
        val account = accountManager.activeAccount ?: return OfflineBroadcastConfirmAction.Send
        val token = offlineBroadcastTokenResolver.resolveTokenToEnable(blockchain.type, account)
            ?: return OfflineBroadcastConfirmAction.Send
        tokenToEnable = token
        return OfflineBroadcastConfirmAction.EnableNetwork(blockchain.name)
    }

    private fun rejectWatchOnlyIfUnsupported(blockchain: Blockchain?): Boolean {
        val account = accountManager.activeAccount ?: return false
        val type = blockchain?.type ?: return false
        if (!account.isWatchAccount || canRelay(type, account)) return false

        dismissWithError(Res.string.offline_broadcast_watch_only_unavailable)
        return true
    }

    private fun canRelay(type: BlockchainType, account: Account): Boolean =
        offlineBroadcastTokenResolver.resolveTokenToEnable(type, account) != null

    private fun showUnsupportedBlockchainError(blockchainName: String) {
        val message = Translator.getString(Res.string.offline_broadcast_unsupported_blockchain)
        offlineRecordKey?.let {
            viewModelScope.launch {
                offlineSignedTransactionRepository.markBroadcastFailed(it.accountId, it.txHash, message)
            }
        }
        result = OfflineBroadcastResult.Error(
            networkName = blockchainName,
            rawHex = rawHex,
            message = message,
        )
        step = OfflineBroadcastStep.Result
        emitState()
    }

    private fun dismissWithError(messageRes: StringResource) {
        dismissError = Translator.getString(messageRes)
        emitState()
    }

    // Relaying needs no wallet; an existing BEAM wallet only lets the relay be listed in "Signed offline".
    private fun prepareBeam(blockchain: Blockchain, scanned: PendingImport?) {
        selectedBlockchain = blockchain
        targetWallet = walletUseCase.getWalletForBlockchain(BlockchainType.Beam)
        tokenToEnable = null
        pendingImport = null
        offlineRecordKey = null
        confirmAction = OfflineBroadcastConfirmAction.Send
        step = OfflineBroadcastStep.Confirm
        val generation = selectionGeneration
        emitState()
        beamPreparationJob = viewModelScope.launch {
            try {
                val prepared = beamRelay.prepare(rawHex, BeamNetwork.Mainnet, scanned?.decoded)
                currentCoroutineContext().ensureActive()
                if (generation != selectionGeneration) return@launch
                val wallet = targetWallet
                if (scanned != null && wallet != null) {
                    pendingImport = scanned
                    savePendingImport(wallet)
                }
                beamPrepared = prepared
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation != selectionGeneration || zcashValidationJob?.isActive == true) return@launch
                dismissWithError(Res.string.offline_broadcast_invalid_input)
            }
            emitState()
        }
    }

    private fun onBeamBroadcast() {
        val prepared = beamPrepared ?: return
        val networkName = selectedBlockchain?.name ?: return
        broadcasting = true
        emitState()
        viewModelScope.launch {
            try {
                val relayed = relayBeam(beamRelay, prepared, networkName, rawHex)
                currentCoroutineContext().ensureActive()
                recordBeamRelay(relayed)
                result = relayed
                step = OfflineBroadcastStep.Result
            } finally {
                broadcasting = false
                emitState()
            }
        }
    }

    // Same bookkeeping as other chains: an imported record tracks every attempt, and plain RAW HEX is
    // persisted only once the network accepted it.
    private suspend fun recordBeamRelay(result: OfflineBroadcastResult) {
        val wallet = targetWallet ?: return
        val recordKey = offlineRecordKey
        if (recordKey != null) {
            recordBroadcastAttempt()
            when (result) {
                is OfflineBroadcastResult.Success -> offlineSignedTransactionRepository.markBroadcasted(
                    recordKey.accountId, recordKey.txHash, result.txHash,
                )
                is OfflineBroadcastResult.Error -> offlineSignedTransactionRepository.markBroadcastFailed(
                    recordKey.accountId, recordKey.txHash, result.message,
                )
            }
        } else if (result is OfflineBroadcastResult.Success) {
            persistRawBroadcast(wallet, result.txHash, staysPending = false)
        }
        if (result is OfflineBroadcastResult.Success) {
            offlineSignedTransactionRepository.markBroadcastedByRawHex(rawHex, result.txHash)
        }
    }

    companion object {
        private const val WALLET_WAIT_TIMEOUT_MS = 10_000L
        private const val ADAPTER_WAIT_TIMEOUT_MS = 10_000L
    }
}

/** Why [rawHex] cannot be relayed as a Zcash transaction; null when it can. */
private suspend fun zcashRawHexRejection(
    rawHex: String,
    dispatcherProvider: DispatcherProvider,
): StringResource? = withContext(dispatcherProvider.io) {
    val normalized = rawHex.trim()
    if (!RawTransactionHex.isValid(normalized)) return@withContext Res.string.offline_broadcast_invalid_input
    val bytes = normalized.hexToByteArray()
    // A node would drop it after the broadcast, so it must not look sent.
    if (bytes.size > ZcashSdk.MAX_RELAY_TX_SIZE) return@withContext Res.string.zcash_error_raw_tx_too_large
    val parsed = try {
        ZcashSdk.transactionId(bytes).isNotBlank()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }
    if (parsed) null else Res.string.offline_broadcast_invalid_input
}

private suspend fun relayBeam(
    beamRelay: BeamOfflineTransactionRelay,
    prepared: BeamOfflineTransactionRelay.Prepared,
    networkName: String,
    rawHex: String,
): OfflineBroadcastResult = try {
    val relayed = beamRelay.relay(prepared)
    when (val outcome = relayed.outcome) {
        BeamRelayOutcome.Accepted -> OfflineBroadcastResult.Success(
            networkName, relayed.transaction.mainKernelId, queued = false,
            explorerUrl = BeamAdapter.kernelExplorerUrl(relayed.transaction.mainKernelId, mainNet = true),
        )
        is BeamRelayOutcome.Rejected ->
            beamError(networkName, rawHex, Res.string.offline_broadcast_error_rejected)
        is BeamRelayOutcome.Timeout ->
            beamError(networkName, rawHex, Res.string.offline_broadcast_error_timeout, outcome.acceptanceUnknown)
        BeamRelayOutcome.UnknownAcceptance ->
            beamError(networkName, rawHex, Res.string.offline_broadcast_error_timeout, true)
        BeamRelayOutcome.NetworkUnavailable ->
            beamError(networkName, rawHex, Res.string.Hud_Text_NoInternet)
    }
} catch (e: CancellationException) {
    throw e
} catch (e: BeamOfflineTransactionRelay.Offline) {
    OfflineBroadcastResult.Error(
        networkName, rawHex, Translator.getString(Res.string.offline_mode_operation_blocked, networkName),
        acceptanceUnknown = e.acceptanceUnknown,
    )
} catch (_: Exception) {
    beamError(networkName, rawHex, Res.string.offline_broadcast_error_send_failed, true)
}

private fun beamError(
    networkName: String,
    rawHex: String,
    messageRes: StringResource,
    acceptanceUnknown: Boolean = false,
) = OfflineBroadcastResult.Error(networkName, rawHex, Translator.getString(messageRes), acceptanceUnknown)

private data class OfflineRecordKey(
    val accountId: String,
    val txHash: String,
)

private data class PendingImport(
    val decoded: DecodedOfflineTransaction,
    val payload: String,
)

private fun OfflineSolanaRetryMetadata.toBroadcastMetadata() = OfflineBroadcastMetadata.Solana(
    blockHash = blockHash,
    lastValidBlockHeight = lastValidBlockHeight,
)

private fun OfflineTonRetryMetadata.toBroadcastMetadata() = OfflineBroadcastMetadata.Ton(
    validUntil = validUntil,
    senderAddress = senderAddress,
    seqno = seqno,
)

private fun OfflineTronRetryMetadata.toBroadcastMetadata() = OfflineBroadcastMetadata.Tron(
    expiration = expiration,
)

private fun OfflineStellarRetryMetadata.toBroadcastMetadata() = OfflineBroadcastMetadata.Stellar(
    sourceAccountId = sourceAccountId,
    sequenceNumber = sequenceNumber,
    validUntil = validUntil,
)

/**
 * Fields the pending row needs, held in memory: the imported record is best-effort and may never
 * reach the database, and the broadcast metadata carries only the hash.
 */
private data class OfflineRegistration(
    val amount: BigDecimal,
    val fee: BigDecimal?,
    val toAddress: String,
    val txHash: String,
)

private fun DecodedOfflineTransaction.registration() = OfflineRegistration(
    amount = amountAtomic.toBigDecimalOrNull()?.movePointLeft(token.decimals) ?: BigDecimal.ZERO,
    fee = fee?.let { it.atomic.toBigDecimalOrNull()?.movePointLeft(it.decimals) },
    toAddress = toAddress,
    txHash = txHash,
)

private fun DecodedOfflineTransaction.broadcastMetadata(): OfflineBroadcastMetadata? =
    solanaRetryMetadata?.toBroadcastMetadata()
        ?: tonRetryMetadata?.toBroadcastMetadata()
        ?: tronRetryMetadata?.toBroadcastMetadata()
        ?: stellarRetryMetadata?.toBroadcastMetadata()
        ?: txHash.takeIf { blockchainUid == BlockchainType.Zcash.uid }?.let(OfflineBroadcastMetadata::Zcash)

enum class OfflineBroadcastStep { Loading, Confirm, SelectBlockchain, Result }

sealed interface OfflineBroadcastConfirmAction {
    data object Send : OfflineBroadcastConfirmAction
    data class EnableNetwork(val blockchainName: String) : OfflineBroadcastConfirmAction
    data class PreparingNetwork(val blockchainName: String) : OfflineBroadcastConfirmAction
}

data class OfflineBroadcastConfirm(
    val rawHex: String,
    val selectable: Boolean,
    val blockchainName: String?,
    val action: OfflineBroadcastConfirmAction = OfflineBroadcastConfirmAction.Send,
    val validated: Boolean = true,
) {
    val canBroadcast: Boolean
        get() = blockchainName != null && validated

    // Network name to show in the enable warning; null hides the warning block.
    val enableNetworkName: String?
        get() = when (action) {
            is OfflineBroadcastConfirmAction.EnableNetwork -> action.blockchainName
            is OfflineBroadcastConfirmAction.PreparingNetwork -> action.blockchainName
            OfflineBroadcastConfirmAction.Send -> null
        }
}

sealed interface OfflineBroadcastResult {
    val networkName: String

    data class Success(
        override val networkName: String,
        val txHash: String,
        val queued: Boolean,
        val explorerUrl: String?,
    ) : OfflineBroadcastResult

    data class Error(
        override val networkName: String,
        val rawHex: String,
        val message: String,
        val acceptanceUnknown: Boolean = false,
    ) : OfflineBroadcastResult
}

internal fun Throwable.offlineBroadcastErrorMessage(feeCoinCode: String): String =
    offlineBroadcastErrorText(feeCoinCode).toString()

internal fun Throwable.offlineBroadcastErrorText(feeCoinCode: String): TranslatableString {
    val error = convertedError
    return error.typedOfflineBroadcastErrorText(feeCoinCode)
        ?: error.message?.knownOfflineBroadcastErrorText(feeCoinCode)
        ?: TranslatableString.ResString(Res.string.offline_broadcast_error_send_failed)
}

private fun Throwable.typedOfflineBroadcastErrorText(feeCoinCode: String): TranslatableString? =
    when (this) {
        is LocalizedException -> toResString()
        is UnknownHostException,
        is ConnectException,
        is NoRouteToHostException -> TranslatableString.ResString(Res.string.Hud_Text_NoInternet)

        is InterruptedIOException,
        is TimeoutException -> TranslatableString.ResString(Res.string.offline_broadcast_error_timeout)

        is UnsupportedException,
        is UnsupportedOperationException -> TranslatableString.ResString(
            Res.string.offline_broadcast_unsupported_blockchain
        )

        is EvmError.InsufficientBalanceWithFee -> TranslatableString.ResString(
            Res.string.EthereumTransaction_Error_InsufficientBalanceWithFee,
            feeCoinCode
        )

        is EvmError.CannotEstimateSwap -> TranslatableString.ResString(
            Res.string.EthereumTransaction_Error_CannotEstimate,
            feeCoinCode
        )

        is EvmError.LowerThanBaseGasLimit -> TranslatableString.ResString(
            Res.string.EthereumTransaction_Error_LowerThanBaseGasLimit
        )

        is EvmError.ExecutionReverted -> TranslatableString.ResString(
            Res.string.EthereumTransaction_Error_ExecutionReverted,
            message.orEmpty()
        )

        is EvmError.InsufficientLiquidity -> TranslatableString.ResString(
            Res.string.EthereumTransaction_Error_InsufficientLiquidity
        )

        is EvmError.BlockedByProvider -> TranslatableString.ResString(Res.string.source_blocked_by_provider_error)
        is EvmError.RpcError -> message?.knownOfflineBroadcastErrorText(feeCoinCode)
            ?: TranslatableString.ResString(Res.string.offline_broadcast_error_send_failed)

        else -> null
    }

private fun String.knownOfflineBroadcastErrorText(feeCoinCode: String): TranslatableString? {
    val message = lowercase()
    return when {
        message.isBlank() || message == "error" -> TranslatableString.ResString(
            Res.string.offline_broadcast_error_send_failed
        )

        message.containsAny(alreadyKnownTransactionMessages) ||
                message.isZcashAlreadyCommittedToBestChainError() -> TranslatableString.ResString(
            Res.string.offline_broadcast_error_already_sent
        )

        message.contains("nonce too low") -> TranslatableString.ResString(
            Res.string.offline_broadcast_error_nonce_used
        )

        message.containsAny(lowFeeMessages) -> TranslatableString.ResString(
            Res.string.offline_broadcast_error_low_fee
        )

        message.contains("insufficient funds") -> TranslatableString.ResString(
            Res.string.EthereumTransaction_Error_InsufficientBalanceWithFee,
            feeCoinCode
        )

        message.containsAny(rejectedTransactionMessages) -> TranslatableString.ResString(
            Res.string.offline_broadcast_error_rejected
        )

        else -> null
    }
}

private fun String.containsAny(messages: List<String>): Boolean =
    messages.any { contains(it) }

private val alreadyKnownTransactionMessages = listOf(
    "already known",
    "already imported",
    "known transaction",
)

private val lowFeeMessages = listOf(
    "transaction underpriced",
    "replacement transaction underpriced",
    "fee too low",
    "insufficient fee",
)

private val rejectedTransactionMessages = listOf(
    "invalid sender",
    "intrinsic gas too low",
    "exceeds block gas limit",
    "chain id",
)

data class OfflineBroadcastUiState(
    val step: OfflineBroadcastStep,
    val confirm: OfflineBroadcastConfirm?,
    val selectableBlockchains: List<Blockchain>,
    val selectedBlockchain: Blockchain?,
    val broadcasting: Boolean,
    val result: OfflineBroadcastResult?,
    val dismissError: String?,
    val errorMessage: String?,
)
