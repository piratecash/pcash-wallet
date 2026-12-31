package cash.p.terminal.modules.managewallets

import cash.p.terminal.core.AccountTokenSupport
import cash.p.terminal.core.testAccount
import cash.p.terminal.core.testBtc
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import cash.p.terminal.wallet.policy.PlatformChainSupport
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class ManageWalletsTokenWalletActionsTest {

    private val platformChainSupport = mockk<PlatformChainSupport> {
        every { isSupported(any<BlockchainType>()) } returns true
        every { isSupported(any<Account>()) } returns true
    }
    private val noHardwareWalletsPolicy = mockk<HardwareWalletTokenPolicy> {
        every { isSupported(any<Token>()) } returns false
    }
    private val accountManager = mockk<IAccountManager>()
    private var isAccountLocked = false
    private val actions = ManageWalletsTokenWalletActions(
        AccountTokenSupport(platformChainSupport, noHardwareWalletsPolicy),
        accountManager,
        mockk<HardwareCardVerificationManager> {
            every { isAccountLocked(any<Account>()) } answers { isAccountLocked }
        },
    )
    private val ethereum = Token(
        coin = Coin(uid = "ethereum", name = "Ethereum", code = "ETH"),
        blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        type = TokenType.Native,
        decimals = 18,
    )

    @Test
    fun supports_hardwareAccountRejectedByPolicy_returnsFalse() {
        val hardwareCard = AccountType.HardwareCard(
            cardId = "card-id",
            backupCardsCount = 0,
            walletPublicKey = "wallet-public-key",
            signedHashes = 0,
        )

        assertFalse(actions.supports(ethereum, hardwareCard))
    }

    @Test
    fun addable_severalAddressTypes_isTheDefaultOne() {
        every { accountManager.activeAccount } returns
            testAccount(AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard))

        val token = actions.addable(TokenType.Derivation.entries.reversed().map(::testBtc))

        assertEquals(testBtc(TokenType.Derivation.Bip84), token)
    }

    @Test
    fun addable_accountCannotHoldTheNetworkOrThereIsNone_isNull() {
        every { accountManager.activeAccount } returns testAccount(AccountType.EvmPrivateKey(BigInteger.ONE))
        assertNull(actions.addable(listOf(testBtc(TokenType.Derivation.Bip84))))

        every { accountManager.activeAccount } returns null
        assertNull(actions.addable(listOf(ethereum)))
    }

    @Test
    fun addable_networkWithoutAWalletImplementation_isSkipped() {
        every { accountManager.activeAccount } returns
            testAccount(AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard))
        val wdash = Token(
            coin = Coin(uid = "wdash", name = "wrapped DASH", code = "WDASH"),
            blockchain = Blockchain(BlockchainType.Unsupported("wdash"), "wDASH", null),
            type = TokenType.Unsupported("native", ""),
            decimals = 0,
        )

        assertNull(actions.addable(listOf(wdash)))
        assertEquals(ethereum, actions.addable(listOf(wdash, ethereum)))
    }

    @Test
    fun canChangeWallets_moneroOnlyAccount_isFalse() {
        every { accountManager.activeAccount } returns
            testAccount(AccountType.MnemonicMonero(List(25) { "word$it" }, "", 0L, "wallet"))
        assertFalse(actions.canChangeWallets())

        every { accountManager.activeAccount } returns
            testAccount(AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard))
        assertTrue(actions.canChangeWallets())
    }

    @Test
    fun addableAndCanChangeWallets_accountLockedUntilItsCardIsScanned_offerNothing() {
        every { accountManager.activeAccount } returns
            testAccount(AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard))
        isAccountLocked = true

        assertNull(actions.addable(listOf(ethereum)))
        assertFalse(actions.canChangeWallets())
    }

    @Test
    fun supports_mnemonicAccount_ignoresHardwarePolicy() {
        assertTrue(
            actions.supports(ethereum, AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard))
        )
    }
}
