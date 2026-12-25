package cash.p.terminal.ui_compose

import io.horizontalsystems.core.common.CommonParcelable
import io.horizontalsystems.core.common.CommonParcelize

/** Everything after [coinUid] is optional: names of the enums the coin page is made of, an unknown one is ignored. */
@CommonParcelize
data class CoinFragmentInput(
    val coinUid: String,
    val compareUid: String? = null,
    val period: String? = null,
    val mode: String? = null,
    val tab: String? = null,
) : CommonParcelable
