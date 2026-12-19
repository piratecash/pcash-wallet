package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.PremiumReserveSettings
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.reserve.PremiumReserveCheck
import cash.p.terminal.premium.domain.reserve.PremiumReserveService
import cash.p.terminal.premium.domain.reserve.PremiumSpend
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class PremiumSpendGuardTest {
    private val account = mockk<Account>()
    private val service = mockk<PremiumReserveService>()
    private val settings = object : PremiumReserveSettings {
        override var reserveEnabled = true
        override var warnEnabled = true
    }
    private val guard = PremiumSpendGuard(service, settings)
    private val pirate = bscToken(PremiumCoin.PIRATE.contract)
    private val cosa = bscToken(PremiumCoin.COSA.contract)
    private val spent = slot<PremiumSpend>()

    @Test
    fun sendLossSheet_premiumOff_minimumRebuyAndOtherCoin() = runTest {
        answer(
            PremiumReserveCheck(
                loss = PremiumLossKind.PREMIUM_OFF,
                free = mapOf(PremiumCoin.PIRATE to units(1_000)),
                live = Holdings(units(6_000), units(200)),
                prices = mapOf(PremiumCoin.PIRATE to BigDecimal("0.02"), PremiumCoin.COSA to BigDecimal("0.6")),
                after = Holdings(units(4_000), units(200)),
            )
        )

        val sheet = guard.sendLossSheet(account, pirate, BigDecimal(2_000), "0xrecipient")

        assertEquals(PremiumLossKind.PREMIUM_OFF, sheet?.kind)
        assertEquals(PremiumLossOperation.SEND, sheet?.operation)
        assertAmount(4_000, sheet?.remaining)
        assertAmount(5_000, sheet?.minimum?.amount)
        assertAmount(1_000, sheet?.rebuy?.amount)
        assertEquals(true, sheet?.otherCoinSufficient)
        val sent = Holdings.of(PremiumCoin.PIRATE, units(2_000))
        assertEquals(PremiumSpend(PremiumCoin.PIRATE, units(2_000), sent, "0xrecipient"), spent.captured)
        coVerify { service.check(account, any(), PremiumReserveService.DEFAULT_CHECK_TIMEOUT_MS) }
    }

    @Test
    fun swapLossSheet_promoOff_rebuysUpToThePromoMinimumInWholeCoins() = runTest {
        answer(
            PremiumReserveCheck(
                loss = PremiumLossKind.PROMO_OFF,
                free = mapOf(PremiumCoin.PIRATE to units(2_000)),
                live = Holdings(units(12_000), BigInteger.ZERO),
                after = Holdings(units(9_155) + UNITS_PER_COIN / BigInteger.TWO, BigInteger.ZERO),
                snapshotMillis = 1_000L,
            )
        )

        val sheet = guard.swapLossSheet(account, pirate, BigDecimal("2844.5"), cosa, null, null)

        assertEquals(PremiumLossKind.PROMO_OFF, sheet?.kind)
        assertEquals(PremiumLossOperation.SWAP, sheet?.operation)
        assertAmount(10_000, sheet?.minimum?.amount)
        assertAmount(845, sheet?.rebuy?.amount)
        assertEquals(1_000L, sheet?.snapshotDate?.toEpochMilliseconds())
        coVerify { service.check(account, any(), 5_000L) }
    }

    @Test
    fun sendLossSheet_snapshotAtRiskWithNegativeAfter_clampsRebuyToLegacyMinimum() = runTest {
        answer(
            PremiumReserveCheck(
                loss = PremiumLossKind.SNAPSHOT_AT_RISK,
                free = mapOf(PremiumCoin.COSA to units(20)),
                live = Holdings(BigInteger.ZERO, units(120)),
                after = Holdings(BigInteger.ZERO, units(-5)),
                snapshotMillis = 2_000L,
            )
        )

        val sheet = guard.sendLossSheet(account, cosa, BigDecimal(125), "0xrecipient")

        assertEquals(PremiumLossKind.SNAPSHOT_AT_RISK, sheet?.kind)
        assertAmount(100, sheet?.minimum?.amount)
        assertAmount(100, sheet?.rebuy?.amount)
        assertAmount(0, sheet?.remaining)
        assertEquals(2_000L, sheet?.snapshotDate?.toEpochMilliseconds())
    }

    @Test
    fun sendLossSheet_premiumOffByOtherCoin_rebuysOnlyTheDeficientCoin() = runTest {
        // $200 of PIRATE, $80 of COSA: any sale re-checks both and COSA is short.
        answer(
            PremiumReserveCheck(
                loss = PremiumLossKind.PREMIUM_OFF,
                free = mapOf(PremiumCoin.PIRATE to BigInteger.ZERO),
                live = Holdings(units(10_000), units(133)),
                prices = mapOf(PremiumCoin.PIRATE to BigDecimal("0.02"), PremiumCoin.COSA to BigDecimal("0.6")),
                after = Holdings(units(9_950), units(133)),
            )
        )

        val sheet = guard.sendLossSheet(account, pirate, BigDecimal(50), "0xrecipient")

        assertEquals(PremiumLossKind.PREMIUM_OFF, sheet?.kind)
        assertNull(sheet?.rebuy)
        assertEquals(PremiumCoin.COSA, sheet?.otherRebuy?.coin)
        assertAmount(34, sheet?.otherRebuy?.amount)
        assertFalse(sheet?.otherCoinSufficient ?: true)
    }

    @Test
    fun swapLossSheet_premiumOffWithCreditBack_rebuysFromHoldingsAfterTheSwap() = runTest {
        // $106 PIRATE and $95 COSA; 10 PIRATE swapped for at least 9.9 COSA.
        answer(
            PremiumReserveCheck(
                loss = PremiumLossKind.PREMIUM_OFF,
                free = mapOf(PremiumCoin.PIRATE to BigInteger.ZERO),
                live = Holdings(units(106), units(95)),
                prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE),
                after = Holdings(units(96), units(95) + UNITS_PER_COIN * BigInteger.valueOf(99) / BigInteger.TEN),
            )
        )

        val sheet = guard.swapLossSheet(account, pirate, BigDecimal(10), cosa, BigDecimal("9.9"), recipient = null)

        assertEquals(PremiumLossKind.PREMIUM_OFF, sheet?.kind)
        assertAmount(96, sheet?.remaining)
        assertAmount(4, sheet?.rebuy?.amount)
        assertNull(sheet?.otherRebuy)
        assertEquals(true, sheet?.otherCoinSufficient)
    }

    @Test
    fun sendLossSheet_premiumOffOtherPriceMissing_leavesAmountsUnset() = runTest {
        answer(
            PremiumReserveCheck(
                loss = PremiumLossKind.PREMIUM_OFF,
                free = mapOf(PremiumCoin.PIRATE to BigInteger.ZERO),
                live = Holdings(units(6_000), units(200)),
                prices = mapOf(PremiumCoin.PIRATE to BigDecimal("0.02"), PremiumCoin.COSA to null),
                after = Holdings(BigInteger.ZERO, units(200)),
            )
        )

        val sheet = guard.sendLossSheet(account, pirate, BigDecimal(6_000), "0xrecipient")

        assertEquals(PremiumLossKind.PREMIUM_OFF, sheet?.kind)
        assertNull(sheet?.minimum)
        assertNull(sheet?.rebuy)
        assertNull(sheet?.otherRebuy)
    }

    @Test
    fun sendLossSheet_unverifiedAndUnknownPrice_offerNoFreeAmount() = runTest {
        answer(PremiumReserveCheck.UNVERIFIED)
        val unverified = guard.sendLossSheet(account, pirate, BigDecimal.ONE, "0xrecipient")
        assertEquals(PremiumLossKind.UNVERIFIED, unverified?.kind)
        assertFalse(unverified?.canSendFree ?: true)

        answer(PremiumReserveCheck(PremiumLossKind.UNKNOWN_PRICE, emptyMap(), Holdings.ZERO))
        val unknownPrice = guard.sendLossSheet(account, pirate, BigDecimal.ONE, "0xrecipient")
        assertEquals(PremiumLossKind.UNKNOWN_PRICE, unknownPrice?.kind)
        assertFalse(unknownPrice?.canSendFree ?: true)
    }

    @Test
    fun sendLossSheet_warningsOff_skipsTheCheck() = runTest {
        settings.warnEnabled = false

        assertNull(guard.sendLossSheet(account, pirate, BigDecimal.ONE, "0xrecipient"))
        coVerify(exactly = 0) { service.check(any(), any(), any()) }
    }

    @Test
    fun sendLossSheet_nonBscTokenWithSameContract_skipsTheCheck() = runTest {
        val ethToken = Token(
            coin = Coin(uid = PremiumCoin.PIRATE.contract, name = "Token", code = "PIRATE"),
            blockchain = Blockchain(BlockchainType.Ethereum, "ETH", null),
            type = TokenType.Eip20(PremiumCoin.PIRATE.contract),
            decimals = 8,
        )

        assertNull(guard.sendLossSheet(account, ethToken, BigDecimal.ONE, "0x1"))
        coVerify(exactly = 0) { service.check(any(), any(), any()) }
    }

    @Test
    fun sendLossSheet_notPremiumCoin_skipsTheCheck() = runTest {
        val usdt = bscToken("0x55d398326f99059ff775485246999027b3197955")

        assertNull(guard.sendLossSheet(account, usdt, BigDecimal.ONE, "0x1"))
        coVerify(exactly = 0) { service.check(any(), any(), any()) }
    }

    @Test
    fun sendLossSheet_spentCoinStillAccepted_rebuysOnlyTheOtherCoin() = runTest {
        // 101 PIRATE and 95 COSA at $1; 99.50 PIRATE left is within the accepted $99.
        val dollar = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        val after = Holdings(units(99) + UNITS_PER_COIN / BigInteger.TWO, units(95))
        answer(
            PremiumReserveCheck(
                loss = PremiumLossKind.PREMIUM_OFF,
                free = mapOf(PremiumCoin.PIRATE to BigInteger.ZERO),
                live = Holdings(units(101), units(95)),
                prices = dollar,
                after = after,
            )
        )

        val sheet = guard.sendLossSheet(account, pirate, BigDecimal("1.5"), "0xrecipient")

        assertEquals(PremiumLossKind.PREMIUM_OFF, sheet?.kind)
        assertNull(sheet?.rebuy)
        assertAmount(5, sheet?.otherRebuy?.amount)
    }

    @Test
    fun swapLossSheet_onChainIntoPremiumCoin_roundsSpendUpAndReturnedDown() = runTest {
        answer(PremiumReserveCheck(loss = null, free = emptyMap(), live = Holdings.ZERO))

        assertNull(
            guard.swapLossSheet(
                account = account,
                tokenIn = cosa,
                amountIn = BigDecimal("1.000000001"),
                tokenOut = pirate,
                amountOutMin = BigDecimal("2.999999999"),
                recipient = null,
            )
        )
        assertEquals(BigInteger.valueOf(100_000_001L), spent.captured.units)
        assertEquals(Holdings.of(PremiumCoin.PIRATE, BigInteger.valueOf(299_999_999L)), spent.captured.returned)
        assertNull(spent.captured.receiver)
    }

    @Test
    fun swapLossSheet_offChain_debitOnly() = runTest {
        val live = Holdings(BigInteger.ZERO, units(118))
        val free = mapOf(PremiumCoin.COSA to units(18))
        answer(PremiumReserveCheck(loss = PremiumLossKind.LEGACY_GONE, free = free, live = live))

        val sheet = guard.swapLossSheet(account, cosa, BigDecimal(100), pirate, amountOutMin = null, recipient = null)

        assertEquals(Holdings.ZERO, spent.captured.returned)
        assertEquals(PremiumLossKind.LEGACY_GONE, sheet?.kind)
        assertEquals(PremiumLossOperation.SWAP, sheet?.operation)
        assertAmount(100, sheet?.minimum?.amount)
        assertAmount(18, sheet?.free)
        assertTrue(sheet?.canSendFree ?: false)
    }

    @Test
    fun reserve_freeAndReservedPartOfBalance() = runTest {
        val live = Holdings(units(12_000), BigInteger.ZERO)
        answer(PremiumReserveCheck(loss = null, free = mapOf(PremiumCoin.PIRATE to units(2_000)), live = live))

        val reserve = guard.reserve(account, pirate).single()

        assertAmount(2_000, reserve?.free)
        assertAmount(10_000, reserve?.reserve)
        assertEquals(true, reserve?.hint(BigDecimal(3_000))?.amountExceedsFree)
    }

    @Test
    fun reserve_firstCheckUnverified_publishesUnknownThenRetriesAfter15Seconds() = runTest(StandardTestDispatcher()) {
        val known = PremiumReserveCheck(
            loss = null,
            free = mapOf(PremiumCoin.PIRATE to units(1_000)),
            live = Holdings(units(11_000), BigInteger.ZERO),
        )
        coEvery { service.check(account, any(), any()) } returnsMany listOf(PremiumReserveCheck.UNVERIFIED, known)

        val published = guard.reserve(account, pirate).toList()

        assertEquals(15_000L, testScheduler.currentTime)
        assertEquals(2, published.size)
        assertNull(published.first())
        assertAmount(1_000, guard.maxSpend(checkNotNull(published.last()), BigDecimal(11_000)))
    }

    @Test
    fun reserve_serviceReturnsNull_stopsImmediatelyWithoutRetry() = runTest(StandardTestDispatcher()) {
        coEvery { service.check(account, any(), any()) } returns null

        val published = guard.reserve(account, pirate).toList()

        assertEquals(0L, testScheduler.currentTime)
        assertEquals(listOf<PremiumReserve?>(null), published)
        coVerify(exactly = 1) { service.check(account, any(), any()) }
    }

    @Test
    fun reserveHint_usesWouldLoseForSafeFreeReturnedCreditAndRecipient() = runTest {
        val bandCheck = PremiumReserveCheck(
            loss = null,
            free = mapOf(PremiumCoin.PIRATE to units(600)),
            live = Holdings(units(10_600), units(100)),
            prices = mapOf(PremiumCoin.PIRATE to BigDecimal("0.01"), PremiumCoin.COSA to BigDecimal.ONE),
            safeFree = mapOf(PremiumCoin.PIRATE to units(700)),
            senderAddress = "0xSender",
            status = PremiumRuleStatus.ACTIVE,
            trialActive = false,
        )
        answer(bandCheck)

        val bandReserve = checkNotNull(guard.reserve(account, pirate).single())
        assertFalse(checkNotNull(bandReserve.hint(BigDecimal(650))).amountExceedsFree)
        assertTrue(checkNotNull(bandReserve.hint(BigDecimal(750), recipient = "0xExternal")).amountExceedsFree)

        val creditCheck = PremiumReserveCheck(
            loss = null,
            free = mapOf(PremiumCoin.PIRATE to BigInteger.ZERO),
            live = Holdings(units(10_600), units(95)),
            prices = mapOf(PremiumCoin.PIRATE to BigDecimal("0.01"), PremiumCoin.COSA to BigDecimal.ONE),
            safeFree = mapOf(PremiumCoin.PIRATE to BigInteger.ZERO),
            senderAddress = "0xSender",
            status = PremiumRuleStatus.ACTIVE,
            trialActive = false,
        )
        answer(creditCheck)

        val creditReserve = checkNotNull(guard.reserve(account, pirate).single())
        assertFalse(
            checkNotNull(
                creditReserve.hint(
                    amount = BigDecimal(650),
                    returnedCoin = PremiumCoin.COSA,
                    returnedAmount = BigDecimal(5),
                    recipient = "0xSENDER",
                )
            ).amountExceedsFree,
        )
        assertTrue(
            checkNotNull(
                creditReserve.hint(
                    amount = BigDecimal(650),
                    returnedCoin = PremiumCoin.COSA,
                    returnedAmount = BigDecimal(5),
                    recipient = "0xExternal",
                )
            ).amountExceedsFree,
        )
    }

    @Test
    fun acceptedPremiumLoss_covers_requiresMatchingKindCoinTokenOutRecipientAndAmount() {
        val sheet = PremiumLossSheetState(
            kind = PremiumLossKind.LEGACY_GONE,
            operation = PremiumLossOperation.SWAP,
            coin = PremiumCoin.PIRATE,
            amount = BigDecimal(2_000),
            free = BigDecimal(1_000),
        )
        val accepted = AcceptedPremiumLoss(
            kind = PremiumLossKind.LEGACY_GONE,
            coin = PremiumCoin.PIRATE,
            amount = BigDecimal(2_500),
            tokenOutId = "bsc|eip20|cosa",
            recipient = "0xAbCd",
        )

        assertTrue(accepted.covers(sheet, "bsc|eip20|cosa", "0xabcd"))
        assertFalse(accepted.covers(sheet.copy(kind = PremiumLossKind.UNVERIFIED), "bsc|eip20|cosa", "0xabcd"))
        assertFalse(accepted.covers(sheet.copy(coin = PremiumCoin.COSA), "bsc|eip20|cosa", "0xabcd"))
        assertFalse(accepted.covers(sheet.copy(amount = BigDecimal(2_501)), "bsc|eip20|cosa", "0xabcd"))
        assertFalse(accepted.covers(sheet, "bsc|eip20|other", "0xabcd"))
        assertFalse(accepted.covers(sheet, "bsc|eip20|cosa", null))
    }

    @Test
    fun maxSpend_reserveOn_clampsToBalance() {
        val reserve = PremiumReserve(free = BigDecimal(2_000), reserve = BigDecimal(10_000))

        assertAmount(2_000, guard.maxSpend(reserve, BigDecimal(12_000)))
        assertAmount(1_500, guard.maxSpend(reserve, BigDecimal(1_500)))
    }

    @Test
    fun bscTokenQueryId_matchesCanonicalLowercaseWalletQueryIds() {
        assertEquals(TokenQuery.PirateCashBnb.id, PremiumCoin.PIRATE.bscTokenQueryId())
        assertEquals(TokenQuery.CosantaBnb.id, PremiumCoin.COSA.bscTokenQueryId())

        val hiddenManager = mockk<IBalanceHiddenManager> {
            every { balanceHidden } returns false
            every { isWalletBalanceHidden(any()) } answers { firstArg<String>() == TokenQuery.CosantaBnb.id }
        }
        assertTrue(pirate.isOtherPremiumBalanceHidden(hiddenManager))
        assertFalse(cosa.isOtherPremiumBalanceHidden(hiddenManager))
    }

    @Test
    fun maxSpend_reserveOff_wholeBalance() {
        settings.reserveEnabled = false
        val reserve = PremiumReserve(free = BigDecimal(2_000), reserve = BigDecimal(10_000))

        assertAmount(12_000, guard.maxSpend(reserve, BigDecimal(12_000)))
    }

    private fun answer(check: PremiumReserveCheck) {
        coEvery { service.check(account, capture(spent), any()) } returns check
    }

    private fun assertAmount(expected: Long, actual: BigDecimal?) =
        assertEquals(0, actual?.compareTo(BigDecimal(expected)), "$actual")

    private fun units(coins: Long): BigInteger = coins.toBigInteger() * UNITS_PER_COIN

    private fun bscToken(contract: String) = Token(
        coin = Coin(uid = contract, name = "Token", code = "TKN"),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Eip20(contract),
        decimals = 8,
    )
}
