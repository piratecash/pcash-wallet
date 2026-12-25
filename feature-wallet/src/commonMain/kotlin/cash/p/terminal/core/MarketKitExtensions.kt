package cash.p.terminal.core

import cash.p.terminal.entities.FeePriceScale
import io.horizontalsystems.core.entities.BlockchainType

val BlockchainType.feePriceScale: FeePriceScale
    get() = when (this) {
        BlockchainType.Avalanche -> FeePriceScale.Navax
        else -> FeePriceScale.Gwei
    }

val BlockchainType.isUtxoBased: Boolean
    get() = isBtcLike || this == BlockchainType.Zcash
