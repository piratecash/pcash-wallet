package cash.p.terminal.modules.balance

import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.core.managers.PriceManager
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.TestBitcoinUnitProvider
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.balance.BalanceViewType
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.models.CoinPrice
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal
import java.util.Locale

class BalanceSatsTest {

    private val unitProvider = TestBitcoinUnitProvider(BitcoinUnit.Sats)
    private val numberFormatter: IAppNumberFormatter =
        NumberFormatter(mockk { every { currentLocale } returns Locale.US })
    private val coinAmountFormatter = CoinAmountFormatter(numberFormatter, unitProvider)
    private val factory = BalanceViewItemFactory(
        offlineModeManager = mockk(relaxed = true),
        platformOperationSupport = mockk { every { supports(any()) } returns true },
        numberFormatter = numberFormatter,
        coinAmountFormatter = coinAmountFormatter,
    )
    private val currency = Currency("USD", "$", 2)
    private val bitcoin = wallet(BlockchainType.Bitcoin)
    private val thorBitcoin = wallet(BlockchainType.Thorchain)

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers {
            secondArg<Array<Any>>().joinToString("").ifEmpty { "M" }
        }
        startKoin {
            modules(module {
                single { numberFormatter }
                single { coinAmountFormatter }
                single<PriceManager> {
                    mockk { every { displayPricePeriod } returns DisplayPricePeriod.ONE_DAY }
                }
            })
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkObject(Translator)
    }

    @Test
    fun viewItem2_satsRoundingOff_showsFullSatsAndKeepsBtcPrice() {
        val item = listItem(bitcoin, rounding = false)

        assertEquals("123,456,789 sats", item.primaryValue.value)
        assertEquals("$100,000", item.exchangeValue.value)
        assertEquals("+25% (+$20,000)", item.fullDiff)
    }

    @Test
    fun viewItem2_satsRoundingOn_showsShortSats() {
        assertEquals("123.5M sats", listItem(bitcoin, rounding = true).primaryValue.value)
    }

    @Test
    fun viewItem2_btcChosen_showsCoinAmountWithoutUnit() {
        unitProvider.bitcoinUnitFlow.value = BitcoinUnit.Btc

        assertEquals("1.2346", listItem(bitcoin, rounding = false).primaryValue.value)
    }

    @Test
    fun viewItem2_satsAndThorchainBitcoin_staysInCoins() {
        assertEquals("1.2346", listItem(thorBitcoin, rounding = false).primaryValue.value)
    }

    @Test
    fun viewItem_sats_showsAmountPriceAndChangePerSat() {
        val item = pageItem(bitcoin)

        assertEquals("123,456,789 sats", item.primaryValue.value)
        assertEquals("50,000,000 sats", item.lockedValues.single().coinValue.value)
        assertEquals("$0.001", item.exchangeValue.value)
        assertEquals("+25% (+$0.0002)", item.fullDiff)
        assertEquals(true, item.inSats)
    }

    @Test
    fun viewItem_btcChosen_showsPricePerCoin() {
        unitProvider.bitcoinUnitFlow.value = BitcoinUnit.Btc
        val item = pageItem(bitcoin)

        assertEquals("1.2346", item.primaryValue.value)
        assertEquals("0.5 BTC", item.lockedValues.single().coinValue.value)
        assertEquals("$100,000", item.exchangeValue.value)
        assertEquals("+25% (+$20,000)", item.fullDiff)
        assertEquals(false, item.inSats)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun totalUiState_unitChanges_secondaryTotalFollows() = runTest(UnconfinedTestDispatcher()) {
        val state = TotalService.State.Visible(
            currencyValue = null,
            coinValue = CoinValue(bitcoin.token, AMOUNT),
            dimmed = false,
        )
        val totalBalance = TotalBalance(
            totalService = mockk(relaxed = true) { every { stateFlow } returns MutableStateFlow(state) },
            balanceHiddenManager = mockk(relaxed = true),
            coinAmountFormatter = coinAmountFormatter,
        )
        totalBalance.start(backgroundScope)
        assertEquals("~123,456,789 sats", totalBalance.secondaryTotal())

        unitProvider.bitcoinUnitFlow.value = BitcoinUnit.Btc

        assertEquals("~1.2346 BTC", totalBalance.secondaryTotal())
    }

    private fun TotalBalance.secondaryTotal() = (totalUiState as TotalUIState.Visible).secondaryAmountStr

    private fun listItem(wallet: Wallet, rounding: Boolean) = factory.viewItem2(
        item = balanceItem(wallet),
        currency = currency,
        roundingAmount = rounding,
        hideBalance = false,
        watchAccount = false,
        isSwipeToDeleteEnabled = false,
        balanceViewType = BalanceViewType.CoinThenFiat,
        networkAvailable = true,
        showStackingUnpaid = false,
        displayDiffOptionType = DisplayDiffOptionType.BOTH,
    )

    private fun pageItem(wallet: Wallet) = factory.viewItem(
        item = balanceItem(wallet),
        currency = currency,
        hideBalance = false,
        watchAccount = false,
        balanceViewType = BalanceViewType.CoinThenFiat,
        isSwappable = true,
        displayDiffOptionType = DisplayDiffOptionType.BOTH,
    )

    private fun balanceItem(wallet: Wallet) = BalanceItem(
        wallet = wallet,
        balanceData = BalanceData(available = AMOUNT - LOCKED, timeLocked = LOCKED),
        state = AdapterState.Synced,
        sendAllowed = true,
        coinPrice = CoinPrice(
            coinUid = "bitcoin",
            currencyCode = "USD",
            value = BigDecimal("100000"),
            diff1h = null,
            diff24h = BigDecimal("25"),
            diff7d = null,
            diff30d = null,
            diff1y = null,
            diffAll = null,
            timestamp = Long.MAX_VALUE / 2000,
        ),
    )

    private fun wallet(type: BlockchainType): Wallet {
        val token = Token(Coin("bitcoin", "Bitcoin", "BTC"), Blockchain(type, type.uid, null), TokenType.Native, 8)
        val account = Account(
            id = "account",
            name = "account",
            type = AccountType.Mnemonic(emptyList(), "", MnemonicScheme.Standard),
            origin = AccountOrigin.Created,
            level = 0,
        )
        return checkNotNull(WalletFactory(mockk(relaxed = true)).create(token, account, null))
    }

    private companion object {
        val AMOUNT = BigDecimal("1.23456789")
        val LOCKED = BigDecimal("0.5")
    }
}
