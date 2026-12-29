package cash.p.terminal.modules.transactionInfo

import cash.p.terminal.entities.SwapProviderTransaction.Companion.FINISHED_STATUSES
import cash.p.terminal.entities.UnstoppableProviderTitles
import cash.p.terminal.modules.multiswap.support.swapProviderSupport
import cash.p.terminal.wallet.policy.PlatformOperation
import cash.p.terminal.wallet.policy.PlatformOperationSupport
import cash.p.beam.BeamTransactionDirection
import cash.p.beam.BeamTransactionStatus
import cash.p.terminal.resources.monero_confirmations
import cash.p.terminal.resources.monero_confirmations_of
import com.m2049r.xmrwallet.model.TransactionInfo
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.beam.BeamTransactionRecord
import cash.p.terminal.core.managers.TonHelper
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.core.utils.formatSwapDuration
import cash.p.terminal.entities.swapProviderDisplayTitle
import cash.p.terminal.entities.swapProviderIcon
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.offline.availabilityFor
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.entities.TransactionMemo
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.entities.transactionrecords.monero.MoneroTransactionRecord
import cash.p.terminal.entities.transactionrecords.solana.SolanaTransactionRecord
import cash.p.terminal.entities.transactionrecords.stellar.StellarTransactionRecord
import cash.p.terminal.entities.transactionrecords.thorchain.ThorchainTransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.entities.transactionrecords.tron.TronTransactionRecord
import cash.p.terminal.modules.transactionInfo.TransactionInfoViewItem.SentToSelf
import cash.p.terminal.modules.transactionInfo.TransactionInfoViewItem.SpeedUpCancel
import cash.p.terminal.modules.transactionInfo.TransactionInfoViewItem.Transaction
import cash.p.terminal.modules.swapprogress.supportSectionItems
import cash.p.terminal.modules.transactionInfo.TransactionViewItemFactoryHelper.getSwapEventSectionItems
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.modules.transactions.toUniversalStatus
import cash.p.terminal.ui.compose.components.statusTitle
import cash.p.terminal.modules.transactions.TransactionViewItem
import io.horizontalsystems.core.Translator
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.BlockchainType
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TransactionInfo_ExecutedRate
import cash.p.terminal.resources.TransactionInfo_SpamWarning
import cash.p.terminal.resources.TransactionInfo_SpeedUpDescription
import cash.p.terminal.resources.TransactionInfo_To
import cash.p.terminal.resources.Transactions_ContractCall
import cash.p.terminal.resources.Transactions_ContractCreation
import cash.p.terminal.resources.transaction_info_executed_amount
import cash.p.terminal.resources.Transactions_OperationType
import cash.p.terminal.resources.Transactions_OperationType_ChangeTrust
import cash.p.terminal.resources.Transactions_OperationType_CreateAccount
import cash.p.terminal.resources.beam_cancel_description
import cash.p.terminal.resources.ic_migrate_24
import cash.p.terminal.resources.Transactions_Completed
import cash.p.terminal.resources.swap_duration
import cash.p.terminal.resources.swap_fixed_rate_delayed_notice
import cash.p.terminal.resources.swap_progress_step_of
import cash.p.terminal.resources.swap_progress_title
import cash.p.terminal.resources.transaction_delivery_removed_warning
import cash.p.terminal.resources.transaction_info_delegation_contract
import cash.p.terminal.resources.transaction_info_delegation_warning
import cash.p.terminal.resources.transactions_account_delegation_revoke
import cash.p.terminal.resources.transactions_migrate
import cash.p.terminal.resources.transactions_migrate_to_ironwood
import java.math.BigDecimal
import kotlin.time.Clock

class TransactionInfoViewItemFactory(
    private val offlineOperationGate: OfflineOperationGate,
    private val wallet: Wallet?,
    private val blockchainType: BlockchainType,
    private val evmKitWrapper: EvmKitWrapper?,
    private val platformOperationSupport: PlatformOperationSupport,
    private val unstoppableProviderTitles: UnstoppableProviderTitles,
    private val walletUid: String? = null,
) {
    fun getViewItemSections(transactionItem: TransactionInfoItem): List<List<TransactionInfoViewItem>> {
        val transaction = transactionItem.record
        val rates = transactionItem.rates
        val status = transactionItem.externalStatus
            ?: transaction.status(transactionItem.lastBlockInfo?.height)
        val itemSections = mutableListOf<List<TransactionInfoViewItem>>()
        val miscItemsSection = mutableListOf<TransactionInfoViewItem>()

        var sentToSelf = false

        // Create AML item once, to be added to the first receive section
        var amlItem: TransactionInfoViewItem.AmlCheck? =
            TransactionViewItemFactoryHelper.getAmlCheckItem(
                amlStatus = transactionItem.amlStatus,
                record = transaction,
                blockchainType = blockchainType
            )

        if (transactionItem.record.spam) {
            itemSections.add(
                listOf(
                    TransactionInfoViewItem.WarningMessage(
                        Translator.getString(
                            Res.string.TransactionInfo_SpamWarning
                        )
                    )
                )
            )
        }

        if (transactionItem.removedFromWallet) {
            itemSections.add(
                listOf(
                    TransactionInfoViewItem.WarningMessage(
                        Translator.getString(Res.string.transaction_delivery_removed_warning)
                    )
                )
            )
        }

        val isSuspicious = transactionItem.poisonStatus == PoisonStatus.SUSPICIOUS
        if (isSuspicious) {
            itemSections.add(listOf(TransactionInfoViewItem.PoisonWarning))
        }

        when (transaction) {
            is BeamTransactionRecord -> {
                val beamSection = if (transaction.direction == BeamTransactionDirection.Incoming) {
                    TransactionViewItemFactoryHelper.getReceiveSectionItems(
                        value = transaction.mainValue,
                        fromAddress = transaction.counterparty,
                        toAddress = null,
                        coinPrice = rates[requireNotNull(transaction.mainValue).coinUid],
                        hideAmount = transactionItem.hideAmount,
                        blockchainType = blockchainType,
                        showCopyWarning = isSuspicious,
                    )
                } else {
                    sentToSelf = transaction.sentToSelf
                    TransactionViewItemFactoryHelper.getSendSectionItems(
                        value = transaction.mainValue,
                        toAddress = transaction.counterparty?.let(::listOf),
                        coinPrice = rates[requireNotNull(transaction.mainValue).coinUid],
                        hideAmount = transactionItem.hideAmount,
                        sentToSelf = transaction.sentToSelf,
                        blockchainType = blockchainType,
                    )
                }
                // A BEAM Offline token runs to ~3200 characters; the shared builder collapses only
                // labelled addresses, so collapse ours explicitly.
                itemSections.add(
                    beamSection.map {
                        if (it is TransactionInfoViewItem.Address) {
                            TransactionInfoViewItem.Address(
                                it.title, it.value, it.showAdd, it.blockchainType, it.showCopyWarning,
                                collapseAddress = true,
                            )
                        } else {
                            it
                        }
                    }
                )
            }


            is StellarTransactionRecord -> {
                when (val transactionType = transaction.type) {
                    is StellarTransactionRecord.Type.Receive -> {
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                showCopyWarning = isSuspicious,
                                value = transactionType.value,
                                fromAddress = transactionType.from,
                                toAddress = listOf(transactionType.to),
                                coinPrice = rates[transactionType.value.coinUid],
                                hideAmount = transactionItem.hideAmount,
                                blockchainType = blockchainType,
                                amlItem = amlItem.also { amlItem = null },
                            )
                        )

                        if (transactionType.accountCreated) {
                            itemSections.add(
                                listOf(
                                    TransactionInfoViewItem.Value(
                                        Translator.getString(Res.string.Transactions_OperationType),
                                        Translator.getString(Res.string.Transactions_OperationType_CreateAccount)
                                    )
                                )
                            )
                        }
                    }

                    is StellarTransactionRecord.Type.Send -> {
                        sentToSelf = transactionType.sentToSelf
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getSendSectionItems(
                                value = transactionType.value,
                                toAddress = transactionType.to?.let(::listOf),
                                coinPrice = rates[transactionType.value.coinUid],
                                hideAmount = transactionItem.hideAmount,
                                sentToSelf = transactionType.sentToSelf,
                                blockchainType = blockchainType,
                                showCopyWarning = isSuspicious,
                            )
                        )

                        if (transactionType.accountCreated) {
                            itemSections.add(
                                listOf(
                                    TransactionInfoViewItem.Value(
                                        Translator.getString(Res.string.Transactions_OperationType),
                                        Translator.getString(Res.string.Transactions_OperationType_CreateAccount)
                                    )
                                )
                            )
                        }
                    }

                    is StellarTransactionRecord.Type.ChangeTrust -> {
                        itemSections.add(
                            listOf(
                                TransactionInfoViewItem.Value(
                                    Translator.getString(Res.string.Transactions_OperationType),
                                    Translator.getString(Res.string.Transactions_OperationType_ChangeTrust)
                                )
                            )
                        )
                    }

                    is StellarTransactionRecord.Type.Swap -> {
                        itemSections.add(
                            getSwapEventSectionItems(
                                valueIn = transactionType.valueIn,
                                valueOut = transactionType.valueOut,
                                rates = rates,
                                amount = null,
                                hideAmount = transactionItem.hideAmount,
                                hasRecipient = false
                            )
                        )
                    }

                    is StellarTransactionRecord.Type.Unsupported -> {
                        itemSections.add(
                            listOf(
                                TransactionInfoViewItem.Value(
                                    Translator.getString(Res.string.Transactions_OperationType),
                                    transactionType.type
                                )
                            )
                        )
                    }
                }

                addMemoItem(transaction.memo, miscItemsSection)
            }

            is ThorchainTransactionRecord -> {
                when (val transactionType = transaction.type) {
                    is ThorchainTransactionRecord.Type.Incoming -> itemSections.add(
                        TransactionViewItemFactoryHelper.getReceiveSectionItems(
                            value = transactionType.value,
                            fromAddress = transactionType.from,
                            toAddress = null,
                            coinPrice = rates[transactionType.value.coinUid],
                            hideAmount = transactionItem.hideAmount,
                            blockchainType = blockchainType,
                            amlItem = amlItem.also { amlItem = null },
                            showCopyWarning = isSuspicious,
                        )
                    )

                    is ThorchainTransactionRecord.Type.Outgoing -> {
                        sentToSelf = transactionType.sentToSelf
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getSendSectionItems(
                                value = transactionType.value,
                                toAddress = transaction.to,
                                coinPrice = rates[transactionType.value.coinUid],
                                hideAmount = transactionItem.hideAmount,
                                sentToSelf = transactionType.sentToSelf,
                                blockchainType = blockchainType,
                                showCopyWarning = isSuspicious,
                            )
                        )
                    }
                }

                addMemoItem(transaction.memo, miscItemsSection)
            }

            is EvmTransactionRecord -> {
                when (transaction.transactionRecordType) {
                    TransactionRecordType.EVM_CONTRACT_CREATION -> {
                        itemSections.add(
                            getContractCreationItems(
                                transaction
                            )
                        )
                    }

                    TransactionRecordType.EVM_INCOMING -> {
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                showCopyWarning = isSuspicious,
                                value = transaction.value!!,
                                fromAddress = transaction.from,
                                toAddress = transaction.to,
                                coinPrice = rates[requireNotNull(transaction.value).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                blockchainType = blockchainType,
                                amlItem = amlItem.also { amlItem = null },
                            )
                        )
                    }

                    TransactionRecordType.EVM_OUTGOING -> {
                        sentToSelf = transaction.sentToSelf
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getSendSectionItems(
                                value = transaction.value!!,
                                toAddress = transaction.to,
                                coinPrice = rates[requireNotNull(transaction.value).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                sentToSelf = transaction.sentToSelf,
                                blockchainType = blockchainType,
                                showCopyWarning = isSuspicious,
                            )
                        )
                    }

                    TransactionRecordType.EVM_SWAP -> {
                        itemSections.add(
                            getSwapEventSectionItems(
                                valueIn = transaction.valueIn,
                                valueOut = transaction.valueOut,
                                rates = rates,
                                amount = transaction.amountIn,
                                hideAmount = transactionItem.hideAmount,
                                hasRecipient = transaction.recipient != null
                            )
                        )

                        itemSections.add(
                            TransactionViewItemFactoryHelper.getSwapDetailsSectionItems(
                                rates = rates,
                                exchangeAddress = transaction.exchangeAddress!!,
                                valueOut = transaction.valueOut,
                                valueIn = transaction.valueIn,
                                blockchainType = blockchainType,
                                amountsExact = transaction.hasExactSwapAmounts,
                            )
                        )
                    }

                    TransactionRecordType.EVM_UNKNOWN_SWAP -> {
                        itemSections.add(
                            getSwapEventSectionItems(
                                valueIn = transaction.valueIn,
                                valueOut = transaction.valueOut,
                                amount = null,
                                rates = rates,
                                hideAmount = transactionItem.hideAmount,
                                hasRecipient = false
                            )
                        )

                        itemSections.add(
                            TransactionViewItemFactoryHelper.getSwapDetailsSectionItems(
                                rates = rates,
                                exchangeAddress = transaction.exchangeAddress!!,
                                valueOut = transaction.valueOut,
                                valueIn = transaction.valueIn,
                                blockchainType = blockchainType,
                                amountsExact = transaction.hasExactSwapAmounts,
                            )
                        )
                    }

                    TransactionRecordType.EVM_APPROVE -> {
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getApproveSectionItems(
                                value = transaction.value!!,
                                coinPrice = rates[requireNotNull(transaction.value).coinUid],
                                spenderAddress = transaction.spender!!,
                                hideAmount = transactionItem.hideAmount,
                                blockchainType = blockchainType,
                            )
                        )
                    }

                    TransactionRecordType.EVM_CONTRACT_CALL -> {
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getContractMethodSectionItems(
                                transaction.liquidityOperation?.let { Translator.getString(it.title) }
                                    ?: transaction.method,
                                transaction.contractAddress!!,
                                transaction.blockchainType
                            )
                        )

                        for (event in transaction.outgoingEvents!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getSendSectionItems(
                                    value = event.value,
                                    toAddress = event.address?.let(::listOf),
                                    coinPrice = rates[event.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    showCopyWarning = isSuspicious,
                                )
                            )
                        }

                        for (event in transaction.incomingEvents!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                    showCopyWarning = isSuspicious,
                                    value = event.value,
                                    fromAddress = event.address,
                                    toAddress = event.addressForIncomingAddress?.let(::listOf),
                                    coinPrice = rates[event.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    amlItem = amlItem.also { amlItem = null },
                                )
                            )
                        }
                    }

                    TransactionRecordType.EVM_EXTERNAL_CONTRACT_CALL -> {
                        for (event in transaction.outgoingEvents!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getSendSectionItems(
                                    value = event.value,
                                    toAddress = event.address?.let(::listOf),
                                    coinPrice = rates[event.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    showCopyWarning = isSuspicious,
                                )
                            )
                        }

                        for (event in transaction.incomingEvents!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                    showCopyWarning = isSuspicious,
                                    value = event.value,
                                    fromAddress = event.address,
                                    toAddress = event.addressForIncomingAddress?.let(::listOf),
                                    coinPrice = rates[event.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    amlItem = amlItem.also { amlItem = null },
                                )
                            )
                        }
                    }

                    else -> {}
                }

                transaction.delegatedTo?.let { delegatedTo ->
                    itemSections.addAll(
                        getDelegationSections(
                            delegatedTo = delegatedTo,
                            revoked = transaction.delegationRevoked,
                            active = transaction.delegationActive,
                            blockchainType = blockchainType,
                        )
                    )
                }
            }

            is TonTransactionRecord -> {
                transaction.liquidityOperation?.let { operation ->
                    itemSections.add(
                        listOf(
                            Transaction(
                                Translator.getString(operation.title),
                                transaction.liquidityProtocol.orEmpty(),
                                TransactionViewItem.Icon.Platform.fromBlockchainType(blockchainType).iconRes
                            )
                        )
                    )
                }

                transaction.shownActions.forEach { action ->
                    itemSections.add(
                        TonHelper.getViewItemsForAction(
                            action,
                            rates,
                            blockchainType,
                            transactionItem.hideAmount,
                            showCopyWarning = isSuspicious,
                        )
                    )
                    TonHelper.getSwapDetailsItems(action, rates, blockchainType)?.let { itemSections.add(it) }
                }

//            feeViewItem = record.fee.map { .fee(title: "tx_info.fee".localized, value: feeString(transactionValue: $0, rate: _rate($0))) }
            }

            is TronTransactionRecord -> {
                when (transaction.transactionRecordType) {
                    TransactionRecordType.TRON_INCOMING ->
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                showCopyWarning = isSuspicious,
                                value = transaction.value!!,
                                fromAddress = transaction.from,
                                toAddress = transaction.to,
                                coinPrice = rates[requireNotNull(transaction.value).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                blockchainType = blockchainType,
                                amlItem = amlItem.also { amlItem = null },
                            )
                        )

                    TransactionRecordType.TRON_OUTGOING -> {
                        sentToSelf = transaction.sentToSelf
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getSendSectionItems(
                                value = transaction.value!!,
                                toAddress = transaction.to,
                                coinPrice = rates[requireNotNull(transaction.value).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                sentToSelf = transaction.sentToSelf,
                                blockchainType = blockchainType,
                                showCopyWarning = isSuspicious,
                            )
                        )
                    }

                    TransactionRecordType.TRON_APPROVE ->
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getApproveSectionItems(
                                value = transaction.value!!,
                                coinPrice = rates[requireNotNull(transaction.value).coinUid],
                                spenderAddress = transaction.spender!!,
                                hideAmount = transactionItem.hideAmount,
                                blockchainType = blockchainType,
                            )
                        )

                    TransactionRecordType.TRON_CONTRACT_CALL -> {
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getContractMethodSectionItems(
                                transaction.method,
                                transaction.contractAddress!!,
                                transaction.blockchainType
                            )
                        )

                        for (event in transaction.outgoingEvents!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getSendSectionItems(
                                    value = event.value,
                                    toAddress = event.address?.let(::listOf),
                                    coinPrice = rates[event.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    showCopyWarning = isSuspicious,
                                )
                            )
                        }

                        for (event in transaction.incomingEvents!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                    showCopyWarning = isSuspicious,
                                    value = event.value,
                                    fromAddress = event.address,
                                    toAddress = event.addressForIncomingAddress?.let(::listOf),
                                    coinPrice = rates[event.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    amlItem = amlItem.also { amlItem = null },
                                )
                            )
                        }
                    }

                    TransactionRecordType.TRON_EXTERNAL_CONTRACT_CALL -> {
                        for (event in transaction.outgoingEvents!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getSendSectionItems(
                                    value = event.value,
                                    toAddress = event.address?.let(::listOf),
                                    coinPrice = rates[event.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    showCopyWarning = isSuspicious,
                                )
                            )
                        }

                        for (event in transaction.incomingEvents!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                    showCopyWarning = isSuspicious,
                                    value = event.value,
                                    fromAddress = event.address,
                                    toAddress = null,
                                    coinPrice = rates[event.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    amlItem = amlItem.also { amlItem = null },
                                )
                            )
                        }
                    }

                    TransactionRecordType.TRON ->
                        itemSections.add(
                            listOf(
                                Transaction(
                                    transaction.transaction.contract?.label
                                        ?: Translator.getString(Res.string.Transactions_ContractCall),
                                    "",
                                    TransactionViewItem.Icon.Platform.fromBlockchainType(
                                        transaction.blockchainType
                                    ).iconRes
                                )
                            )
                        )

                    else -> {}
                }
            }

            is BitcoinTransactionRecord -> {
                when (transaction.transactionRecordType) {
                    TransactionRecordType.BITCOIN_INCOMING -> {
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                showCopyWarning = isSuspicious,
                                value = transaction.mainValue,
                                fromAddress = null,
                                toAddress = transaction.to,
                                changeAddresses = transaction.changeAddresses,
                                coinPrice = rates[requireNotNull(transaction.mainValue).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                blockchainType = blockchainType,
                                amlItem = amlItem.also { amlItem = null },
                            )
                        )

                        miscItemsSection.addAll(
                            TransactionViewItemFactoryHelper.getBitcoinSectionItems(
                                transaction,
                                transactionItem.lastBlockInfo,
                                deliveryActionItems(transactionItem),
                            )
                        )
                        addMemoItem(transaction.memo, miscItemsSection)
                    }

                    TransactionRecordType.BITCOIN_OUTGOING -> {
                        sentToSelf = transaction.sentToSelf
                        if (transaction.isIronwoodMigration) {
                            itemSections.add(ironwoodMigrationSectionItems())
                        }
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getSendSectionItems(
                                value = transaction.mainValue,
                                // The migration pays the account's own internal receiver, which
                                // is not reported as a recipient once the transaction is rescanned.
                                toAddress = transaction.to.takeIf { !transaction.isIronwoodMigration },
                                changeAddresses = transaction.changeAddresses,
                                coinPrice = rates[requireNotNull(transaction.mainValue).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                sentToSelf = transaction.sentToSelf || transaction.isIronwoodMigration,
                                blockchainType = blockchainType,
                                showCopyWarning = isSuspicious,
                            )
                        )

                        miscItemsSection.addAll(
                            TransactionViewItemFactoryHelper.getBitcoinSectionItems(
                                transaction,
                                transactionItem.lastBlockInfo,
                                deliveryActionItems(transactionItem),
                            )
                        )
                        addMemoItem(transaction.memo, miscItemsSection)
                    }

                    else -> {}

                }
                transaction.missingDetails?.let { missing ->
                    val availability = offlineOperationGate.availabilityFor(wallet, true)
                    itemSections.add(
                        listOf(TransactionInfoViewItem.PrivateDetailsMissing(missing, availability, wallet))
                    )
                }
            }

            is SolanaTransactionRecord -> {
                when (transaction.transactionRecordType) {
                    TransactionRecordType.SOLANA_INCOMING -> {
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                showCopyWarning = isSuspicious,
                                value = transaction.mainValue!!,
                                fromAddress = transaction.from,
                                toAddress = transaction.to,
                                coinPrice = rates[requireNotNull(transaction.mainValue).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                blockchainType = blockchainType,
                                amlItem = amlItem.also { amlItem = null },
                            )
                        )
                    }

                    TransactionRecordType.SOLANA_OUTGOING -> {
                        sentToSelf = transaction.sentToSelf
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getSendSectionItems(
                                value = transaction.mainValue!!,
                                toAddress = transaction.to,
                                coinPrice = rates[requireNotNull(transaction.mainValue).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                sentToSelf = transaction.sentToSelf,
                                blockchainType = blockchainType,
                                showCopyWarning = isSuspicious,
                            )
                        )
                    }

                    TransactionRecordType.SOLANA_UNKNOWN -> {
                        for (transfer in transaction.outgoingSolanaTransfers!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getSendSectionItems(
                                    value = transfer.value,
                                    toAddress = transfer.address?.let(::listOf),
                                    coinPrice = rates[transfer.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    showCopyWarning = isSuspicious,
                                )
                            )
                        }

                        for (transfer in transaction.incomingSolanaTransfers!!) {
                            itemSections.add(
                                TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                    showCopyWarning = isSuspicious,
                                    value = transfer.value,
                                    fromAddress = transfer.address,
                                    toAddress = transfer.addressForIncomingAddress?.let(::listOf),
                                    coinPrice = rates[transfer.value.coinUid],
                                    hideAmount = transactionItem.hideAmount,
                                    blockchainType = blockchainType,
                                    amlItem = amlItem.also { amlItem = null },
                                )
                            )
                        }
                    }

                    else -> {}
                }
            }

            is MoneroTransactionRecord -> {
                when (transaction.transactionRecordType) {
                    TransactionRecordType.MONERO_INCOMING -> {
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getReceiveSectionItems(
                                showCopyWarning = isSuspicious,
                                value = transaction.mainValue,
                                fromAddress = transaction.from,
                                toAddress = transaction.to,
                                coinPrice = rates[requireNotNull(transaction.mainValue).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                blockchainType = blockchainType,
                                amlItem = amlItem.also { amlItem = null },
                            )
                        )
                    }

                    TransactionRecordType.MONERO_OUTGOING -> {
                        sentToSelf = transaction.sentToSelf
                        itemSections.add(
                            TransactionViewItemFactoryHelper.getSendSectionItems(
                                value = transaction.mainValue,
                                toAddress = transaction.to,
                                coinPrice = rates[requireNotNull(transaction.mainValue).coinUid],
                                hideAmount = transactionItem.hideAmount,
                                sentToSelf = transaction.sentToSelf,
                                blockchainType = blockchainType,
                                showCopyWarning = isSuspicious,
                            )
                        )
                    }

                    else -> Unit
                }
            }

            is PendingTransactionRecord -> {
                if (transaction.isIronwoodMigration) {
                    itemSections.add(ironwoodMigrationSectionItems())
                }
                val unknownRecipient = transactionItem.hasUnknownOfflineRecipient
                itemSections.add(
                    if (unknownRecipient && transaction.amount.signum() == 0) {
                        getUnknownOfflineSendSectionItems(transaction.mainValue)
                    } else {
                        TransactionViewItemFactoryHelper.getSendSectionItems(
                            value = transaction.mainValue,
                            // The migration pays the account's own internal receiver, which
                            // is not reported as a recipient once the transaction is rescanned.
                            toAddress = transaction.to.takeUnless { unknownRecipient || transaction.isIronwoodMigration },
                            coinPrice = rates[requireNotNull(transaction.mainValue).coinUid],
                            hideAmount = transactionItem.hideAmount,
                            sentToSelf = transaction.sentToSelf,
                            blockchainType = blockchainType,
                            showCopyWarning = isSuspicious,
                        ).toMutableList().apply {
                            // The amount comes first; the unknown recipient takes the address row's place after it.
                            if (unknownRecipient) add(1, unknownRecipientItem())
                        }
                    }
                )
            }

            else -> {}
        }

        val awaitingSwapResult = transactionItem.swapAmountOutReal == null &&
                (status == TransactionStatus.Pending || status is TransactionStatus.Processing)

        // Add swap provider amount comparison section if available
        if (transactionItem.swapAmountOut != null &&
            transactionItem.swapCoinCodeOut != null &&
            transactionItem.swapCoinCodeIn != null &&
            transactionItem.swapAmountIn != null
        ) {
            itemSections.add(
                TransactionViewItemFactoryHelper.getSwapProviderAmountSectionItems(
                    amountOut = transactionItem.swapAmountOut,
                    amountOutReal = transactionItem.swapAmountOutReal,
                    amountIn = transactionItem.swapAmountIn,
                    coinCodeOut = transactionItem.swapCoinCodeOut,
                    coinCodeIn = transactionItem.swapCoinCodeIn,
                    blockchainTypeOut = transactionItem.swapBlockchainTypeOut,
                    hideAmount = transactionItem.hideAmount
                ) + if (awaitingSwapResult) {
                    TransactionViewItemFactoryHelper.awaitingSwapResultItems(
                        Res.string.transaction_info_executed_amount,
                        Res.string.TransactionInfo_ExecutedRate,
                    )
                } else {
                    emptyList()
                }
            )

            transactionItem.swapProvider?.let { provider ->
                val codeOut = transactionItem.swapCoinCodeOut
                val uidOut = transactionItem.swapCoinUidOut
                itemSections.add(
                    TransactionViewItemFactoryHelper.getSwapDetailsSectionItems(
                        rates = rates,
                        exchangeAddress = provider.title,
                        valueOut = transactionItem.swapAmountOutReal?.let { swapTokenValue(it, codeOut, uidOut) },
                        valueIn = swapTokenValue(
                            transactionItem.swapAmountIn,
                            transactionItem.swapCoinCodeIn,
                            transactionItem.swapCoinUidIn,
                        ),
                        blockchainType = blockchainType,
                        providerName = unstoppableProviderTitles.swapProviderDisplayTitle(
                            provider,
                            transactionItem.swapSubProviderId,
                        ),
                        providerIcon = swapProviderIcon(provider, transactionItem.swapSubProviderId),
                        awaitingResult = awaitingSwapResult,
                        guaranteedOut = swapTokenValue(transactionItem.swapAmountOut, codeOut, uidOut)
                            .takeIf { transactionItem.fixedRate },
                        blockchainTypeOut = transactionItem.swapBlockchainTypeOut,
                        hideAmount = transactionItem.hideAmount,
                    ) + listOfNotNull(
                        transactionItem.swapDuration?.let { duration ->
                            TransactionInfoViewItem.Value(
                                Translator.getString(Res.string.swap_duration),
                                formatSwapDuration(duration)
                            )
                        }
                    )
                )
                unstoppableSwapProgressItem(transactionItem)?.let { itemSections.add(listOf(it)) }
            }
        }

        if (sentToSelf) {
            miscItemsSection.add(SentToSelf)
        }
        if (miscItemsSection.isNotEmpty()) {
            itemSections.add(miscItemsSection)
        }

        val statusItems = TransactionViewItemFactoryHelper.getStatusSectionItems(
            transaction = transaction,
            status = status,
            rates = rates,
            blockchainType = blockchainType,
            hideSensitiveInfo = transactionItem.hideAmount,
        )
        val moneroState = moneroConfirmationState(
            record = transaction,
            lastBlockHeight = transactionItem.lastBlockInfo?.height,
            offlineSigned = transactionItem.offlineStatus != null,
        )
        itemSections.add(
            statusItems
                .withOfflineStatus(transactionItem.offlineStatus)
                .withDelivery(transactionItem)
                .withMoneroConfirmations(moneroState)
        )
        // Without a chain height the record left history or the wallet is not connected: promise no time.
        moneroState?.takeIf { it.awaiting && transactionItem.lastBlockInfo != null }?.let {
            itemSections.add(listOf(TransactionInfoViewItem.MoneroConfirmationHint(it.incoming, it.minutesLeft)))
        }
        inputsItem(transaction, blockchainType, isSuspicious)?.let { itemSections.add(listOf(it)) }

        val canResend = (
            transaction is EvmTransactionRecord && evmKitWrapper != null && !transaction.foreignTransaction &&
                !transaction.protected && status == TransactionStatus.Pending
            ) || (
            transaction is BitcoinTransactionRecord &&
                transaction.transactionRecordType == TransactionRecordType.BITCOIN_OUTGOING &&
                transaction.replaceable
            )
        if (canResend) {
            val operation =
                if (transaction is EvmTransactionRecord) PlatformOperation.SpeedUpCancel else PlatformOperation.Resend
            val resendAvailability = offlineOperationGate.availabilityFor(
                wallet = wallet,
                enabled = blockchainType.resendable,
                supported = platformOperationSupport.supports(operation),
            )
            if (resendAvailability.clickable) {
                itemSections.add(
                    listOf(
                        SpeedUpCancel(
                            transactionHash = transaction.transactionHash,
                            blockchainType = transaction.blockchainType,
                            availability = resendAvailability,
                            wallet = wallet,
                            evmKitWrapper = evmKitWrapper,
                        )
                    )
                )
                itemSections.add(
                    listOf(
                        TransactionInfoViewItem.Description(
                            Translator.getString(
                                Res.string.TransactionInfo_SpeedUpDescription
                            )
                        )
                    )
                )
            }
        }
        itemSections.addAll(beamCancelSections(transaction))
        val explorerItems = if (transactionItem.record.transactionHash.isNotEmpty()) {
            TransactionViewItemFactoryHelper.getExplorerSectionItems(transactionItem.explorerData)
        } else {
            emptyList()
        }
        val linkItems = explorerItems + unstoppableSupportItems(transactionItem) +
            listOfNotNull(transactionItem.rescanState?.let(TransactionInfoViewItem::Rescan))
        if (linkItems.isNotEmpty()) {
            itemSections.add(linkItems)
        }
        transactionItem.transactionStatusUrl?.let {
            itemSections.add(
                TransactionViewItemFactoryHelper.getExplorerSectionItems(
                    TransactionInfoModule.ExplorerData(
                        title = it.first,
                        url = it.second,
                    )
                )
            )
        }
        with(transactionItem) {
            swapProviderSupport(swapProvider, swapSubProviderId, swapTransactionId, swapExternalId)
        }?.let { itemSections.add(listOf(TransactionInfoViewItem.ProviderSupport(it))) }
        fixedRateDelaySection(transactionItem)?.let { itemSections.add(it) }

        return itemSections
    }

    private fun deliveryActionItems(transactionItem: TransactionInfoItem): List<TransactionInfoViewItem> =
        buildList {
            if (transactionItem.canSendOffline) add(TransactionInfoViewItem.OfflineSend)
            if (transactionItem.canRebroadcast) {
                val availability = offlineOperationGate.availabilityFor(wallet, true)
                if (availability.clickable) add(TransactionInfoViewItem.Rebroadcast(availability, wallet))
            }
        }

    private fun fixedRateDelaySection(transactionItem: TransactionInfoItem): List<TransactionInfoViewItem>? {
        val provider = transactionItem.swapProvider ?: return null
        val delayedFrom = transactionItem.fixedRateDelayedFrom ?: return null
        // The page status shows an unknown provider status as failed, but such a swap is still not finished.
        val finished = transactionItem.swapTransactionStatus?.name?.lowercase() in FINISHED_STATUSES
        if (finished || Clock.System.now() < delayedFrom) return null
        val providerTitle =
            unstoppableProviderTitles.swapProviderDisplayTitle(provider, transactionItem.swapSubProviderId)
        return listOf(
            TransactionInfoViewItem.WarningMessage(
                Translator.getString(Res.string.swap_fixed_rate_delayed_notice, providerTitle)
            )
        )
    }

    private fun unstoppableSwapProgressItem(transactionItem: TransactionInfoItem): TransactionInfoViewItem? {
        val swapDate = transactionItem.swapDate
        if (transactionItem.swapProvider != SwapProvider.UNSTOPPABLE || swapDate == null) return null
        val progress = transactionItem.swapProgress
        val value = when {
            // Finished swaps are not tracked from details, so show the stored status until steps arrive.
            progress == null -> transactionItem.swapTransactionStatus
                ?.let { Translator.getString(statusTitle(it.toUniversalStatus())) }
            progress.allCompleted -> Translator.getString(Res.string.Transactions_Completed)
            else -> Translator.getString(Res.string.swap_progress_step_of, progress.currentStep, progress.totalSteps)
        }
        return TransactionInfoViewItem.SwapProgress(
            title = Translator.getString(Res.string.swap_progress_title),
            value = value,
            swapDate = swapDate,
            transactionUid = transactionItem.record.uid,
            walletUid = walletUid,
        )
    }

    private fun unstoppableSupportItems(transactionItem: TransactionInfoItem): List<TransactionInfoViewItem> {
        if (transactionItem.swapProvider != SwapProvider.UNSTOPPABLE || transactionItem.swapDate == null) {
            return emptyList()
        }
        return supportSectionItems(
            providerTitle = unstoppableProviderTitles.title(transactionItem.swapSubProviderId).orEmpty(),
            contacts = transactionItem.swapSupportContacts,
            emailBody = "",
        )
    }

    /** BEAM core cancels only an own transfer that is still waiting for its peer. */
    private fun beamCancelSections(transaction: TransactionRecord): List<List<TransactionInfoViewItem>> {
        val record = transaction as? BeamTransactionRecord ?: return emptyList()
        if (record.direction == BeamTransactionDirection.Incoming) return emptyList()
        if (record.sdkStatus !in CANCELLABLE_BEAM_STATUSES) return emptyList()
        val availability = offlineOperationGate.availabilityFor(wallet, true)
        if (!availability.clickable) return emptyList()
        return listOf(
            listOf(TransactionInfoViewItem.BeamCancel(record.transactionHash, wallet, availability)),
            listOf(
                TransactionInfoViewItem.Description(Translator.getString(Res.string.beam_cancel_description))
            ),
        )
    }

    private fun getContractCreationItems(transaction: EvmTransactionRecord): List<TransactionInfoViewItem> =
        listOf(
            TransactionInfoViewItem.Transaction(
                Translator.getString(Res.string.Transactions_ContractCreation),
                "",
                TransactionViewItem.Icon.Platform.fromBlockchainType(transaction.blockchainType).iconRes
            )
        )

    private fun getDelegationSections(
        delegatedTo: String,
        revoked: Boolean,
        active: Boolean,
        blockchainType: BlockchainType,
    ): List<List<TransactionInfoViewItem>> {
        if (revoked) {
            return listOf(
                listOf(
                    TransactionInfoViewItem.Description(
                        Translator.getString(Res.string.transactions_account_delegation_revoke)
                    )
                )
            )
        }

        val contractSection = TransactionViewItemFactoryHelper.getAddressItems(
            title = Translator.getString(Res.string.transaction_info_delegation_contract),
            address = delegatedTo,
            blockchainType = blockchainType,
            collapseAddress = true,
        )
        if (!active) return listOf(contractSection)

        // A WarningMessage is drawn only as the sole item of its section.
        val warningSection = listOf(
            TransactionInfoViewItem.WarningMessage(
                Translator.getString(Res.string.transaction_info_delegation_warning)
            )
        )
        return listOf(warningSection, contractSection)
    }

    private fun addMemoItem(
        memo: String?,
        miscItemsSection: MutableList<TransactionInfoViewItem>,
    ) {
        if (memo.isNullOrBlank()) return
        // Zcash memos ride in shielded outputs, so they are always encrypted on chain.
        val shown = if (blockchainType == BlockchainType.Zcash) {
            TransactionMemo.Decrypted(memo)
        } else {
            TransactionMemo.Plain(memo)
        }
        miscItemsSection.add(TransactionInfoViewItem.Memo(shown))
    }
}

/** An extremum is the limit of a swap that has not reported what it really moved. */
private val EvmTransactionRecord.hasExactSwapAmounts: Boolean
    get() = amountIn !is EvmTransactionRecord.Amount.Extremum && amountOut !is EvmTransactionRecord.Amount.Extremum

// tokenDecimals is arbitrary - the BigDecimal values from swap provider
// already have correct precision, decimals only affect isMaxValue check
private fun swapTokenValue(amount: BigDecimal, code: String, coinUid: String?) = TransactionValue.TokenValue(
    tokenName = code,
    tokenCode = code,
    tokenDecimals = 8,
    value = amount,
    coinUid = coinUid.orEmpty(),
)

private val TransactionInfoItem.hasUnknownOfflineRecipient: Boolean
    get() {
        val pendingRecord = record as? PendingTransactionRecord ?: return false
        return offlineStatus != null && pendingRecord.to.orEmpty().all { it.isBlank() }
    }

private fun inputsItem(
    record: TransactionRecord,
    blockchainType: BlockchainType,
    showCopyWarning: Boolean,
): TransactionInfoViewItem.Inputs? =
    (record as? BitcoinTransactionRecord)
        ?.inputAddresses
        ?.takeIf { it.isNotEmpty() }
        ?.let { TransactionInfoViewItem.Inputs(it, blockchainType, showCopyWarning) }

private fun ironwoodMigrationSectionItems() = listOf(
    Transaction(
        Translator.getString(Res.string.transactions_migrate),
        Translator.getString(Res.string.transactions_migrate_to_ironwood),
        Res.drawable.ic_migrate_24
    )
)

private fun getUnknownOfflineSendSectionItems(
    value: TransactionValue,
): List<TransactionInfoViewItem> =
    listOf(
        TransactionInfoViewItem.Amount(
            coinValue = ColoredValue(UNKNOWN_VALUE, ColorName.Secondary),
            fiatValue = ColoredValue(UNKNOWN_VALUE, ColorName.Secondary),
            coinIconUrl = value.coinIconUrl,
            alternativeCoinIconUrl = value.alternativeCoinIconUrl,
            coinIconPlaceholder = value.coinIconPlaceholder,
            coinUid = null,
            badge = value.badge,
            amountType = AmountType.Sent,
        ),
        unknownRecipientItem(),
    )

private fun unknownRecipientItem() =
    TransactionInfoViewItem.Value(Translator.getString(Res.string.TransactionInfo_To), UNKNOWN_VALUE)

// Offline-signed transactions replace the regular status row with a dedicated offline status. When no
// offline status is present the list is returned unchanged.
private fun List<TransactionInfoViewItem>.withOfflineStatus(
    offlineStatus: ColoredValue?,
): List<TransactionInfoViewItem> =
    if (offlineStatus == null) {
        this
    } else {
        map { item ->
            if (item is TransactionInfoViewItem.Status) {
                TransactionInfoViewItem.OfflineStatus(offlineStatus)
            } else {
                item
            }
        }
    }

// Kept past Pending so an open status sheet can show the final stage; the cell opens it only while Pending.
private fun List<TransactionInfoViewItem>.withDelivery(
    transactionItem: TransactionInfoItem,
): List<TransactionInfoViewItem> {
    val delivery = transactionItem.delivery
    val hasDeliveryStatus = (transactionItem.record as? BitcoinTransactionRecord)?.hasDeliveryStatus == true
    if (delivery == null || !hasDeliveryStatus) return this
    return map { item ->
        if (item is TransactionInfoViewItem.Status) TransactionInfoViewItem.Status(item.status, delivery) else item
    }
}

private fun List<TransactionInfoViewItem>.withMoneroConfirmations(
    state: MoneroConfirmationState?,
): List<TransactionInfoViewItem> {
    if (state == null) return this
    val title = Translator.getString(Res.string.monero_confirmations)
    val row = if (state.awaiting) {
        TransactionInfoViewItem.ValueColored(
            title,
            Translator.getString(Res.string.monero_confirmations_of, state.confirmations, TransactionInfo.CONFIRMATION),
            ColorName.Brand,
        )
    } else {
        TransactionInfoViewItem.Value(title, state.confirmations.toString())
    }
    return flatMap { item -> if (item is TransactionInfoViewItem.Status) listOf(item, row) else listOf(item) }
}

private const val UNKNOWN_VALUE = "---"

private val CANCELLABLE_BEAM_STATUSES =
    setOf(BeamTransactionStatus.Pending, BeamTransactionStatus.InProgress)
