package cash.p.terminal.modules.managewallets

import cash.p.terminal.core.usecase.AddMoneroToTrezorAccountUseCase
import cash.p.terminal.ledger.domain.LedgerAppMissingException
import cash.p.terminal.ledger.domain.LedgerKeyRead
import cash.p.terminal.ledger.domain.LedgerScanToAddUseCase
import cash.p.terminal.ledger.domain.LedgerSkippedApp
import cash.p.terminal.ledger.monero.LEDGER_MONERO_APP
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ledger_connect_failed
import cash.p.terminal.resources.ledger_install_app
import cash.p.terminal.resources.platform_not_supported_yet
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareCancelledException
import cash.p.terminal.wallet.monero
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.test.assertFailsWith

class LedgerHardwareWalletKeyProvisionerTest {

    private val addMonero = mockk<AddMoneroToTrezorAccountUseCase>()
    private val accountManager = mockk<IAccountManager>()
    private val ledgerScanToAdd = mockk<LedgerScanToAddUseCase>()
    private val hardwarePublicKeyStorage = mockk<IHardwarePublicKeyStorage>()
    private val account = Account(
        id = ACCOUNT_ID,
        name = "Ledger",
        type = AccountType.LedgerDevice("device-id", "NanoX", "wallet-key"),
        origin = AccountOrigin.Created,
        level = 0,
    )
    private val ethereum = TokenQuery(BlockchainType.Ethereum, TokenType.Native)
    private val storedKeys = listOf(mockk<HardwarePublicKey>())

    private val provisioner = LedgerHardwareWalletKeyProvisioner(
        addMoneroToTrezorAccount = addMonero,
        accountManager = accountManager,
        ledgerScanToAdd = ledgerScanToAdd,
        hardwarePublicKeyStorage = hardwarePublicKeyStorage,
    )

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(Res.string.platform_not_supported_yet) } returns UNSUPPORTED
        every { Translator.getString(Res.string.ledger_install_app, LEDGER_MONERO_APP) } returns INSTALL_MONERO
        every { Translator.getString(Res.string.ledger_connect_failed) } returns CONNECT_FAILED
        every { accountManager.account(ACCOUNT_ID) } returns account
        coEvery { hardwarePublicKeyStorage.getAllPublicKeys(ACCOUNT_ID) } returns storedKeys
        coEvery { addMonero.provision(account) } returns account
    }

    @After
    fun tearDown() {
        unmockkObject(Translator)
    }

    @Test
    fun provisionPublicKeys_nonLedgerAccount_returnsUnsupportedFailure() = runTest {
        val trezor = account.copy(type = AccountType.TrezorDevice("d", "T3T1", "2.8.10", "key"))

        val result = provisioner.provisionPublicKeys(trezor, listOf(ethereum), moneroRestoreHeight = null)

        assertEquals(UNSUPPORTED, (result as ProvisionResult.Failed).message)
        coVerify(exactly = 0) { ledgerScanToAdd.scan(any(), any()) }
    }

    @Test
    fun provisionPublicKeys_moneroRequestedAndReady_provisionsMoneroAndReturnsKeys() = runTest {
        val refreshed = account.copy(name = "Refreshed")
        every { accountManager.account(ACCOUNT_ID) } returns refreshed
        coEvery { addMonero.provision(refreshed) } returns refreshed
        coEvery { ledgerScanToAdd.scan(listOf(TokenQuery.monero), ACCOUNT_ID) } returns
            LedgerKeyRead(emptyList(), emptyList())

        val result = provisioner.provisionPublicKeys(account, listOf(TokenQuery.monero), moneroRestoreHeight = null)

        val success = result as ProvisionResult.Success
        assertEquals(storedKeys, success.keys)
        assertSame(refreshed, success.account)
        assertTrue(success.moneroReady)
        coVerify(exactly = 1) { addMonero.provision(refreshed) }
    }

    @Test
    fun provisionPublicKeys_moneroSkipped_skipsProvisionAndReportsMoneroNotReady() = runTest {
        coEvery { ledgerScanToAdd.scan(listOf(TokenQuery.monero), ACCOUNT_ID) } returns LedgerKeyRead(
            emptyList(),
            listOf(LedgerSkippedApp(LEDGER_MONERO_APP, LedgerAppMissingException(LEDGER_MONERO_APP))),
        )

        val result = provisioner.provisionPublicKeys(account, listOf(TokenQuery.monero), moneroRestoreHeight = null)

        val success = result as ProvisionResult.Success
        assertFalse(success.moneroReady)
        assertEquals(INSTALL_MONERO, success.notFoundMessage)
        coVerify(exactly = 0) { addMonero.provision(any()) }
    }

    @Test
    fun provisionPublicKeys_hardwareCancelled_returnsCancelled() = runTest {
        coEvery { ledgerScanToAdd.scan(listOf(ethereum), ACCOUNT_ID) } throws HardwareCancelledException("cancelled")

        val result = provisioner.provisionPublicKeys(account, listOf(ethereum), moneroRestoreHeight = null)

        assertSame(ProvisionResult.Cancelled, result)
    }

    @Test
    fun provisionPublicKeys_coroutineCancelled_rethrows() = runTest {
        coEvery { ledgerScanToAdd.scan(listOf(ethereum), ACCOUNT_ID) } throws CancellationException("cancel")

        assertFailsWith<CancellationException> {
            provisioner.provisionPublicKeys(account, listOf(ethereum), moneroRestoreHeight = null)
        }
    }

    @Test
    fun provisionPublicKeys_unexpectedFailure_returnsLedgerErrorMessage() = runTest {
        coEvery { ledgerScanToAdd.scan(listOf(ethereum), ACCOUNT_ID) } throws IllegalStateException("boom")

        val result = provisioner.provisionPublicKeys(account, listOf(ethereum), moneroRestoreHeight = null)

        assertEquals(CONNECT_FAILED, (result as ProvisionResult.Failed).message)
    }

    private companion object {
        const val ACCOUNT_ID = "ledger-account"
        const val UNSUPPORTED = "unsupported"
        const val INSTALL_MONERO = "install-monero"
        const val CONNECT_FAILED = "connect-failed"
    }
}
