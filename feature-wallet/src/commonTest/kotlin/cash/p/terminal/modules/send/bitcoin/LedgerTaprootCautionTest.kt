package cash.p.terminal.modules.send.bitcoin

import cash.p.terminal.ledger.bitcoin.LedgerTaprootSafety
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

class LedgerTaprootCautionTest {

    private val safety = mockk<LedgerTaprootSafety>()

    @Before
    fun setUp() {
        startKoin { modules(module { single { safety } }) }
    }

    @After
    fun tearDown() = stopKoin()

    @Test
    fun ledgerTaprootCaution_nanoSTaproot_alwaysWarnsThatThereIsNoFix() = runTest {
        every { safety.isSafe(any()) } returns flowOf(true)

        assertEquals(LedgerNanoSTaprootCaution, taprootWallet("NanoS").ledgerTaprootCaution().firstOrNull())
    }

    @Test
    fun ledgerTaprootCaution_updatableModel_warnsUnlessAppIsKnownToBeSafe() = runTest {
        mapOf(null to LedgerTaprootCaution, false to LedgerTaprootCaution, true to null).forEach { (isSafe, caution) ->
            every { safety.isSafe(any()) } returns flowOf(isSafe)

            listOf("NanoX", "Unknown").forEach { model ->
                assertEquals("$model $isSafe", caution, taprootWallet(model).ledgerTaprootCaution().firstOrNull())
            }
        }
    }

    @Test
    fun ledgerTaprootCaution_segwit_noWarning() = runTest {
        listOf("NanoS", "NanoX").forEach { model ->
            val wallet = bitcoinWallet(ledger(model), TokenType.Derivation.Bip84)

            assertNull(model, wallet.ledgerTaprootCaution().firstOrNull())
        }
    }

    @Test
    fun ledgerTaprootCaution_mnemonicTaproot_noWarning() = runTest {
        val mnemonic = AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard)

        assertNull(bitcoinWallet(mnemonic, TokenType.Derivation.Bip86).ledgerTaprootCaution().firstOrNull())
    }

    private fun taprootWallet(model: String) = bitcoinWallet(ledger(model), TokenType.Derivation.Bip86)
}

internal fun ledger(model: String) = AccountType.LedgerDevice("device", model, "wallet-key")

internal fun bitcoinWallet(type: AccountType, derivation: TokenType.Derivation): Wallet {
    val token = Token(
        coin = Coin(uid = "bitcoin", name = "Bitcoin", code = "BTC"),
        blockchain = Blockchain(BlockchainType.Bitcoin, "Bitcoin", null),
        type = TokenType.Derived(derivation),
        decimals = 8,
    )
    val account = Account(
        id = "account",
        name = "Account",
        type = type,
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
    val policy = mockk<HardwareWalletTokenPolicy> {
        every { isSupported(any<Account>(), any<Token>()) } returns true
    }
    return checkNotNull(WalletFactory(policy).create(token, account, mockk(relaxed = true)))
}
