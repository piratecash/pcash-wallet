package cash.p.terminal.modules.balance

import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.resources.Balance_LockedAmount_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.monero_awaiting_confirmations
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.balance.BalanceViewType
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.PlatformOperationSupport
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal

class BalanceViewItemFactoryMoneroTest {

    private val numberFormatter = mockk<IAppNumberFormatter> {
        every { formatCoinFull(any(), any(), any()) } answers {
            "${firstArg<BigDecimal>().stripTrailingZeros().toPlainString()} ${secondArg<String?>().orEmpty()}"
        }
        every { format(any(), any(), any(), any(), any()) } answers { firstArg<Number>().toString() }
    }
    private val factory = BalanceViewItemFactory(
        offlineModeManager = mockk<OfflineModeManager>(relaxed = true),
        platformOperationSupport = mockk<PlatformOperationSupport> { every { supports(any()) } returns true },
        numberFormatter = numberFormatter,
        coinAmountFormatter = testCoinAmountFormatter(numberFormatter),
    )
    private val currency = Currency("USD", "$", 2)

    @Before
    fun setUp() {
        stopKoin()
        startKoin {
            modules(module {
                single { numberFormatter }
                single { testCoinAmountFormatter(numberFormatter) }
            })
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun viewItem_moneroAwaiting_addsAvailableAndAwaitingRows() {
        val viewItem = viewItem(balanceItem(moneroWallet, available = "70", timeLocked = "30"))

        assertEquals("70 XMR", viewItem.availableValue?.value)
        val row = viewItem.lockedValues.single()
        assertTrue(row.awaitingConfirmations)
        assertEquals("30 XMR", row.coinValue.value)
        assertEquals(Res.string.monero_awaiting_confirmations, row.title.resId())
    }

    @Test
    fun viewItem_moneroFirstDepositAvailableZero_availableRowShowsZero() {
        val viewItem = viewItem(balanceItem(moneroWallet, available = "0", timeLocked = "30"))

        assertEquals("0 XMR", viewItem.availableValue?.value)
    }

    @Test
    fun viewItem_moneroNothingAwaiting_hasNoRows() {
        val viewItem = viewItem(balanceItem(moneroWallet, available = "100", timeLocked = "0"))

        assertNull(viewItem.availableValue)
        assertTrue(viewItem.lockedValues.isEmpty())
    }

    @Test
    fun viewItem_moneroAwaitingBalanceHidden_valuesAreNotVisible() {
        val viewItem = viewItem(balanceItem(moneroWallet, available = "70", timeLocked = "30"), hideBalance = true)

        assertFalse(viewItem.availableValue?.visible == true)
        assertFalse(viewItem.lockedValues.single().coinValue.visible)
    }

    @Test
    fun viewItem_bitcoinTimeLocked_keepsLockedAmountRowWithoutAvailable() {
        val viewItem = viewItem(balanceItem(bitcoinWallet, available = "70", timeLocked = "30"))

        assertNull(viewItem.availableValue)
        val row = viewItem.lockedValues.single()
        assertFalse(row.awaitingConfirmations)
        assertEquals(Res.string.Balance_LockedAmount_Title, row.title.resId())
    }

    @Test
    fun viewItem2_moneroAwaiting_setsAwaitingConfirmations() {
        val viewItem2 = viewItem2(balanceItem(moneroWallet, available = "70", timeLocked = "30"))

        assertEquals("30 XMR", viewItem2.awaitingConfirmations?.value)
    }

    @Test
    fun viewItem2_moneroNothingAwaiting_awaitingConfirmationsNull() {
        val viewItem2 = viewItem2(balanceItem(moneroWallet, available = "100", timeLocked = "0"))

        assertNull(viewItem2.awaitingConfirmations)
    }

    @Test
    fun viewItem2_bitcoinTimeLocked_awaitingConfirmationsNull() {
        val viewItem2 = viewItem2(balanceItem(bitcoinWallet, available = "70", timeLocked = "30"))

        assertNull(viewItem2.awaitingConfirmations)
    }

    @Test
    fun viewItem2_moneroAwaitingBalanceHidden_valueNotVisible() {
        val viewItem2 = viewItem2(balanceItem(moneroWallet, available = "70", timeLocked = "30"), hideBalance = true)

        assertNotNull(viewItem2.awaitingConfirmations)
        assertFalse(viewItem2.awaitingConfirmations?.visible == true)
    }

    private fun TranslatableString.resId() = (this as TranslatableString.ResString).id

    private fun viewItem(item: BalanceItem, hideBalance: Boolean = false) = factory.viewItem(
        item = item,
        currency = currency,
        hideBalance = hideBalance,
        watchAccount = false,
        balanceViewType = BalanceViewType.CoinThenFiat,
        isSwappable = true,
        displayDiffOptionType = DisplayDiffOptionType.BOTH,
    )

    private fun viewItem2(item: BalanceItem, hideBalance: Boolean = false) = factory.viewItem2(
        item = item,
        currency = currency,
        roundingAmount = false,
        hideBalance = hideBalance,
        watchAccount = false,
        isSwipeToDeleteEnabled = false,
        balanceViewType = BalanceViewType.CoinThenFiat,
        networkAvailable = true,
        showStackingUnpaid = false,
        displayDiffOptionType = DisplayDiffOptionType.BOTH,
    )

    private fun balanceItem(wallet: Wallet, available: String, timeLocked: String) = BalanceItem(
        wallet = wallet,
        balanceData = BalanceData(available = BigDecimal(available), timeLocked = BigDecimal(timeLocked)),
        state = AdapterState.Synced,
        sendAllowed = true,
        coinPrice = null,
    )

    private val moneroWallet = wallet(BlockchainType.Monero, "Monero", Coin("monero", "Monero", "XMR"))
    private val bitcoinWallet = wallet(BlockchainType.Bitcoin, "Bitcoin", Coin("bitcoin", "Bitcoin", "BTC"))

    private fun wallet(type: BlockchainType, name: String, coin: Coin): Wallet {
        val token = Token(coin, Blockchain(type, name, null), TokenType.Native, 8)
        val account = Account(
            id = "account-$name",
            name = name,
            type = AccountType.Mnemonic(emptyList(), "", MnemonicScheme.Standard),
            origin = AccountOrigin.Created,
            level = 0,
        )
        return checkNotNull(WalletFactory(mockk(relaxed = true)).create(token, account, null))
    }
}
