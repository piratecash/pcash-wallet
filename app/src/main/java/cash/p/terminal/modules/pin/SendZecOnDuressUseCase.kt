package cash.p.terminal.modules.pin

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.adapters.zcash.ZcashAddressDeriver
import cash.p.terminal.core.adapters.zcash.isSaplingOnlyZcashRecipient
import cash.p.terminal.core.adapters.zcash.zcashDuressRecipientErrorRes
import cash.p.terminal.core.adapters.zcash.zcashErrorName
import cash.p.terminal.core.adapters.zcash.zcashKey
import cash.p.terminal.core.adapters.zcash.zcashLogger
import cash.p.terminal.core.factories.AdapterFactory
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.broadcasting
import cash.p.terminal.core.toLocalizedString
import cash.p.terminal.core.usecase.OfflineModeUseCase
import cash.p.terminal.core.userMessage
import cash.p.terminal.modules.send.zcash.zcashPendingDraft
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_zcash_sapling_pool_closed
import cash.p.terminal.resources.zcash_sapling_paused_queued
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAccountsStorage
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.terminal.wallet.isAdapterStopped
import cash.p.zcash.BroadcastResult
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ISmsNotificationSettings
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.math.BigDecimal

/**
 * Result of sending ZEC transaction.
 */
sealed class SendZecResult {
    data object Success : SendZecResult()
    data object InsufficientBalance : SendZecResult()
    data class ValidationFailed(val localizedError: String) : SendZecResult()
    data object WalletNotFound : SendZecResult()
    data object AdapterCreationFailed : SendZecResult()
    data class TransactionFailed(val error: String) : SendZecResult()
}

/**
 * Use case for sending ZEC transaction when duress mode is activated.
 *
 * When entering duress mode, checks if SMS notification is configured on the previous level.
 * If configured (accountId is set), sends a ZEC transaction to the configured address with the saved memo.
 */
class SendZecOnDuressUseCase(
    private val smsNotificationSettings: ISmsNotificationSettings,
    private val accountsStorage: IAccountsStorage,
    private val walletManager: IWalletManager,
    private val dispatcherProvider: DispatcherProvider,
    private val adapterFactory: AdapterFactory,
    private val adapterManager: IAdapterManager,
    private val coinManager: ICoinManager,
    private val walletFactory: WalletFactory,
    private val accountManager: IAccountManager,
    private val offlineModeUseCase: OfflineModeUseCase,
) {

    private val zcashAddressDeriver: ZcashAddressDeriver by lazy { getKoinInstance() }

    companion object {
        private const val ADAPTER_AWAIT_TIMEOUT_MS = 20000L
        private const val FEE_UNAVAILABLE_ERROR = "Fee estimation unavailable"
    }

    private data class AdapterInfo(
        val adapter: ISendZcashAdapter,
        val wallet: Wallet,
    )

    private sealed class SyncRaceResult {
        data class Winner(val adapterInfo: AdapterInfo) : SyncRaceResult()
        data class ValidationFailed(val localizedError: String) : SyncRaceResult()
        data object Unavailable : SyncRaceResult()
        data object AllSyncedInsufficientBalance : SyncRaceResult()
    }

    private sealed interface RaceOutcome {
        data class Eligible(val adapterInfo: AdapterInfo) : RaceOutcome
        data class Rejected(val localizedError: String) : RaceOutcome
        data object Unavailable : RaceOutcome
        data object InsufficientBalance : RaceOutcome
    }

    private sealed interface BalanceCheckResult {
        data class Eligible(val fee: BigDecimal) : BalanceCheckResult
        data class Rejected(val localizedError: String) : BalanceCheckResult
        data object Unavailable : BalanceCheckResult
        data object Insufficient : BalanceCheckResult
    }

    private data class CandidatePlan(
        val existing: List<AdapterInfo>,
        val missingSpecs: List<AddressSpecType>,
    )

    /**
     * Sends ZEC transaction if SMS notification is enabled for the previous level.
     * Runs asynchronously on applicationScope so it finishes even after the unlock screen closes.
     */
    fun sendIfEnabled(userLevel: Int) {
        if (userLevel <= 0) return

        val previousLevel = userLevel - 1
        if (!smsNotificationSettings.getSmsNotificationEnabled(previousLevel)) return
        val accountId = smsNotificationSettings.getSmsNotificationAccountId(previousLevel) ?: return
        val address = smsNotificationSettings.getSmsNotificationAddress(previousLevel) ?: return
        val memo = smsNotificationSettings.getSmsNotificationMemo(previousLevel) ?: ""

        dispatcherProvider.applicationScope.launch(
            CoroutineExceptionHandler { _, exception ->
                zcashLogger.e { "Duress send failed error=${exception.zcashErrorName}" }
            }
        ) {
            try {
                val account = accountsStorage.loadAccount(accountId)
                if (account == null) {
                    zcashLogger.w { "Duress send account not found" }
                    return@launch
                }
                // The account may not be active and its Zcash session may be paused or absent; temporary
                // online keeps the send from being blocked by offline mode for the duress duration.
                val result = offlineModeUseCase.withTemporaryOnline(account, BlockchainType.Zcash) {
                    sendZecTransactionByAccountId(accountId, address, memo)
                }
                if (result !is SendZecResult.Success) {
                    zcashLogger.w { "Duress send did not succeed result=${result::class.simpleName}" }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                zcashLogger.e { "Duress send failed error=${e.zcashErrorName}" }
            }
        }
    }

    suspend fun sendTestTransaction(
        wallet: Wallet,
        address: String,
        memo: String
    ): SendZecResult {
        return try {
            sendZecTransactionWithWallet(wallet, address, memo)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            zcashLogger.e { "Test transaction failed error=${e.zcashErrorName}" }
            SendZecResult.TransactionFailed(e.message ?: "Unknown error")
        }
    }

    private suspend fun sendZecTransactionByAccountId(
        accountId: String,
        address: String,
        memo: String
    ): SendZecResult {
        val wallet = findWalletByAccountId(accountId)
        if (wallet == null) {
            zcashLogger.w { "Duress send wallet not found" }
            return SendZecResult.WalletNotFound
        }
        return sendZecTransactionWithWallet(wallet, address, memo)
    }

    private suspend fun sendZecTransactionWithWallet(
        wallet: Wallet,
        address: String,
        memo: String
    ): SendZecResult {
        val trimmedAddress = address.trim()
        validateRecipient(wallet, trimmedAddress)?.let { return it }

        val candidateSpecs = resolveCandidateSpecs(wallet, trimmedAddress)
            ?: return SendZecResult.ValidationFailed(Translator.getString(Res.string.send_zcash_sapling_pool_closed))
        if (candidateSpecs.isEmpty()) return SendZecResult.WalletNotFound

        val plan = partitionCandidates(wallet, candidateSpecs)
        if (plan.existing.isNotEmpty()) {
            val existingResult = when (val race = raceAdaptersForSync(plan.existing, trimmedAddress, memo)) {
                is SyncRaceResult.Winner -> sendWithAdapter(race.adapterInfo, trimmedAddress, memo)
                is SyncRaceResult.ValidationFailed -> SendZecResult.ValidationFailed(race.localizedError)
                SyncRaceResult.Unavailable -> SendZecResult.TransactionFailed(FEE_UNAVAILABLE_ERROR)
                is SyncRaceResult.AllSyncedInsufficientBalance -> null
            }
            if (existingResult != null) return existingResult
        }
        return if (plan.missingSpecs.isEmpty()) {
            SendZecResult.InsufficientBalance
        } else {
            createAndRaceNewAdapters(
                wallet = wallet,
                specs = plan.missingSpecs,
                address = trimmedAddress,
                memo = memo,
                hadExistingCandidates = plan.existing.isNotEmpty(),
            )
        }
    }

    private suspend fun validateRecipient(wallet: Wallet, trimmedAddress: String): SendZecResult? {
        val errorRes = try {
            val ownAddresses = wallet.zcashKey()?.let { zcashAddressDeriver.addresses(it) }
            zcashDuressRecipientErrorRes(trimmedAddress, ownAddresses)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            zcashLogger.e { "Duress recipient check failed error=${e.zcashErrorName}" }
            return SendZecResult.AdapterCreationFailed
        }
        return errorRes?.let { SendZecResult.ValidationFailed(Translator.getString(it)) }
    }

    /** Returns null when a Sapling-only recipient has no enabled Shielded wallet. */
    private suspend fun resolveCandidateSpecs(wallet: Wallet, trimmedAddress: String): List<AddressSpecType>? {
        val enabledSpecs = walletManager.getWallets(wallet.account)
            .filter { it.token.blockchainType == BlockchainType.Zcash }
            .mapNotNull { (it.token.type as? TokenType.AddressSpecTyped)?.type }
            .toSet()

        if (isSaplingOnlyZcashRecipient(trimmedAddress)) {
            return if (AddressSpecType.Shielded in enabledSpecs) listOf(AddressSpecType.Shielded) else null
        }
        return listOf(AddressSpecType.Shielded, AddressSpecType.Unified).filter { it in enabledSpecs }
    }

    private suspend fun partitionCandidates(wallet: Wallet, candidateSpecs: List<AddressSpecType>): CandidatePlan {
        val isActiveAccountWallet = wallet.account.id == accountManager.activeAccount?.id &&
            walletManager.getWallets(wallet.account).any { it.token.blockchainType == BlockchainType.Zcash }

        val existing = mutableListOf<AdapterInfo>()
        val missing = mutableListOf<AddressSpecType>()
        candidateSpecs.forEach { spec ->
            val candidateWallet = createWalletForAddressType(wallet, spec)
            val adapter = getExistingAdapter(candidateWallet, isActiveAccountWallet)
            if (adapter != null && candidateWallet != null) {
                existing.add(AdapterInfo(adapter, candidateWallet))
            } else {
                missing.add(spec)
            }
        }
        return CandidatePlan(existing = existing, missingSpecs = missing)
    }

    private suspend fun createAndRaceNewAdapters(
        wallet: Wallet,
        specs: List<AddressSpecType>,
        address: String,
        memo: String,
        hadExistingCandidates: Boolean,
    ): SendZecResult {
        val createdAdapters = mutableListOf<AdapterInfo>()
        try {
            val created = coroutineScope {
                specs.map { spec -> async { createAdapterForAddressType(wallet, spec) } }
                    .awaitAll()
                    .filterNotNull()
            }
            createdAdapters.addAll(created)

            if (createdAdapters.isEmpty()) {
                zcashLogger.w { "Duress send adapter creation failed" }
                return if (hadExistingCandidates) {
                    SendZecResult.InsufficientBalance
                } else {
                    SendZecResult.AdapterCreationFailed
                }
            }

            return when (val result = startAndRaceAdaptersForSync(createdAdapters, address, memo)) {
                is SyncRaceResult.Winner -> sendWithAdapter(result.adapterInfo, address, memo)
                is SyncRaceResult.ValidationFailed -> SendZecResult.ValidationFailed(result.localizedError)
                SyncRaceResult.Unavailable -> SendZecResult.TransactionFailed(FEE_UNAVAILABLE_ERROR)
                is SyncRaceResult.AllSyncedInsufficientBalance -> {
                    zcashLogger.w { "Created adapters have insufficient balance" }
                    SendZecResult.InsufficientBalance
                }
            }
        } finally {
            cleanupAdapters(createdAdapters)
        }
    }

    private suspend fun getExistingAdapter(
        wallet: Wallet?,
        isActiveAccountWallet: Boolean
    ): ISendZcashAdapter? = wallet?.let {
        if (isActiveAccountWallet) {
            adapterManager.awaitAdapterForWallet(it, ADAPTER_AWAIT_TIMEOUT_MS)
        } else {
            adapterManager.getAdapterForWallet(it)
        }
    }

    private suspend fun sendWithAdapter(
        adapterInfo: AdapterInfo,
        address: String,
        memo: String,
    ): SendZecResult {
        validateWithAdapter(adapterInfo.adapter, address)?.let { return SendZecResult.ValidationFailed(it) }
        return when (val check = checkBalanceEligibility(adapterInfo.adapter, address, memo)) {
            is BalanceCheckResult.Eligible -> broadcastWithAdapter(adapterInfo, address, memo, check.fee)
            is BalanceCheckResult.Rejected -> SendZecResult.ValidationFailed(check.localizedError)
            BalanceCheckResult.Unavailable -> SendZecResult.TransactionFailed(FEE_UNAVAILABLE_ERROR)
            BalanceCheckResult.Insufficient -> {
                zcashLogger.w { "Duress send has insufficient balance" }
                SendZecResult.InsufficientBalance
            }
        }
    }

    private suspend fun broadcastWithAdapter(
        adapterInfo: AdapterInfo,
        address: String,
        memo: String,
        fee: BigDecimal,
    ): SendZecResult = try {
        val amountToSend = ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC
        val draft = adapterManager.zcashPendingDraft(
            wallet = adapterInfo.wallet,
            amount = amountToSend,
            fee = fee,
            toAddress = address,
            memo = memo,
            availableBalance = adapterInfo.adapter.balanceData.available,
        )
        val result = getKoinInstance<PendingTransactionRegistrar>().broadcasting(draft, BroadcastResult::message) {
            adapterInfo.adapter.send(amountToSend, address, memo)
        }
        if (result.saplingFrozen) {
            SendZecResult.ValidationFailed(Translator.getString(Res.string.zcash_sapling_paused_queued))
        } else {
            SendZecResult.Success
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        zcashLogger.e { "Duress transaction failed error=${e.zcashErrorName}" }
        val cause = (e as? NotBroadcastException)?.cause ?: e
        if (cause is ZcashAdapter.ZcashError) {
            SendZecResult.ValidationFailed(cause.userMessage)
        } else {
            val message = (cause as? LocalizedException)?.toLocalizedString() ?: cause.message ?: "Transaction failed"
            SendZecResult.TransactionFailed(message)
        }
    }

    private suspend fun validateWithAdapter(adapter: ISendZcashAdapter, address: String): String? = try {
        adapter.validate(address)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.userMessage
    }

    private suspend fun checkBalanceEligibility(
        adapter: ISendZcashAdapter,
        address: String,
        memo: String,
    ): BalanceCheckResult {
        val amountToSend = ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC
        if (adapter.maxSpendableBalance >= amountToSend) {
            return BalanceCheckResult.Eligible(adapter.fee.value)
        }
        if (adapter.balanceData.available < amountToSend) {
            return BalanceCheckResult.Insufficient
        }
        return when (val estimate = adapter.estimateFee(amountToSend, address, memo)) {
            is ZcashFeeEstimate.Planned -> BalanceCheckResult.Eligible(estimate.fee)
            is ZcashFeeEstimate.Refused -> BalanceCheckResult.Rejected(estimate.reason.userMessage)
            ZcashFeeEstimate.InsufficientBalance -> BalanceCheckResult.Insufficient
            ZcashFeeEstimate.Unavailable -> BalanceCheckResult.Unavailable
        }
    }

    private fun createWalletForAddressType(
        sourceWallet: Wallet,
        targetAddressType: AddressSpecType
    ): Wallet? {
        val tokenQuery = TokenQuery(
            BlockchainType.Zcash,
            TokenType.AddressSpecTyped(targetAddressType)
        )
        val token = coinManager.getToken(tokenQuery) ?: return null
        return walletFactory.create(token, sourceWallet.account, null)
    }

    private suspend fun createAdapterForAddressType(
        sourceWallet: Wallet,
        addressType: AddressSpecType
    ): AdapterInfo? {
        val wallet = createWalletForAddressType(sourceWallet, addressType) ?: return null
        val adapter = adapterFactory.getAdapterOrNull(wallet) as? ISendZcashAdapter ?: return null
        return AdapterInfo(adapter, wallet)
    }

    private suspend fun raceAdaptersForSync(
        adapters: List<AdapterInfo>,
        address: String,
        memo: String,
    ): SyncRaceResult = coroutineScope {
        if (adapters.isEmpty()) return@coroutineScope SyncRaceResult.AllSyncedInsufficientBalance

        val resultChannel = Channel<RaceOutcome>(adapters.size)
        adapters.forEach { info ->
            launch {
                resultChannel.send(evaluateCandidate(info, address, memo))
            }
        }

        var syncedCount = 0
        var rejectionError: String? = null
        var sawUnavailable = false
        while (syncedCount < adapters.size) {
            when (val outcome = resultChannel.receive()) {
                is RaceOutcome.Eligible -> {
                    coroutineContext.cancelChildren()
                    return@coroutineScope SyncRaceResult.Winner(outcome.adapterInfo)
                }

                is RaceOutcome.Rejected -> if (rejectionError == null) rejectionError = outcome.localizedError
                RaceOutcome.Unavailable -> sawUnavailable = true
                RaceOutcome.InsufficientBalance -> Unit
            }
            syncedCount++
        }

        when {
            rejectionError != null -> SyncRaceResult.ValidationFailed(rejectionError)
            sawUnavailable -> SyncRaceResult.Unavailable
            else -> SyncRaceResult.AllSyncedInsufficientBalance
        }
    }

    private suspend fun evaluateCandidate(
        info: AdapterInfo,
        address: String,
        memo: String,
    ): RaceOutcome {
        if (!waitForSync(info.adapter)) return RaceOutcome.InsufficientBalance
        validateWithAdapter(info.adapter, address)?.let { return RaceOutcome.Rejected(it) }
        return when (val check = checkBalanceEligibility(info.adapter, address, memo)) {
            is BalanceCheckResult.Eligible -> RaceOutcome.Eligible(info)
            is BalanceCheckResult.Rejected -> RaceOutcome.Rejected(check.localizedError)
            BalanceCheckResult.Unavailable -> RaceOutcome.Unavailable
            BalanceCheckResult.Insufficient -> RaceOutcome.InsufficientBalance
        }
    }

    private suspend fun startAndRaceAdaptersForSync(
        adapters: List<AdapterInfo>,
        address: String,
        memo: String,
    ): SyncRaceResult {
        adapters.forEach { it.adapter.start() }
        return raceAdaptersForSync(adapters, address, memo)
    }

    private suspend fun waitForSync(adapter: ISendZcashAdapter): Boolean = channelFlow {
        // Subscribe before reading initial state so a non-replaying Syncing -> Synced transition is not missed.
        launch(start = CoroutineStart.UNDISPATCHED) {
            adapter.balanceStateUpdatedFlow.collect { send(Unit) }
        }
        send(Unit)
    }.map { adapter.balanceState }
        .first { it is AdapterState.Synced || it.isAdapterStopped } is AdapterState.Synced

    private fun cleanupAdapters(adapters: List<AdapterInfo>) {
        adapters.forEach { info ->
            try {
                info.adapter.stop()
            } catch (e: Exception) {
                zcashLogger.w { "Duress adapter stop failed error=${e.zcashErrorName}" }
            }
        }
    }

    private suspend fun findWalletByAccountId(accountId: String): Wallet? {
        return accountsStorage.loadAccount(accountId)?.let { account ->
            walletManager.getWallets(account)
        }?.find { wallet ->
            wallet.token.blockchainType == BlockchainType.Zcash &&
                isShieldedOrUnified(wallet.token.type)
        }
    }

    private fun isShieldedOrUnified(tokenType: TokenType): Boolean =
        tokenType is TokenType.AddressSpecTyped &&
            (tokenType.type == AddressSpecType.Shielded || tokenType.type == AddressSpecType.Unified)
}
