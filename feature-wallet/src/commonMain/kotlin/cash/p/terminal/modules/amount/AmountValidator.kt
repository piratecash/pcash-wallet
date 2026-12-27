package cash.p.terminal.modules.amount

import cash.p.terminal.core.HSCaution
import cash.p.terminal.modules.send.SendErrorInsufficientBalance
import cash.p.terminal.modules.send.SendErrorMaximumSendAmount
import cash.p.terminal.modules.send.SendErrorMinimumSendAmount
import cash.p.terminal.resources.EthereumTransaction_Warning_CoinNeededForFee
import cash.p.terminal.resources.Res
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.amount.AmountUnit
import java.math.BigDecimal

class AmountValidator {

    fun validate(
        coinAmount: BigDecimal?,
        coinCode: String,
        availableBalance: BigDecimal,
        minimumSendAmount: BigDecimal? = null,
        maximumSendAmount: BigDecimal? = null,
        leaveSomeBalanceForFee: Boolean = false,
        overBalanceCaution: HSCaution? = null,
        unit: AmountUnit? = null,
    ) = when {
        coinAmount == null -> null
        coinAmount == BigDecimal.ZERO -> null
        coinAmount > availableBalance -> {
            overBalanceCaution ?: SendErrorInsufficientBalance(coinCode, unit.amount(availableBalance).toPlainString())
        }
        minimumSendAmount != null && coinAmount < minimumSendAmount -> {
            SendErrorMinimumSendAmount(unit.minimumText(minimumSendAmount))
        }
        maximumSendAmount != null && coinAmount > maximumSendAmount -> {
            SendErrorMaximumSendAmount(maximumSendAmount)
        }
        leaveSomeBalanceForFee && coinAmount == availableBalance -> {
            HSCaution(
                TranslatableString.ResString(Res.string.EthereumTransaction_Warning_CoinNeededForFee, coinCode),
                HSCaution.Type.Warning
            )
        }
        else -> null
    }

    private fun AmountUnit?.amount(value: BigDecimal): BigDecimal = this?.fromCoin(value) ?: value

    private fun AmountUnit?.minimumText(value: BigDecimal): Any =
        if (this?.isSats == true) "${fromCoin(value).toPlainString()} $code" else value
}
