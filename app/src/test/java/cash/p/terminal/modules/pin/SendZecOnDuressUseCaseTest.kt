package cash.p.terminal.modules.pin

import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.AdapterStoppedException
import cash.p.terminal.wallet.entities.TokenType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SendZecOnDuressUseCaseTest : SendZecOnDuressUseCaseTestFixture() {

    // region sendIfEnabled Early Exit

    @Test
    fun sendIfEnabled_userLevel0_doesNothing() {
        useCase.sendIfEnabled(userLevel = 0)
        testScope.advanceUntilIdle()

        verify(exactly = 0) { smsNotificationSettings.getSmsNotificationAccountId(any()) }
    }

    @Test
    fun sendIfEnabled_userLevelNegative_doesNothing() {
        useCase.sendIfEnabled(userLevel = -1)
        testScope.advanceUntilIdle()

        verify(exactly = 0) { smsNotificationSettings.getSmsNotificationAccountId(any()) }
    }

    @Test
    fun sendIfEnabled_notificationDisabled_doesNotSend() {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        stubSmsNotificationSettings(level = 0)
        stubWalletLookup(account, wallet)
        stubExistingAdapter(wallet, adapter)
        every { smsNotificationSettings.getSmsNotificationEnabled(0) } returns false

        useCase.sendIfEnabled(userLevel = 1)
        testScope.advanceUntilIdle()

        coVerify(exactly = 0) { accountsStorage.loadAccount(any()) }
        coVerify(exactly = 0) { adapter.send(any(), any(), any()) }
    }

    @Test
    fun sendIfEnabled_accountIdNull_doesNothing() {
        every { smsNotificationSettings.getSmsNotificationAccountId(0) } returns null

        useCase.sendIfEnabled(userLevel = 1)
        testScope.advanceUntilIdle()

        verify { smsNotificationSettings.getSmsNotificationAccountId(0) }
        verify(exactly = 0) { smsNotificationSettings.getSmsNotificationAddress(any()) }
    }

    @Test
    fun sendIfEnabled_addressNull_doesNothing() {
        every { smsNotificationSettings.getSmsNotificationAccountId(0) } returns "account-123"
        every { smsNotificationSettings.getSmsNotificationAddress(0) } returns null

        useCase.sendIfEnabled(userLevel = 1)
        testScope.advanceUntilIdle()

        verify { smsNotificationSettings.getSmsNotificationAddress(0) }
        coVerify(exactly = 0) { accountsStorage.loadAccount(any()) }
    }

    // endregion

    // region sendIfEnabled Transaction Flow

    @Test
    fun sendIfEnabled_allConditionsMet_sendsTransaction() {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        stubSmsNotificationSettings(level = 0)
        stubWalletLookup(account, wallet)
        stubExistingAdapter(wallet, adapter)

        useCase.sendIfEnabled(userLevel = 1)
        testScope.advanceUntilIdle()

        coVerify { adapter.send(any(), SAPLING_RECIPIENT, "test memo") }
    }

    @Test
    fun sendIfEnabled_memoNull_sendsWithEmptyMemo() {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        every { smsNotificationSettings.getSmsNotificationAccountId(0) } returns "account-123"
        every { smsNotificationSettings.getSmsNotificationAddress(0) } returns SAPLING_RECIPIENT
        every { smsNotificationSettings.getSmsNotificationMemo(0) } returns null
        stubWalletLookup(account, wallet)
        stubExistingAdapter(wallet, adapter)

        useCase.sendIfEnabled(userLevel = 1)
        testScope.advanceUntilIdle()

        coVerify { adapter.send(any(), SAPLING_RECIPIENT, "") }
    }

    @Test
    fun sendIfEnabled_exceptionDuringSend_doesNotCrash() {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)
        coEvery { adapter.send(any(), any(), any()) } throws RuntimeException("Send failed")

        stubSmsNotificationSettings(level = 0)
        stubWalletLookup(account, wallet)
        stubExistingAdapter(wallet, adapter)

        useCase.sendIfEnabled(userLevel = 1)
        testScope.advanceUntilIdle()
    }

    @Test
    fun sendIfEnabled_walletNotFound_doesNotCrash() {
        every { smsNotificationSettings.getSmsNotificationAccountId(0) } returns "account-123"
        every { smsNotificationSettings.getSmsNotificationAddress(0) } returns SAPLING_RECIPIENT
        every { smsNotificationSettings.getSmsNotificationMemo(0) } returns "memo"
        coEvery { accountsStorage.loadAccount("account-123") } returns null

        useCase.sendIfEnabled(userLevel = 1)
        testScope.advanceUntilIdle()

        coVerify { accountsStorage.loadAccount("account-123") }
    }

    // endregion

    // region sendTestTransaction

    @Test
    fun sendTestTransaction_insufficientBalance_returnsInsufficientBalance() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(balance = BigDecimal("0.00001"), synced = true)

        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.InsufficientBalance, result)
    }

    @Test
    fun sendTestTransaction_sendSucceeds_returnsSuccess() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.Success, result)
    }

    @Test
    fun sendTestTransaction_sendThrows_returnsTransactionFailed() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)
        coEvery { adapter.send(any(), any(), any()) } throws RuntimeException("Network error")

        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.TransactionFailed("Network error"), result)
    }

    // endregion

    // region Adapter Selection & Sync Racing

    @Test
    fun sendTransaction_onlyShieldedExists_usesShielded() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val shieldedAdapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        stubWalletLookupForTestTransaction(account, wallet, listOf(wallet))
        stubSingleExistingAdapter(wallet, shieldedAdapter, TokenType.AddressSpecType.Shielded)

        val result = useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        assertEquals(SendZecResult.Success, result)
        coVerify { shieldedAdapter.send(any(), any(), any()) }
    }

    @Test
    fun sendTransaction_onlyUnifiedExists_usesUnified() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val unifiedAdapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        stubWalletLookupForTestTransaction(account, wallet, listOf(wallet))
        stubSingleExistingAdapter(wallet, unifiedAdapter, TokenType.AddressSpecType.Unified)

        val result = useCase.sendTestTransaction(wallet, UNIFIED_RECIPIENT, "memo")

        assertEquals(SendZecResult.Success, result)
        coVerify { unifiedAdapter.send(any(), any(), any()) }
    }

    @Test
    fun raceAdapters_allSyncedNoBalance_returnsInsufficientBalance() = runTest {
        val account = createTestAccount()
        val shieldedWallet = createTestWallet(account, TokenType.AddressSpecType.Shielded)
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val shieldedAdapter = createMockAdapter(balance = BigDecimal("0.00001"), synced = true)
        val unifiedAdapter = createMockAdapter(balance = BigDecimal("0.00002"), synced = true)

        stubWalletLookupForTestTransaction(account, shieldedWallet, listOf(shieldedWallet, unifiedWallet))
        stubBothExistingAdapters(shieldedWallet, shieldedAdapter, unifiedAdapter)

        val result = useCase.sendTestTransaction(shieldedWallet, UNIFIED_RECIPIENT, "memo")

        assertEquals(SendZecResult.InsufficientBalance, result)
        coVerify(exactly = 0) { shieldedAdapter.send(any(), any(), any()) }
        coVerify(exactly = 0) { unifiedAdapter.send(any(), any(), any()) }
    }

    @Test
    fun raceAdapters_firstHasBalance_usesFirstAdapter() = runTest {
        val account = createTestAccount()
        val shieldedWallet = createTestWallet(account, TokenType.AddressSpecType.Shielded)
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val shieldedAdapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)
        val unifiedAdapter = createMockAdapter(balance = BigDecimal("0.00001"), synced = true)

        stubWalletLookupForTestTransaction(account, shieldedWallet, listOf(shieldedWallet, unifiedWallet))
        stubBothExistingAdapters(shieldedWallet, shieldedAdapter, unifiedAdapter)

        val result = useCase.sendTestTransaction(shieldedWallet, UNIFIED_RECIPIENT, "memo")

        assertEquals(SendZecResult.Success, result)
        coVerify(exactly = 1) { shieldedAdapter.send(any(), any(), any()) }
        coVerify(exactly = 0) { unifiedAdapter.send(any(), any(), any()) }
    }

    @Test
    fun raceAdapters_secondHasBalance_usesSecondAdapter() = runTest {
        val account = createTestAccount()
        val shieldedWallet = createTestWallet(account, TokenType.AddressSpecType.Shielded)
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val shieldedAdapter = createMockAdapter(balance = BigDecimal("0.00001"), synced = true)
        val unifiedAdapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        stubWalletLookupForTestTransaction(account, shieldedWallet, listOf(shieldedWallet, unifiedWallet))
        stubBothExistingAdapters(shieldedWallet, shieldedAdapter, unifiedAdapter)

        val result = useCase.sendTestTransaction(shieldedWallet, UNIFIED_RECIPIENT, "memo")

        assertEquals(SendZecResult.Success, result)
        coVerify(exactly = 0) { shieldedAdapter.send(any(), any(), any()) }
        coVerify(exactly = 1) { unifiedAdapter.send(any(), any(), any()) }
    }

    @Test
    fun raceAdapters_bothHaveBalance_usesOneAdapter() = runTest {
        val account = createTestAccount()
        val shieldedWallet = createTestWallet(account, TokenType.AddressSpecType.Shielded)
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val shieldedAdapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)
        val unifiedAdapter = createMockAdapter(balance = BigDecimal("2.0"), synced = true)

        stubWalletLookupForTestTransaction(account, shieldedWallet, listOf(shieldedWallet, unifiedWallet))
        stubBothExistingAdapters(shieldedWallet, shieldedAdapter, unifiedAdapter)

        val result = useCase.sendTestTransaction(shieldedWallet, UNIFIED_RECIPIENT, "memo")

        assertEquals(SendZecResult.Success, result)
        val shieldedCalled = try {
            coVerify(exactly = 1) { shieldedAdapter.send(any(), any(), any()) }
            true
        } catch (_: AssertionError) {
            false
        }
        val unifiedCalled = try {
            coVerify(exactly = 1) { unifiedAdapter.send(any(), any(), any()) }
            true
        } catch (_: AssertionError) {
            false
        }
        assert(shieldedCalled xor unifiedCalled) { "Exactly one adapter should be used to send" }
    }

    @Test
    fun waitForSync_adapterStopped_raceFailsAndCleansUp() = runTest {
        val account = createTestAccount()
        val shieldedWallet = createTestWallet(account, TokenType.AddressSpecType.Shielded)
        val unifiedWallet = createTestWallet(account, TokenType.AddressSpecType.Unified)
        val shieldedAdapter = createMockAdapter(synced = false)
        val unifiedAdapter = createMockAdapter(synced = false)
        listOf(shieldedAdapter, unifiedAdapter).forEach {
            every { it.balanceState } returns AdapterState.NotSynced(AdapterStoppedException())
        }
        stubWalletLookupForTestTransaction(account, shieldedWallet, listOf(shieldedWallet, unifiedWallet))
        stubCreatedAdapters(shieldedWallet, shieldedAdapter, unifiedAdapter)

        val result = useCase.sendTestTransaction(shieldedWallet, UNIFIED_RECIPIENT, "memo")

        assertEquals(SendZecResult.InsufficientBalance, result)
        listOf(shieldedAdapter, unifiedAdapter).forEach {
            verify(exactly = 1) { it.stop() }
            coVerify(exactly = 0) { it.send(any(), any(), any()) }
        }
    }

    @Test
    fun cleanup_existingAdapters_doesNotStopThem() = runTest {
        val account = createTestAccount()
        val wallet = createTestWallet(account)
        val adapter = createMockAdapter(balance = BigDecimal("1.0"), synced = true)

        stubWalletLookupForTestTransaction(account, wallet)
        stubExistingAdapter(wallet, adapter)

        useCase.sendTestTransaction(wallet, SAPLING_RECIPIENT, "memo")

        verify(exactly = 0) { adapter.stop() }
    }

    // endregion
}
