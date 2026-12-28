package cash.p.terminal.network.changenow.data.mapper

import cash.p.terminal.network.changenow.data.entity.ChangeNowCurrencyDto
import cash.p.terminal.network.changenow.data.entity.ExchangeAmountDto
import cash.p.terminal.network.changenow.data.entity.FixedRateAmountDto
import cash.p.terminal.network.changenow.data.entity.FixedRateDepositDto
import cash.p.terminal.network.changenow.data.entity.FixedRateRangeDto
import cash.p.terminal.network.changenow.data.entity.FixedRateTransactionDto
import cash.p.terminal.network.changenow.data.entity.MinAmountDto
import cash.p.terminal.network.changenow.data.entity.NewTransactionResponseDto
import cash.p.terminal.network.changenow.data.entity.TransactionStatusDto
import cash.p.terminal.network.changenow.data.entity.request.NewFixedRateTransactionRequest
import cash.p.terminal.network.changenow.domain.entity.ChangeNowCurrency
import cash.p.terminal.network.changenow.domain.entity.ExchangeAmount
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrder
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrderRequest
import cash.p.terminal.network.changenow.domain.entity.FixedRateQuote
import cash.p.terminal.network.changenow.domain.entity.FixedRateRange
import cash.p.terminal.network.changenow.domain.entity.NewTransactionResponse
import cash.p.terminal.network.changenow.domain.entity.TransactionStatus
import cash.p.terminal.network.changenow.domain.entity.mandatoryMemo
import cash.p.terminal.network.changenow.domain.entity.toStatus
import cash.p.terminal.network.swaprepository.parseIsoTimestamp

internal class ChangeNowMapper {
    fun mapCurrencyDtoToCurrency(list: List<ChangeNowCurrencyDto>) =
        list.map {
            ChangeNowCurrency(
                ticker = it.ticker,
                name = it.name,
                image = it.image,
                hasExternalId = it.hasExternalId,
                isExtraIdSupported = it.isExtraIdSupported,
                isFiat = it.isFiat,
                featured = it.featured,
                isStable = it.isStable,
                supportsFixedRate = it.supportsFixedRate
            )
        }

    fun mapExchangeAmountDto(dto: ExchangeAmountDto) = ExchangeAmount(
        estimatedAmount = dto.estimatedAmount?.toBigDecimalOrNull(),
        transactionSpeedForecast = dto.transactionSpeedForecast,
        warningMessage = dto.warningMessage
    )

    fun mapMinAmountDto(dto: MinAmountDto) = dto.minAmount!!.toBigDecimal()

    fun mapNewTransactionResponseDto(dto: NewTransactionResponseDto) = NewTransactionResponse(
        id = dto.id,
        payinAddress = dto.payinAddress,
        payoutAddress = dto.payoutAddress,
        payoutExtraId = dto.payoutExtraId,
        fromCurrency = dto.fromCurrency,
        toCurrency = dto.toCurrency,
        refundAddress = dto.refundAddress,
        refundExtraId = dto.refundExtraId,
        payinExtraId = dto.payinExtraId,
        payinExtraIdName = dto.payinExtraIdName,
        amount = dto.amount.toBigDecimal(),
    )

    fun mapFixedRateAmountDto(dto: FixedRateAmountDto) = FixedRateQuote(
        amount = dto.estimatedAmount,
        rateId = dto.rateId,
        transactionSpeedForecast = dto.transactionSpeedForecast,
    )

    fun mapFixedRateDepositDto(dto: FixedRateDepositDto) = FixedRateQuote(
        amount = dto.estimatedDeposit,
        rateId = dto.rateId,
    )

    fun mapFixedRateRangeDto(dto: FixedRateRangeDto) = FixedRateRange(dto.minAmount, dto.maxAmount)

    fun mapFixedRateOrderRequest(request: FixedRateOrderRequest, rateId: String): NewFixedRateTransactionRequest {
        val amount = request.amount.toPlainString()
        return NewFixedRateTransactionRequest(
            from = request.from,
            to = request.to,
            address = request.address,
            refundAddress = request.refundAddress,
            rateId = rateId,
            amount = amount.takeUnless { request.reverse },
            result = amount.takeIf { request.reverse },
        )
    }

    fun mapFixedRateTransactionDto(dto: FixedRateTransactionDto, reverse: Boolean) = FixedRateOrder(
        id = dto.id,
        payinAddress = dto.payinAddress,
        memo = mandatoryMemo(dto.payinExtraIdName, dto.payinExtraId),
        amountIn = if (reverse) dto.amount else dto.directedAmount,
        amountOut = if (reverse) dto.directedAmount else dto.amount,
        validUntilMillis = dto.validUntil?.parseIsoTimestamp(),
    )

    fun mapTransactionStatusDto(dto: TransactionStatusDto) = TransactionStatus(
        status = dto.status.toStatus(),
        payinAddress = dto.payinAddress,
        payoutAddress = dto.payoutAddress,
        fromCurrency = dto.fromCurrency,
        toCurrency = dto.toCurrency,
        id = dto.id,
        updatedAt = dto.updatedAt,
        amountReceive = dto.amountReceive?.toBigDecimalOrNull()
    )
}
