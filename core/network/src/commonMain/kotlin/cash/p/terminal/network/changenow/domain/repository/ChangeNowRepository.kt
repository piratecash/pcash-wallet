package cash.p.terminal.network.changenow.domain.repository

import cash.p.terminal.network.changenow.data.entity.request.NewTransactionRequest
import cash.p.terminal.network.changenow.domain.entity.ChangeNowCurrency
import cash.p.terminal.network.changenow.domain.entity.ExchangeAmount
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrder
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrderRequest
import cash.p.terminal.network.changenow.domain.entity.FixedRateQuote
import cash.p.terminal.network.changenow.domain.entity.FixedRateRange
import cash.p.terminal.network.changenow.domain.entity.NewTransactionResponse
import java.math.BigDecimal

interface ChangeNowRepository {
    suspend fun getAvailableCurrencies(): List<ChangeNowCurrency>

    suspend fun getExchangeAmount(
        tickerFrom: String,
        tickerTo: String,
        amount: BigDecimal
    ): ExchangeAmount

    suspend fun getMinAmount(
        tickerFrom: String,
        tickerTo: String
    ): BigDecimal

    suspend fun createTransaction(
        newTransactionRequest: NewTransactionRequest
    ): NewTransactionResponse

    /** [amount] is the deposit, or the requested output when [reverse]. */
    suspend fun getFixedRateQuote(
        tickerFrom: String,
        tickerTo: String,
        amount: BigDecimal,
        reverse: Boolean,
    ): FixedRateQuote

    /** Limits of the deposit. */
    suspend fun getFixedRateRange(
        tickerFrom: String,
        tickerTo: String,
    ): FixedRateRange

    suspend fun createFixedRateTransaction(
        request: FixedRateOrderRequest,
        rateId: String,
    ): FixedRateOrder
}
