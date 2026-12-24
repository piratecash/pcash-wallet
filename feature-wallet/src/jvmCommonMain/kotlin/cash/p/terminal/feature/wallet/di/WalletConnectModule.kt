package cash.p.terminal.feature.wallet.di

import cash.p.terminal.core.ethereum.EvmCoinServiceFactory
import cash.p.terminal.core.managers.DeletedAccountsListener
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.modules.sendevmtransaction.SendEvmTransactionViewItemFactory
import cash.p.terminal.modules.walletconnect.AccountTypeNotSupportedSheet
import cash.p.terminal.modules.walletconnect.AccountTypeNotSupportedViewModel
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCWalletRequestHandler
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import cash.p.terminal.modules.walletconnect.WalletConnectEntryImpl
import cash.p.terminal.modules.walletconnect.handler.WCHandlerEvm
import cash.p.terminal.modules.walletconnect.list.WalletConnectListViewModel
import cash.p.terminal.modules.walletconnect.request.AbstractWCAction
import cash.p.terminal.modules.walletconnect.request.SessionRequestUI
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.WCRequestDecoder
import cash.p.terminal.modules.walletconnect.request.WCRequestEvmViewModel
import cash.p.terminal.modules.walletconnect.request.WCRequestPreViewModel
import cash.p.terminal.modules.walletconnect.request.WCRequestRouterViewModel
import cash.p.terminal.modules.walletconnect.request.WCRequestTracker
import cash.p.terminal.modules.walletconnect.request.WCRequestViewModel
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WCSendEthereumTransactionRequestViewModel
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WCSentTransactionStatusProvider
import cash.p.terminal.modules.walletconnect.request.signtransaction.WCSignEthereumTransactionRequestViewModel
import cash.p.terminal.modules.walletconnect.session.WCSessionViewModel
import cash.p.terminal.modules.walletconnect.stellar.WCHandlerStellar
import cash.p.terminal.modules.walletconnect.storage.WCSentTransactionStorage
import cash.p.terminal.modules.walletconnect.storage.WCSessionStorage
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.entities.BlockchainType
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.scope.Scope
import org.koin.dsl.bind
import org.koin.dsl.module

/** WalletConnect on both platforms, except the SDK initialization, which each platform does itself. */
val walletConnectModule = module {
    singleOf(::WCSessionStorage)
    singleOf(::WCSentTransactionStorage)
    factoryOf(::WCSentTransactionStatusProvider)
    single {
        WCManager(get(), get(), get(), get(), get()).also {
            it.addWcHandler(WCHandlerEvm(get(), get()))
            it.addWcHandler(WCHandlerStellar(get(), get(), get()))
        }
    }
    singleOf(::WCRequestTracker)
    singleOf(::WCSessionManager) bind DeletedAccountsListener::class
    singleOf(::WalletConnectEntryImpl) bind WalletConnectEntry::class
    factoryOf(::WCRequestDecoder)
    factoryOf(::WCWalletRequestHandler)

    viewModel { (input: AccountTypeNotSupportedSheet.Input) -> AccountTypeNotSupportedViewModel(input, get()) }
    viewModel { (deepLinkUri: String?) -> WalletConnectListViewModel(get(), get(), get(), get(), deepLinkUri) }
    viewModel { (topic: String?) -> WCSessionViewModel(get(), get(), get(), topic, get()) }
    viewModelOf(::WCRequestRouterViewModel)
    viewModelOf(::WCRequestPreViewModel)
    viewModelOf(::WCRequestEvmViewModel)
    viewModel { (request: WCRequest, wcAction: AbstractWCAction) ->
        WCRequestViewModel(request, wcAction, get(), get(), get())
    }
    viewModel { params ->
        val evmKitWrapper: EvmKitWrapper = params.get()
        val content: SessionRequestUI.Content = params.get()
        val type = evmKitWrapper.blockchainType
        val feeToken = baseToken(type)
        WCSendEthereumTransactionRequestViewModel(
            sendEvmTransactionViewItemFactory = viewItemFactory(coinServiceFactory(feeToken), type),
            transaction = params.get(),
            feeToken = feeToken,
            evmKitWrapper = evmKitWrapper,
            request = content.request,
            sessionManager = get(),
            sentTransactions = get(),
            statusProvider = get(),
            dispatcherProvider = get(),
        )
    }
    viewModel { params ->
        val evmKitWrapper: EvmKitWrapper = params.get()
        val type = evmKitWrapper.blockchainType
        val content: SessionRequestUI.Content = params.get()
        val coinServiceFactory = coinServiceFactory(baseToken(type))
        WCSignEthereumTransactionRequestViewModel(
            evmKit = evmKitWrapper,
            baseCoinService = coinServiceFactory.baseCoinService,
            sendEvmTransactionViewItemFactory = viewItemFactory(coinServiceFactory, type),
            dAppName = content.peerUI.peerName,
            transaction = params.get(),
            request = content.request,
            sessionManager = get(),
            dispatcherProvider = get(),
        )
    }
}

private fun Scope.baseToken(blockchainType: BlockchainType): Token =
    checkNotNull(get<EvmBlockchainManager>().getBaseToken(blockchainType))

private fun Scope.coinServiceFactory(token: Token) = EvmCoinServiceFactory(token, get(), get(), get())

private fun Scope.viewItemFactory(coinServiceFactory: EvmCoinServiceFactory, blockchainType: BlockchainType) =
    SendEvmTransactionViewItemFactory(get(), coinServiceFactory, get(), blockchainType)
