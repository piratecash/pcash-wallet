package cash.p.terminal.core.managers

import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.modules.transactionInfo.TransactionInfoViewItem
import cash.p.terminal.modules.transactionInfo.TransactionInfoViewItem.Status
import cash.p.terminal.modules.transactionInfo.TransactionInfoViewItem.Value
import cash.p.terminal.modules.transactionInfo.TransactionViewItemFactoryHelper
import cash.p.terminal.modules.transactionInfo.TransactionViewItemFactoryHelper.getSwapEventSectionItems
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Transactions_ContractCall
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue

object TonHelper {
    /** Null for an action that is not a swap. */
    fun getSwapDetailsItems(
        action: TonTransactionRecord.Action,
        rates: Map<String, CurrencyValue>,
        blockchainType: BlockchainType,
    ): List<TransactionInfoViewItem>? {
        val swap = action.type as? TonTransactionRecord.Action.Type.Swap ?: return null
        return TransactionViewItemFactoryHelper.getSwapDetailsSectionItems(
            rates = rates,
            exchangeAddress = swap.routerAddress,
            valueOut = swap.valueOut,
            valueIn = swap.valueIn,
            blockchainType = blockchainType,
            providerName = swap.routerName,
        )
    }

    fun getViewItemsForAction(
        action: TonTransactionRecord.Action,
        rates: Map<String, CurrencyValue>,
        blockchainType: BlockchainType,
        hideAmount: Boolean,
        showCopyWarning: Boolean = false,
    ): List<TransactionInfoViewItem> {

        val itemsForAction = mutableListOf<TransactionInfoViewItem>()

        when (val actionType = action.type) {
            is TonTransactionRecord.Action.Type.Send -> {
                itemsForAction.addAll(
                    TransactionViewItemFactoryHelper.getSendSectionItems(
                        value = actionType.value,
                        toAddress = listOf(actionType.to),
                        coinPrice = rates[actionType.value.coinUid],
                        hideAmount = hideAmount,
                        sentToSelf = actionType.sentToSelf,
                        blockchainType = blockchainType,
                        showCopyWarning = showCopyWarning,
                    )
                )
                actionType.memo?.let { itemsForAction.add(TransactionInfoViewItem.Memo(it)) }
            }

            is TonTransactionRecord.Action.Type.Receive -> {
                itemsForAction.addAll(
                    TransactionViewItemFactoryHelper.getReceiveSectionItems(
                        showCopyWarning = showCopyWarning,
                        value = actionType.value,
                        fromAddress = actionType.from,
                        toAddress = actionType.to?.let(::listOf),
                        coinPrice = rates[actionType.value.coinUid],
                        hideAmount = hideAmount,
                        blockchainType = blockchainType,
                    )
                )
                actionType.memo?.let { itemsForAction.add(TransactionInfoViewItem.Memo(it)) }
            }

            is TonTransactionRecord.Action.Type.Burn -> {
                itemsForAction.addAll(
                    TransactionViewItemFactoryHelper.getSendSectionItems(
                        value = actionType.value,
                        toAddress = null,
                        coinPrice = rates[actionType.value.coinUid],
                        hideAmount = hideAmount,
                        blockchainType = blockchainType,
                    )
                )
            }

            is TonTransactionRecord.Action.Type.Mint -> {
                itemsForAction.addAll(
                    TransactionViewItemFactoryHelper.getReceiveSectionItems(
                        value = actionType.value,
                        fromAddress = TransactionViewItemFactoryHelper.zeroAddress,
                        toAddress = actionType.to?.let(::listOf),
                        coinPrice = rates[actionType.value.coinUid],
                        hideAmount = hideAmount,
                        blockchainType = blockchainType,
                    )
                )
            }

            is TonTransactionRecord.Action.Type.Swap -> {
                itemsForAction.addAll(
                    getSwapEventSectionItems(
                        valueIn = actionType.valueIn,
                        valueOut = actionType.valueOut,
                        rates = rates,
                        amount = null,
                        hideAmount = hideAmount,
                        hasRecipient = false
                    )
                )
            }

            is TonTransactionRecord.Action.Type.ContractDeploy -> {
//                        case let .contractDeploy(interfaces):
//                            viewItems = [
//                                .actionTitle(iconName: nil, iconDimmed: false, title: "transactions.contract_deploy".localized, subTitle: interfaces.joined(separator: ", ")),
//                            ]
            }

            is TonTransactionRecord.Action.Type.ContractCall -> {
                itemsForAction.add(
                    TransactionInfoViewItem.Transaction(
                        leftValue = Translator.getString(Res.string.Transactions_ContractCall),
                        rightValue = actionType.operation,
                        icon = TransactionViewItem.Icon.Platform.fromBlockchainType(blockchainType).iconRes,
                    )
                )
                itemsForAction.addAll(
                    TransactionViewItemFactoryHelper.getSendSectionItems(
                        value = actionType.value,
                        toAddress = listOf(actionType.address),
                        coinPrice = rates[actionType.value.coinUid],
                        hideAmount = hideAmount,
                        blockchainType = blockchainType,
                        showCopyWarning = showCopyWarning,
                    )
                )
            }

            is TonTransactionRecord.Action.Type.LiquidityDeposit -> {
                actionType.deposits.forEach { deposit ->
                    itemsForAction.addAll(
                        TransactionViewItemFactoryHelper.getSendSectionItems(
                            value = deposit.value,
                            toAddress = listOf(deposit.vault),
                            coinPrice = rates[deposit.value.coinUid],
                            hideAmount = hideAmount,
                            blockchainType = blockchainType,
                            showCopyWarning = showCopyWarning,
                        )
                    )
                }
            }

            is TonTransactionRecord.Action.Type.Unsupported -> {
                itemsForAction.add(Value("Action", actionType.type))
            }
        }

        if (action.status == TransactionStatus.Failed) {
            itemsForAction.add(Status(action.status))
        }

        return itemsForAction


    }
}
