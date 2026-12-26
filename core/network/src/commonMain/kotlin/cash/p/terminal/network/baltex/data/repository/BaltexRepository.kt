package cash.p.terminal.network.baltex.data.repository

import cash.p.terminal.network.baltex.api.BaltexApi
import cash.p.terminal.network.baltex.data.entity.request.CreateExchangeBaltexRequest
import cash.p.terminal.network.baltex.domain.entity.BaltexCurrency
import cash.p.terminal.network.baltex.domain.entity.BaltexExchange
import cash.p.terminal.network.baltex.domain.entity.BaltexRate
import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.network.swaprepository.SwapProviderStatusRequest
import cash.p.terminal.network.swaprepository.SwapProviderTransactionStatusRepository
import cash.p.terminal.network.swaprepository.SwapProviderTransactionStatusResult
import cash.p.terminal.network.swaprepository.parseIsoTimestamp
import java.math.BigDecimal

class BaltexRepository internal constructor(
    private val baltexApi: BaltexApi,
) : SwapProviderTransactionStatusRepository {

    suspend fun getEnabledCurrencies(): List<BaltexCurrency> =
        baltexApi.getCurrencies()
            .filter { it.enabled }
            .map { BaltexCurrency(it.ticker, it.network, it.isNative, it.contractAddress) }

    suspend fun getRate(
        fromCurrency: String,
        fromNetwork: String,
        toCurrency: String,
        toNetwork: String,
        amount: BigDecimal,
        flow: String? = null,
    ): BaltexRate = baltexApi.getRate(fromCurrency, fromNetwork, toCurrency, toNetwork, amount, flow)
        .let { BaltexRate(min = it.min, toAmount = it.toAmount, max = it.max, rateId = it.rateId) }

    suspend fun createExchange(request: CreateExchangeBaltexRequest): BaltexExchange =
        baltexApi.createExchange(request).let {
            BaltexExchange(
                id = it.id,
                depositAddress = it.request.depositAddress,
                depositMemo = it.request.depositMemo,
                amountTo = it.request.amountToRequested,
                amountFrom = it.request.amountFromRequested,
                flow = it.request.flow,
            )
        }

    override suspend fun getTransactionStatus(
        request: SwapProviderStatusRequest,
    ): SwapProviderTransactionStatusResult {
        val exchange = baltexApi.getExchange(request.transactionId)
        val status = exchange.status.toTransactionStatus()
        // The last step pays out the requested currency; earlier ones hold intermediate amounts.
        val payout = exchange.exchanges.lastOrNull()
        val finishedAt = if (status == TransactionStatusEnum.FINISHED) {
            payout?.updated?.parseIsoTimestamp()
        } else {
            null
        }

        return SwapProviderTransactionStatusResult(
            status = status,
            amountOutReal = payout?.amountToReceived,
            finishedAt = finishedAt,
        )
    }

    private fun String.toTransactionStatus(): TransactionStatusEnum = when (lowercase()) {
        "pending" -> TransactionStatusEnum.WAITING
        "confirming" -> TransactionStatusEnum.CONFIRMING
        "exchanging" -> TransactionStatusEnum.EXCHANGING
        "sending" -> TransactionStatusEnum.SENDING
        "finished" -> TransactionStatusEnum.FINISHED
        "failed" -> TransactionStatusEnum.FAILED
        "refunded" -> TransactionStatusEnum.REFUNDED
        else -> TransactionStatusEnum.UNKNOWN
    }
}
