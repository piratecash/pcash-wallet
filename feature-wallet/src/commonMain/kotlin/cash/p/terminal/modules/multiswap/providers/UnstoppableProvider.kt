package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_exolix
import cash.p.terminal.resources.ic_quickex
import cash.p.terminal.resources.ic_unstoppable_barter
import cash.p.terminal.resources.ic_unstoppable_cce
import cash.p.terminal.resources.ic_unstoppable_circle
import cash.p.terminal.resources.ic_unstoppable_letsexchange
import cash.p.terminal.resources.ic_unstoppable_near
import cash.p.terminal.resources.ic_unstoppable_pegasus
import cash.p.terminal.resources.ic_unstoppable_stealthex
import cash.p.terminal.resources.ic_unstoppable_swapuz
import org.jetbrains.compose.resources.DrawableResource

/**
 * Unstoppable v2 aggregator sub-providers this app routes through. [apiId] is the exact string
 * the v2 API expects (`providers` set on `/v2/rate`, `provider` field on `/v2/swap`, `provider`
 * query param on `/v2/tokens`) — do not rename without checking the API contract.
 *
 * [riskType] is derived from the provider's own type/compliance posture (DEX-style routing vs.
 * CEX with AML pre-check vs. CEX with AML review vs. CEX with neither), matching the convention
 * already used by [ExolixProvider]/[QuickexProvider]/[ChangeNowProvider] — it is not a mechanical
 * copy of Unstoppable's own risk classification.
 *
 * [isEvm] selects the wrapper: EVM sub-providers commit a signed transaction the wallet broadcasts
 * ([UnstoppableEvmSwapProvider]); the rest deposit to an address ([UnstoppableSwapProvider]).
 */
enum class UnstoppableProvider(
    val apiId: String,
    val title: String,
    val icon: DrawableResource,
    val riskType: ProviderRiskType,
    val isEvm: Boolean,
    val isCex: Boolean,
) {
    Near(
        apiId = "NEAR",
        title = "Near",
        icon = Res.drawable.ic_unstoppable_near,
        riskType = ProviderRiskType.Auto,
        isEvm = false,
        isCex = false,
    ),
    QuickEx(
        apiId = "QUICKEX",
        title = "QuickEx",
        icon = Res.drawable.ic_quickex,
        riskType = ProviderRiskType.PreCheck,
        isEvm = false,
        isCex = true,
    ),
    LetsExchange(
        apiId = "LETSEXCHANGE",
        title = "LetsExchange",
        icon = Res.drawable.ic_unstoppable_letsexchange,
        riskType = ProviderRiskType.Controlled,
        isEvm = false,
        isCex = true,
    ),
    StealthEx(
        apiId = "STEALTHEX",
        title = "StealthEX",
        icon = Res.drawable.ic_unstoppable_stealthex,
        riskType = ProviderRiskType.Controlled,
        isEvm = false,
        isCex = true,
    ),
    Exolix(
        apiId = "EXOLIX",
        title = "Exolix",
        icon = Res.drawable.ic_exolix,
        riskType = ProviderRiskType.Controlled,
        isEvm = false,
        isCex = true,
    ),
    Cce(
        apiId = "CCE",
        title = "CCE Cash",
        icon = Res.drawable.ic_unstoppable_cce,
        riskType = ProviderRiskType.Controlled,
        isEvm = false,
        isCex = true,
    ),
    Swapuz(
        apiId = "SWAPUZ",
        title = "Swapuz",
        icon = Res.drawable.ic_unstoppable_swapuz,
        riskType = ProviderRiskType.Flexible,
        isEvm = false,
        isCex = true,
    ),
    Barter(
        apiId = "BARTER",
        title = "Barter",
        icon = Res.drawable.ic_unstoppable_barter,
        riskType = ProviderRiskType.Auto,
        isEvm = true,
        isCex = false,
    ),
    Circle(
        apiId = "CIRCLE",
        title = "Circle CCTP",
        icon = Res.drawable.ic_unstoppable_circle,
        riskType = ProviderRiskType.Auto,
        isEvm = true,
        isCex = false,
    ),
    Pegasus(
        apiId = "PEGASUS",
        title = "PegasusSwap",
        icon = Res.drawable.ic_unstoppable_pegasus,
        riskType = ProviderRiskType.Controlled,
        isEvm = false,
        isCex = true,
    );

    val id: String get() = "u_" + apiId.lowercase()

    companion object {
        /**
         * Sub-providers offered for new swaps. The other entries only give titles to stored swaps.
         * QuickEx and Exolix must not be added: the app integrates them directly.
         */
        fun registrable(): List<UnstoppableProvider> = listOf(Near)

        /**
         * Display title for a stored sub-provider [apiId] (from
         * [cash.p.terminal.entities.SwapProviderTransaction.subProviderId]). Falls back to
         * the raw id if the sub-provider was later removed from this enum.
         */
        fun displayTitle(apiId: String?): String? =
            apiId?.let { find(it)?.title ?: it }

        fun find(apiId: String?): UnstoppableProvider? = entries.firstOrNull { it.apiId == apiId }
    }
}
