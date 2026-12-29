package cash.p.terminal.modules.sendevmtransaction

import cash.p.terminal.core.ethereum.EvmCoinService
import cash.p.terminal.core.ethereum.EvmCoinServiceFactory
import cash.p.terminal.core.managers.EvmLabelManager
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.send.SendModule
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.decorations.TransactionDecoration
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.horizontalsystems.oneinchkit.decorations.OneInchDecoration
import io.horizontalsystems.oneinchkit.decorations.OneInchSwapDecoration
import io.horizontalsystems.uniswapkit.decorations.SwapDecoration
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigInteger

class SendEvmTransactionViewItemFactoryTest {

    private val coinService: EvmCoinService = mockk(relaxed = true) {
        every { amountData(any<BigInteger>(), any()) } answers {
            val formatted = firstArg<BigInteger>().toString()
            SendModule.AmountData(mockk { every { getFormatted() } returns formatted }, null)
        }
    }
    private val coinServiceFactory: EvmCoinServiceFactory = mockk {
        every { baseCoinService } returns coinService
        every { getCoinService(any<Address>()) } returns coinService
    }

    @Before
    fun setUp() {
        EthereumKit.init()
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns ""
    }

    @After
    fun tearDown() {
        unmockkObject(Translator)
    }

    @Test
    fun getItems_nativeSwapOnKnownRouter_showsSwap() {
        val routers = mapOf(
            BlockchainType.Ethereum to listOf(UNISWAP_V2, UNISWAP_V3, PANCAKE_V3, ONE_INCH),
            BlockchainType.BinanceSmartChain to listOf(PANCAKE_V2, PANCAKE_V3, ONE_INCH),
            BlockchainType.Polygon to listOf(QUICK_SWAP, UNISWAP_V3, ONE_INCH),
            BlockchainType.Avalanche to listOf(TRADER_JOE, ONE_INCH),
        )

        for ((blockchainType, addresses) in routers) for (router in addresses) {
            assertSwap("$blockchainType $router", items(swap(nativeIn), AMOUNT, Address(router), blockchainType))
        }
        assertSwap("1inch", items(oneInchSwap(oneInchNative), AMOUNT, Address(ONE_INCH)))
    }

    @Test
    fun getItems_nativeSwapOnUnknownContract_showsDetails() {
        listOf(swap(nativeIn), oneInchSwap(oneInchNative)).forEach { decoration ->
            assertDetails("$decoration", decoration, AMOUNT, stranger)
        }
    }

    @Test
    fun getItems_routerOfAnotherChain_showsDetails() {
        assertDetails("PancakeSwap V2 on Ethereum", swap(nativeIn), AMOUNT, Address(PANCAKE_V2))
    }

    @Test
    fun getItems_tokenSwap_showsSwapOnlyWithoutAttachedCoin() {
        listOf(swap(tokenIn), oneInchSwap(oneInchToken)).forEach { decoration ->
            assertSwap("$decoration", items(decoration, BigInteger.ZERO, stranger))
            assertDetails("$decoration", decoration, BigInteger.ONE, Address(UNISWAP_V3))
        }
    }

    @Test
    fun getItems_nativeAmountDiffersFromAttached_showsDetails() {
        listOf(BigInteger.ZERO, AMOUNT - BigInteger.ONE, AMOUNT + BigInteger.ONE).forEach { value ->
            assertDetails("$value", oneInchSwap(oneInchNative), value, Address(ONE_INCH))
        }
    }

    @Test
    fun getItems_oneInchPartialFill_showsDetails() {
        val partialFill = oneInchSwap(oneInchToken, flags = 5.toBigInteger())
        val fullFill = oneInchSwap(oneInchToken, flags = 4.toBigInteger())

        assertDetails("partial", partialFill, BigInteger.ZERO, Address(ONE_INCH))
        assertSwap("full", items(fullFill, BigInteger.ZERO, Address(ONE_INCH)))
    }

    @Test
    fun getItems_swapRecipient_isShownUnlessItIsTheSender() {
        val cases = mapOf(
            swap(tokenIn, recipient = stranger) to listOf(stranger.eip55),
            swap(tokenIn, recipient = null) to emptyList(),
            oneInchSwap(oneInchToken, recipient = stranger) to listOf(stranger.eip55),
            oneInchSwap(oneInchToken, recipient = null) to emptyList(),
            oneInchSwap(oneInchToken, recipient = Address(ByteArray(20))) to emptyList(),
        )

        cases.forEach { (decoration, expected) ->
            val items = items(decoration, BigInteger.ZERO, Address(ONE_INCH))

            assertSwap("$decoration", items)
            assertEquals(expected, items.filterIsInstance<ViewItem.Address>().map { it.value })
        }
    }

    private fun items(
        decoration: TransactionDecoration,
        value: BigInteger,
        to: Address,
        blockchainType: BlockchainType = BlockchainType.Ethereum,
    ): List<ViewItem> {
        val labelManager: EvmLabelManager = mockk { every { methodLabel(any()) } returns null }
        val contacts: ContactsRepository = mockk(relaxed = true) {
            every { getContactsFiltered(any(), any(), any()) } returns emptyList()
        }
        return SendEvmTransactionViewItemFactory(labelManager, coinServiceFactory, contacts, blockchainType)
            .getItems(TransactionData(to, value, byteArrayOf(1, 2, 3, 4)), decoration)
            .flatMap { it.viewItems }
    }

    private fun assertSwap(message: String, items: List<ViewItem>) {
        assertEquals(message, 2, items.count { it is ViewItem.Subhead })
        assertFalse(message, items.any { it is ViewItem.Input })
    }

    private fun assertDetails(message: String, decoration: TransactionDecoration, value: BigInteger, to: Address) {
        val items = items(decoration, value, to)

        assertTrue(message, items.any { it is ViewItem.Input })
        assertEquals(message, listOf(value.toString()), items.filterIsInstance<ViewItem.Amount>().map { it.coinAmount })
        assertEquals(message, listOf(to.eip55), items.filterIsInstance<ViewItem.Address>().map { it.value })
        assertFalse(message, items.any { it is ViewItem.Subhead })
    }

    private fun swap(tokenIn: SwapDecoration.Token, recipient: Address? = null) = SwapDecoration(
        contractAddress = stranger,
        amountIn = SwapDecoration.Amount.Exact(AMOUNT),
        amountOut = SwapDecoration.Amount.Extremum(AMOUNT),
        tokenIn = tokenIn,
        tokenOut = SwapDecoration.Token.Eip20Coin(stranger),
        recipient = recipient,
        deadline = null,
    )

    private fun oneInchSwap(
        tokenIn: OneInchDecoration.Token,
        flags: BigInteger = BigInteger.ZERO,
        recipient: Address? = null,
    ) = OneInchSwapDecoration(
        contractAddress = stranger,
        tokenIn = tokenIn,
        tokenOut = oneInchToken,
        amountIn = AMOUNT,
        amountOut = OneInchDecoration.Amount.Extremum(AMOUNT),
        flags = flags,
        permit = byteArrayOf(),
        data = byteArrayOf(),
        recipient = recipient,
    )

    private companion object {
        const val UNISWAP_V2 = "0x7a250d5630B4cF539739dF2C5dAcb4c659F2488D"
        const val UNISWAP_V3 = "0x68b3465833fb72A70ecDF485E0e4C7bD8665Fc45"
        const val PANCAKE_V2 = "0x10ED43C718714eb63d5aA57B78B54704E256024E"
        const val PANCAKE_V3 = "0x13f4EA83D0bd40E75C8222255bc855a974568Dd4"
        const val QUICK_SWAP = "0xa5E0829CaCEd8fFDD4De3c43696c57F7D7A678ff"
        const val TRADER_JOE = "0x60aE616a2155Ee3d9A68541Ba4544862310933d4"
        const val ONE_INCH = "0x1111111254EEB25477B68fb85Ed929f73A960582"

        val AMOUNT: BigInteger = BigInteger.TEN
        val stranger = Address("0x1c13522ca36e5e13c591c0803083d5bb9282fe48")
        val nativeIn = SwapDecoration.Token.EvmCoin
        val tokenIn = SwapDecoration.Token.Eip20Coin(stranger)
        val oneInchNative = OneInchDecoration.Token.EvmCoin
        val oneInchToken = OneInchDecoration.Token.Eip20Coin(stranger)
    }
}
