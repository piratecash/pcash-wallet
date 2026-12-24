package cash.p.terminal.wallet

import io.horizontalsystems.core.common.CommonParcelable
import io.horizontalsystems.core.common.CommonParcelize
import java.math.BigDecimal

@CommonParcelize
enum class StackingType(
    val ticker: String,
    val apiCode: String,
    val coinUid: String,
    val contract: String,
    val minStackingAmount: Int,
    val exampleAmount: BigDecimal,
    val maxHoursUntilFirstAccrual: Int?,
) : CommonParcelable {
    PCASH("PIRATE", "pirate", "piratecash", PirateContracts.PIRATE_CONTRACT, 100, BigDecimal(10_000), 9),
    COSANTA("COSA", "cosa", "cosanta", PirateContracts.COSANTA_CONTRACT, 1, BigDecimal(1_000), 36),
    WDASH("wDASH", "dash", "wdash", PirateContracts.WDASH_CONTRACT, 1, BigDecimal("3.5"), null);

    companion object {
        fun ofCoin(coinUid: String): StackingType? = entries.find { it.coinUid == coinUid }
    }
}

fun Wallet.stackingType(): StackingType? = when {
    isPirateCash() -> StackingType.PCASH
    isCosanta() -> StackingType.COSANTA
    isWDash() -> StackingType.WDASH
    else -> null
}
