package cash.p.terminal.modules.premium.smsnotification

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.adapters.zcash.ZcashAddressDeriver
import cash.p.terminal.core.adapters.zcash.isSaplingOnlyZcashRecipient
import cash.p.terminal.core.adapters.zcash.zcashDuressRecipientErrorRes
import cash.p.terminal.core.adapters.zcash.zcashKey
import cash.p.terminal.feature.logging.domain.usecase.GetZecWalletsUseCase
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.modules.offline.availabilityFor
import cash.p.terminal.modules.pin.SendZecOnDuressUseCase
import cash.p.terminal.modules.pin.SendZecResult
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_zcash_sapling_pool_closed
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.UserManager
import cash.p.zcash.Addresses
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ISmsNotificationSettings
import io.horizontalsystems.core.Translator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.withContext
import java.math.BigDecimal

class SendSmsNotificationViewModel(
    private val smsNotificationSettings: ISmsNotificationSettings,
    private val getZecWalletsUseCase: GetZecWalletsUseCase,
    private val adapterManager: IAdapterManager,
    private val userManager: UserManager,
    private val sendZecOnDuressUseCase: SendZecOnDuressUseCase,
    private val offlineOperationGate: OfflineOperationGate,
    private val zcashAddressDeriver: ZcashAddressDeriver,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModel() {

    private val currentLevel: Int = userManager.getUserLevel()

    private var testTransactionJob: Job? = null

    private var savedAccountId: String? = null
    private var savedAddress: String = ""
    private var savedMemo: String = ""

    private var accountSelections: Map<String, AccountZecWallets> = emptyMap()
    private var selectionAttempt = 0L
    private val selectedAccountSelection = MutableStateFlow<AccountSelection?>(null)
    private var ownAddressesState: OwnAddressesState? = null
    private var pendingAutoEnable = false

    var uiState by mutableStateOf(
        SendSmsNotificationUiState(
            requiredCoins = ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC.add(ZcashAdapter.MINERS_FEE)
        )
    )
        private set

    init {
        loadSavedSettings()
        viewModelScope.launch {
            loadAvailableWallets()
        }
        viewModelScope.launch {
            selectedAccountSelection.collectLatest { selection ->
                val wallets = selection?.wallets ?: return@collectLatest
                coroutineScope {
                    launch { deriveOwnAddresses(wallets.account) }
                    launch { observeAccountAdapters(wallets) }
                }
            }
        }
    }

    private suspend fun loadAvailableWallets() {
        val wallets = getZecWalletsUseCase.getZecWallets()
        val walletItems = wallets.map { wallet ->
            WalletViewItem(
                accountId = wallet.account.id,
                accountName = wallet.account.name,
                coinCode = wallet.coin.code,
                wallet = wallet
            )
        }
        val selections = wallets.groupBy { it.account.id }.mapValues { (_, group) ->
            AccountZecWallets(
                account = group.first().account,
                shieldedWallet = group.firstOrNull { it.addressSpecType == TokenType.AddressSpecType.Shielded },
                unifiedWallet = group.firstOrNull { it.addressSpecType == TokenType.AddressSpecType.Unified },
            )
        }
        accountSelections = selections
        val accounts = wallets.map { it.account }.distinctBy { it.id }

        uiState = uiState.copy(
            availableWallets = walletItems,
            availableAccounts = accounts
        )

        savedAccountId?.let { savedId ->
            selections[savedId]?.let(::selectAccount)
        }
    }

    private fun loadSavedSettings() {
        savedAccountId = smsNotificationSettings.getSmsNotificationAccountId(currentLevel)
        savedAddress = (smsNotificationSettings.getSmsNotificationAddress(currentLevel) ?: "").trim()
        savedMemo = smsNotificationSettings.getSmsNotificationMemo(currentLevel) ?: ""

        uiState = uiState.copy(
            address = savedAddress,
            memo = savedMemo,
            memoBytesUsed = savedMemo.toByteArray(Charsets.UTF_8).size,
            isEnabled = smsNotificationSettings.getSmsNotificationEnabled(currentLevel)
        )
        validateAndUpdate()
    }

    private fun selectAccount(selection: AccountZecWallets) {
        ownAddressesState = OwnAddressesState.Pending(selection.account.id)
        selectedAccountSelection.value = AccountSelection(selection, ++selectionAttempt)
        validateAndUpdate()
    }

    private suspend fun deriveOwnAddresses(account: Account) {
        val key = account.type.zcashKey()
        val derived = if (key != null) {
            try {
                withContext(dispatcherProvider.io) {
                    zcashAddressDeriver.addresses(key)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        if (selectedAccountSelection.value?.wallets?.account?.id != account.id) return
        ownAddressesState = if (derived != null) {
            OwnAddressesState.Loaded(account.id, derived)
        } else {
            OwnAddressesState.Failed(account.id)
        }
        validateAndUpdate()
        completePendingAutoEnable()
    }

    private fun completePendingAutoEnable() {
        val shouldAutoEnable = pendingAutoEnable
        pendingAutoEnable = false
        if (!shouldAutoEnable) return

        if (canAutoEnablePersistedConfig()) {
            smsNotificationSettings.setSmsNotificationEnabled(currentLevel, true)
            return
        }
        if (ownAddressesState is OwnAddressesState.Failed ||
            (isUnchangedSavedConfig() && uiState.addressError == null)
        ) {
            uiState = uiState.copy(isEnabled = false)
            validateAndUpdate()
        }
    }

    private suspend fun observeAccountAdapters(selection: AccountZecWallets) {
        if (selection.shieldedWallet == null && selection.unifiedWallet == null) return

        channelFlow {
            launch(start = CoroutineStart.UNDISPATCHED) {
                adapterManager.adaptersReadyObservable.asFlow().collect { send(Unit) }
            }
            send(Unit)
        }
            .map {
                selection.shieldedWallet?.let { adapterManager.getAdapterForWallet<ISendZcashAdapter>(it) } to
                    selection.unifiedWallet?.let { adapterManager.getAdapterForWallet<ISendZcashAdapter>(it) }
            }
            .distinctUntilChanged()
            .collectLatest { (shieldedAdapter, unifiedAdapter) ->
                val flows = listOfNotNull(shieldedAdapter, unifiedAdapter).distinct().flatMap { adapter ->
                    listOf(
                        adapter.balanceStateUpdatedFlow,
                        adapter.balanceUpdatedFlow,
                        adapter.fee.map { },
                    )
                }
                if (flows.isEmpty()) {
                    validateAndUpdate()
                    return@collectLatest
                }
                coroutineScope {
                    flows.forEach { flow ->
                        launch(start = CoroutineStart.UNDISPATCHED) {
                            flow.collect { validateAndUpdate() }
                        }
                    }
                    validateAndUpdate()
                }
            }
    }

    fun onEnabledChange(enabled: Boolean) {
        if (!enabled) {
            pendingAutoEnable = false
            smsNotificationSettings.setSmsNotificationEnabled(currentLevel, false)
            uiState = uiState.copy(isEnabled = false)
            validateAndUpdate()
            cancelTestTransaction()
            return
        }
        uiState = uiState.copy(isEnabled = true)
        validateAndUpdate()
        pendingAutoEnable = true
        if (ownAddressesState == null || ownAddressesState is OwnAddressesState.Pending) {
            return
        }
        completePendingAutoEnable()
    }

    fun onAccountSelected(account: Account) {
        if (selectedAccountSelection.value?.wallets?.account?.id == account.id &&
            ownAddressesState !is OwnAddressesState.Failed
        ) {
            return
        }
        pendingAutoEnable = false
        accountSelections[account.id]?.let(::selectAccount)
    }

    fun onAddressChanged(address: String) {
        pendingAutoEnable = false
        uiState = uiState.copy(
            address = address,
            addressError = null,
            showSaplingPoolWarning = false,
        )
        validateAndUpdate()
    }

    fun onMemoChanged(memo: String) {
        val bytes = memo.toByteArray(Charsets.UTF_8)
        if (bytes.size <= SendSmsNotificationUiState.MAX_MEMO_BYTES) {
            pendingAutoEnable = false
            uiState = uiState.copy(
                memo = memo,
                memoBytesUsed = bytes.size
            )
            validateAndUpdate()
        }
    }

    private fun validateAndUpdate() {
        val selectedItem = currentDisplayWalletItem()
        val requiredCoins = ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC.add(currentFee())
        val validation = validateAddressState(uiState.address)
        val canSend = canSend(selectedItem, validation.error)
        val routingWallet = currentRoutingWallet()

        uiState = uiState.copy(
            selectedWallet = selectedItem,
            requiredCoins = requiredCoins,
            addressError = validation.error,
            showSaplingPoolWarning = validation.showSaplingPoolWarning,
            isSaveEnabled = canSend,
            testAvailability = offlineOperationGate.availabilityFor(routingWallet, canSend)
        )
    }

    private fun validateAddressState(address: String): AddressValidation {
        val trimmed = address.trim()
        if (trimmed.isBlank()) return AddressValidation()

        val selection = selectedAccountSelection.value?.wallets
        val loadedOwn = (ownAddressesState as? OwnAddressesState.Loaded)
            ?.takeIf { it.accountId == selection?.account?.id }
            ?.addresses
        val errorMessage = zcashDuressRecipientErrorRes(trimmed, loadedOwn)?.let(Translator::getString)
            ?: saplingRecipientError(trimmed, selection)
        if (errorMessage != null) return AddressValidation(error = Exception(errorMessage))

        val showWarning = isSaplingOnlyZcashRecipient(trimmed) &&
            selection?.shieldedWallet != null &&
            activeShieldedAdapter(selection.shieldedWallet)?.balanceState !is AdapterState.Synced
        return AddressValidation(showSaplingPoolWarning = showWarning)
    }

    private fun saplingRecipientError(trimmedAddress: String, selection: AccountZecWallets?): String? {
        if (!isSaplingOnlyZcashRecipient(trimmedAddress) || selection == null) return null
        val shieldedWallet = selection.shieldedWallet
            ?: return Translator.getString(Res.string.send_zcash_sapling_pool_closed)
        val adapter = activeShieldedAdapter(shieldedWallet)
        val required = ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC.add(adapter?.fee?.value ?: BigDecimal.ZERO)
        val insufficientSynced = adapter != null &&
            adapter.balanceState is AdapterState.Synced &&
            adapter.balanceData.available < required
        return if (insufficientSynced) {
            Translator.getString(Res.string.send_zcash_sapling_pool_closed)
        } else {
            null
        }
    }

    private fun activeShieldedAdapter(shieldedWallet: Wallet?): ISendZcashAdapter? =
        shieldedWallet?.let { adapterManager.getAdapterForWallet(it) }

    private fun currentRoutingWallet(): Wallet? =
        selectedAccountSelection.value?.wallets?.routingWallet(uiState.address)

    private fun currentDisplayWalletItem(): WalletViewItem? {
        val selection = selectedAccountSelection.value?.wallets ?: return null
        val wallet = selection.displayWallet(uiState.address) ?: return null
        return WalletViewItem(
            accountId = wallet.account.id,
            accountName = wallet.account.name,
            coinCode = wallet.coin.code,
            wallet = wallet
        )
    }

    private fun currentFee(): BigDecimal {
        val routingWallet = currentRoutingWallet() ?: return ZcashAdapter.MINERS_FEE
        val adapter: ISendZcashAdapter? = adapterManager.getAdapterForWallet(routingWallet)
        return adapter?.fee?.value ?: ZcashAdapter.MINERS_FEE
    }

    private fun canSend(selectedItem: WalletViewItem?, addressError: Throwable?): Boolean {
        val accountId = selectedItem?.accountId ?: return false
        val loaded = ownAddressesState as? OwnAddressesState.Loaded ?: return false
        if (loaded.accountId != accountId) return false
        return uiState.isEnabled && uiState.address.isNotBlank() && addressError == null
    }

    private fun isUnchangedSavedConfig(): Boolean {
        val savedId = savedAccountId ?: return false
        val selectedId = selectedAccountSelection.value?.wallets?.account?.id ?: return false
        return selectedId == savedId &&
            savedAddress.isNotBlank() &&
            uiState.address.trim() == savedAddress.trim() &&
            uiState.memo == savedMemo
    }

    private fun canAutoEnablePersistedConfig(): Boolean =
        isUnchangedSavedConfig() && uiState.isSaveEnabled

    fun onSaveClick() {
        validateAndUpdate()
        if (!uiState.isSaveEnabled) return
        val accountId = uiState.selectedWallet?.accountId ?: return
        val trimmedAddress = uiState.address.trim()
        val memo = uiState.memo
        pendingAutoEnable = false

        smsNotificationSettings.saveSmsNotificationConfig(
            level = currentLevel,
            accountId = accountId,
            address = trimmedAddress,
            memo = memo,
            enabled = true,
        )

        savedAccountId = accountId
        savedAddress = trimmedAddress
        savedMemo = memo

        uiState = uiState.copy(address = trimmedAddress, saveSuccess = true)
        validateAndUpdate()
    }

    fun onSaveSuccessShown() {
        uiState = uiState.copy(saveSuccess = false)
    }

    fun onTestSmsClick() {
        validateAndUpdate()
        if (!uiState.isSaveEnabled || !uiState.testAvailability.clickable) return
        val wallet = uiState.selectedWallet?.wallet ?: return
        val trimmedAddress = uiState.address.trim()
        val memo = uiState.memo

        testTransactionJob?.cancel()
        testTransactionJob = viewModelScope.launch {
            uiState = uiState.copy(testResult = TestResult.Syncing)

            val result = withContext(dispatcherProvider.io) {
                sendZecOnDuressUseCase.sendTestTransaction(wallet, trimmedAddress, memo)
            }

            uiState = uiState.copy(
                testResult = when (result) {
                    is SendZecResult.Success -> TestResult.Success
                    is SendZecResult.InsufficientBalance -> TestResult.InsufficientBalance
                    is SendZecResult.ValidationFailed -> TestResult.ValidationFailed(result.localizedError)
                    is SendZecResult.WalletNotFound -> TestResult.Failed("Wallet not found")
                    is SendZecResult.AdapterCreationFailed -> TestResult.Failed("Failed to create adapter")
                    is SendZecResult.TransactionFailed -> TestResult.Failed(result.error)
                }
            )
        }
    }

    fun cancelTestTransaction() {
        testTransactionJob?.cancel()
        testTransactionJob = null
        if (uiState.testResult is TestResult.Syncing) {
            uiState = uiState.copy(testResult = null)
        }
    }

    fun onTestResultShown() {
        uiState = uiState.copy(testResult = null)
    }

    private data class AccountSelection(
        val wallets: AccountZecWallets,
        val attempt: Long,
    )

    private data class AccountZecWallets(
        val account: Account,
        val shieldedWallet: Wallet?,
        val unifiedWallet: Wallet?,
    ) {
        fun routingWallet(address: String): Wallet? =
            if (isSaplingOnlyZcashRecipient(address)) shieldedWallet else (unifiedWallet ?: shieldedWallet)

        fun displayWallet(address: String): Wallet? =
            routingWallet(address) ?: unifiedWallet ?: shieldedWallet
    }

    private sealed interface OwnAddressesState {
        val accountId: String

        data class Pending(override val accountId: String) : OwnAddressesState
        data class Loaded(override val accountId: String, val addresses: Addresses) : OwnAddressesState
        data class Failed(override val accountId: String) : OwnAddressesState
    }

    private data class AddressValidation(
        val error: Throwable? = null,
        val showSaplingPoolWarning: Boolean = false,
    )
}

private val Wallet.addressSpecType: TokenType.AddressSpecType?
    get() = (token.type as? TokenType.AddressSpecTyped)?.type

data class SendSmsNotificationUiState(
    val selectedWallet: WalletViewItem? = null,
    val availableWallets: List<WalletViewItem> = emptyList(),
    val availableAccounts: List<Account> = emptyList(),
    val address: String = "",
    val addressError: Throwable? = null,
    val memo: String = "",
    val memoBytesUsed: Int = 0,
    val requiredCoins: BigDecimal = BigDecimal.ZERO,
    val isSaveEnabled: Boolean = false,
    val testAvailability: OperationAvailability = OperationAvailability.Unavailable,
    val saveSuccess: Boolean = false,
    val testResult: TestResult? = null,
    val isEnabled: Boolean = false,
    val showSaplingPoolWarning: Boolean = false,
) {
    val selectedAccount: Account?
        get() = selectedWallet?.wallet?.account

    companion object {
        const val MAX_MEMO_BYTES = 512
    }
}

data class WalletViewItem(
    val accountId: String,
    val accountName: String,
    val coinCode: String,
    val wallet: Wallet
)

sealed class TestResult {
    data object Syncing : TestResult()
    data object Success : TestResult()
    data object InsufficientBalance : TestResult()
    data class ValidationFailed(val localizedMessage: String) : TestResult()
    data class Failed(val error: String) : TestResult()
}
