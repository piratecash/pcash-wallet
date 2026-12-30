package cash.p.terminal.modules.pin

import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.AdapterStoppedException
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import cash.p.zcash.BroadcastResult
import cash.p.zcash.BroadcastStatus
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import cash.p.zcash.saplingOnlyAddress
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import io.horizontalsystems.core.ISmsNotificationSettings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SendZecOnDuressUseCaseNu8Test : SendZecOnDuressUseCaseTestFixture() {

    @Test
    fun sendIfEnabled_savedUntrimmedAddress_trimsAddressBeforeRoutingAndSend() {
        val account = createTestAccount()
        val wallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        every { smsNotificationSettings.getSmsNotificationAccountId(0) } returns "account-123"
        every { smsNotificationSettings.getSmsNotificationAddress(0) } returns "  $UNIFIED_RECIPIENT\n"
        every { smsNotificationSettings.getSmsNotificationMemo(0) } returns "test memo"
        stubWalletLookup(account, wallet)
        stubSingleExistingAdapter(wallet, adapter, TokenType.AddressSpecType.Unified)

        useCase.sendIfEnabled(userLevel = 1)
        testScope.advanceUntilIdle()

        coVerify { adapter.validate(UNIFIED_RECIPIENT) }
        coVerify { adapter.send(any(), UNIFIED_RECIPIENT, "test memo") }
    }

    @Test
    fun sendIfEnabled_nonSuccessResult_logsPrivacySafeOutcomeWithoutSensitiveData() {
        val account = createTestAccount(id = "account-secret-id")
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val sensitiveMemo = "duress-secret-memo"
        val warnings = mutableListOf<String>()
        val previousWriters = Logger.config.logWriterList
        Logger.setLogWriters(object : LogWriter() {
            override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
                if (severity == Severity.Warn || severity == Severity.Error) warnings += message
            }
        })
        try {
            every { smsNotificationSettings.getSmsNotificationAccountId(0) } returns "account-secret-id"
            every { smsNotificationSettings.getSmsNotificationAddress(0) } returns SAPLING_RECIPIENT
            every { smsNotificationSettings.getSmsNotificationMemo(0) } returns sensitiveMemo
            coEvery { accountsStorage.loadAccount("account-secret-id") } returns account
            coEvery { walletManager.getWallets(account) } returns listOf(unifiedWallet)
            every { accountManager.activeAccount } returns createTestAccount(id = "other-account")

            useCase.sendIfEnabled(userLevel = 1)
            testScope.advanceUntilIdle()
        } finally {
            Logger.setLogWriters(previousWriters)
        }

        assertTrue(warnings.any { "Duress send did not succeed result=ValidationFailed" in it })
        warnings.forEach { line ->
            assertFalse("account-secret-id" in line)
            assertFalse(SAPLING_RECIPIENT in line)
            assertFalse(sensitiveMemo in line)
        }
    }

    @Test
    fun sendTestTransaction_smallValidSaplingBalanceViaEstimateFeeFallback_succeeds() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(
            balance = BigDecimal("0.00005"),
            availableBalance = BigDecimal("0.0002"),
            synced = true,
        )
        coEvery {
            adapter.estimateFee(ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC, SAPLING_RECIPIENT, "memo")
        } returns ZcashFeeEstimate.Planned(BigDecimal("0.00005"))

        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.Success, result)
        coVerify { adapter.estimateFee(ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC, SAPLING_RECIPIENT, "memo") }
        coVerify { adapter.send(ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC, SAPLING_RECIPIENT, "memo") }
    }

    @Test
    fun sendTestTransaction_nodePausesSapling_saysTheTransferIsQueued() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)
        coEvery { adapter.send(any(), any(), any()) } returns BroadcastResult(
            errorCode = 0,
            message = "txid",
            status = BroadcastStatus.QUEUED,
            saplingFrozen = true,
        )
        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.ValidationFailed("zcash_sapling_paused_queued"), result)
    }

    @Test
    fun sendTestTransaction_invalidSelfPqOrTransparentRecipient_rejectsBeforeAdapterSync() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        stubWalletLookupForTestTransaction(account, wallet)

        assertEquals(
            SendZecResult.ValidationFailed("SwapSettings_Error_InvalidAddress"),
            useCase.sendTestTransaction(wallet, "not-an-address", "memo"),
        )

        every { ZcashSdk.addressKind(PQ_RECIPIENT, any()) } returns ZcashAddressKind.POST_QUANTUM
        assertEquals(
            SendZecResult.ValidationFailed("zcash_duress_post_quantum_recipient"),
            useCase.sendTestTransaction(wallet, PQ_RECIPIENT, "memo"),
        )

        assertEquals(
            SendZecResult.ValidationFailed("send_sms_transparent_address_not_allowed"),
            useCase.sendTestTransaction(wallet, "t1transparent", "memo"),
        )

        assertEquals(
            SendZecResult.ValidationFailed("send_sms_transparent_address_not_allowed"),
            useCase.sendTestTransaction(wallet, "tex1recipient", "memo"),
        )

        assertEquals(
            SendZecResult.ValidationFailed("send_sms_same_wallet_error"),
            useCase.sendTestTransaction(wallet, OWN_ADDRESSES.sapling.orEmpty().uppercase(), "memo"),
        )

        every { ZcashSdk.saplingOnlyAddress(SAPLING_ONLY_UA, any()) } returns OWN_ADDRESSES.sapling
        assertEquals(
            SendZecResult.ValidationFailed("send_sms_same_wallet_error"),
            useCase.sendTestTransaction(wallet, SAPLING_ONLY_UA, "memo"),
        )

        coVerify(exactly = 0) { adapterManager.getAdapterForWallet<ISendZcashAdapter>(any()) }
        coVerify(exactly = 0) { adapterManager.awaitAdapterForWallet<ISendZcashAdapter>(any(), any()) }
        coVerify(exactly = 0) { adapterFactory.getAdapterOrNull(any(), any()) }
    }

    @Test
    fun sendTestTransaction_saplingRecipientWithBothWallets_neverUsesFundedUnified() = runTest {
        val account = createTestAccount()
        val shieldedWallet = createTestWallet(account, TokenType.AddressSpecType.Shielded)
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val shieldedAdapter = createMockAdapter(balance = BigDecimal("0.00001"), synced = true)
        val unifiedAdapter = createMockAdapter(balance = BigDecimal("10.0"), synced = true)

        stubWalletLookupForTestTransaction(account, shieldedWallet, listOf(shieldedWallet, unifiedWallet))
        stubBothExistingAdapters(shieldedWallet, shieldedAdapter, unifiedAdapter)

        val result = useCase.sendTestTransaction(shieldedWallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.InsufficientBalance, result)
        coVerify(exactly = 0) { unifiedAdapter.send(any(), any(), any()) }
        coVerify(exactly = 0) { shieldedAdapter.send(any(), any(), any()) }
    }

    @Test
    fun sendTestTransaction_saplingRecipientUnifiedActiveOnly_createsDetachedShielded() = runTest {
        val account = createTestAccount()
        val shieldedWallet = createTestWallet(account, TokenType.AddressSpecType.Shielded)
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val shieldedAdapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)
        val unifiedAdapter = createMockAdapter(balance = BigDecimal("10.0"), synced = true)

        stubWalletLookupForTestTransaction(account, shieldedWallet, listOf(shieldedWallet, unifiedWallet))
        stubSingleExistingAdapter(shieldedWallet, unifiedAdapter, TokenType.AddressSpecType.Unified)
        coEvery { adapterFactory.getAdapterOrNull(any(), any()) } answers {
            val type = (firstArg<Wallet>().token.type as TokenType.AddressSpecTyped).type
            if (type == TokenType.AddressSpecType.Shielded) shieldedAdapter as IAdapter else null
        }

        val result = useCase.sendTestTransaction(shieldedWallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.Success, result)
        coVerify(exactly = 1) { shieldedAdapter.send(any(), SAPLING_RECIPIENT, "memo") }
        coVerify(exactly = 0) { unifiedAdapter.send(any(), any(), any()) }
        verify(exactly = 1) { shieldedAdapter.stop() }
    }

    @Test
    fun sendTestTransaction_saplingRecipientUnifiedOnlyAccount_returnsValidationFailed() = runTest {
        val account = createTestAccount()
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)

        stubWalletLookupForTestTransaction(account, unifiedWallet, listOf(unifiedWallet))

        val legacyResult = useCase.sendTestTransaction(unifiedWallet, SAPLING_RECIPIENT, "memo")
        val uaResult = useCase.sendTestTransaction(unifiedWallet, SAPLING_ONLY_UA, "memo")

        assertEquals(SendZecResult.ValidationFailed("send_zcash_sapling_pool_closed"), legacyResult)
        assertEquals(SendZecResult.ValidationFailed("send_zcash_sapling_pool_closed"), uaResult)
        coVerify(exactly = 0) { adapterFactory.getAdapterOrNull(any(), any()) }
    }

    @Test
    fun sendTestTransaction_unifiedRecipientExistingInsufficient_createsDetachedSecondAdapter() = runTest {
        val account = createTestAccount()
        val shieldedWallet = createTestWallet(account, TokenType.AddressSpecType.Shielded)
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val unifiedAdapter = createMockAdapter(balance = BigDecimal("0.00001"), synced = true)
        val detachedShielded = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        stubWalletLookupForTestTransaction(account, unifiedWallet, listOf(shieldedWallet, unifiedWallet))
        stubSingleExistingAdapter(unifiedWallet, unifiedAdapter, TokenType.AddressSpecType.Unified)
        coEvery { adapterFactory.getAdapterOrNull(any(), any()) } answers {
            val type = (firstArg<Wallet>().token.type as TokenType.AddressSpecTyped).type
            if (type == TokenType.AddressSpecType.Shielded) detachedShielded as IAdapter else null
        }

        val result = useCase.sendTestTransaction(unifiedWallet, UNIFIED_RECIPIENT, "memo")

        assertEquals(SendZecResult.Success, result)
        coVerify(exactly = 1) { detachedShielded.send(any(), UNIFIED_RECIPIENT, "memo") }
        coVerify(exactly = 0) { unifiedAdapter.send(any(), any(), any()) }
        verify(exactly = 1) { detachedShielded.stop() }
    }

    @Test
    fun sendTestTransaction_ownershipDerivationThrows_failsClosedWithAdapterCreationFailed() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        coEvery { zcashAddressDeriver.addresses(any()) } throws IllegalStateException("jni failure")
        stubWalletLookupForTestTransaction(account, wallet)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.AdapterCreationFailed, result)
        coVerify(exactly = 0) { adapterManager.awaitAdapterForWallet<ISendZcashAdapter>(any(), any()) }
        coVerify(exactly = 0) { adapterFactory.getAdapterOrNull(any(), any()) }
    }

    @Test
    fun sendTestTransaction_transientNotSyncedThenRecoversToSynced_waitsAndSucceeds() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val syncFlow = MutableSharedFlow<Unit>(replay = 0)
        var currentState: AdapterState = AdapterState.NotSynced(RuntimeException("transient error"))
        val adapter = mockk<ISendZcashAdapter>(relaxed = true) {
            every { balanceState } answers { currentState }
            every { balanceStateUpdatedFlow } returns syncFlow
            every { maxSpendableBalance } returns BigDecimal("1.0")
            every { fee } returns MutableStateFlow(BigDecimal("0.0001"))
            coEvery { validate(any()) } returns ZcashAdapter.ZCashAddressType.Unified
            coEvery { send(any(), any(), any()) } returns BroadcastResult(errorCode = 0, message = "a".repeat(64))
        }
        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val recoverer = launch {
            while (syncFlow.subscriptionCount.value == 0) {
                delay(1)
            }
            currentState = AdapterState.Synced
            syncFlow.emit(Unit)
        }

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")
        recoverer.join()

        assertEquals(SendZecResult.Success, result)
        coVerify(exactly = 1) { adapter.send(any(), SAPLING_RECIPIENT, "memo") }
    }

    @Test
    fun sendTestTransaction_adapterStopped_terminatesWithoutHanging() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(synced = false)
        every { adapter.balanceState } returns AdapterState.NotSynced(AdapterStoppedException())
        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.InsufficientBalance, result)
        coVerify(exactly = 0) { adapter.send(any(), any(), any()) }
    }

    @Test
    fun sendTestTransaction_availableSufficientEstimateUnavailable_returnsTechnicalFailure() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(
            balance = BigDecimal("0.00005"),
            availableBalance = BigDecimal("0.0002"),
            synced = true,
        )
        coEvery {
            adapter.estimateFee(ISmsNotificationSettings.AMOUNT_TO_SEND_ZEC, SAPLING_RECIPIENT, "memo")
        } returns ZcashFeeEstimate.Unavailable
        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.TransactionFailed("Fee estimation unavailable"), result)
        coVerify(exactly = 0) { adapter.send(any(), any(), any()) }
    }

    @Test
    fun sendTestTransaction_balanceDropsBetweenRaceAndSend_rechecksFreshAndAbortsSend() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        var validationCalls = 0
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)
        coEvery { adapter.validate(SAPLING_RECIPIENT) } answers {
            validationCalls++
            if (validationCalls >= 2) {
                every { adapter.maxSpendableBalance } returns BigDecimal("0.00001")
                every { adapter.balanceData } returns BalanceData(available = BigDecimal("0.00001"))
            }
            ZcashAdapter.ZCashAddressType.Unified
        }
        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.InsufficientBalance, result)
        coVerify(exactly = 0) { adapter.send(any(), any(), any()) }
    }

    @Test
    fun sendTestTransaction_nonReplayingFlowTransitionsToSynced_raceReceivesUpdateAndSends() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val nonReplayingFlow = MutableSharedFlow<Unit>(replay = 0)
        var currentState: AdapterState = AdapterState.Syncing()
        val adapter = mockk<ISendZcashAdapter>(relaxed = true) {
            every { balanceState } answers { currentState }
            every { balanceStateUpdatedFlow } returns nonReplayingFlow
            every { maxSpendableBalance } returns BigDecimal("1.0")
            every { fee } returns MutableStateFlow(BigDecimal("0.0001"))
            coEvery { validate(any()) } returns ZcashAdapter.ZCashAddressType.Unified
            coEvery { send(any(), any(), any()) } returns BroadcastResult(errorCode = 0, message = "a".repeat(64))
        }
        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val updater = launch {
            while (nonReplayingFlow.subscriptionCount.value == 0) {
                delay(1)
            }
            currentState = AdapterState.Synced
            nonReplayingFlow.emit(Unit)
        }

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")
        updater.join()

        assertEquals(SendZecResult.Success, result)
        coVerify(exactly = 1) { adapter.send(any(), SAPLING_RECIPIENT, "memo") }
    }
}
