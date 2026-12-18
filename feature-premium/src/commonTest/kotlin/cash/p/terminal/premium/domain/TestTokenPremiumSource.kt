package cash.p.terminal.premium.domain

import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.premium.domain.status.AddressStatus
import cash.p.terminal.premium.domain.status.PremiumChain
import cash.p.terminal.premium.domain.status.PremiumStatusEvaluator
import cash.p.terminal.premium.domain.status.TokenPremiumSource
import cash.p.terminal.premium.domain.usecase.CheckAdapterPremiumBalanceUseCase
import cash.p.terminal.premium.domain.usecase.GetBnbAddressUseCase
import cash.p.terminal.wallet.IAccountsStorage
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import java.math.BigDecimal

/** A token source whose status is the promo rule over the test's `binanceApi.getTokenBalance` stubs. */
internal fun tokenPremiumSourceOf(
    getBnbAddressUseCase: GetBnbAddressUseCase,
    checkAdapterPremiumBalanceUseCase: CheckAdapterPremiumBalanceUseCase,
    binanceApi: BinanceApi,
    networkGate: PremiumNetworkGate = mockk { every { isBscPaused(any()) } returns false },
    statusEvaluator: PremiumStatusEvaluator = StubbedBalanceEvaluator(binanceApi),
    chain: PremiumChain = mockk(relaxed = true),
    allStoredAccountIds: List<String> = emptyList(),
): TokenPremiumSource {
    val accountsStorage = mockk<IAccountsStorage>()
    every { accountsStorage.allStoredAccountIds } returns allStoredAccountIds
    return TokenPremiumSource(
        getBnbAddressUseCase = getBnbAddressUseCase,
        checkAdapterPremiumBalanceUseCase = checkAdapterPremiumBalanceUseCase,
        statusEvaluator = statusEvaluator,
        networkGate = networkGate,
        chain = chain,
        accountsStorage = accountsStorage,
    )
}

/** PIRATE first, as the chain status reads both; a failed balance is unknown unless the other coin decides. */
private class StubbedBalanceEvaluator(private val binanceApi: BinanceApi) : PremiumStatusEvaluator {
    override suspend fun evaluate(accountId: String, address: String): AddressStatus {
        var holdings = Holdings.ZERO
        var unknown = false
        for (coin in PremiumCoin.entries) {
            val units = balanceUnits(coin, address)
            if (units == null) {
                unknown = true
                continue
            }
            holdings += Holdings.of(coin, units)
            if (holdings.meetsLegacy(coin)) return known(holdings)
        }
        return if (unknown) AddressStatus.Unknown else known(holdings)
    }

    private fun known(holdings: Holdings) = AddressStatus.Known(PremiumRule.promoStatus(holdings), holdings, null)

    override suspend fun forgetAllExcept(accountIds: List<String>) = Unit

    private suspend fun balanceUnits(coin: PremiumCoin, address: String) = try {
        binanceApi.getTokenBalance(coin.contract, address)?.balance
            ?.multiply(BigDecimal(UNITS_PER_COIN))?.toBigInteger()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
