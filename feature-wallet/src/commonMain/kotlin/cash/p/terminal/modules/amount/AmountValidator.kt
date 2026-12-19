package cash.p.terminal.modules.amount

import cash.p.terminal.core.HSCaution
import cash.p.terminal.modules.send.SendErrorInsufficientBalance
import cash.p.terminal.modules.send.SendErrorMaximumSendAmount
import cash.p.terminal.modules.send.SendErrorMinimumSendAmount
import cash.p.terminal.resources.EthereumTransaction_Warning_CoinNeededForFee
import cash.p.terminal.resources.Res
import cash.p.terminal.strings.helpers.TranslatableString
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
    ) = when {
        coinAmount == null -> null
        coinAmount == BigDecimal.ZERO -> null
        coinAmount > availableBalance -> {
            overBalanceCaution ?: SendErrorInsufficientBalance(coinCode, availableBalance.toPlainString())
        }
        minimumSendAmount != null && coinAmount < minimumSendAmount -> {
            SendErrorMinimumSendAmount(minimumSendAmount)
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

}
