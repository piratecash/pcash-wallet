package cash.p.terminal.network.changenow.data.repository

import cash.p.terminal.network.changenow.api.ChangeNowApi
import cash.p.terminal.network.changenow.data.entity.request.NewTransactionRequest
import cash.p.terminal.network.changenow.data.mapper.ChangeNowMapper
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrderRequest
import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.network.changenow.domain.repository.ChangeNowRepository
import cash.p.terminal.network.swaprepository.SwapProviderStatusRequest
import cash.p.terminal.network.swaprepository.SwapProviderTransactionStatusRepository
import cash.p.terminal.network.swaprepository.SwapProviderTransactionStatusResult
import cash.p.terminal.network.swaprepository.parseIsoTimestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal

internal class ChangeNowRepositoryImpl(
    private val changeNowApi: ChangeNowApi,
    private val changeNowMapper: ChangeNowMapper
) : ChangeNowRepository, SwapProviderTransactionStatusRepository {
    override suspend fun getAvailableCurrencies() = withContext(Dispatchers.IO) {
        changeNowApi.getAvailableCurrencies().let(changeNowMapper::mapCurrencyDtoToCurrency)
    }

    override suspend fun getExchangeAmount(
        tickerFrom: String,
        tickerTo: String,
        amount: BigDecimal
    ) = withContext(Dispatchers.IO) {
        changeNowApi.getExchangeAmount(tickerFrom, tickerTo, amount)
            .let(changeNowMapper::mapExchangeAmountDto)
    }

    override suspend fun getMinAmount(
        tickerFrom: String,
        tickerTo: String
    ) = withContext(Dispatchers.IO) {
        changeNowApi.getMinAmount(tickerFrom, tickerTo)
            .let(changeNowMapper::mapMinAmountDto)
    }

    override suspend fun createTransaction(
        newTransactionRequest: NewTransactionRequest
    ) = withContext(Dispatchers.IO) {
        changeNowApi.createTransaction(newTransactionRequest)
            .let(changeNowMapper::mapNewTransactionResponseDto)
    }

    override suspend fun getFixedRateQuote(
        tickerFrom: String,
        tickerTo: String,
        amount: BigDecimal,
        reverse: Boolean,
    ) = withContext(Dispatchers.IO) {
        if (reverse) {
            changeNowApi.getFixedRateDeposit(tickerFrom, tickerTo, amount)
                .let(changeNowMapper::mapFixedRateDepositDto)
        } else {
            changeNowApi.getFixedRateAmount(tickerFrom, tickerTo, amount)
                .let(changeNowMapper::mapFixedRateAmountDto)
        }
    }

    override suspend fun getFixedRateRange(
        tickerFrom: String,
        tickerTo: String,
    ) = withContext(Dispatchers.IO) {
        changeNowApi.getFixedRateRange(tickerFrom, tickerTo)
            .let(changeNowMapper::mapFixedRateRangeDto)
    }

    override suspend fun createFixedRateTransaction(
        request: FixedRateOrderRequest,
        rateId: String,
    ) = withContext(Dispatchers.IO) {
        changeNowApi.createFixedRateTransaction(
            request = changeNowMapper.mapFixedRateOrderRequest(request, rateId),
            reverse = request.reverse,
        ).let { changeNowMapper.mapFixedRateTransactionDto(it, request.reverse) }
    }

    override suspend fun getTransactionStatus(
        request: SwapProviderStatusRequest,
    ): SwapProviderTransactionStatusResult = withContext(Dispatchers.IO) {
        val status = changeNowApi.getTransactionStatus(request.transactionId)
            .let(changeNowMapper::mapTransactionStatusDto)

        val finishedAt = if (status.status == TransactionStatusEnum.FINISHED) {
            status.updatedAt.parseIsoTimestamp()
        } else {
            null
        }

        SwapProviderTransactionStatusResult(
            status = status.status,
            amountOutReal = status.amountReceive,
            finishedAt = finishedAt
        )
    }
}
