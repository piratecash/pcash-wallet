package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.managers.FeatureFlagsRepository
import cash.p.terminal.modules.multiswap.providers.backendswap.BackendSwapProvidersFactory

class SwapProvidersRegistry(
    changeNowProvider: ChangeNowProvider,
    quickexProvider: QuickexProvider,
    exolixProvider: ExolixProvider,
    baltexProvider: BaltexProvider,
    yiFiProvider: YiFiProvider,
    stonFiProvider: StonFiProvider,
    unstoppableProvidersFactory: UnstoppableProvidersFactory,
    private val backendSwapProvidersFactory: BackendSwapProvidersFactory,
    private val featureFlagsRepository: FeatureFlagsRepository,
) {
    private val staticProviders: List<IMultiSwapProvider> = listOf(
        OneInchProvider,
        PancakeSwapProvider,
        PancakeSwapV3Provider,
        QuickSwapProvider,
        UniswapProvider,
        UniswapV3Provider,
        changeNowProvider,
        quickexProvider,
        exolixProvider,
        baltexProvider,
        yiFiProvider,
        ThorChainProvider,
        MayaProvider,
        AllBridgeProvider,
        stonFiProvider
    ) + unstoppableProvidersFactory.create()

    /** Includes the ones the server has switched off: a started swap still needs its name and icon. */
    internal val allProviders: List<IMultiSwapProvider>
        get() = staticProviders + backendSwapProvidersFactory.providers

    fun findById(id: String): IMultiSwapProvider? =
        allProviders.firstOrNull { it.id == id }

    fun offer() = SwapProvidersOffer(this, featureFlagsRepository.flags.value)
}
