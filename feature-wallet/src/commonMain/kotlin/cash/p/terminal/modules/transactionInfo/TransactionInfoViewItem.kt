package cash.p.terminal.modules.transactionInfo


import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.entities.TransactionMemo
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.modules.transactions.AmlStatus
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.modules.multiswap.support.SwapProviderSupport
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.wallet.Wallet
import cash.p.zcash.MissingDetails
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal
import java.util.Date
import org.jetbrains.compose.resources.DrawableResource
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TransactionInfo_Id
import cash.p.terminal.resources.ic_language
import org.jetbrains.compose.resources.StringResource

sealed class TransactionInfoViewItem {
    class Transaction(
        val leftValue: String,
        val rightValue: String,
        val icon: DrawableResource?,
        val rawAddress: String? = null,
    ) : TransactionInfoViewItem()

    class Amount(
        val coinValue: ColoredValue,
        val fiatValue: ColoredValue,
        val coinIconUrl: String?,
        val alternativeCoinIconUrl: String?,
        val coinIconPlaceholder: DrawableResource?,
        val coinUid: String?,
        val badge: String?,
        val amountType: AmountType,
    ) : TransactionInfoViewItem()

    class NftAmount(
        val title: String,
        val nftValue: ColoredValue,
        val nftName: String?,
        val iconUrl: String?,
        val iconPlaceholder: DrawableResource?,
        val badge: String?,
    ) : TransactionInfoViewItem()

    class Value(val title: String, val value: String) : TransactionInfoViewItem()

    class Memo(val memo: TransactionMemo) : TransactionInfoViewItem()

    class AwaitingSwapResult(val title: String) : TransactionInfoViewItem()

    class ValueClickable(val title: String, val value: String) : TransactionInfoViewItem()

    class ValueColored(val title: String, val value: String, val color: ColorName) :
        TransactionInfoViewItem()

    class PriceDeviation(val percent: BigDecimal) : TransactionInfoViewItem()

    class Provider(val name: String, val icon: DrawableResource) : TransactionInfoViewItem()

    class ProviderSupport(val support: SwapProviderSupport) : TransactionInfoViewItem()

    class GuaranteedAmount(val value: String, val fiatValue: String?) : TransactionInfoViewItem()

    class PriceWithToggle(val title: String, val valueOne: String, val valueTwo: String) :
        TransactionInfoViewItem()

    class Address(
        val title: String,
        val value: String,
        val showAdd: Boolean,
        val blockchainType: BlockchainType,
        val showCopyWarning: Boolean = false,
        val collapseAddress: Boolean = false,
    ) : TransactionInfoViewItem()

    class Inputs(
        val addresses: List<String?>,
        val blockchainType: BlockchainType,
        val showCopyWarning: Boolean,
    ) : TransactionInfoViewItem()

    class ContactItem(val contact: Contact) : TransactionInfoViewItem()

    class TransactionHash(
        val transactionHash: String,
        val title: StringResource = Res.string.TransactionInfo_Id,
    ) : TransactionInfoViewItem()

    class Explorer(
        val title: String,
        val url: String?,
        val iconResId: DrawableResource = Res.drawable.ic_language,
    ) : TransactionInfoViewItem()

    class Status(
        val status: TransactionStatus,
        /** Bitcoin-kit delivery state; the status opens the delivery sheet while pending. */
        val delivery: TransactionDeliveryInfo? = null,
    ) : TransactionInfoViewItem()

    class SwapProgress(
        val title: String,
        val value: String?,
        val swapDate: Long,
        val transactionUid: String,
        val walletUid: String?,
    ) : TransactionInfoViewItem()

    class SupportEmail(val title: String, val email: String, val body: String) :
        TransactionInfoViewItem()

    class OfflineStatus(val status: ColoredValue) : TransactionInfoViewItem()

    object OfflineSend : TransactionInfoViewItem()

    class Rebroadcast(
        val availability: OperationAvailability,
        val wallet: Wallet?,
    ) : TransactionInfoViewItem()

    class LockState(
        val title: String,
        val leftIcon: DrawableResource,
        val date: Date,
        val showLockInfo: Boolean
    ) : TransactionInfoViewItem()

    class DoubleSpend(val transactionHash: String, val conflictingHash: String) :
        TransactionInfoViewItem()

    object SentToSelf : TransactionInfoViewItem()

    class SpeedUpCancel(
        val transactionHash: String,
        val blockchainType: BlockchainType,
        val availability: OperationAvailability,
        val wallet: Wallet?,
        val evmKitWrapper: EvmKitWrapper?,
    ) : TransactionInfoViewItem()

    class BeamCancel(
        val transactionHash: String,
        val wallet: Wallet?,
        val availability: OperationAvailability,
    ) : TransactionInfoViewItem()

    class Rescan(val state: TransactionRescanState) : TransactionInfoViewItem()

    class PrivateDetailsMissing(
        val missing: MissingDetails,
        val availability: OperationAvailability,
        val wallet: Wallet?,
    ) : TransactionInfoViewItem()

    class WarningMessage(val message: String) : TransactionInfoViewItem()

    object PoisonWarning : TransactionInfoViewItem()

    class Description(val text: String) : TransactionInfoViewItem()

    class MoneroConfirmationHint(val incoming: Boolean, val minutesLeft: Int) : TransactionInfoViewItem()

    class AmlCheck(
        val status: AmlStatus,
        val senderAddresses: List<String>,
        val blockchainType: BlockchainType
    ) : TransactionInfoViewItem()
}

enum class AmountType {
    YouSent, YouGot, Received, Sent, Approved;
}
