package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import java.math.BigDecimal

/** Taken once per screen, so new flags never change the providers under open quotes or a confirmation. */
class SwapProvidersOffer(
    private val registry: SwapProvidersRegistry,
    private val flags: FeatureFlags,
) {
    // Not cached: the backend providers may arrive after the screen is opened.
    val providers: List<IMultiSwapProvider>
        get() = registry.allProviders.filter(::isOffered)

    /** Null when the provider has no fixed rate or the server has switched it off. */
    fun fixedRateProvider(provider: IMultiSwapProvider): IFixedRateSwapProvider? =
        (provider as? IFixedRateSwapProvider)?.takeIf {
            isOffered(it) && flags.cexProviders[it.id]?.fixedRateEnabled != false
        }

    /** Null for a DEX: it quotes any amount. */
    fun cexMinimumUsd(provider: IMultiSwapProvider): BigDecimal? =
        if (provider.isCex) flags.cexMinAmountUsd(provider.id) else null

    private fun isOffered(provider: IMultiSwapProvider): Boolean =
        flags.cexProviders[provider.id]?.enabled != false
}
