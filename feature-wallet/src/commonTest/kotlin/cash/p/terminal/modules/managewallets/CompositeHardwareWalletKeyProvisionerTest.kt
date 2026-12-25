package cash.p.terminal.modules.managewallets

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.platform_not_supported_yet
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class CompositeHardwareWalletKeyProvisionerTest {

    private val trezorProvisioner = mockk<HardwareWalletKeyProvisioner>()
    private val ledgerProvisioner = mockk<HardwareWalletKeyProvisioner>()
    private val queries = listOf(TokenQuery(BlockchainType.Ethereum, TokenType.Native))
    private val composite = CompositeHardwareWalletKeyProvisioner(
        mapOf(
            AccountType.TrezorDevice::class to trezorProvisioner,
            AccountType.LedgerDevice::class to ledgerProvisioner,
        ),
    )

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(Res.string.platform_not_supported_yet) } returns UNSUPPORTED
    }

    @After
    fun tearDown() {
        unmockkObject(Translator)
    }

    @Test
    fun provisionPublicKeys_registeredType_delegatesToMatchingProvisioner() = runTest {
        val account = account(AccountType.LedgerDevice("d", "NanoX", "key"))
        val expected = ProvisionResult.Success(emptyList(), account)
        coEvery { ledgerProvisioner.provisionPublicKeys(account, queries, 42L) } returns expected

        val result = composite.provisionPublicKeys(account, queries, 42L)

        assertSame(expected, result)
        coVerify(exactly = 0) { trezorProvisioner.provisionPublicKeys(any(), any(), any()) }
    }

    @Test
    fun provisionPublicKeys_unregisteredType_returnsUnsupportedFailure() = runTest {
        val account = account(AccountType.HardwareCard("card-1", 0, "wallet-key", 0))

        val result = composite.provisionPublicKeys(account, queries, moneroRestoreHeight = null)

        assertEquals(UNSUPPORTED, (result as ProvisionResult.Failed).message)
        coVerify(exactly = 0) { trezorProvisioner.provisionPublicKeys(any(), any(), any()) }
        coVerify(exactly = 0) { ledgerProvisioner.provisionPublicKeys(any(), any(), any()) }
    }

    private fun account(type: AccountType) = Account(
        id = "account-id",
        name = "Wallet",
        type = type,
        origin = AccountOrigin.Created,
        level = 0,
    )

    private companion object {
        const val UNSUPPORTED = "unsupported"
    }
}
