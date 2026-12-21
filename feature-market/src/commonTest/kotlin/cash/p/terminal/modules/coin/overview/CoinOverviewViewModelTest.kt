package cash.p.terminal.modules.coin.overview

import cash.p.terminal.modules.chart.ChartIndicatorManager
import cash.p.terminal.modules.coin.CoinViewFactory
import cash.p.terminal.resources.CoinPlatforms_Native
import cash.p.terminal.resources.Res
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.Blockchain
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.FullCoin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.reactivex.Observable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CoinOverviewViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val hardwareAccount = Account(
        id = "hw-1",
        name = "Tangem",
        type = AccountType.HardwareCard("card-1", 0, "key-1", 0),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )
    private val token = Token(
        coin = Coin(uid = "ethereum", name = "Ethereum", code = "ETH"),
        blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        type = TokenType.Native,
        decimals = 18,
    )
    private val wallet = mockk<Wallet>(relaxed = true) {
        every { token } returns this@CoinOverviewViewModelTest.token
        every { account } returns hardwareAccount
    }
    private val activeWalletsFlow = MutableStateFlow(listOf(wallet))
    private val lockStateFlow = MutableStateFlow(HardwareCardLockState.LOCKED)
    private val service = mockk<CoinOverviewService>(relaxed = true) {
        every { fullCoin } returns FullCoin(coin = token.coin, tokens = listOf(token))
        every { coinOverviewObservable } returns Observable.never()
    }
    private val factory = mockk<CoinViewFactory>(relaxed = true)
    private val walletManager = mockk<IWalletManager>(relaxed = true) {
        every { activeWallets } returns listOf(wallet)
        every { activeWalletsFlow } returns this@CoinOverviewViewModelTest.activeWalletsFlow
    }
    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { activeAccount } returns hardwareAccount
    }
    private val chartIndicatorManager = mockk<ChartIndicatorManager>(relaxed = true) {
        every { isEnabled } returns false
    }
    private val tokenWalletActions = mockk<TokenWalletActions> {
        every { supports(token, hardwareAccount.type) } returns true
    }
    private val verificationManager = mockk<HardwareCardVerificationManager>(relaxed = true) {
        every { activeAccountLockStateFlow } returns lockStateFlow
        every { isActiveAccountLocked } answers { lockStateFlow.value != HardwareCardLockState.UNLOCKED }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(Translator)
        every { Translator.getString(Res.string.CoinPlatforms_Native) } returns "Native"
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    fun tokenVariants_lockedAndUnlocked_hidesThenRestoresWalletActions() = runTest(dispatcher) {
        val viewModel = CoinOverviewViewModel(
            service = service,
            factory = factory,
            walletManager = walletManager,
            accountManager = accountManager,
            chartIndicatorManager = chartIndicatorManager,
            tokenWalletActions = tokenWalletActions,
            hardwareCardVerificationManager = verificationManager,
        )
        advanceUntilIdle()

        val lockedVariant = assertNotNull(viewModel.tokenVariants).items.single()
        assertEquals(token, lockedVariant.token)
        assertFalse(lockedVariant.canAddToWallet)
        assertFalse(lockedVariant.inWallet)

        lockStateFlow.value = HardwareCardLockState.UNLOCKED
        advanceUntilIdle()

        val unlockedVariant = assertNotNull(viewModel.tokenVariants).items.single()
        assertTrue(unlockedVariant.canAddToWallet)
        assertTrue(unlockedVariant.inWallet)
    }
}
