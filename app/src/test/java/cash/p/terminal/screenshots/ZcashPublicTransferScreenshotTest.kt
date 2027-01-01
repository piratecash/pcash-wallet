package cash.p.terminal.screenshots

import android.content.res.Configuration
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.ZcashMaxSendable
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.entities.Address
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.modules.address.AddressParserViewModel
import cash.p.terminal.modules.address.AddressViewModel
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.amount.AmountInputViewModel2
import cash.p.terminal.modules.amount.AmountValidator
import cash.p.terminal.modules.amount.SendAmountService
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.modules.send.address.AddressCheckerUIState
import cash.p.terminal.modules.send.mockConnectivityManager
import cash.p.terminal.modules.send.offline.OfflineSignPage
import cash.p.terminal.modules.send.zcash.SendZCashAddressService
import cash.p.terminal.modules.send.zcash.SendZCashConfirmationScreen
import cash.p.terminal.modules.send.zcash.SendZCashMemoService
import cash.p.terminal.modules.send.zcash.SendZCashPageContent
import cash.p.terminal.modules.send.zcash.SendZCashViewModel
import cash.p.terminal.modules.sendtokenselect.PrefilledData
import cash.p.terminal.navigation.AppPages
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.LocalHostLifecycleOwner
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.loadKoinModules
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.Duration

/**
 * Local-only design check of a Zcash payment into the transparent receiver of a Unified Address.
 * Record: `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*ZcashPublicTransfer*ScreenshotTest"`.
 */
abstract class BaseZcashPublicTransferScreenshotTest(width: String) :
    MarketScreenshotSupport("ZcashPublic", "_$width") {

    private val token = Token(
        Coin("zcash", "Zcash", "ZEC"),
        Blockchain(BlockchainType.Zcash, "Zcash", null),
        TokenType.AddressSpecTyped(TokenType.AddressSpecType.Unified),
        decimals = 8,
    )
    private val wallet = mockk<Wallet>(relaxed = true) {
        every { token } returns this@BaseZcashPublicTransferScreenshotTest.token
        every { coin } returns this@BaseZcashPublicTransferScreenshotTest.token.coin
        every { account.type } returns AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard)
    }
    private val adapter = mockk<ISendZcashAdapter>(relaxed = true) {
        every { fee } returns MutableStateFlow(FEE)
        every { balanceData } returns BalanceData(BigDecimal.TEN)
        every { balanceState } returns AdapterState.Synced
        every { saplingPoolClosedFlow } returns MutableStateFlow(true)
        every { maxSpendableBalance } returns BigDecimal.TEN
        every { addressShownOnDevice(any()) } answers { firstArg() }
        every { paysPublicly(any()) } returns true
        coEvery { validate(any(), allowPublicOutput = true) } returns ZcashAdapter.ZCashAddressType.Unified
        coEvery { estimateFee(any(), any(), any(), any()) } returns ZcashFeeEstimate.Planned(FEE)
        coEvery { maxSendable(any(), any(), any()) } returns ZcashMaxSendable(BigDecimal.TEN, limitedBySize = false)
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdjustedBalanceData(any()) } returns null
        every { getAdjustedBalanceDataForToken(any()) } returns BalanceData(BigDecimal.TEN)
        every { getBalanceAdapterForWallet(any()) } returns adapter
    }
    private val navigation = HSNavigation(NavBackStack())
    private lateinit var sendViewModel: SendZCashViewModel

    @Before
    fun loadScreens() {
        val formatter = mockk<IAppNumberFormatter>(relaxed = true) {
            every { formatCoinFull(any(), any(), any()) } answers { coinText(firstArg(), secondArg()) }
            every { formatCoinNotRounded(any(), any(), any()) } answers { coinText(firstArg(), secondArg()) }
            every { format(any(), any(), any(), any(), any()) } answers { "${arg<String>(3)}${firstArg<BigDecimal>()}" }
            every { formatFiatFull(any(), any()) } answers { "${secondArg<String>()}${firstArg<BigDecimal>()}" }
        }
        val addressViewModel = mockk<AddressViewModel>(relaxed = true) {
            every { blockchainType } returns BlockchainType.Zcash
            every { hasContacts() } returns false
            every { address } returns MutableStateFlow(Address(RECIPIENT))
            every { inputState } returns MutableStateFlow(null)
            every { value } returns MutableStateFlow(RECIPIENT)
        }
        loadKoinModules(
            module {
                single { formatter }
                single { testCoinAmountFormatter(formatter) }
                single<IConnectivityManager> { mockConnectivityManager() }
                single<MarketKitWrapper> { mockk(relaxed = true) }
                single<IBalanceHiddenManager> {
                    mockk(relaxed = true) { every { balanceHiddenFlow } returns MutableStateFlow(false) }
                }
                single<PoisonAddressManager> { mockk(relaxed = true) }
                single<LocallyCreatedTransactionRepository> { mockk(relaxed = true) }
                single<OfflineOperationGate> { mockk(relaxed = true) }
                single<UptimeProvider> { mockk(relaxed = true) }
                single<AppPages> { mockk(relaxed = true) }
                single<IClipboardManager> { mockk(relaxed = true) }
                viewModel { addressViewModel }
                viewModel { params -> AddressParserViewModel(mockk(relaxed = true), params[1]) }
                viewModel { params -> AmountInputViewModel2(params[0], params[1], params[2]) }
            }
        )
        sendViewModel = sendViewModel()
        composeRule.runOnUiThread {
            val factory = viewModelFactory { initializer { sendViewModel } }
            ViewModelProvider(composeRule.activity, factory)[SendZCashViewModel::class.java]
        }
    }

    private fun sendViewModel() = SendZCashViewModel(
        adapter = adapter,
        wallet = wallet,
        xRateService = mockk(relaxed = true) {
            every { getRate(any()) } returns CurrencyValue(Currency("USD", "$", 2), BigDecimal("50"))
        },
        amountService = SendAmountService(AmountValidator(), token.coin.code, BigDecimal.TEN),
        addressService = SendZCashAddressService(adapter, allowPublicOutput = true),
        memoService = SendZCashMemoService(memoSupportedByAccount = true),
        contactsRepo = mockk(relaxed = true),
        address = null,
        showAddressInput = true,
        pendingRegistrar = mockk(relaxed = true),
        adapterManager = adapterManager,
        dispatcherProvider = TestDispatcherProvider(Dispatchers.Main, CoroutineScope(Dispatchers.Main)),
        offlineTransactionPayloadEncoder = mockk(relaxed = true),
        offlineSignedTransactionRepository = mockk(relaxed = true),
    )

    private fun coinText(value: BigDecimal, code: String?) = "${value.toPlainString()} ${code.orEmpty()}"

    @Test fun form() = form("form", memo = null)

    @Test fun formWithMemo() = form("form-memo", memo = "order-42")

    @Test
    fun confirmation() {
        enterPayment()
        capture("confirmation", prepare = { assertWarned(button = "Отправить") }) {
            Hosted { SendZCashConfirmationScreen(navigation, sendViewModel, sendEntryPoint = null) }
        }
    }

    @Test
    fun confirmationScrolled() {
        enterPayment()
        capture("confirmation-scrolled", prepare = ::scrollToTheFee) {
            Hosted { SendZCashConfirmationScreen(navigation, sendViewModel, sendEntryPoint = null) }
        }
    }

    @Test
    fun offlineSign() {
        enterPayment()
        capture("offline", prepare = { assertWarned(button = "Подписать") }) {
            Hosted { OfflineSignPage(SendZCashViewModel::class).GetContent(navigation) }
        }
    }

    @Test
    fun offlineSignScrolled() {
        enterPayment()
        capture("offline-scrolled", prepare = ::scrollToTheFee) {
            Hosted { OfflineSignPage(SendZCashViewModel::class).GetContent(navigation) }
        }
    }

    @Test
    fun confirmationMemoRejected() {
        enterPayment(memo = "order-42")
        capture("confirmation-memo", prepare = { assertBlocked(button = "Отправить") }) {
            Hosted { SendZCashConfirmationScreen(navigation, sendViewModel, sendEntryPoint = null) }
        }
    }

    @Test
    fun offlineSignMemoRejected() {
        enterPayment(memo = "order-42")
        capture("offline-memo", prepare = { assertBlocked(button = "Подписать") }) {
            Hosted { OfflineSignPage(SendZCashViewModel::class).GetContent(navigation) }
        }
    }

    private fun assertWarned(button: String) {
        composeRule.onNodeWithText(WARNING).assertIsDisplayed()
        composeRule.onNodeWithText(button).assertIsEnabled()
    }

    private fun assertBlocked(button: String) {
        composeRule.onNodeWithText(MEMO_ERROR).assertIsDisplayed()
        composeRule.onNodeWithText(button).assertIsNotEnabled()
    }

    private fun form(name: String, memo: String?) = capture(name, prepare = ::settleQuote) {
        Hosted {
            SendZCashPageContent(
                title = "Отправить ZEC",
                navigation = navigation,
                viewModel = sendViewModel,
                amountInputModeViewModel = mockk(relaxed = true) { every { inputType } returns AmountInputType.COIN },
                prefilledData = PrefilledData(RECIPIENT, AMOUNT, memo),
                addressCheckerControl = mockk(relaxed = true) {
                    every { uiState } returns AddressCheckerUIState(false, false)
                },
                onNextClick = {},
            )
        }
    }

    private fun enterPayment(memo: String = "") = composeRule.runOnUiThread {
        sendViewModel.onEnterAddress(Address(RECIPIENT))
        sendViewModel.onEnterAmount(AMOUNT)
        sendViewModel.onEnterMemo(memo)
        settleQuote()
    }

    private fun settleQuote() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))

    private fun scrollToTheFee() {
        repeat(3) { composeRule.onNode(hasScrollAction()).performTouchInput { swipeUp() } }
        val fee = composeRule.onNodeWithText("${FEE.toPlainString()} ZEC").getUnclippedBoundsInRoot()
        val warning = composeRule.onNodeWithText(WARNING_TITLE).getUnclippedBoundsInRoot()
        assertTrue("fee $fee is under the warning $warning", fee.bottom < warning.top)
    }

    /** The send screens wrap themselves in a theme that follows the system. */
    @Composable
    private fun Hosted(content: @Composable () -> Unit) {
        val dark = ComposeAppTheme.colors.backgroundBase.luminance() < 0.5f
        val configuration = Configuration(LocalConfiguration.current).apply {
            uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        CompositionLocalProvider(
            LocalConfiguration provides configuration,
            LocalHostLifecycleOwner provides LocalLifecycleOwner.current,
            LocalUrlOpener provides mockk(relaxed = true),
            content = content,
        )
    }

    private companion object {
        const val RECIPIENT =
            "u1l8xunezsvhq8fgzfl7404m450nwnd76zshscn6nfys7vyz2ywyh4cc5daaq0c7q2su5lqfh23sp7fk" +
                "f3kt27ve5948mzpfdvckzaect2jtte308mkwlycj2u0eac077wu70vqcetkxf"
        const val WARNING_TITLE = "Внимание"
        const val WARNING = "Этот перевод будет публичным: сумму и адрес получателя увидит любой."
        const val MEMO_ERROR = "К этому переводу нельзя добавить memo. Удалите его, чтобы продолжить."
        val AMOUNT = BigDecimal("0.5")
        val FEE = BigDecimal("0.0001")
    }
}

@Config(qualifiers = "ru-w360dp-h800dp-xxhdpi")
class ZcashPublicTransferScreenshotTest : BaseZcashPublicTransferScreenshotTest("360")

@Config(qualifiers = "ru-w320dp-h568dp-xxhdpi")
class ZcashPublicTransferNarrowScreenshotTest : BaseZcashPublicTransferScreenshotTest("320")
