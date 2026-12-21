package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.InvestmentData
import cash.p.terminal.network.pirate.domain.enity.InvestmentGraphData
import cash.p.terminal.network.pirate.domain.enity.Masternode
import cash.p.terminal.network.pirate.domain.enity.MasternodeReserves
import cash.p.terminal.network.pirate.domain.enity.MasternodeStatus
import cash.p.terminal.network.pirate.domain.enity.MasternodeType
import cash.p.terminal.network.pirate.domain.enity.PayoutType
import cash.p.terminal.network.pirate.domain.enity.Stake
import cash.p.terminal.network.pirate.domain.enity.StakePage
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.useCases.GetHardwarePublicKeyForWalletUseCase
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import java.math.BigDecimal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before

@OptIn(ExperimentalCoroutinesApi::class)
abstract class StackingCoinViewModelTestBase {

    internal val dispatcher = StandardTestDispatcher()
    internal val type = StackingType.PCASH

    internal val token = Token(
        coin = Coin(uid = type.coinUid, name = "Pirate", code = type.ticker),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Eip20(type.contract),
        decimals = 18,
    )
    internal val account = Account(
        id = "a", name = "A", type = AccountType.Mnemonic(List(12) { "w$it" }, "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created, level = 0,
    )
    internal val wallet: Wallet = checkNotNull(WalletFactory(mockk(relaxed = true)).create(token, account, null))

    internal val walletManager = mockk<IWalletManager>(relaxed = true)
    internal val adapterManager = mockk<IAdapterManager>()
    internal val accountManager = mockk<IAccountManager>()
    internal val marketKit = mockk<MarketKitWrapper>()
    internal val walletFactory = mockk<WalletFactory>()
    internal val hardwareKey = mockk<GetHardwarePublicKeyForWalletUseCase>()
    internal val repository = mockk<PiratePlaceRepository>()
    internal val networkGate = mockk<PremiumNetworkGate> { every { isBscPaused(any()) } returns false }
    internal val priceProvider = mockk<StakingPriceProvider>()
    internal val currencyManager = mockk<CurrencyManager>()
    internal val hiddenManager = mockk<IBalanceHiddenManager>(relaxed = true)
    internal val premium = mockk<CheckPremiumUseCase>()
    internal val formatter = mockk<IAppNumberFormatter>()

    internal val globalHidden = MutableStateFlow(false)
    internal val walletHidden = MutableStateFlow(false)
    internal val currencyUpdates = MutableSharedFlow<Unit>()
    internal val receiveAdapter = mockk<IReceiveAdapter> { every { receiveAddress } returns "0xAddress" }
    internal val balanceAdapter = mockk<IBalanceAdapter>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { walletManager.activeWallets } returns listOf(wallet)
        coEvery { adapterManager.awaitAdapterForWallet<IReceiveAdapter>(any(), any()) } returns receiveAdapter
        every { adapterManager.refreshByWallet(any(), any()) } just Runs
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns balanceAdapter
        every { balanceAdapter.balanceData } returns BalanceData(available = BigDecimal("200"))
        every { balanceAdapter.balanceState } returns AdapterState.Synced
        every { balanceAdapter.balanceStateUpdatedFlow } returns emptyFlow()
        every { balanceAdapter.balanceUpdatedFlow } returns emptyFlow()
        every { accountManager.activeAccount } returns account
        every { currencyManager.baseCurrency } returns Currency("USD", "$", 2)
        every { currencyManager.baseCurrencyUpdatedFlow } returns currencyUpdates
        every { hiddenManager.balanceHiddenFlow } returns globalHidden
        every { hiddenManager.walletBalanceHiddenFlow(any()) } returns walletHidden
        every { formatter.format(any(), any(), any(), any(), any()) } answers {
            arg<String>(3) + plain(firstArg()) + arg<String>(4)
        }
        every { formatter.formatFiatShort(any(), any(), any()) } answers { "$" + plain(firstArg()) }
        coEvery { priceProvider.price(any(), any()) } returns BigDecimal("2")
        coEvery { priceProvider.usdTo(any()) } returns BigDecimal.ONE
        coEvery { premium.update() } returns PremiumType.NONE
        coEvery { premium.checkTrialPremiumStatus() } returns TrialPremiumResult.NeedPremium
        coEvery { repository.getInvestmentData(any(), any(), any()) } returns compact(balance = "200")
        coEvery { repository.getStakeData(any(), any(), any(), any()) } returns StakePage(listOf(income(1)), 1)
        coEvery { repository.getStakingRoi() } returns emptyMap()
        coEvery { repository.getInvestmentChart(any(), any(), any()) } returns InvestmentGraphData(emptyList())
        coEvery { repository.getCoinPriceChart(any(), any()) } returns emptyList()
        coEvery { repository.getMasternodeReserves() } returns reserves()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    internal suspend fun TestScope.loaded(stackingType: StackingType = type): StackingCoinUIState {
        val viewModel = createViewModel(stackingType)
        viewModel.loadData()
        advanceUntilIdle()
        return viewModel.uiState.value
    }

    internal fun plain(value: BigDecimal) = value.stripTrailingZeros().toPlainString()

    internal fun zeroBalance() {
        every { balanceAdapter.balanceData } returns BalanceData(available = BigDecimal.ZERO)
        coEvery { repository.getInvestmentData(any(), any(), any()) } returns compact(balance = "0")
    }

    internal fun createViewModel(stackingType: StackingType = type): StackingCoinViewModel {
        if (stackingType != type) every { walletManager.activeWallets } returns listOf(walletOf(stackingType))
        val dispatchers = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher))
        val clock = object : StakingClock {
            override fun nowMillis() = NOW
        }
        return StackingCoinViewModel(
            type = stackingType,
            walletSource = StakingWalletSource(
                walletManager, adapterManager, accountManager, marketKit, walletFactory, hardwareKey,
                networkGate, dispatchers,
            ),
            piratePlaceRepository = repository,
            priceProvider = priceProvider,
            currencyManager = currencyManager,
            balanceHiddenManager = hiddenManager,
            checkPremiumUseCase = premium,
            dispatcherProvider = dispatchers,
            mapper = StakingDisplayMapper(formatter, StakingDateFormatter(), clock),
        )
    }

    internal fun walletOf(stackingType: StackingType): Wallet {
        val other = token.copy(
            coin = Coin(stackingType.coinUid, stackingType.ticker, stackingType.ticker),
            type = TokenType.Eip20(stackingType.contract),
        )
        return checkNotNull(WalletFactory(mockk(relaxed = true)).create(other, account, null))
    }

    internal fun compact(balance: String, mint: String = "1", unpaid: String = "0") = InvestmentData(
        balance = balance, unrealizedValue = "0", unpaidBalance = unpaid, mint = mint, stakingActive = true,
    )

    internal fun page(ids: LongProgression) = StakePage(ids.map(::income), totalCount = 1000)

    internal fun income(id: Long) = Stake(
        id, PayoutType.INCOME, BigDecimal.TEN, BigDecimal("1.5"), NOW - id * 1000, emptyMap(), emptyMap(), null,
    )

    internal fun reserves() = MasternodeReserves(
        listOf(
            Masternode("1", "EVO #1", MasternodeType.EVO, MasternodeStatus.ENABLED, BigDecimal("4000"), null),
        ),
    )

    internal companion object {
        const val NOW = 1_710_500_000_000L
    }
}
