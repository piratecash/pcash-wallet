package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.data.HoldingWallet
import cash.p.terminal.network.pirate.domain.market.CoinNetwork
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.mockk
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoinNetworksTest {

    private val ethereum = Blockchain(BlockchainType.Ethereum, "Ethereum", "https://etherscan.io/token/\$ref")
    private val erc20 = token(TokenType.Eip20("0xAbC"), ethereum)

    /** The coin list has no decimals for such networks, and the storage turns their native token into this type. */
    private val nativeWithoutDecimals = TokenType.Unsupported("native", "")

    private fun unsupported(uid: String) = Blockchain(BlockchainType.Unsupported(uid), uid, null)

    private fun token(type: TokenType, blockchain: Blockchain) = Token(Coin("x", "X", "X"), blockchain, type, 8)

    private fun network(id: String, contract: String?, image: String? = null) =
        CoinNetwork(id, name = id, symbol = null, contract = contract, decimals = null, imageUrl = image)

    private fun state(
        vararg wallets: HoldingWallet,
        isAddable: Boolean = true,
        isLoading: Boolean = false,
        isHidden: Boolean = false,
        canChangeWallets: Boolean = true,
    ) = networkWalletState(wallets.toList(), isAddable, isLoading, isHidden, canChangeWallets)

    private fun wallet(isSynced: Boolean, isEmpty: Boolean) =
        HoldingWallet(mockk(), isSynced, isEmpty, BigDecimal.ZERO, isHidden = false)

    @Test
    fun networkWalletState_notAdded_dependsOnWhatTheAccountSupports() {
        assertEquals(NetworkWalletState.NotAdded, state())
        assertEquals(NetworkWalletState.Unavailable, state(isAddable = false))
    }

    @Test
    fun networkWalletState_balancesStillLoading_offersNothing() {
        assertEquals(NetworkWalletState.Loading, state(isLoading = true))
    }

    @Test
    fun networkWalletState_syncedZeroBalance_canBeHidden() {
        assertEquals(NetworkWalletState.CanHide, state(wallet(isSynced = true, isEmpty = true)))
    }

    @Test
    fun networkWalletState_accountWithFixedWallets_offersNeitherAddingNorHiding() {
        assertEquals(NetworkWalletState.Unavailable, state(canChangeWallets = false))
        assertEquals(
            NetworkWalletState.InWallet,
            state(wallet(isSynced = true, isEmpty = true), canChangeWallets = false),
        )
    }

    @Test
    fun networkWalletState_zeroBalanceThatIsHidden_looksLikeAnyOther() {
        assertEquals(NetworkWalletState.InWallet, state(wallet(isSynced = true, isEmpty = true), isHidden = true))
        assertEquals(NetworkWalletState.InWallet, state(wallet(isSynced = false, isEmpty = true), isHidden = true))
    }

    @Test
    fun networkWalletState_oneWalletNotSynced_isNotOfferedToHide() {
        val state = state(wallet(isSynced = true, isEmpty = true), wallet(isSynced = false, isEmpty = true))

        assertEquals(NetworkWalletState.BalanceUnknown, state)
    }

    @Test
    fun networkWalletState_balanceOnOneOfTheWallets_opensTheWallet() {
        val state = state(wallet(isSynced = true, isEmpty = false), wallet(isSynced = false, isEmpty = true))

        assertEquals(NetworkWalletState.InWallet, state)
    }

    @Test
    fun coinNetworks_sameContractInBothSources_isOneRow() {
        val card = coinCard("x", networks = listOf(network("ethereum", "0xabc"), network("zano", "0a18")))

        val networks = coinNetworks(card, listOf(erc20))

        assertEquals(listOf("Ethereum", "zano"), networks.map { it.name })
        assertEquals("https://etherscan.io/token/0xAbC", networks.first().explorerUrl)
        assertEquals(listOf(erc20), networks.first().tokens)
    }

    @Test
    fun coinNetworks_addressTypesOfOneChain_areOneMainNetworkWithoutContract() {
        val bitcoin = Blockchain(BlockchainType.Bitcoin, "Bitcoin", null)
        val types = TokenType.Derivation.entries.map { token(TokenType.Derived(it), bitcoin) }

        val networks = coinNetworks(coinCard("x"), listOf(erc20) + types)

        assertEquals(listOf("Bitcoin", "Ethereum"), networks.map { it.name })
        assertNull(networks.first().contract)
        assertEquals(4, networks.first().tokens.size)
    }

    @Test
    fun coinNetworks_cardOnlyNetwork_takesTheExplorerWithItsContractAndAFullImageAddress() {
        val links = noLinks.copy(blockchainSite = listOf("javascript:0A18", "https://a.io/x", "https://zano.org/0A18"))
        val card = coinCard("x", links = links, networks = listOf(network("zano", "0a18", "/storage/zano.png")))

        val network = coinNetworks(card, emptyList()).single()

        assertEquals("https://zano.org/0A18", network.explorerUrl)
        assertEquals("https://p.cash/storage/zano.png", network.imageUrl)
    }

    @Test
    fun coinNetworks_unsupportedMainNetworkWithoutACardPicture_showsTheCoin() {
        val card = coinCard("x", networks = listOf(network("only-in-card", contract = null)))

        val networks = coinNetworks(card, listOf(token(nativeWithoutDecimals, unsupported("x"))))

        assertEquals(List(2) { "https://p.cash/storage/coins/x/image.png" }, networks.map { it.imageUrl })
    }

    @Test
    fun coinNetworks_unsupportedNetwork_takesThePictureOfItsChainFromTheCard() {
        val card = coinCard("x", networks = listOf(network("arc", "0x36", "/storage/arc.png")))

        val networks = coinNetworks(card, listOf(token(nativeWithoutDecimals, unsupported("arc"))))

        assertEquals(List(2) { "https://p.cash/storage/arc.png" }, networks.map { it.imageUrl })
    }

    @Test
    fun coinNetworks_unsupportedContractNetworkWithoutACardPicture_hasNone() {
        val card = coinCard("x", networks = listOf(network("cronos", "0xc0", image = "")))
        val tokens = listOf("cronos", "boba").map { token(TokenType.Unsupported(it, "0xc0"), unsupported(it)) }

        assertEquals(listOf(null, null), coinNetworks(card, tokens).map { it.imageUrl })
    }

    @Test
    fun coinNetworks_supportedNetwork_keepsItsIconInRowsOfBothSources() {
        val card = coinCard("x", networks = listOf(network("ethereum", "0xother", "/storage/eth.png")))

        val networks = coinNetworks(card, listOf(erc20))

        assertEquals(List(2) { "https://p.cash/storage/blockchains/ethereum.png" }, networks.map { it.imageUrl })
    }
}
