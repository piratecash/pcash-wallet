package cash.p.terminal.modules.sendevmtransaction

import cash.p.terminal.core.ethereum.EvmCoinServiceFactory
import cash.p.terminal.core.managers.EvmLabelManager
import cash.p.terminal.core.managers.localizedEvmMethodLabel

import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.send.SendModule
import io.horizontalsystems.core.Translator
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.entities.BlockchainType
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.evmChain
import cash.p.terminal.core.toRawHexString
import cash.p.terminal.core.tryOrNull
import io.horizontalsystems.erc20kit.decorations.ApproveEip20Decoration
import io.horizontalsystems.erc20kit.decorations.OutgoingEip20Decoration
import io.horizontalsystems.ethereumkit.decorations.OutgoingDecoration
import io.horizontalsystems.ethereumkit.decorations.TransactionDecoration
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.horizontalsystems.oneinchkit.OneInchKit
import io.horizontalsystems.oneinchkit.decorations.OneInchDecoration
import io.horizontalsystems.oneinchkit.decorations.OneInchSwapDecoration
import io.horizontalsystems.oneinchkit.decorations.OneInchUnoswapDecoration
import io.horizontalsystems.uniswapkit.TradeManager
import io.horizontalsystems.uniswapkit.decorations.SwapDecoration
import io.horizontalsystems.uniswapkit.models.DexType
import io.horizontalsystems.uniswapkit.v3.router.SwapRouter
import java.math.BigInteger
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Approve_Spender
import cash.p.terminal.resources.Approve_YouApprove
import cash.p.terminal.resources.Approve_YouRevoke
import cash.p.terminal.resources.Send_Confirmation_Method
import cash.p.terminal.resources.Send_Confirmation_To
import cash.p.terminal.resources.Send_Confirmation_YouSend
import cash.p.terminal.resources.SwapSettings_RecipientAddressTitle
import cash.p.terminal.resources.Swap_AmountMax
import cash.p.terminal.resources.Swap_AmountMin
import cash.p.terminal.resources.Swap_FromAmountTitle
import cash.p.terminal.resources.Swap_ToAmountTitle
import cash.p.terminal.resources.ic_arrow_down_left_12
import cash.p.terminal.resources.ic_arrow_up_right_12
import org.jetbrains.compose.resources.DrawableResource

class SendEvmTransactionViewItemFactory(
    private val evmLabelManager: EvmLabelManager,
    private val coinServiceFactory: EvmCoinServiceFactory,
    private val contactsRepo: ContactsRepository,
    private val blockchainType: BlockchainType
) {
    fun getItems(
        transactionData: TransactionData?,
        decoration: TransactionDecoration?
    ): List<SectionViewItem> {
        var sections = decoration
            ?.takeIf { transactionData == null || it.matches(transactionData) }
            ?.let { getViewItems(it) }
            ?: listOf()

        if (sections.isEmpty()) {
            if (transactionData != null) {
                sections = getUnknownMethodItems(
                    transactionData,
                    evmLabelManager.methodLabel(transactionData.input)?.let(::localizedEvmMethodLabel)
                )
            }
        }

        return sections
    }

    /** False when a swap would look smaller or safer on the screen than the call that gets signed. */
    private fun TransactionDecoration.matches(data: TransactionData): Boolean {
        val shownValue = when (this) {
            is SwapDecoration -> if (tokenIn is SwapDecoration.Token.EvmCoin) amountIn.value else BigInteger.ZERO
            is OneInchSwapDecoration -> {
                // Bit 0 allows a partial fill, which lowers the minimum in proportion to the amount spent
                if (flags.testBit(0)) return false
                if (tokenIn is OneInchDecoration.Token.EvmCoin) amountIn else BigInteger.ZERO
            }
            else -> return true
        }
        return shownValue == data.value && (data.value.signum() == 0 || data.to in swapRouters)
    }

    private val swapRouters: Set<Address> by lazy {
        val chain = blockchainType.evmChain ?: return@lazy emptySet()
        setOfNotNull(
            tryOrNull { TradeManager.getRouterAddress(chain) },
            tryOrNull { SwapRouter(DexType.Uniswap).swapRouterAddress(chain) },
            tryOrNull { SwapRouter(DexType.PancakeSwap).swapRouterAddress(chain) },
            tryOrNull { OneInchKit.routerAddress(chain) },
        )
    }

    private fun getViewItems(
        decoration: TransactionDecoration
    ): List<SectionViewItem>? =
        when (decoration) {
            is OutgoingDecoration -> getSendBaseCoinItems(
                decoration.to,
                decoration.value
            )

            is OutgoingEip20Decoration -> getEip20TransferViewItems(
                decoration.to,
                decoration.value,
                decoration.contractAddress
            )

            is ApproveEip20Decoration -> getEip20ApproveViewItems(
                decoration.spender,
                decoration.value,
                decoration.contractAddress
            )

            is SwapDecoration -> getUniswapViewItems(
                decoration.amountIn,
                decoration.amountOut,
                decoration.tokenIn,
                decoration.tokenOut,
                decoration.recipient
            )

            is OneInchSwapDecoration -> getOneInchSwapViewItems(
                decoration.tokenIn,
                decoration.tokenOut,
                decoration.amountIn,
                decoration.amountOut,
                // The router pays the sender when the recipient is the zero address
                decoration.recipient?.takeUnless { it == Address(ByteArray(20)) }
            )

            is OneInchUnoswapDecoration -> getOneInchSwapViewItems(
                decoration.tokenIn,
                decoration.tokenOut,
                decoration.amountIn,
                decoration.amountOut
            )

            is OneInchDecoration -> null

            else -> null
        }

    private fun getUniswapViewItems(
        amountIn: SwapDecoration.Amount,
        amountOut: SwapDecoration.Amount,
        tokenIn: SwapDecoration.Token,
        tokenOut: SwapDecoration.Token,
        recipient: Address?
    ): List<SectionViewItem>? {

        val coinServiceIn = getCoinService(tokenIn) ?: return null
        val coinServiceOut = getCoinService(tokenOut) ?: return null

        val sections = mutableListOf<SectionViewItem>()
        val inViewItems = mutableListOf<ViewItem>()
        val outViewItems = mutableListOf<ViewItem>()

        when (amountIn) {
            is SwapDecoration.Amount.Exact -> { // you pay exact
                val amountData = coinServiceIn.amountData(amountIn.value)
                inViewItems.add(getAmount(amountData, ValueType.Outgoing, coinServiceIn.token))
            }

            is SwapDecoration.Amount.Extremum -> { // you pay estimated
                val maxAmountData = coinServiceIn.amountData(amountIn.value)
                inViewItems.add(getMaxAmount(maxAmountData, coinServiceIn.token))
            }
        }

        when (amountOut) {
            is SwapDecoration.Amount.Exact -> { // you get exact
                val amountData = coinServiceOut.amountData(amountOut.value)
                outViewItems.add(
                    getAmount(amountData, ValueType.Incoming, coinServiceOut.token)
                )
            }

            is SwapDecoration.Amount.Extremum -> { // you get estimated
                val guaranteedAmountData = coinServiceOut.amountData(amountOut.value)
                outViewItems.add(getGuaranteedAmount(guaranteedAmountData, coinServiceOut.token))
            }
        }

        inViewItems.add(
            0, ViewItem.Subhead(
                Translator.getString(Res.string.Swap_FromAmountTitle),
                coinServiceIn.token.coin.name,
                Res.drawable.ic_arrow_up_right_12
            )
        )
        sections.add(SectionViewItem(inViewItems))

        outViewItems.add(
            0, ViewItem.Subhead(
                Translator.getString(Res.string.Swap_ToAmountTitle),
                coinServiceOut.token.coin.name,
                Res.drawable.ic_arrow_down_left_12
            )
        )
        sections.add(SectionViewItem(outViewItems))

        recipient?.let { sections.add(getSwapRecipientSection(it)) }

        return sections
    }

    private fun getSwapRecipientSection(recipient: Address): SectionViewItem {
        val addressValue = recipient.eip55
        val contact = getContact(addressValue)
        return SectionViewItem(
            listOfNotNull(
                ViewItem.Address(
                    Translator.getString(Res.string.SwapSettings_RecipientAddressTitle),
                    addressValue,
                    contact == null,
                    blockchainType,
                ),
                contact?.let { ViewItem.ContactItem(it) },
            )
        )
    }

    private fun getOneInchSwapViewItems(
        tokenIn: OneInchDecoration.Token,
        tokenOut: OneInchDecoration.Token?,
        amountIn: BigInteger,
        amountOut: OneInchDecoration.Amount,
        recipient: Address? = null
    ): List<SectionViewItem>? {
        val coinServiceIn = getCoinService(tokenIn) ?: return null
        val coinServiceOut = tokenOut?.let { getCoinService(it) } ?: return null

        val sections = mutableListOf<SectionViewItem>()

        sections.add(
            SectionViewItem(
                listOf(
                    ViewItem.Subhead(
                        Translator.getString(Res.string.Swap_FromAmountTitle),
                        coinServiceIn.token.coin.name,
                        Res.drawable.ic_arrow_up_right_12
                    ),
                    getAmount(
                        coinServiceIn.amountData(amountIn),
                        ValueType.Outgoing,
                        coinServiceIn.token
                    )
                )
            )
        )

        val outViewItems: MutableList<ViewItem> = mutableListOf(
            ViewItem.Subhead(
                Translator.getString(Res.string.Swap_ToAmountTitle),
                coinServiceOut.token.coin.name,
                Res.drawable.ic_arrow_down_left_12
            )
        )

        if (amountOut is OneInchDecoration.Amount.Extremum) {
            val guaranteedAmountData = coinServiceOut.amountData(amountOut.value)

            outViewItems.add(getGuaranteedAmount(guaranteedAmountData, coinServiceOut.token))
        }
        sections.add(SectionViewItem(outViewItems))
        recipient?.let { sections.add(getSwapRecipientSection(it)) }

        return sections
    }

    private fun getEip20TransferViewItems(
        to: Address,
        value: BigInteger,
        contractAddress: Address
    ): List<SectionViewItem>? {
        val coinService = coinServiceFactory.getCoinService(contractAddress) ?: return null

        val viewItems: MutableList<ViewItem> = mutableListOf(
            getAmountWithTitle(
                coinService.amountData(value),
                ValueType.Outgoing,
                coinService.token,
                Translator.getString(Res.string.Send_Confirmation_YouSend),
                coinService.token.badge
            )
        )
        val addressValue = to.eip55
        val contact = getContact(addressValue)
        viewItems.add(
            ViewItem.Address(
                Translator.getString(Res.string.Send_Confirmation_To),
                addressValue,
                contact == null,
                blockchainType,
            )
        )
        contact?.let {
            viewItems.add(
                ViewItem.ContactItem(it)
            )
        }

        return listOf(SectionViewItem(viewItems))
    }

    private fun getContact(addressValue: String): Contact? {
        return contactsRepo.getContactsFiltered(blockchainType, addressQuery = addressValue).firstOrNull()
    }

    private fun getEip20ApproveViewItems(
        spender: Address,
        value: BigInteger,
        contractAddress: Address
    ): List<SectionViewItem>? {
        val coinService = coinServiceFactory.getCoinService(contractAddress) ?: return null

        val viewItems = buildList {
            if (value.compareTo(BigInteger.ZERO) == 0) {
                add(
                    ViewItem.Subhead(
                        Translator.getString(Res.string.Approve_YouRevoke),
                        coinService.token.coin.name,
                    )
                )
                add(ViewItem.TokenItem(coinService.token))
            } else {
                add(
                    getAmountWithTitle(
                        coinService.amountData(value),
                        ValueType.Regular,
                        coinService.token,
                        Translator.getString(Res.string.Approve_YouApprove),
                        coinService.token.badge
                    )
                )
            }

            val addressValue = spender.eip55
            val contact = getContact(addressValue)
            add(
                ViewItem.Address(
                    Translator.getString(Res.string.Approve_Spender),
                    addressValue,
                    contact == null,
                    blockchainType,
                )
            )
            contact?.let {
                add(
                    ViewItem.ContactItem(it)
                )
            }
        }

        return listOf(SectionViewItem(viewItems))
    }

    private fun getUnknownMethodItems(
        transactionData: TransactionData,
        methodName: String?,
    ): List<SectionViewItem> {
        val viewItems = buildList {
            add(
                getAmount(
                    coinServiceFactory.baseCoinService.amountData(transactionData.value),
                    ValueType.Outgoing,
                    coinServiceFactory.baseCoinService.token
                )
            )
            val toValue = transactionData.to.eip55
            val contact = getContact(toValue)
            add(
                ViewItem.Address(
                    Translator.getString(Res.string.Send_Confirmation_To),
                    toValue,
                    contact == null,
                    blockchainType,
                )
            )
            contact?.let {
                add(
                    ViewItem.ContactItem(it)
                )
            }

            methodName?.let {
                add(ViewItem.Value(Translator.getString(Res.string.Send_Confirmation_Method), it, ValueType.Regular))
            }

            add(ViewItem.Input("Input", transactionData.input.toRawHexString()))
        }

        return listOf(SectionViewItem(viewItems))
    }

    private fun getSendBaseCoinItems(to: Address, value: BigInteger): List<SectionViewItem> {
        val toValue = to.eip55
        val baseCoinService = coinServiceFactory.baseCoinService

        val viewItems = buildList {
            add(
                getAmountWithTitle(
                    baseCoinService.amountData(value),
                    ValueType.Outgoing,
                    baseCoinService.token,
                    Translator.getString(Res.string.Send_Confirmation_YouSend),
                    baseCoinService.token.badge,
                )
            )
            val contact = getContact(toValue)
            add(
                ViewItem.Address(
                    Translator.getString(Res.string.Send_Confirmation_To),
                    toValue,
                    contact == null,
                    blockchainType,
                )
            )
            contact?.let {
                add(
                    ViewItem.ContactItem(it)
                )
            }
        }

        return listOf(
            SectionViewItem(
                viewItems
            )
        )
    }

    private fun getCoinService(token: SwapDecoration.Token) = when (token) {
        SwapDecoration.Token.EvmCoin -> coinServiceFactory.baseCoinService
        is SwapDecoration.Token.Eip20Coin -> coinServiceFactory.getCoinService(token.address)
    }

    private fun getCoinService(token: OneInchDecoration.Token) = when (token) {
        OneInchDecoration.Token.EvmCoin -> coinServiceFactory.baseCoinService
        is OneInchDecoration.Token.Eip20Coin -> coinServiceFactory.getCoinService(token.address)
    }

    private fun getAmount(amountData: SendModule.AmountData, valueType: ValueType, token: Token) =
        ViewItem.Amount(
            amountData.secondary?.getFormatted(),
            amountData.primary.getFormatted(),
            valueType,
            token
        )

    private fun getAmountWithTitle(
        amountData: SendModule.AmountData,
        valueType: ValueType,
        token: Token,
        title: String,
        badge: String?
    ) =
        ViewItem.AmountWithTitle(
            amountData.secondary?.getFormatted(),
            amountData.primary.getFormatted(),
            valueType,
            token,
            title,
            badge
        )

    private fun getGuaranteedAmount(amountData: SendModule.AmountData, token: Token) =
        ViewItem.Amount(
            amountData.secondary?.getFormatted(),
            "${amountData.primary.getFormatted()} ${Translator.getString(Res.string.Swap_AmountMin)}",
            ValueType.Incoming,
            token
        )

    private fun getMaxAmount(amountData: SendModule.AmountData, token: Token) =
        ViewItem.Amount(
            amountData.secondary?.getFormatted(),
            "${amountData.primary.getFormatted()} ${Translator.getString(Res.string.Swap_AmountMax)}",
            ValueType.Outgoing,
            token
        )
}

data class SectionViewItem(
    val viewItems: List<ViewItem>
)

sealed class ViewItem {
    class Subhead(val title: String, val value: String, val iconRes: DrawableResource? = null) : ViewItem()
    class Value(
        val title: String,
        val value: String,
        val type: ValueType,
    ) : ViewItem()

    class ValueMulti(
        val title: String,
        val primaryValue: String,
        val secondaryValue: String,
        val type: ValueType,
    ) : ViewItem()

    class AmountMulti(
        val amounts: List<AmountValues>,
        val type: ValueType,
        val token: Token
    ) : ViewItem()

    class Amount(
        val fiatAmount: String?,
        val coinAmount: String,
        val type: ValueType,
        val token: Token
    ) : ViewItem()

    class AmountWithTitle(
        val fiatAmount: String?,
        val coinAmount: String,
        val type: ValueType,
        val token: Token,
        val title: String,
        val badge: String?
    ) : ViewItem()

    class Address(val title: String, val value: String, val showAdd: Boolean, val blockchainType: BlockchainType) :
        ViewItem()

    class Input(val title: String, val value: String) : ViewItem()
    class TokenItem(val token: Token) : ViewItem()
    class ContactItem(val contact: Contact) : ViewItem()
    class Fee(val networkFee: SendModule.AmountData) : ViewItem()
    class Alert(val title: String, val text: String, val critical: Boolean) : ViewItem()
}

data class AmountValues(val coinAmount: String, val fiatAmount: String?)
enum class ValueType {
    Regular, Disabled, Outgoing, Incoming, Warning, Forbidden
}
