package cash.p.terminal.modules.transactionInfo.resendbitcoin

import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.factories.FeeRateProviderFactory
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.transactionInfo.options.SpeedUpCancelType
import cash.p.terminal.modules.xrate.XRateService
import io.horizontalsystems.core.CurrencyManager
import org.koin.core.scope.Scope

internal fun Scope.resendBitcoinViewModel(
    optionType: SpeedUpCancelType,
    transactionRecord: BitcoinTransactionRecord,
): ResendBitcoinViewModel {
    val adapter = get<TransactionAdapterManager>().getAdapter(transactionRecord.source) as BitcoinBaseAdapter
    val blockchainType = adapter.wallet.token.blockchainType

    return ResendBitcoinViewModel(
        type = optionType,
        transactionRecord = transactionRecord,
        service = ResendBitcoinService(
            transactionRecord = transactionRecord,
            adapter = adapter,
            feeRateProvider = checkNotNull(FeeRateProviderFactory.provider(blockchainType)),
            isSwapPayment = get(),
            offlineOperationGate = get(),
            recordBitcoinReplacement = get(),
            dispatcherProvider = get(),
        ),
        xRateService = XRateService(get(), get<CurrencyManager>().baseCurrency),
        contactsRepo = get(),
        amountFormatter = get(),
        numberFormatter = get(),
    )
}
