package cash.p.terminal.screenshots

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.IAddressParser
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.core.ISendBitcoinAdapter
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.TransactionDataSortMode
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.feature.wallet.SecretActionAuthorizer
import cash.p.terminal.feature.wallet.WalletSendPages
import cash.p.terminal.modules.address.AddressParserViewModel
import cash.p.terminal.modules.address.AddressViewModel
import cash.p.terminal.modules.amount.AmountInputModeViewModel
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.amount.AmountInputViewModel2
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.fee.FeeSpeedOption
import cash.p.terminal.modules.fee.FeeSpeedUiState
import cash.p.terminal.modules.fee.UNKNOWN_FEE
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.modules.send.SendPage
import cash.p.terminal.modules.send.address.AddressCheckerControl
import cash.p.terminal.modules.send.address.AddressCheckerUIState
import cash.p.terminal.modules.send.bitcoin.SendBitcoinUiState
import cash.p.terminal.modules.send.bitcoin.SendBitcoinViewModel
import cash.p.terminal.modules.send.bitcoin.advanced.SendBtcAdvancedSettingsScreen
import cash.p.terminal.modules.send.bitcoin.advanced.SendBtcAdvancedSettingsViewModel
import cash.p.terminal.modules.sendtokenselect.PrefilledData
import cash.p.terminal.modules.transactionInfo.AmountType
import cash.p.terminal.modules.transactionInfo.SpeedUpAvailability
import cash.p.terminal.modules.transactionInfo.TransactionInfoSection
import cash.p.terminal.modules.transactionInfo.TransactionInfoViewItem
import cash.p.terminal.modules.transactionInfo.options.SpeedUpCancelType
import cash.p.terminal.modules.transactionInfo.resendbitcoin.ReducedAmount
import cash.p.terminal.modules.transactionInfo.resendbitcoin.ResendBitcoinPage
import cash.p.terminal.modules.transactionInfo.resendbitcoin.ResendBitcoinUiState
import cash.p.terminal.modules.transactionInfo.resendbitcoin.ResendBitcoinViewModel
import cash.p.terminal.modules.transactions.TransactionAddressSubtitle
import cash.p.terminal.modules.transactions.TransactionCell
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.navigation.AppPages
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.LocalHostLifecycleOwner
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Button
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Title
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.entities.SectionItemPosition
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Test
import org.koin.core.context.loadKoinModules
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.util.Date

private const val RECIPIENT = "bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkf0x7k4m"

/**
 * Local-only design check of the bitcoin fee and speed-up screens, with the data and the frame sizes of the mockup.
 * Record: `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*BitcoinFee*ScreenshotTest"`.
 */
abstract class BaseBitcoinFeeScreenshotTest(width: String) : MarketScreenshotSupport("BitcoinFee", "_$width") {

    private val token = Token(
        Coin("bitcoin", "Bitcoin", "BTC"),
        Blockchain(BlockchainType.Bitcoin, "Bitcoin", null),
        TokenType.Derived(TokenType.Derivation.Bip84),
        decimals = 8,
    )
    private val wallet = mockk<Wallet>(relaxed = true) {
        every { token } returns this@BaseBitcoinFeeScreenshotTest.token
        every { coin } returns this@BaseBitcoinFeeScreenshotTest.token.coin
        every { badge } returns "BIP84"
    }
    private val navigation = HSNavigation(NavBackStack())
    private val sendViewModel = mockk<SendBitcoinViewModel>(relaxed = true)
    private val resendViewModel = mockk<ResendBitcoinViewModel>(relaxed = true)

    private val standard = FeeSpeedUiState(
        selectedSpeed = FeeSpeed.Standard,
        feeRate = "12",
        fee = "0,00001692 BTC",
        options = listOf(
            FeeSpeedOption(FeeSpeed.Slow, "4", "0,00000564 BTC"),
            FeeSpeedOption(FeeSpeed.Standard, "12", "0,00001692 BTC"),
            FeeSpeedOption(FeeSpeed.Fast, "24", "0,00003384 BTC"),
        ),
        choiceEnabled = true,
        expanded = false,
    )
    private val automatic = standard.copy(selectedSpeed = null, feeRate = "1.25", choiceEnabled = false)
    private val loading = standard.copy(selectedSpeed = null, feeRate = null, options = emptyList(), loading = true)

    @Before
    fun loadScreens() {
        val formatter = mockk<IAppNumberFormatter>(relaxed = true) {
            every { formatCoinFull(any(), any(), any()) } answers {
                "${firstArg<BigDecimal>().toPlainString()} ${secondArg<String?>().orEmpty()}"
            }
            every { format(any(), any(), any(), any(), any()) } answers { "${arg<String>(3)}${firstArg<BigDecimal>()}" }
            every { formatFiatFull(any(), any()) } answers { "${secondArg<String>()}${firstArg<BigDecimal>()}" }
        }
        stubSendViewModel()
        val addressParser = mockk<IAddressParser>(relaxed = true)
        val addressViewModel = mockk<AddressViewModel>(relaxed = true) {
            every { blockchainType } returns BlockchainType.Bitcoin
            every { hasContacts() } returns false
            every { address } returns MutableStateFlow(null)
            every { inputState } returns MutableStateFlow(null)
            every { value } returns MutableStateFlow("1xEzZFZhopU4vBJKLiq5kUKphXZ4M22M1QjmEdfk")
        }
        loadKoinModules(
            module {
                single { formatter }
                single { testCoinAmountFormatter(formatter) }
                single<IAdapterManager> {
                    mockk(relaxed = true) {
                        every { getAdapterForWallet<ISendBitcoinAdapter>(any()) } returns mockk(relaxed = true)
                    }
                }
                single<SecretActionAuthorizer> { PassingAuthorizer }
                single<AppPages> { mockk(relaxed = true) }
                single<IClipboardManager> { mockk(relaxed = true) }
                single<PoisonAddressManager> { mockk(relaxed = true) }
                single<OfflineOperationGate> { mockk(relaxed = true) }
                single<SpeedUpAvailability> { mockk(relaxed = true) }
                single<WalletSendPages> { mockk(relaxed = true) }
                single<AddressCheckerControl> {
                    mockk { every { uiState } returns AddressCheckerUIState(false, false) }
                }
                viewModel { sendViewModel }
                viewModel { resendViewModel }
                viewModel { addressViewModel }
                viewModel { params -> AddressParserViewModel(addressParser, params[1]) }
                viewModel { params -> AmountInputViewModel2(params[0], params[1], params[2]) }
                viewModel {
                    mockk<AmountInputModeViewModel>(relaxed = true) {
                        every { inputType } returns AmountInputType.COIN
                    }
                }
                viewModel {
                    SendBtcAdvancedSettingsViewModel(
                        BlockchainType.Bitcoin,
                        mockk { every { transactionSortMode(any()) } returns TransactionDataSortMode.Shuffle },
                        mockk(relaxed = true) { every { rbfEnabled } returns true },
                    )
                }
            }
        )
    }

    private fun stubSendViewModel() {
        val price = CurrencyValue(Currency("USD", "$", 2), BigDecimal("18337.48"))
        with(sendViewModel) {
            every { wallet } returns this@BaseBitcoinFeeScreenshotTest.wallet
            every { feeToken } returns token
            every { coinRate } returns price
            every { displayBalance } returns BigDecimal("0.00123456")
            every { feeCoinBalance } returns null
            every { balanceHidden } returns false
            every { isInsufficientFeeBalance(any()) } returns false
            every { coinMaxAllowedDecimals } returns 8
            every { fiatMaxAllowedDecimals } returns 2
            every { memoMaxBytes } returns 80
            every { offlineSignSupported } returns true
            every { feeRateChangeable } returns true
            every { isLockTimeEnabled } returns true
            every { lockTimeIntervals } returns listOf(null)
            every { blockchainType } returns BlockchainType.Bitcoin
        }
    }

    @Test fun a1_sendCollapsed() = send("a1-send-collapsed", standard)

    @Test
    @Config(qualifiers = "+h1010dp")
    fun a2_sendExpanded() = send("a2-send-expanded", standard.copy(expanded = true))

    @Test fun a4_sendManual() = send("a4-send-manual", standard.copy(selectedSpeed = null, feeRate = "3"))

    @Test fun a5_sendAutomatic() = send("a5-send-automatic", automatic)

    @Test fun a6_sendLoading() = send("a6-send-loading", loading)

    @Test
    @Config(qualifiers = "+h1010dp")
    fun a3_advancedSettings() {
        every { sendViewModel.uiState } returns sendState(standard.copy(selectedSpeed = null, feeRate = "3"))
        capture("a3-advanced-settings") {
            Hosted { SendBtcAdvancedSettingsScreen(navigation, sendViewModel, AmountInputType.COIN) }
        }
    }

    @Test
    fun b1_history() = capture("b1-history") {
        // The cell takes all the height it is given, a list gives it none.
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HistoryRow(AddressPoisoningViewMode.STANDARD, speedUpWallet = wallet)
            HistoryRow(AddressPoisoningViewMode.STANDARD, speedUpWallet = null)
            HistoryRow(AddressPoisoningViewMode.COMPACT, speedUpWallet = wallet)
        }
    }

    @Test
    @Config(qualifiers = "+h840dp")
    fun b2_details() = capture("b2-details") {
        Hosted {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                detailSections().forEach {
                    TransactionInfoSection(
                        section = it,
                        navigation = navigation,
                        onSensitiveValueClick = {},
                        getRawTransaction = { null },
                        hideSensitiveInfo = false,
                    )
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "+h837dp")
    fun b3_speedUpCollapsed() = resend("b3-speed-up-collapsed", resendState(standard))

    @Test
    @Config(qualifiers = "+h1010dp")
    fun b3_speedUpExpanded() = resend("b3-speed-up-expanded", resendState(standard.copy(expanded = true)))

    @Test
    fun b4_speedUpReduced() = resend(
        "b4-speed-up-reduced",
        resendState(standard).copy(reducedAmount = ReducedAmount("0,04998872 BTC", "0,05 BTC")),
    )

    @Test fun b5_speedUpAutomatic() = resend("b5-speed-up-automatic", resendState(automatic))

    @Test
    fun b6_speedUpLoading() = resend(
        "b6-speed-up-loading",
        resendState(loading).copy(surcharge = UNKNOWN_FEE, canResend = false)
    )

    private fun send(name: String, feeSpeed: FeeSpeedUiState) {
        every { sendViewModel.uiState } returns sendState(feeSpeed)
        val page = SendPage(
            SendPage.Input(
                wallet = wallet,
                title = "Введите адрес",
                prefilledData = PrefilledData(address = null, amount = BigDecimal("0.099217")),
            )
        )
        capture(name) { Hosted { page.GetContent(navigation) } }
    }

    private fun resend(name: String, state: ResendBitcoinUiState) {
        every { resendViewModel.uiState } returns state
        val page = ResendBitcoinPage(ResendBitcoinPage.Input(SpeedUpCancelType.SpeedUp, mockk()))
        capture(name) { Hosted { page.GetContent(navigation) } }
    }

    @Composable
    private fun Hosted(content: @Composable () -> Unit) =
        CompositionLocalProvider(
            LocalConfiguration provides configurationOfTheme(),
            LocalHostLifecycleOwner provides LocalLifecycleOwner.current,
            LocalUrlOpener provides mockk(relaxed = true),
            content = content,
        )

    /** The send screens wrap themselves in a theme that follows the system. */
    @Composable
    private fun configurationOfTheme() = Configuration(LocalConfiguration.current).apply {
        val dark = ComposeAppTheme.colors.backgroundBase.luminance() < 0.5f
        uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    }

    @Composable
    private fun HistoryRow(mode: AddressPoisoningViewMode, speedUpWallet: Wallet?) = TransactionCell(
        item = TransactionViewItem(
            uid = "sent",
            progress = null,
            title = "Отправлено",
            subtitle = "кому bc1qxy2k…0x7k4m",
            primaryValue = ColoredValue("-0,05 BTC", ColorName.Lucian),
            secondaryValue = ColoredValue("$5 412", ColorName.Secondary),
            date = Date(0),
            formattedTime = "14:02",
            icon = TransactionViewItem.Icon.Regular(null, null, null),
            poisonStatus = PoisonStatus.CREATED,
            addressPoisoningViewMode = mode,
            subtitleAddress = TransactionAddressSubtitle(RECIPIENT, prefix = "кому "),
            speedUpWallet = speedUpWallet,
        ),
        position = SectionItemPosition.Single,
        onValueClick = {},
        onClick = {},
        onSpeedUpClick = {},
    )

    private fun detailSections() = listOf(
        listOf(
            TransactionInfoViewItem.Amount(
                coinValue = ColoredValue("-0,05 BTC", ColorName.Lucian),
                fiatValue = ColoredValue("$5 412", ColorName.Secondary),
                coinIconUrl = null,
                alternativeCoinIconUrl = null,
                coinIconPlaceholder = null,
                coinUid = "bitcoin",
                badge = "BIP84",
                amountType = AmountType.Sent,
            ),
            TransactionInfoViewItem.Address(
                title = "Кому",
                value = RECIPIENT,
                showAdd = false,
                blockchainType = BlockchainType.Bitcoin,
            ),
            TransactionInfoViewItem.Value("Исторический курс", "$108 240 за BTC"),
        ),
        listOf(
            TransactionInfoViewItem.Value("Дата", "28 окт. 2026, 14:02"),
            TransactionInfoViewItem.Status(TransactionStatus.Pending),
            TransactionInfoViewItem.Value("Комиссия", "0,00000564 BTC | $0,61"),
            TransactionInfoViewItem.Value("Ставка комиссии", "4 sat/vB"),
            TransactionInfoViewItem.TransactionHash("a3f9c0000000000000000000000000000000000000000000000000000e71c2"),
        ),
        listOf(TransactionInfoViewItem.SpeedUpCancel(mockk(), OperationAvailability.Available, wallet)),
        listOf(TransactionInfoViewItem.Explorer("Посмотреть на Blockchair", url = "https://blockchair.com")),
    )

    private fun sendState(feeSpeed: FeeSpeedUiState) = SendBitcoinUiState(
        availableBalance = BigDecimal("0.00123456"),
        amount = BigDecimal("0.099217"),
        fee = BigDecimal("0.00001692"),
        feeRate = FeeRate.perVByte(3),
        feeSpeed = feeSpeed,
        address = Address(RECIPIENT),
        memo = null,
        isMemoAvailable = true,
        lockTimeInterval = null,
        addressError = null,
        amountCaution = null,
        feeRateCaution = null,
        ledgerTaprootCaution = null,
        canBeSend = true,
        showAddressInput = true,
        utxoData = null,
        isAdvancedSettingsAvailable = true,
    )

    private fun resendState(feeSpeed: FeeSpeedUiState) = ResendBitcoinUiState(
        titleResId = Res.string.TransactionInfoOptions_SpeedUp_Title,
        sendButtonTitleResId = Res.string.TransactionInfoOptions_SpeedUp_Button,
        blockchainType = BlockchainType.Bitcoin,
        coinValue = TransactionValue.CoinValue(token, BigDecimal("0.05")),
        amount = "0,05 BTC",
        fiatAmount = "$5 412",
        address = RECIPIENT,
        contact = null,
        lockTimeInterval = null,
        replacedTransactionsCount = 1,
        currentFee = "0,00000564 BTC",
        currentFeeRate = "4 sat/vB",
        feeSpeed = feeSpeed,
        surcharge = "+0,00001128 BTC",
        reducedAmount = null,
        feeRate = FeeRate.perVByte(12),
        feeCaution = null,
        ledgerTaprootCaution = null,
        canResend = true,
        sendResult = null,
    )
}

private object PassingAuthorizer : SecretActionAuthorizer {
    @Composable
    override fun <A> rememberAuthorization(navigation: HSNavigation, action: (A) -> Unit) = action

    @Composable
    override fun rememberHiddenTransactionsAuthorization(navigation: HSNavigation, action: () -> Unit) = action

    @Composable
    override fun <A> rememberTransferAuthorization(navigation: HSNavigation, action: (A) -> Unit) = action
}

@Config(qualifiers = "ru-w360dp-h800dp-xxhdpi")
class BitcoinFeeScreenshotTest : BaseBitcoinFeeScreenshotTest("360")

@Config(qualifiers = "ru-w320dp-h640dp-xxhdpi")
class BitcoinFeeNarrowScreenshotTest : BaseBitcoinFeeScreenshotTest("320")
