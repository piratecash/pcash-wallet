package cash.p.terminal.modules.send.zcash

import android.app.Application
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.ZcashMaxSendable
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.utils.AddressUriParser
import cash.p.terminal.core.utils.ZcashMemo
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.address.AddressParserViewModel
import cash.p.terminal.modules.address.AddressViewModel
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.amount.AmountInputViewModel2
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.modules.send.address.AddressCheckerUIState
import cash.p.terminal.modules.send.mockConnectivityManager
import cash.p.terminal.navigation.AppPages
import cash.p.terminal.navigation.HSNavigation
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
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h2000dp")
class SendZCashPaymentLinkTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val token = Token(
        coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
        blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
        type = TokenType.AddressSpecTyped(TokenType.AddressSpecType.Unified),
        decimals = 8,
    )
    private val wallet = mockk<Wallet>(relaxed = true) {
        every { token } returns this@SendZCashPaymentLinkTest.token
        every { coin } returns this@SendZCashPaymentLinkTest.token.coin
        every { account.type } returns AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard)
    }
    private val adapter = mockk<ISendZcashAdapter>(relaxed = true) {
        every { fee } returns MutableStateFlow(BigDecimal("0.0001"))
        every { balanceData } returns BalanceData(BigDecimal.TEN)
        every { balanceState } returns AdapterState.Synced
        every { saplingPoolClosedFlow } returns MutableStateFlow(true)
        every { maxSpendableBalance } returns BigDecimal.TEN
        coEvery { validate(any(), allowPublicOutput = true) } returns ZcashAdapter.ZCashAddressType.Unified
        coEvery { estimateFee(any(), any(), any(), any()) } returns ZcashFeeEstimate.Planned(BigDecimal("0.0001"))
        coEvery { maxSendable(any(), any(), any()) } returns ZcashMaxSendable(BigDecimal.TEN, limitedBySize = false)
    }
    private val recipient = MutableStateFlow<Address?>(null)
    private val addressText = MutableStateFlow("")
    private val addressViewModel = mockk<AddressViewModel>(relaxed = true) {
        every { blockchainType } returns BlockchainType.Zcash
        every { hasContacts() } returns false
        every { address } returns recipient
        every { inputState } returns MutableStateFlow(null)
        every { value } returns addressText
        every { parseText(any()) } answers {
            addressText.value = firstArg()
            recipient.value = Address(firstArg())
        }
    }

    @Before
    fun setUp() {
        stopKoin()
        val formatter = mockk<IAppNumberFormatter>(relaxed = true)
        startKoin {
            modules(
                module {
                    single { formatter }
                    single { testCoinAmountFormatter(formatter) }
                    single { mockConnectivityManager() }
                    single<DispatcherProvider> {
                        TestDispatcherProvider(Dispatchers.Main, CoroutineScope(Dispatchers.Main))
                    }
                    single<CurrencyManager> {
                        mockk(relaxed = true) { every { baseCurrency } returns Currency("USD", "$", 2) }
                    }
                    single<MarketKitWrapper> {
                        mockk(relaxed = true) { every { coinPrice(any(), any()) } returns null }
                    }
                    single<IAdapterManager> {
                        mockk(relaxed = true) {
                            every { getAdjustedBalanceData(any()) } returns null
                            every { getBalanceAdapterForWallet(any()) } returns adapter
                        }
                    }
                    single<IBalanceHiddenManager> {
                        mockk(relaxed = true) { every { balanceHiddenFlow } returns MutableStateFlow(false) }
                    }
                    single<ContactsRepository> { mockk(relaxed = true) }
                    single<PendingTransactionRegistrar> { mockk(relaxed = true) }
                    single<OfflineTransactionPayloadEncoder> { mockk(relaxed = true) }
                    single<OfflineSignedTransactionRepository> { mockk(relaxed = true) }
                    single<PoisonAddressManager> { mockk(relaxed = true) }
                    single<LocallyCreatedTransactionRepository> { mockk(relaxed = true) }
                    single<OfflineOperationGate> { mockk(relaxed = true) }
                    single<UptimeProvider> { mockk(relaxed = true) }
                    single<AppPages> { mockk(relaxed = true) }
                    single<IClipboardManager> { mockk(relaxed = true) }
                    viewModel { addressViewModel }
                    viewModel { params ->
                        AddressParserViewModel(AddressUriParser(BlockchainType.Zcash, token.type), params[1])
                    }
                    viewModel { params -> AmountInputViewModel2(params[0], params[1], params[2]) }
                    viewModel { sendZCashViewModel(wallet, address = null, hideAddress = false, adapter) }
                }
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkAll()
    }

    @Test
    fun link_pastedIntoAnEmptyForm_warnsAndRejectsItsMemoUntilRemoved() {
        every { adapter.paysPublicly(RECIPIENT) } returns true
        setForm()

        addressField().performTextReplacement(LINK)

        composeTestRule.onNodeWithText(PUBLIC_WARNING).assertExists()
        composeTestRule.onNodeWithText(MEMO_ERROR).assertExists()

        composeTestRule.onNode(hasSetTextAction() and hasText(MEMO)).performTextReplacement("")

        composeTestRule.onNodeWithText(PUBLIC_WARNING).assertExists()
        composeTestRule.onNodeWithText(MEMO_ERROR).assertDoesNotExist()
    }

    @Test
    fun link_pastedOverAnotherAddress_rejectsItsMemo() {
        every { adapter.paysPublicly(RECIPIENT) } returns true
        setForm()
        addressField().performTextReplacement("t1previous")
        composeTestRule.onNodeWithText(MEMO_ERROR).assertDoesNotExist()

        addressField().performTextReplacement(LINK)

        composeTestRule.onNode(hasSetTextAction() and hasText(MEMO)).assertExists()
        composeTestRule.onNodeWithText(MEMO_ERROR).assertExists()
    }

    @Test
    fun link_pastedOnTrezor_rejectsItsMemoWithoutThePublicWarning() {
        every { wallet.account.type } returns AccountType.TrezorDevice("device", "T2B1", "2.6.0", "xpub")
        setForm()

        addressField().performTextReplacement(LINK)

        composeTestRule.onNodeWithText(MEMO_ERROR).assertExists()
        composeTestRule.onNodeWithText(PUBLIC_WARNING).assertDoesNotExist()
    }

    private fun setForm() = composeTestRule.setContent {
        SendZCashPageContent(
            title = "Send",
            navigation = HSNavigation(NavBackStack()),
            viewModel = koinViewModel(),
            amountInputModeViewModel = mockk(relaxed = true) { every { inputType } returns AmountInputType.COIN },
            prefilledData = null,
            addressCheckerControl = mockk { every { uiState } returns AddressCheckerUIState(false, false) },
            onNextClick = {},
        )
    }

    private fun addressField() = composeTestRule.onAllNodes(hasSetTextAction())[0]

    private companion object {
        const val RECIPIENT = "u1saplingAndTransparent"
        const val MEMO = "order-42"
        const val PUBLIC_WARNING =
            "This transfer will be public: anyone can see the amount and the recipient address."
        const val MEMO_ERROR = "This transfer cannot carry a memo. Remove it to continue."
        val LINK = "zcash:$RECIPIENT?amount=0.5&memo=" +
            Base64.getUrlEncoder().withoutPadding().encodeToString(ZcashMemo.encode(MEMO))
    }
}
