package cash.p.terminal.modules.balance.token.addresspoisoning

import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.modules.transactions.TransactionAddressSubtitle
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.modules.transactions.formatLocalizedAddressSubtitle
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TransactionInfo_Sent
import cash.p.terminal.resources.Transactions_To
import cash.p.terminal.resources.coin_placeholder
import cash.p.terminal.strings.helpers.SmartMiddleFinder
import cash.p.terminal.strings.helpers.shorten
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.terminal.wallet.coinImageUrl
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal
import java.util.Date

class AddressPoisoningViewModel(
    private val coinUid: String,
    isPirate: Boolean,
    private val blockchainType: BlockchainType,
    private val localStorage: TransactionSettingsStorage,
    private val marketKit: MarketKitWrapper,
    private val currencyManager: CurrencyManager,
    private val numberFormatter: IAppNumberFormatter,
    private val coinAmountFormatter: CoinAmountFormatter,
) : ViewModelUiState<AddressPoisoningViewUiState>() {

    private val coin = marketKit.coin(coinUid)
    private val amount = if (isPirate) BigDecimal(150) else BigDecimal.ONE
    private val previewRawAddress = SharedAppConfig.donateAddresses[blockchainType]
        ?.takeIf { SmartMiddleFinder.find(it) != null }
        ?: PREVIEW_SAMPLE_ADDRESS
    private var selectedMode = localStorage.addressPoisoningViewMode
    private var smartMiddleEnabled = localStorage.smartMiddleEnabled

    override fun createState(): AddressPoisoningViewUiState {
        val currency = currencyManager.baseCurrency
        val coinPrice = marketKit.coinPrice(coinUid, currency.code)
        val fiatValue = coinPrice?.value?.let { price ->
            numberFormatter.formatFiatShort(amount * price, currency.symbol, currency.decimal)
        } ?: "---"

        val unit = coinAmountFormatter.unit(blockchainType, coin?.code.orEmpty(), 0)
        val amountFormatted = "-${coinAmountFormatter.full(amount, unit, showCode = coin != null)}"
        val addressSubtitle = formatLocalizedAddressSubtitle(Res.string.Transactions_To, previewRawAddress)

        return buildAddressPoisoningUiState(
            selectedMode = selectedMode,
            smartMiddleEnabled = smartMiddleEnabled,
            title = Translator.getString(Res.string.TransactionInfo_Sent),
            amount = amountFormatted,
            fiatValue = fiatValue,
            addressSubtitle = addressSubtitle,
            icon = TransactionViewItem.Icon.Regular(
                url = coinImageUrl(coinUid),
                alternativeUrl = coin?.image,
                placeholder = Res.drawable.coin_placeholder,
            ),
        )
    }

    fun onSelect(mode: AddressPoisoningViewMode) {
        selectedMode = mode
        localStorage.addressPoisoningViewMode = mode
        emitState()
    }

    fun onToggleSmartMiddle(enabled: Boolean) {
        localStorage.smartMiddleEnabled = enabled
        smartMiddleEnabled = enabled
        emitState()
    }
}

private const val PREVIEW_SAMPLE_ADDRESS = "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0"

private fun buildAddressPoisoningUiState(
    selectedMode: AddressPoisoningViewMode,
    smartMiddleEnabled: Boolean,
    title: String,
    amount: String,
    fiatValue: String,
    addressSubtitle: TransactionAddressSubtitle,
    icon: TransactionViewItem.Icon,
): AddressPoisoningViewUiState {
    val standardItem = TransactionViewItem(
        uid = "preview_${AddressPoisoningViewMode.STANDARD.name}",
        progress = null,
        title = title,
        subtitle = "${addressSubtitle.prefix}${addressSubtitle.rawAddress.shorten()}${addressSubtitle.suffix}",
        primaryValue = ColoredValue(amount, ColorName.Lucian),
        secondaryValue = ColoredValue(fiatValue, ColorName.Secondary),
        date = Date(),
        formattedTime = "14:30",
        icon = icon,
        poisonStatus = PoisonStatus.CREATED,
        addressPoisoningViewMode = AddressPoisoningViewMode.STANDARD,
        subtitleAddress = addressSubtitle,
        smartMiddleEnabled = smartMiddleEnabled,
    )
    return AddressPoisoningViewUiState(
        selectedMode = selectedMode,
        smartMiddleEnabled = smartMiddleEnabled,
        standardItem = standardItem,
        compactItem = standardItem.copy(
            uid = "preview_${AddressPoisoningViewMode.COMPACT.name}",
            addressPoisoningViewMode = AddressPoisoningViewMode.COMPACT,
        ),
    )
}

internal fun previewAddressPoisoningUiState(): AddressPoisoningViewUiState =
    buildAddressPoisoningUiState(
        selectedMode = AddressPoisoningViewMode.STANDARD,
        smartMiddleEnabled = true,
        title = "Sent",
        amount = "-1 ETH",
        fiatValue = "$3,198",
        addressSubtitle = TransactionAddressSubtitle(rawAddress = PREVIEW_SAMPLE_ADDRESS, prefix = "to "),
        icon = TransactionViewItem.Icon.Failed,
    )

data class AddressPoisoningViewUiState(
    val selectedMode: AddressPoisoningViewMode,
    val smartMiddleEnabled: Boolean,
    val standardItem: TransactionViewItem,
    val compactItem: TransactionViewItem,
)
