package cash.p.terminal.premium.domain.reserve

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.rule.ChainMoment
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumAddressState
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.premium.domain.status.AddressStatus
import cash.p.terminal.premium.domain.status.ChainPhase
import cash.p.terminal.premium.domain.status.PremiumChain
import cash.p.terminal.premium.domain.status.PremiumStatusEvaluator
import cash.p.terminal.premium.domain.status.PromoCountdownInputs
import cash.p.terminal.premium.domain.usecase.CheckTrialPremiumUseCase
import cash.p.terminal.premium.domain.usecase.GetBnbAddressUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SENDER = "0x00000000000000000000000000000000000000aa"
private const val RECIPIENT = "0x00000000000000000000000000000000000000bb"

abstract class PremiumReserveServiceTestBase {
    protected val dispatcher = StandardTestDispatcher()
    protected val sender = account("sender")
    protected val otherWallet = account("other")

    internal var phase: ChainPhase? = SETTLED
    internal var verified: AddressStatus = AddressStatus.Unknown
    protected var live: Holdings? = Holdings.ZERO
    protected var prices: Map<PremiumCoin, BigDecimal?> =
        mapOf(PremiumCoin.PIRATE to PIRATE_PRICE, PremiumCoin.COSA to COSA_PRICE)
    protected var kitPending = false
    protected var nonces = 5L to 5L
    protected var approveHashes: Map<Long, Set<String>> = emptyMap()
    protected var minedApproves: Set<Triple<String, String, Long>> = emptySet()
    protected var approveCheckDelayMs = 0L
    protected var paused = false
    protected var pauseDuringApproveLookup = false
    protected var pauseDuringMinedLookup = false
    protected var pricesHang = false
    protected var priceDelayMs = 0L
    protected var countdownHangs = false
    protected var trialHangs = false
    protected var readDelayMs = 0L
    protected var addressDelayMs = 0L
    protected var nullAddressAccountId: String? = null
    protected val events = mutableListOf<String>()
    protected val trials = mutableMapOf<String, TrialPremiumResult>()

    protected val binanceApi = mockk<BinanceApi> {
        coEvery { getTokenBalanceUnits(any(), SENDER, "latest") } coAnswers {
            events += "balanceStart:${firstArg<String>()}"
            delay(readDelayMs)
            live?.get(PremiumCoin.entries.first { it.contract == firstArg<String>() })
        }
        coEvery { transactionCount(SENDER, "pending") } coAnswers {
            delay(readDelayMs)
            events += "txCountDone:pending"
            nonces.first
        }
        coEvery { transactionCount(SENDER, "latest") } coAnswers {
            delay(readDelayMs)
            events += "txCountDone:latest"
            nonces.second
        }
        coEvery { isTransactionMined(any(), any(), any()) } coAnswers {
            delay(approveCheckDelayMs)
            if (pauseDuringMinedLookup) paused = true
            val hash = firstArg<String>()
            val from = secondArg<String>()
            val nonce = thirdArg<Long>()
            minedApproves.any { (h, addr, n) -> h == hash && addr.equals(from, ignoreCase = true) && n == nonce }
        }
    }
    internal val chain = mockk<PremiumChain> {
        coEvery { phase() } coAnswers {
            events += "phaseStart"
            delay(readDelayMs)
            phase
        }
        coEvery { countdown(any()) } coAnswers {
            if (countdownHangs) awaitCancellation()
            PromoCountdownInputs(
                snapshotBlock = 1_100,
                headBlock = 1_000,
                finalizedBlock = 980,
                headTimestamp = 1_000,
                averageBlockMillis = 750,
            )
        }
    }
    internal val checkTrial = mockk<CheckTrialPremiumUseCase> {
        coEvery { isTrialProvenActive(any()) } coAnswers {
            if (trialHangs) awaitCancellation()
            trials[firstArg<Account>().id] is TrialPremiumResult.DemoActive
        }
    }
    internal val service = PremiumReserveServiceImpl(
        getBnbAddressUseCase = mockk<GetBnbAddressUseCase> {
            coEvery { getAddress(any()) } coAnswers {
                delay(addressDelayMs)
                val account = firstArg<Account>()
                if (account.id == nullAddressAccountId) null else SENDER
            }
        },
        statusEvaluator = object : PremiumStatusEvaluator {
            override suspend fun evaluate(accountId: String, address: String) = verified
            override suspend fun forgetAllExcept(accountIds: List<String>) = Unit
        },
        chain = chain,
        networkGate = object : PremiumNetworkGate {
            override fun isBscPaused(accountId: String) = paused
        },
        binanceApi = binanceApi,
        pendingTransactions = object : PremiumPendingTransactions {
            override suspend fun hasUnminedSpend(accountId: String, address: String) = kitPending

            override suspend fun approveTxHashes(
                accountId: String,
                address: String,
                nonces: LongRange,
            ): Map<Long, Set<String>> {
                events += "approveTxHashes:$nonces"
                if (pauseDuringApproveLookup) paused = true
                return approveHashes
            }
        },
        prices = object : DailyPriceSource {
            override suspend fun price(coin: PremiumCoin, dayEpochSeconds: Long): BigDecimal? {
                delay(priceDelayMs)
                if (pricesHang) awaitCancellation()
                return prices[coin]
            }
        },
        checkTrial = checkTrial,
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
        timeSource = dispatcher.scheduler.timeSource,
    )

    protected suspend fun check(spend: PremiumSpend) = service.check(sender, spend)

    protected fun send(coin: PremiumCoin, coins: Long) =
        PremiumSpend(coin, units(coins), Holdings.of(coin, units(coins)), RECIPIENT)

    protected fun settled(status: PremiumRuleStatus, holdings: Holdings) {
        live = holdings
        verified = AddressStatus.Known(
            status = status,
            holdings = holdings,
            state = PremiumAddressState(
                historyBlock = 900,
                historyDay = 0,
                historyStatus = status,
                holdings = holdings,
                lastScannedDay = 0,
                status = status,
                activatedDay = null,
                legacyLost = false,
            ),
        )
    }

    protected fun account(id: String) = Account(
        id = id,
        name = id,
        type = AccountType.Mnemonic(words = List(12) { "word" }, passphrase = "", scheme = MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )

    internal companion object {
        val SETTLED = ChainPhase.Settled(ChainMoment(980, 1_000), ChainMoment(500, 500))
        val PIRATE_PRICE = BigDecimal("0.02")
        val COSA_PRICE = BigDecimal("0.6")

        fun units(coins: Long): BigInteger = coins.toBigInteger() * UNITS_PER_COIN

        fun holdings(pirate: Long = 0, cosa: Long = 0) = Holdings(units(pirate), units(cosa))
    }
}

class PremiumReserveServiceImplTest : PremiumReserveServiceTestBase() {

    @Test
    fun check_soleLegacyCoinSpentBelowThreshold_legacyGoneAndFreeAboveThreshold() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))

        val check = check(send(PremiumCoin.PIRATE, 3_000))

        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(units(2_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_legacyOnBothCoinsOneSpentWhole_keepsTerms() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000, cosa = 150))

        val check = check(send(PremiumCoin.PIRATE, 12_000))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(units(12_000), check.free[PremiumCoin.PIRATE])
    }

    @Test
    fun check_legacyOnBothCoins_cheaperThresholdReservedOtherCoinFullyFree() = runTest(dispatcher) {
        // 100 COSA ($60) is cheaper to hold than 10 000 PIRATE ($200).
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 15_000, cosa = 140))

        val check = check(PremiumSpend.NONE)

        assertEquals(mapOf(PremiumCoin.PIRATE to units(15_000), PremiumCoin.COSA to units(40)), check?.free)
    }

    @Test
    fun check_beforeSnapshotBothThresholdsMet_cheaperThresholdReserved() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 15_000, cosa = 140)
        // 100 COSA ($300) now costs more than 10 000 PIRATE ($200).
        prices = mapOf(PremiumCoin.PIRATE to PIRATE_PRICE, PremiumCoin.COSA to BigDecimal(3))

        val check = check(PremiumSpend.NONE)

        assertEquals(mapOf(PremiumCoin.PIRATE to units(5_000), PremiumCoin.COSA to units(140)), check?.free)
    }

    @Test
    fun check_legacyOnBothCoinsPriceMissing_freeUnknownForBothCoins() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 15_000, cosa = 140))
        prices = mapOf(PremiumCoin.PIRATE to PIRATE_PRICE, PremiumCoin.COSA to null)

        val check = check(send(PremiumCoin.COSA, 10))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(emptyMap(), check.free)
    }

    @Test
    fun check_exactlyAtThreshold_freeZero() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(cosa = 100))

        val check = check(PremiumSpend(PremiumCoin.COSA, BigInteger.ONE))

        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(BigInteger.ZERO, check?.free?.get(PremiumCoin.COSA))
    }

    @Test
    fun check_unfinalizedDebitOnLiveBalance_lossWarnedFromRpcLatest() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        live = holdings(pirate = 10_500)

        val check = check(send(PremiumCoin.PIRATE, 1_000))

        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(units(500), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_activeWithCoinBelowMinimum_anySaleTurnsPremiumOff() = runTest(dispatcher) {
        // $80 in PIRATE, $120 in COSA: active until a sale re-checks it.
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 4_000, cosa = 200))

        val check = check(send(PremiumCoin.COSA, 1))

        assertEquals(PremiumLossKind.PREMIUM_OFF, check?.loss)
        assertEquals(BigInteger.ZERO, check?.free?.get(PremiumCoin.COSA))
    }

    @Test
    fun check_activeBothAboveTarget_freeLeavesHundredDollarsNotNinetyNine() = runTest(dispatcher) {
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 200))

        val check = check(send(PremiumCoin.PIRATE, 1))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(units(100), check.free[PremiumCoin.PIRATE])
    }

    @Test
    fun check_activeOtherCoinWithinTolerance_spentCoinKeepsItsFree() = runTest(dispatcher) {
        // 99 COSA at $1 is under the $100 asked but still worth the minimum for the rule.
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 99))

        assertEquals(units(100), check(PremiumSpend.NONE)?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_activeOtherPriceMissingSpentCoinAtTarget_freeUnknownForBothCoins() = runTest(dispatcher) {
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to null)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 100, cosa = 200))

        assertEquals(emptyMap(), check(PremiumSpend.NONE)?.free)
        assertEquals(PremiumLossKind.UNKNOWN_PRICE, check(send(PremiumCoin.PIRATE, 1))?.loss)
    }

    @Test
    fun check_ownTrialActiveOtherCoinBelowMinimum_noWarningAndNothingFree() = runTest(dispatcher) {
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 95))
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        val check = check(send(PremiumCoin.PIRATE, 50))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(BigInteger.ZERO, check.free[PremiumCoin.PIRATE])
    }

    @Test
    fun check_swapIntoUnderweightCoin_keepsActive() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 4_000, cosa = 200))

        val check = check(PremiumSpend(PremiumCoin.COSA, units(10), returned = holdings(pirate = 2_000)))

        assertNotNull(check)
        assertNull(check.loss)
    }

    @Test
    fun check_ownTrialActive_premiumOffSuppressed() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 6_000, cosa = 200))
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        val check = check(send(PremiumCoin.PIRATE, 6_000))

        assertNotNull(check)
        assertNull(check.loss)
    }

    @Test
    fun check_ownTrialActive_legacyGoneStillWarned() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        assertEquals(PremiumLossKind.LEGACY_GONE, check(send(PremiumCoin.PIRATE, 3_000))?.loss)
    }

    @Test
    fun check_trialOnAnotherWallet_premiumOffStillWarned() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 6_000, cosa = 200))
        trials[otherWallet.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        assertEquals(PremiumLossKind.PREMIUM_OFF, check(send(PremiumCoin.PIRATE, 6_000))?.loss)
    }

    @Test
    fun check_beforeSnapshot_reversibleWarningWithSnapshotDate() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)

        val check = check(send(PremiumCoin.PIRATE, 1_000))

        assertEquals(PremiumLossKind.PROMO_OFF, check?.loss)
        assertEquals(units(500), check?.free?.get(PremiumCoin.PIRATE))
        assertEquals(1_000_000L + 100 * 750, check?.snapshotMillis)
    }

    @Test
    fun check_beforeSnapshotOwnTrialActive_onlyEarlyTermsAtRisk() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        assertEquals(PremiumLossKind.SNAPSHOT_AT_RISK, check(send(PremiumCoin.PIRATE, 1_000))?.loss)
    }

    @Test
    fun check_beforeSnapshotPriceServiceHangs_answersWithoutPrices() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)
        pricesHang = true

        val check = check(send(PremiumCoin.PIRATE, 1_000))

        assertEquals(0L, testScheduler.currentTime)
        assertEquals(PremiumLossKind.PROMO_OFF, check?.loss)
        assertEquals(units(500), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_beforeSnapshotBothThresholdsPriceServiceHangs_decidedFastFreeUnknown() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 15_000, cosa = 140)
        pricesHang = true

        val check = check(send(PremiumCoin.COSA, 140))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(emptyMap(), check.free)
        // Within the swap guard's 5 s budget, so the swap is not shown as unverified.
        assertTrue(testScheduler.currentTime < 5_000)
    }

    @Test
    fun check_beforeSnapshotCountdownHangs_decidedWithoutDate() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)
        countdownHangs = true

        val check = check(send(PremiumCoin.PIRATE, 1_000))

        assertEquals(PremiumLossKind.PROMO_OFF, check?.loss)
        assertNull(check?.snapshotMillis)
    }

    @Test
    fun check_slowDecidingReadsCountdownHangs_decisionAndFreeKept() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 11_000)
        readDelayMs = 3_500
        countdownHangs = true

        val check = check(send(PremiumCoin.PIRATE, 2_000))

        assertEquals(PremiumLossKind.PROMO_OFF, check?.loss)
        assertEquals(units(1_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_settledLegacyPriceServiceHangs_decidedWithoutPrices() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 11_000))
        pricesHang = true

        val check = check(send(PremiumCoin.PIRATE, 2_000))

        assertEquals(0L, testScheduler.currentTime)
        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(units(1_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_settledActivePriceServiceHangs_unknownPrice() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 6_000, cosa = 200))
        pricesHang = true

        assertEquals(PremiumLossKind.UNKNOWN_PRICE, check(send(PremiumCoin.PIRATE, 100))?.loss)
    }

    @Test
    fun check_swapBackToSender_afterHoldsDebitAndCredit() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 4_000, cosa = 200))

        val check = check(PremiumSpend(PremiumCoin.COSA, units(10), returned = holdings(pirate = 2_000)))

        assertEquals(holdings(pirate = 6_000, cosa = 190), check?.after)
    }

    @Test
    fun check_nothingStoredButLiveCreditActivates_saleWarned() = runTest(dispatcher) {
        // Zero at the finalized block, $120 of each coin credited since.
        verified = AddressStatus.Known(PremiumRuleStatus.NONE, Holdings.ZERO, state = null)
        live = holdings(pirate = 6_000, cosa = 200)

        val check = check(send(PremiumCoin.PIRATE, 6_000))

        assertEquals(PremiumLossKind.PREMIUM_OFF, check?.loss)
        // 5 000 PIRATE left is the $100 asked.
        assertEquals(units(1_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_missingPriceLegacyOnlyOutcome_computed() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        prices = emptyMap()

        val check = check(send(PremiumCoin.PIRATE, 3_000))

        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(units(2_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_missingPriceActiveOutcome_unknownPrice() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 6_000, cosa = 200))
        prices = emptyMap()

        val check = check(send(PremiumCoin.PIRATE, 100))

        assertEquals(PremiumLossKind.UNKNOWN_PRICE, check?.loss)
        assertEquals(emptyMap(), check?.free)
    }

    @Test
    fun check_unminedKitTransaction_unverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        kitPending = true

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_pendingNonceAheadOfLatest_unverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        nonces = 6L to 5L

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_pendingNonceBehindLatestFromLaggingNode_notUnverified() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 440, cosa = 121)
        nonces = 5L to 6L

        val check = check(PremiumSpend(PremiumCoin.PIRATE, units(400)))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(units(440), check.free[PremiumCoin.PIRATE])
    }

    @Test
    fun check_promoPirateBelowThresholdCosaCoversSwap400Pirate_noLoss() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 440, cosa = 121)

        val check = check(PremiumSpend(PremiumCoin.PIRATE, units(400)))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(units(440), check.free[PremiumCoin.PIRATE])
    }

    @Test
    fun check_settledLegacyPirateBelowThresholdCosaCoversSwap400Pirate_noLoss() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 440, cosa = 121))

        val check = check(PremiumSpend(PremiumCoin.PIRATE, units(400)))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(units(440), check.free[PremiumCoin.PIRATE])
    }

    @Test
    fun check_legacyRemainingExactlyAtThreshold_noLoss() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 440, cosa = 121))

        val cosaCheck = check(PremiumSpend(PremiumCoin.COSA, units(21)))
        assertNotNull(cosaCheck)
        assertNull(cosaCheck.loss)

        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 10_400, cosa = 0))

        val pirateCheck = check(PremiumSpend(PremiumCoin.PIRATE, units(400)))
        assertNotNull(pirateCheck)
        assertNull(pirateCheck.loss)
    }

    @Test
    fun check_legacyBothDropBelowThreshold_warnsLoss() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 440, cosa = 121)

        assertEquals(PremiumLossKind.PROMO_OFF, check(PremiumSpend(PremiumCoin.COSA, units(22)))?.loss)

        phase = SETTLED
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 440, cosa = 121))

        assertEquals(PremiumLossKind.LEGACY_GONE, check(PremiumSpend(PremiumCoin.COSA, units(22)))?.loss)
    }

    @Test
    fun check_historyNotEvaluated_unverified() = runTest(dispatcher) {
        verified = AddressStatus.Unknown

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_liveBalanceUnreadable_unverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        live = null

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_bscPaused_unverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        paused = true

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_selfTransfer_noLoss() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))

        val amount = units(12_000)
        val check = check(PremiumSpend(PremiumCoin.PIRATE, amount, Holdings.of(PremiumCoin.PIRATE, amount), SENDER))

        assertNotNull(check)
        assertNull(check.loss)
    }

    @Test
    fun check_settledLegacySingleCoinPriceServiceHangs_completesAtZeroMsWithFullFree() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 440, cosa = 121))
        pricesHang = true

        val check = check(PremiumSpend(PremiumCoin.PIRATE, units(400)))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(0L, testScheduler.currentTime)
        assertEquals(units(440), check.free[PremiumCoin.PIRATE])
        assertEquals(units(21), check.free[PremiumCoin.COSA])
    }

    @Test
    fun check_activePriceLoadsRunConcurrently_completesInOneDelay() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 200))
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        priceDelayMs = 1_000L

        val check = check(PremiumSpend.NONE)

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(1_000L, testScheduler.currentTime)
        assertEquals(units(100), check.free[PremiumCoin.PIRATE])
    }
}

class PremiumReserveApproveAndWouldLoseTest : PremiumReserveServiceTestBase() {

    @Test
    fun check_slowDecidingReadsCountdownHangsUnder5sBudget_preservesDecision() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 11_000)
        readDelayMs = 1_800L
        countdownHangs = true

        val check = service.check(sender, send(PremiumCoin.PIRATE, 2_000), budgetMs = 5_000L)

        assertNotNull(check)
        assertEquals(PremiumLossKind.PROMO_OFF, check.loss)
        assertNull(check.snapshotMillis)
        assertEquals(4_700L, testScheduler.currentTime)
        assertTrue(testScheduler.currentTime < 5_000L)
    }

    @Test
    fun check_slowDecidingReadsOptionalTrialHangsUnder5sBudget_preservesDecision() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 11_000)
        readDelayMs = 1_800L
        trialHangs = true

        val check = service.check(sender, send(PremiumCoin.PIRATE, 2_000), budgetMs = 5_000L)

        assertNotNull(check)
        assertEquals(PremiumLossKind.PROMO_OFF, check.loss)
        assertEquals(4_700L, testScheduler.currentTime)
        assertTrue(testScheduler.currentTime < 5_000L)
    }

    @Test
    fun check_noneSpendActiveWithOwnTrial_exposesTrialActiveAndFullSafeFree() = runTest(dispatcher) {
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 95))
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        val check = check(PremiumSpend.NONE)

        assertNotNull(check)
        assertNull(check.loss)
        assertTrue(check.trialActive)
        assertEquals(units(200), check.safeFree[PremiumCoin.PIRATE])
        assertEquals(units(95), check.safeFree[PremiumCoin.COSA])
        assertEquals(BigInteger.ZERO, check.free[PremiumCoin.PIRATE])
        assertFalse(check.wouldLose(send(PremiumCoin.PIRATE, 200)))
    }

    @Test
    fun check_noneSpendPromoWithOwnTrial_exposesTrialActiveAndFullSafeFree() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        val check = check(PremiumSpend.NONE)

        assertNotNull(check)
        assertNull(check.loss)
        assertTrue(check.trialActive)
        assertEquals(units(10_500), check.safeFree[PremiumCoin.PIRATE])
        assertEquals(units(500), check.free[PremiumCoin.PIRATE])
        assertFalse(check.wouldLose(send(PremiumCoin.PIRATE, 1_000)))
    }

    @Test
    fun check_decidingReadsExceedBudget_returnsUnverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        readDelayMs = 3_000L

        assertEquals(
            PremiumReserveCheck.UNVERIFIED,
            service.check(sender, send(PremiumCoin.PIRATE, 1), budgetMs = 5_000L),
        )
        assertEquals(5_000L, testScheduler.currentTime)
    }

    @Test
    fun check_decidingReadsExceedDefaultBudget_returnsUnverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        readDelayMs = 11_000L

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
        assertEquals(PremiumReserveService.DEFAULT_CHECK_TIMEOUT_MS, testScheduler.currentTime)
    }

    @Test
    fun check_ineligibleAccount_returnsNull() = runTest(dispatcher) {
        val unbacked = account("unbacked").copy(isBackedUp = false)

        assertNull(service.check(unbacked, send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_nullBnbAddress_returnsNull() = runTest(dispatcher) {
        nullAddressAccountId = sender.id

        assertNull(check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_unminedKitTransaction_skipsAllRpcCalls() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        kitPending = true

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
        assertEquals(emptyList(), events)
    }

    @Test
    fun check_twoStageConcurrency_completesInTwoReadDelays() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        readDelayMs = 1_500L

        val check = check(send(PremiumCoin.PIRATE, 1_000))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(3_000L, testScheduler.currentTime)
    }

    @Test
    fun check_causalOrdering_balanceReadsStartStrictlyAfterNonceChecks() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        readDelayMs = 1_500L

        check(send(PremiumCoin.PIRATE, 1_000))

        val lastNonceDone = maxOf(
            events.indexOf("txCountDone:pending"),
            events.indexOf("txCountDone:latest"),
        )
        val firstBalanceStart = events.indexOfFirst { it.startsWith("balanceStart:") }
        assertTrue(lastNonceDone >= 0)
        assertTrue(firstBalanceStart > lastNonceDone)
    }

    @Test
    fun check_pendingNonceAheadCoveredByMinedApprove_verifiesWithoutUnverified() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 440, cosa = 121)
        nonces = 6L to 5L
        approveHashes = mapOf(5L to setOf("0xapprove"))
        minedApproves = setOf(Triple("0xapprove", SENDER, 5L))

        val check = check(PremiumSpend(PremiumCoin.PIRATE, units(400)))

        assertNotNull(check)
        assertNull(check.loss)
        assertEquals(units(440), check.free[PremiumCoin.PIRATE])
    }

    @Test
    fun check_pendingNonceAheadMultipleNoncesWithReplacement_verifiesConcurrentlyWhenAllMined() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 440, cosa = 121)
        nonces = 8L to 5L
        approveCheckDelayMs = 500L
        approveHashes = mapOf(
            5L to setOf("0xreplaced", "0x5"),
            6L to setOf("0x6"),
            7L to setOf("0x7"),
        )
        minedApproves = setOf(
            Triple("0x5", SENDER, 5L),
            Triple("0x6", SENDER, 6L),
            Triple("0x7", SENDER, 7L),
        )

        val check = check(PremiumSpend(PremiumCoin.PIRATE, units(400)))

        assertNotNull(check)
        assertNull(check.loss)
        // Nonce 5 retries 0xreplaced -> 0x5 sequentially (2 * 500 ms), while nonces 5..7 run concurrently.
        assertEquals(1_000L, testScheduler.currentTime)
    }

    @Test
    fun check_settledActiveNewTermsWithMinedApproveLaggingLatest_allowsSurplusAndWarnsBelowMinimum() =
        runTest(dispatcher) {
            prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
            settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 150, cosa = 150))
            nonces = 6L to 5L
            approveHashes = mapOf(5L to setOf("0xapprove"))
            minedApproves = setOf(Triple("0xapprove", SENDER, 5L))

            val safe = check(PremiumSpend(PremiumCoin.PIRATE, units(40)))
            assertNotNull(safe)
            assertNull(safe.loss)
            assertEquals(units(50), safe.free[PremiumCoin.PIRATE])

            val loss = check(PremiumSpend(PremiumCoin.PIRATE, units(60)))
            assertNotNull(loss)
            assertEquals(PremiumLossKind.PREMIUM_OFF, loss.loss)
            assertEquals(units(50), loss.free[PremiumCoin.PIRATE])
        }

    @Test
    fun check_pendingNonceAheadWithUnminedApprove_returnsUnverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        nonces = 6L to 5L
        approveHashes = mapOf(5L to setOf("0xapprove"))
        minedApproves = emptySet()

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_pendingNonceAheadWithWrongNonceApproveSameSetSize_returnsUnverifiedWithoutRpc() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        nonces = 6L to 5L
        approveHashes = mapOf(4L to setOf("0xold"))
        minedApproves = setOf(Triple("0xold", SENDER, 4L))

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
        coVerify(exactly = 0) { binanceApi.isTransactionMined(any(), any(), any()) }
    }

    @Test
    fun check_pendingNonceAheadWithMinedApproveOfDifferentOnChainNonce_returnsUnverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        nonces = 6L to 5L
        approveHashes = mapOf(5L to setOf("0xwrongnonce"))
        minedApproves = setOf(Triple("0xwrongnonce", SENDER, 4L))

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
        coVerify(exactly = 1) { binanceApi.isTransactionMined("0xwrongnonce", SENDER, 5L) }
    }

    @Test
    fun check_bscPausedDuringNonceGapLookup_skipsTransactionMinedRpcAndReturnsUnverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        nonces = 6L to 5L
        approveHashes = mapOf(5L to setOf("0xapprove"))
        minedApproves = setOf(Triple("0xapprove", SENDER, 5L))
        pauseDuringApproveLookup = true

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
        coVerify(exactly = 0) { binanceApi.isTransactionMined(any(), any(), any()) }
    }

    @Test
    fun check_bscPausedDuringMinedRpc_skipsLiveBalanceReadsAndReturnsUnverified() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 440, cosa = 121)
        nonces = 6L to 5L
        approveHashes = mapOf(5L to setOf("0xapprove"))
        minedApproves = setOf(Triple("0xapprove", SENDER, 5L))
        pauseDuringMinedLookup = true

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 400)))
        coVerify(exactly = 0) { binanceApi.getTokenBalanceUnits(any(), any(), any()) }
    }

    @Test
    fun check_settledLegacyLoss_doesNotWaitForTrialLookup() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 440, cosa = 121))
        trialHangs = true

        val check = check(send(PremiumCoin.COSA, 22))

        assertNotNull(check)
        assertEquals(PremiumLossKind.LEGACY_GONE, check.loss)
        assertEquals(0L, testScheduler.currentTime)
        coVerify(exactly = 0) { checkTrial.isTrialProvenActive(any()) }
    }

    @Test
    fun check_slowAddressResolutionConsumesBudget_keepsCompletedDecisionInsideOuterTimeout() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 440, cosa = 121)
        addressDelayMs = 600L
        readDelayMs = 1_800L
        countdownHangs = true

        val check = withTimeout(5_000L) {
            service.check(sender, send(PremiumCoin.COSA, 22), budgetMs = 5_000L)
        }

        assertNotNull(check)
        assertEquals(PremiumLossKind.PROMO_OFF, check.loss)
        assertNull(check.snapshotMillis)
        assertEquals(4_700L, testScheduler.currentTime)
    }

    @Test
    fun check_pendingNonceGapExceedsMaxApproveGap_shortCircuitsToUnverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        nonces = 11L to 5L

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
        assertTrue(events.none { it.startsWith("approveTxHashes:") })
        coVerify(exactly = 0) { binanceApi.isTransactionMined(any(), any(), any()) }
    }

    @Test
    fun wouldLose_selfTransferMixedCasingAndExternalRecipient_matchesRule() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        val check = check(PremiumSpend.NONE)
        assertNotNull(check)

        val selfSpend = PremiumSpend(
            coin = PremiumCoin.PIRATE,
            units = units(12_000),
            returned = Holdings.of(PremiumCoin.PIRATE, units(12_000)),
            receiver = SENDER.uppercase(),
        )
        val externalSpend = selfSpend.copy(receiver = RECIPIENT)

        assertFalse(check.wouldLose(selfSpend))
        assertTrue(check.wouldLose(externalSpend))
    }

    @Test
    fun wouldLose_swapSufficientVsInsufficientReturnedCredit_matchesRule() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 4_000, cosa = 200))
        val check = check(PremiumSpend.NONE)
        assertNotNull(check)

        val sufficient = PremiumSpend(
            coin = PremiumCoin.COSA,
            units = units(10),
            returned = Holdings.of(PremiumCoin.PIRATE, units(2_000)),
        )
        val insufficient = PremiumSpend(
            coin = PremiumCoin.COSA,
            units = units(10),
            returned = Holdings.of(PremiumCoin.PIRATE, units(100)),
        )

        assertFalse(check.wouldLose(sufficient))
        assertTrue(check.wouldLose(insufficient))
    }

    @Test
    fun wouldLose_bothLegacy_spendingOneCoinCompletelyReturnsFalse() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 15_000, cosa = 140))
        val check = check(PremiumSpend.NONE)
        assertNotNull(check)

        assertEquals(units(40), check.free[PremiumCoin.COSA])
        assertEquals(units(140), check.safeFree[PremiumCoin.COSA])
        assertFalse(check.wouldLose(send(PremiumCoin.COSA, 140)))
        assertFalse(check.wouldLose(send(PremiumCoin.PIRATE, 15_000)))
    }

    @Test
    fun wouldLose_activeTrialUnderActiveAndPromoReturnsFalse_whileSettledLegacyReturnsTrue() = runTest(dispatcher) {
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 6_000, cosa = 200))
        val activeCheck = check(PremiumSpend.NONE)
        assertNotNull(activeCheck)
        assertFalse(activeCheck.wouldLose(send(PremiumCoin.PIRATE, 6_000)))

        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)
        val promoCheck = check(PremiumSpend.NONE)
        assertNotNull(promoCheck)
        assertFalse(promoCheck.wouldLose(send(PremiumCoin.PIRATE, 10_500)))

        phase = SETTLED
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        val legacyCheck = check(PremiumSpend.NONE)
        assertNotNull(legacyCheck)
        assertTrue(legacyCheck.wouldLose(send(PremiumCoin.PIRATE, 3_000)))
    }

    @Test
    fun wouldLose_activeDollar99To100ToleranceBand_allowsDownTo99WithoutWarning() = runTest(dispatcher) {
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 99))

        val check = check(PremiumSpend.NONE)
        assertNotNull(check)

        assertEquals(units(100), check.free[PremiumCoin.PIRATE])
        assertEquals(units(101), check.safeFree[PremiumCoin.PIRATE])
        assertFalse(check.wouldLose(send(PremiumCoin.PIRATE, 101)))
        assertTrue(check.wouldLose(send(PremiumCoin.PIRATE, 102)))
    }

    @Test
    fun wouldLose_unverifiedOrNullStatus_returnsFalse() = runTest(dispatcher) {
        assertFalse(PremiumReserveCheck.UNVERIFIED.wouldLose(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_ownTrialActiveMissingPriceInRuleLoss_suppressesUnknownPrice() = runTest(dispatcher) {
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to null)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 100, cosa = 200))
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        val check = check(send(PremiumCoin.PIRATE, 1))

        assertNotNull(check)
        assertNull(check.loss)
        assertTrue(check.trialActive)
        assertEquals(units(100), check.safeFree[PremiumCoin.PIRATE])
    }

    @Test
    fun check_ownTrialActiveMissingPriceInLiveAdvanceActive_suppressesUnknownPrice() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 200))
        live = holdings(pirate = 150, cosa = 200)
        prices = emptyMap()
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        val check = check(send(PremiumCoin.PIRATE, 10))

        assertNotNull(check)
        assertNull(check.loss)
        assertTrue(check.trialActive)
    }

    @Test
    fun check_ownTrialActiveMissingPriceInLiveAdvanceNoneWithBothPositive_suppressesUnknownPrice() =
        runTest(dispatcher) {
            verified = AddressStatus.Known(PremiumRuleStatus.NONE, Holdings.ZERO, state = null)
            live = holdings(pirate = 6_000, cosa = 200)
            prices = emptyMap()
            trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

            val check = check(send(PremiumCoin.PIRATE, 10))

            assertNotNull(check)
            assertNull(check.loss)
            assertTrue(check.trialActive)
        }

    @Test
    fun check_ownTrialActiveMissingPriceInLiveAdvanceLegacyDropped_doesNotSuppressUnknownPrice() =
        runTest(dispatcher) {
            settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
            live = holdings(pirate = 6_000, cosa = 50)
            prices = emptyMap()
            trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

            val check = check(send(PremiumCoin.PIRATE, 10))

            assertEquals(PremiumLossKind.UNKNOWN_PRICE, check?.loss)
        }

    @Test
    fun legacyShortfallUnits_negativeHeldUnits_clampsToLegacyMinimum() {
        assertEquals(PremiumCoin.PIRATE.legacyMinimumUnits, PremiumCoin.PIRATE.legacyShortfallUnits(units(-500)))
        assertEquals(PremiumCoin.COSA.legacyMinimumUnits, PremiumCoin.COSA.legacyShortfallUnits(units(-10)))
    }

    @Test
    fun bothWorthMinimumSync_zeroHoldingsOrMissingPrice_returnsExpectedBooleanOrNull() {
        assertEquals(false, PremiumRule.bothWorthMinimumSync(Holdings(BigInteger.ZERO, units(200)), emptyMap()))
        assertNull(
            PremiumRule.bothWorthMinimumSync(
                Holdings(units(200), units(200)),
                mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to null),
            ),
        )
        assertEquals(
            true,
            PremiumRule.bothWorthMinimumSync(
                Holdings(units(99), units(100)),
                mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE),
            ),
        )
    }
}
