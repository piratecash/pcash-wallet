package cash.p.terminal.modules.main

import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.entities.NftItemRecord
import cash.p.terminal.entities.NftTrust
import cash.p.terminal.feature.miniapp.ui.connect.ConnectMiniAppPage
import cash.p.terminal.feature.miniapp.ui.miniapp.MiniAppPage
import cash.p.terminal.featureStacking.ui.staking.StackingPage
import cash.p.terminal.modules.balance.token.TokenBalancePage
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.modules.contacts.ContactsPage
import cash.p.terminal.modules.contacts.Mode
import cash.p.terminal.modules.displayoptions.DisplayOptionsPage
import cash.p.terminal.modules.manageaccount.ManageAccountPage
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.manageaccounts.ManageAccountsPage
import cash.p.terminal.modules.market.platform.MarketPlatformPage
import cash.p.terminal.modules.market.topplatforms.Platform
import cash.p.terminal.modules.multiswap.SwapPage
import cash.p.terminal.modules.nft.NftCollectionSource
import cash.p.terminal.modules.nft.NftPreviewPage
import cash.p.terminal.modules.nft.manage.NftManagePage
import cash.p.terminal.modules.nft.renew.NftDomainRenewPage
import cash.p.terminal.modules.premium.PremiumPage
import cash.p.terminal.modules.qrscanner.QRScannerPage
import cash.p.terminal.modules.receive.ReceivePage
import cash.p.terminal.modules.send.SendPage
import cash.p.terminal.modules.send.offline.OfflineBroadcastPage
import cash.p.terminal.modules.settings.donate.DonateTokenSelectPage
import cash.p.terminal.modules.syncerror.SyncErrorSheet
import cash.p.terminal.modules.tonconnect.TonConnectMainPage
import cash.p.terminal.modules.walletconnect.list.WCListPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.QrScannerInput
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.mockk
import org.junit.Test
import kotlin.test.assertEquals

class HSNavigationPopWalletPagesAndroidTest {

    private val wallet = mockk<Wallet>(relaxed = true)
    private val nftItem = NftItemRecord(
        accountId = "account-id",
        blockchainType = BlockchainType.Ton,
        ownerAddress = "owner",
        address = "nft",
        position = 0,
        name = "NFT",
        description = null,
        realOwnerAddress = null,
        collectionAddress = null,
        collectionName = null,
        collectionDescription = null,
        trust = NftTrust.None,
        verified = false,
        imageUrl = null,
        largeImageUrl = null,
    )

    @Test
    fun popWalletPages_popsEveryRealWalletBoundPageAndSheet() {
        val walletPages: List<HSPage> = listOf(
            SyncErrorSheet(SyncErrorSheet.Input(wallet, "error", isBlockedByProvider = false, isDeviceError = false)),
            DisplayOptionsPage(),
            NftPreviewPage(nftItem, NftCollectionSource.AllWallets),
            NftManagePage(NftCollectionSource.AllWallets),
            NftDomainRenewPage(),
            QRScannerPage(QrScannerInput("Scan")),
            TokenBalancePage(wallet),
            SendPage(SendPage.Input(wallet = wallet, title = "Send")),
            ReceivePage(ReceivePage.Input(wallet = wallet)),
            SwapPage(tokenOut = null),
            StackingPage(null),
            PremiumPage(null),
            DonateTokenSelectPage(),
            OfflineBroadcastPage(null),
            WCListPage(null),
            TonConnectMainPage(null),
            MiniAppPage(),
            ConnectMiniAppPage(null),
        )

        walletPages.forEach { walletPage ->
            val root = PlainTestPage()
            val preserved = preservedPages()
            val navigation = HSNavigation(NavBackStack<HSPage>(*(listOf(root) + preserved + walletPage).toTypedArray()))

            navigation.popWalletPages()

            assertEquals(
                listOf(root) + preserved,
                navigation.backStack.toList(),
                "Expected ${walletPage::class.simpleName} to be popped",
            )
        }
    }

    @Test
    fun popWalletPages_preservesNonWalletRealPages() {
        val root = PlainTestPage()
        val preserved = preservedPages()
        val navigation = HSNavigation(NavBackStack<HSPage>(*(listOf(root) + preserved).toTypedArray()))

        navigation.popWalletPages()

        assertEquals(listOf(root) + preserved, navigation.backStack.toList())
    }

    private fun preservedPages(): List<HSPage> = listOf(
        ContactsPage(ContactsPage.Input(Mode.Full)),
        ManageAccountPage(ManageAccountPage.Input("account-id")),
        ManageAccountsPage(ManageAccountsModule.Mode.Manage),
        CoinPage(CoinFragmentInput("bitcoin")),
        MarketPlatformPage(Platform("ethereum", "Ethereum")),
    )
}
