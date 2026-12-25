package cash.p.terminal.core

import cash.p.terminal.entities.FeePriceScale
import io.horizontalsystems.core.entities.BlockchainType

val BlockchainType.feePriceScale: FeePriceScale
    get() = when (this) {
        BlockchainType.Avalanche -> FeePriceScale.Navax
        else -> FeePriceScale.Gwei
    }

/** Step of the +/- fee buttons, in wei. */
val BlockchainType.feePriceStep: Long
    get() = when (this) {
        BlockchainType.RobinhoodChain -> 1_000_000L
        else -> feePriceScale.scaleValue.toLong()
    }

val BlockchainType.isUtxoBased: Boolean
    get() = isBtcLike || this == BlockchainType.Zcash
