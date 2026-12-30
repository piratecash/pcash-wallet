package cash.p.terminal.core.managers

import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import cash.p.terminal.network.pirate.data.entity.SdkFlags
import cash.p.terminal.network.pirate.data.entity.ZcashFlags
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SaplingPauseWarningProviderTest {

    private val flags = MutableStateFlow(FeatureFlags())
    private val hasBalance = MutableStateFlow(true)
    private val adapters = mutableMapOf<Wallet, ZcashAdapter>()
    private val adapterManager = mockk<IAdapterManager> {
        every { getAdapterForWallet<ZcashAdapter>(any()) } answers { adapters[firstArg()] }
    }
    private val provider = SaplingPauseWarningProvider(
        mockk { every { flags } returns this@SaplingPauseWarningProviderTest.flags },
        adapterManager,
    )
    private val wallets = MutableStateFlow(emptyList<Wallet>())

    @Test
    fun warningFlow_saplingBalance_warnsWithTheServersDay() = runTest {
        setPauseDate("2027-02-01")

        val warnings = collectWarnings(zcashWallet("a", hasBalance))

        assertEquals(SaplingPauseWarning("a", utcDay("2027-02-01"), keyOnly = false), warnings.last())
    }

    @Test
    fun warningFlow_balanceLeavesAndReturns_followsIt() = runTest {
        val warnings = collectWarnings(zcashWallet("a", hasBalance))

        hasBalance.value = false
        assertNull(warnings.last())

        hasBalance.value = true
        assertEquals(DEFAULT_DAY, warnings.last()?.day)
    }

    @Test
    fun warningFlow_dateMovedThenCalledOff_updatesWhileCollected() = runTest {
        val warnings = collectWarnings(zcashWallet("a", hasBalance))

        setPauseDate("2027-03-15")
        assertEquals(utcDay("2027-03-15"), warnings.last()?.day)

        setPauseDate(null)
        assertNull(warnings.last())
    }

    @Test
    fun warningFlow_unusableDate_fallsBackToTheDefaultDay() = runTest {
        val warnings = collectWarnings(zcashWallet("a", hasBalance))

        for (date in listOf("2027-02-30", "12.01.2028", "", "2028-01-12T10:00:00Z")) {
            setPauseDate("2027-03-15")
            setPauseDate(date)
            assertEquals(date, DEFAULT_DAY, warnings.last()?.day)
        }
    }

    @Test
    fun warningFlow_accountMadeFromAKey_isKeyOnly() = runTest {
        for (type in listOf(AccountType.ZCashSaplingKey("key"), AccountType.ZCashUfvKey("key"))) {
            val warnings = collectWarnings(zcashWallet("a", hasBalance, type))

            assertEquals(type.toString(), true, warnings.last()?.keyOnly)
        }
    }

    @Test
    fun warningFlow_otherCoinsAndWalletsWithoutAdapter_areSkipped() = runTest {
        val bitcoin = wallet("a", BlockchainType.Bitcoin)
        val notReady = wallet("a", BlockchainType.Zcash)
        val warnings = collectWarnings(bitcoin, notReady)
        assertNull(warnings.last())

        wallets.value = listOf(bitcoin, notReady, zcashWallet("a", hasBalance))
        assertEquals("a", warnings.last()?.accountId)
    }

    @Test
    fun warningFlow_accountSwitchedOrAdapterReplaced_followsTheNewAdapter() = runTest {
        val first = zcashWallet("a", hasBalance)
        val warnings = collectWarnings(first)

        val otherBalance = MutableStateFlow(false)
        val second = zcashWallet("b", otherBalance)
        wallets.value = listOf(second)
        assertNull(warnings.last())

        val rescannedBalance = MutableStateFlow(true)
        adapters[second] = adapter(rescannedBalance)
        wallets.value = listOf(second, wallet("b", BlockchainType.Bitcoin))
        assertEquals("b", warnings.last()?.accountId)
    }

    private fun TestScope.collectWarnings(vararg initial: Wallet): List<SaplingPauseWarning?> {
        wallets.value = initial.toList()
        val warnings = mutableListOf<SaplingPauseWarning?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            provider.warningFlow(wallets).toList(warnings)
        }
        return warnings
    }

    private fun setPauseDate(date: String?) {
        flags.value = FeatureFlags(sdk = SdkFlags(ZcashFlags(saplingPauseDate = date)))
    }

    private fun zcashWallet(
        accountId: String,
        balance: MutableStateFlow<Boolean>,
        type: AccountType = mockk<AccountType.Mnemonic>(),
    ) = wallet(accountId, BlockchainType.Zcash, type).also { adapters[it] = adapter(balance) }

    private fun adapter(balance: MutableStateFlow<Boolean>) =
        mockk<ZcashAdapter> { every { hasSaplingBalanceFlow } returns balance }

    private fun wallet(
        accountId: String,
        blockchain: BlockchainType,
        type: AccountType = mockk<AccountType.Mnemonic>(),
    ) = mockk<Wallet> {
        every { account.id } returns accountId
        every { account.type } returns type
        every { token.blockchainType } returns blockchain
    }

    private companion object {
        val DEFAULT_DAY = utcDay("2027-01-12")

        fun utcDay(date: String) = Instant.parse("${date}T00:00:00Z")
    }
}
