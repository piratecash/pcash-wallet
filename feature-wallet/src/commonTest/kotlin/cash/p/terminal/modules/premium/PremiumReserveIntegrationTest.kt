package cash.p.terminal.modules.premium

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.EvmKitManager
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.KitPremiumPendingTransactions
import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.network.bscscan.BscTokenTransfer
import cash.p.terminal.network.bscscan.BscTokenTransfersApi
import cash.p.terminal.network.bscscan.BscTransfersResult
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.data.config.PremiumConfig
import cash.p.terminal.premium.data.database.PremiumDatabase
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.data.database.SinglePremiumDatabaseRouter
import cash.p.terminal.premium.data.database.StaticPremiumDatabaseProvider
import cash.p.terminal.premium.di.PREMIUM_IS_DEBUG_QUALIFIER
import cash.p.terminal.premium.di.premiumReserveModule
import cash.p.terminal.premium.domain.HardwareBnbAddressProvider
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.PremiumReserveSettings
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.reserve.PremiumPendingTransactions
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.usecase.SeedToEvmAddressUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.erc20kit.decorations.ApproveEip20Decoration
import io.horizontalsystems.erc20kit.decorations.OutgoingEip20Decoration
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.decorations.TransactionDecoration
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.FullTransaction
import io.horizontalsystems.ethereumkit.models.Transaction
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Single
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.koin.core.module.dsl.factoryOf
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.TimeSource

class PremiumReserveIntegrationTest {

    companion object {
        init {
            EthereumKit.init()
        }

        private const val ACCOUNT_ID = "account-integration"
        private const val ROUTER_HEX = "0x00000000000000000000000000000000000000cc"
        private const val RECIPIENT_HEX = "0x00000000000000000000000000000000000000bb"
        private val SEED = ByteArray(64) { (it + 7).toByte() }
        private val PIRATE_CONTRACT = Address(PremiumConfig.PIRATE_CONTRACT_ADDRESS)
        private val ROUTER = Address(ROUTER_HEX)
    }

    private val pirateToken = bscToken(PremiumConfig.PIRATE_CONTRACT_ADDRESS, "PIRATE")
    private val cosaToken = bscToken(PremiumConfig.COSANTA_CONTRACT_ADDRESS, "COSA")
    private val wdashToken = bscToken("0x00000000000000000000000000000000000000dd", "wDASH")

    @Test
    fun swapLossSheet_pendingApproveAfterPromoLegacyHoldings_returnsNullAndChecksBalances() = runTest {
        withHarness { harness ->
            val approve = tx(harness.sender, approveDecoration(), nonce = 5L)
            coEvery { harness.evmKit.getPendingFullTransactions(emptyList()) } returns listOf(approve)

            val sheet = harness.guard.swapLossSheet(
                account = harness.account,
                tokenIn = pirateToken,
                amountIn = BigDecimal(400),
                tokenOut = wdashToken,
                amountOutMin = null,
                recipient = null,
            )

            assertNull(sheet)
            coVerify(exactly = 1) {
                harness.binanceApi.getTokenBalanceUnits(PremiumCoin.PIRATE.contract, harness.senderHex, "latest")
                harness.binanceApi.getTokenBalanceUnits(PremiumCoin.COSA.contract, harness.senderHex, "latest")
            }
        }
    }

    @Test
    fun swapLossSheet_confirmedApproveWithLaggingLatestNonce_returnsNull() = runTest {
        withHarness { harness ->
            val confirmedApprove = tx(harness.sender, approveDecoration(), nonce = 5L, blockNumber = 142_614_999L)
            coEvery { harness.evmKit.getPendingFullTransactions(emptyList()) } returns emptyList()
            every { harness.evmKit.getFullTransactionsAsync(emptyList(), limit = 20) } returns
                Single.just(listOf(confirmedApprove))
            coEvery { harness.binanceApi.transactionCount(harness.senderHex, "pending") } returns 6L
            coEvery { harness.binanceApi.transactionCount(harness.senderHex, "latest") } returns 5L
            coEvery {
                harness.binanceApi.isTransactionMined(confirmedApprove.transaction.hashString, harness.senderHex, 5L)
            } returns true

            val sheet = harness.guard.swapLossSheet(
                account = harness.account,
                tokenIn = pirateToken,
                amountIn = BigDecimal(400),
                tokenOut = wdashToken,
                amountOutMin = null,
                recipient = null,
            )

            assertNull(sheet)
        }
    }

    @Test
    fun swapLossSheet_cosaSpendDropsBelowLegacyThreshold_returnsPromoOff() = runTest {
        withHarness { harness ->
            coEvery { harness.evmKit.getPendingFullTransactions(emptyList()) } returns emptyList()

            val sheet = harness.guard.swapLossSheet(
                account = harness.account,
                tokenIn = cosaToken,
                amountIn = BigDecimal(22),
                tokenOut = wdashToken,
                amountOutMin = null,
                recipient = null,
            )

            assertEquals(PremiumLossKind.PROMO_OFF, sheet?.kind)
            assertEquals(0, sheet?.free?.compareTo(BigDecimal(21)))
        }
    }

    @Test
    fun swapLossSheet_pendingOutgoingTransfer_returnsUnverified() = runTest {
        withHarness { harness ->
            val transfer = tx(
                from = harness.sender,
                decoration = OutgoingEip20Decoration(
                    contractAddress = PIRATE_CONTRACT,
                    to = Address(RECIPIENT_HEX),
                    value = units(10),
                    sentToSelf = false,
                    tokenInfo = null,
                ),
                nonce = 5L,
            )
            coEvery { harness.evmKit.getPendingFullTransactions(emptyList()) } returns listOf(transfer)

            val sheet = harness.guard.swapLossSheet(
                account = harness.account,
                tokenIn = pirateToken,
                amountIn = BigDecimal(400),
                tokenOut = wdashToken,
                amountOutMin = null,
                recipient = null,
            )

            assertEquals(PremiumLossKind.UNVERIFIED, sheet?.kind)
        }
    }

    @Test
    fun swapLossSheet_settledLegacyWithPendingApprove_returnsNullWithoutPriceLookup() = runTest {
        withHarness(
            headBlock = PremiumConfig.SNAPSHOT_BLOCK + 1_000L,
            pirateBalance = units(440),
            cosaBalance = units(121),
            transferBlock = PremiumConfig.SNAPSHOT_BLOCK - 500L,
        ) { harness ->
            val approve = tx(harness.sender, approveDecoration(), nonce = 5L)
            coEvery { harness.evmKit.getPendingFullTransactions(emptyList()) } returns listOf(approve)

            val sheet = harness.guard.swapLossSheet(
                account = harness.account,
                tokenIn = pirateToken,
                amountIn = BigDecimal(400),
                tokenOut = wdashToken,
                amountOutMin = null,
                recipient = null,
            )

            assertNull(sheet)
            coVerify(exactly = 0) { harness.prices.price(any(), any()) }
        }
    }

    @Test
    fun swapLossSheet_settledActiveNewTermsWithPendingApprove_allowsSurplusAndWarnsBelowMinimum() = runTest {
        withHarness(
            headBlock = PremiumConfig.SNAPSHOT_BLOCK + 1_000L,
            pirateBalance = units(150),
            cosaBalance = units(150),
            transferBlock = PremiumConfig.SNAPSHOT_BLOCK + 100L,
            dailyPrice = BigDecimal.ONE,
        ) { harness ->
            val approve = tx(harness.sender, approveDecoration(), nonce = 5L)
            coEvery { harness.evmKit.getPendingFullTransactions(emptyList()) } returns listOf(approve)

            val safeSheet = harness.guard.swapLossSheet(
                account = harness.account,
                tokenIn = pirateToken,
                amountIn = BigDecimal(40),
                tokenOut = wdashToken,
                amountOutMin = null,
                recipient = null,
            )
            assertNull(safeSheet)

            val lossSheet = harness.guard.swapLossSheet(
                account = harness.account,
                tokenIn = pirateToken,
                amountIn = BigDecimal(60),
                tokenOut = wdashToken,
                amountOutMin = null,
                recipient = null,
            )
            assertEquals(PremiumLossKind.PREMIUM_OFF, lossSheet?.kind)
            assertEquals(0, lossSheet?.free?.compareTo(BigDecimal(50)))
        }
    }

    private suspend fun TestScope.withHarness(
        headBlock: Long = PremiumConfig.SNAPSHOT_BLOCK - 10_000L,
        pirateBalance: BigInteger = units(440),
        cosaBalance: BigInteger = units(121),
        transferBlock: Long = PremiumConfig.SNAPSHOT_BLOCK - 10_500L,
        dailyPrice: BigDecimal? = null,
        block: suspend (Harness) -> Unit,
    ) {
        val harness = createHarness(headBlock, pirateBalance, cosaBalance, transferBlock, dailyPrice)
        try {
            block(harness)
        } finally {
            harness.close()
        }
    }

    private fun TestScope.createHarness(
        headBlock: Long,
        pirateBalance: BigInteger,
        cosaBalance: BigInteger,
        transferBlock: Long,
        dailyPrice: BigDecimal?,
    ): Harness {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val account = Account(
            id = ACCOUNT_ID,
            name = "Main",
            type = AccountType.Slip39(words = emptyList(), passphrase = "", seed = SEED),
            origin = AccountOrigin.Created,
            level = 0,
            isBackedUp = true,
        )
        val evmKit = mockk<EthereumKit> {
            every { getFullTransactionsAsync(emptyList(), limit = 20) } returns Single.just(emptyList())
        }
        val blockchainManager = mockBlockchainManager(account, evmKit)
        val binanceApi = mockBinanceApi(headBlock, pirateBalance, cosaBalance)
        val transfersApi = mockk<BscTokenTransfersApi>()
        val prices = mockk<DailyPriceSource> {
            coEvery { price(any(), any()) } returns dailyPrice
        }
        val koinApp = createKoinApp(dispatcher, blockchainManager, binanceApi, transfersApi, prices)
        val senderHex = koinApp.koin.get<SeedToEvmAddressUseCase>()(SEED)
        stubTransfers(transfersApi, senderHex, transferBlock, pirateBalance, cosaBalance)
        return Harness(
            account = account,
            senderHex = senderHex,
            sender = Address(senderHex),
            evmKit = evmKit,
            binanceApi = binanceApi,
            prices = prices,
            guard = koinApp.koin.get<PremiumSpendGuard>(),
            close = koinApp::close,
        )
    }

    private fun stubTransfers(
        transfersApi: BscTokenTransfersApi,
        senderHex: String,
        transferBlock: Long,
        pirateBalance: BigInteger,
        cosaBalance: BigInteger,
    ) {
        mapOf(
            PremiumCoin.PIRATE to pirateBalance,
            PremiumCoin.COSA to cosaBalance,
        ).forEach { (coin, balance) ->
            coEvery {
                transfersApi.transfers(coin.contract, senderHex.lowercase(), any(), any(), any())
            } returns BscTransfersResult.Success(
                listOf(BscTokenTransfer(transferBlock, 1_700_000_000L, ROUTER_HEX, senderHex, balance))
            )
        }
    }

    private fun mockBlockchainManager(account: Account, evmKit: EthereumKit): EvmBlockchainManager {
        val kitWrapper = mockk<EvmKitWrapper> { every { this@mockk.evmKit } returns evmKit }
        val kitManager = mockk<EvmKitManager> {
            every { currentAccount } returns account
            every { evmKitWrapper } returns kitWrapper
        }
        return mockk { every { getEvmKitManager(BlockchainType.BinanceSmartChain) } returns kitManager }
    }

    private fun mockBinanceApi(
        headBlock: Long,
        pirateBalance: BigInteger,
        cosaBalance: BigInteger,
    ): BinanceApi = mockk {
        coEvery { headBlock() } returns headBlock
        coEvery { transactionCount(any(), any()) } returns 6L
        coEvery { isTransactionMined(any(), any(), any()) } returns false
        coEvery { blockTimestamp(any()) } returns 1_700_000_000L
        coEvery { getTokenBalanceUnits(PremiumCoin.PIRATE.contract, any(), any()) } returns pirateBalance
        coEvery { getTokenBalanceUnits(PremiumCoin.COSA.contract, any(), any()) } returns cosaBalance
    }

    private fun emptyPremiumDatabase(): PremiumDatabase {
        val database = mockk<PremiumDatabase>(relaxed = true)
        PremiumDatabase::class.java.declaredMethods
            .filter { it.parameterCount == 0 && it.returnType.isInterface }
            .forEach { method ->
                val dao = Proxy.newProxyInstance(
                    method.returnType.classLoader,
                    arrayOf(method.returnType),
                ) { _, invoked, _ ->
                    when {
                        invoked.returnType == Boolean::class.javaPrimitiveType -> false
                        invoked.returnType == Int::class.javaPrimitiveType -> 0
                        invoked.returnType == Long::class.javaPrimitiveType -> 0L
                        invoked.name.startsWith("get") || invoked.name.startsWith("find") -> null
                        else -> Unit
                    }
                }
                every { database invokeNoArgs method.name.substringBefore('$') } returns dao
            }
        return database
    }

    private fun createKoinApp(
        dispatcher: TestDispatcher,
        blockchainManager: EvmBlockchainManager,
        binanceApi: BinanceApi,
        transfersApi: BscTokenTransfersApi,
        prices: DailyPriceSource,
    ) = koinApplication {
        val piratePlaceRepository = mockk<PiratePlaceRepository>(relaxed = true) {
            coEvery { checkTrialPremiumStatus(any()) } returns TrialPremiumResult.NeedPremium
        }
        val database = emptyPremiumDatabase()
        val settings = object : PremiumReserveSettings {
            override var reserveEnabled = true
            override var warnEnabled = true
        }
        modules(
            premiumReserveModule,
            module {
                single<BinanceApi> { binanceApi }
                single<PremiumDatabaseRouter> {
                    SinglePremiumDatabaseRouter(StaticPremiumDatabaseProvider(database))
                }
                single<BscTokenTransfersApi> { transfersApi }
                single<DailyPriceSource> { prices }
                single<PremiumNetworkGate> {
                    object : PremiumNetworkGate {
                        override fun isBscPaused(accountId: String) = false
                    }
                }
                single<HardwareBnbAddressProvider> { mockk(relaxed = true) }
                single<PiratePlaceRepository> { piratePlaceRepository }
                single(named(PREMIUM_IS_DEBUG_QUALIFIER)) { false }
                single<DispatcherProvider> { TestDispatcherProvider(dispatcher, TestScope(dispatcher)) }
                single<TimeSource.WithComparableMarks> { dispatcher.scheduler.timeSource }
                single<EvmBlockchainManager> { blockchainManager }
                single<PremiumPendingTransactions> { KitPremiumPendingTransactions(get()) }
                single<PremiumReserveSettings> { settings }
                factoryOf(::PremiumSpendGuard)
            },
        )
    }

    private fun approveDecoration() = ApproveEip20Decoration(
        contractAddress = PIRATE_CONTRACT,
        spender = ROUTER,
        value = units(400),
    )

    private fun tx(
        from: Address,
        decoration: TransactionDecoration,
        nonce: Long,
        blockNumber: Long? = null,
    ) = FullTransaction(
        transaction = Transaction(
            hash = ByteArray(32) { 1 },
            timestamp = 1_700_000_000L,
            isFailed = false,
            blockNumber = blockNumber,
            from = from,
            to = PIRATE_CONTRACT,
            nonce = nonce,
        ),
        decoration = decoration,
        extra = emptyMap(),
    )

    private fun units(coins: Long): BigInteger = coins.toBigInteger() * UNITS_PER_COIN

    private fun bscToken(contract: String, code: String) = Token(
        coin = Coin(uid = code.lowercase(), name = code, code = code),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Eip20(contract),
        decimals = 8,
    )

    private class Harness(
        val account: Account,
        val senderHex: String,
        val sender: Address,
        val evmKit: EthereumKit,
        val binanceApi: BinanceApi,
        val prices: DailyPriceSource,
        val guard: PremiumSpendGuard,
        val close: () -> Unit,
    )
}
