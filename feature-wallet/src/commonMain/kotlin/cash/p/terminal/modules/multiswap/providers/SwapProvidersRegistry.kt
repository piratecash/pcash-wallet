package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.modules.multiswap.providers.backendswap.BackendSwapProvidersFactory
import cash.p.terminal.modules.multiswap.providers.backendswap.BackendSwapProvidersRepository

class SwapProvidersRegistry(
    changeNowProvider: ChangeNowProvider,
    quickexProvider: QuickexProvider,
    // Temporarily hidden; restore together with the list entry below.
    // Exolix stays in UnstoppableProvider.EXCLUDED either way.
    // exolixProvider: ExolixProvider,
    baltexProvider: BaltexProvider,
    // Hidden until YiFi gets a feature flag; restore together with the list entry below
    // and LetsExchange in UnstoppableProvider.EXCLUDED.
    // yiFiProvider: YiFiProvider,
    stonFiProvider: StonFiProvider,
    unstoppableProvidersFactory: UnstoppableProvidersFactory,
    private val backendSwapProvidersRepository: BackendSwapProvidersRepository,
    private val backendSwapProvidersFactory: BackendSwapProvidersFactory,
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
        // exolixProvider,
        baltexProvider,
        // yiFiProvider,
        ThorChainProvider,
        MayaProvider,
        AllBridgeProvider,
        stonFiProvider
    ) + unstoppableProvidersFactory.create()

    val providers: List<IMultiSwapProvider>
        get() = staticProviders + backendSwapProvidersFactory.providers(backendSwapProvidersRepository.providers.value)

    fun findById(id: String): IMultiSwapProvider? =
        providers.firstOrNull { it.id == id }
}
