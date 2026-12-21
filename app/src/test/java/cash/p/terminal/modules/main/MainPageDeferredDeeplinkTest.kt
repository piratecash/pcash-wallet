package cash.p.terminal.modules.main

import cash.p.terminal.feature.miniapp.ui.connect.ConnectMiniAppPage
import cash.p.terminal.feature.miniapp.ui.miniapp.MiniAppPage
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.modules.contacts.ContactsPage
import cash.p.terminal.modules.contacts.Mode
import cash.p.terminal.modules.manageaccount.ManageAccountPage
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.manageaccounts.ManageAccountsPage
import cash.p.terminal.modules.market.platform.MarketPlatformPage
import cash.p.terminal.modules.market.topplatforms.Platform
import cash.p.terminal.modules.multiswap.SwapPage
import cash.p.terminal.modules.qrscanner.QRScannerPage
import cash.p.terminal.modules.receive.ReceivePage
import cash.p.terminal.modules.send.SendPage
import cash.p.terminal.navigation.QrScannerInput
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.modules.balance.token.TokenBalancePage
import io.mockk.mockk
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MainPageDeferredDeeplinkTest {

    @Test
    fun shouldOpenDeferredDeeplink_publicPagesAllowedWhileLockedAndUnlocked() {
        val publicPages = listOf(
            CoinPage(CoinFragmentInput("bitcoin")),
            MarketPlatformPage(Platform("ethereum", "Ethereum")),
            ContactsPage(ContactsPage.Input(Mode.Full)),
            ManageAccountPage(ManageAccountPage.Input("account-id")),
            ManageAccountsPage(ManageAccountsModule.Mode.Manage),
        )

        publicPages.forEach { page ->
            assertTrue(shouldOpenDeferredDeeplink(page, isHardwareCardLocked = true), page::class.simpleName)
            assertTrue(shouldOpenDeferredDeeplink(page, isHardwareCardLocked = false), page::class.simpleName)
        }
    }

    @Test
    fun shouldOpenDeferredDeeplink_walletPagesBlockedWhileLockedAndAllowedWhenUnlocked() {
        val wallet = mockk<Wallet>(relaxed = true)
        val walletPages = listOf(
            SwapPage(tokenOut = null),
            TokenBalancePage(wallet),
            SendPage(SendPage.Input(wallet = wallet, title = "Send")),
            ReceivePage(ReceivePage.Input(wallet = wallet)),
            MiniAppPage(),
            ConnectMiniAppPage(null),
            QRScannerPage(QrScannerInput("Scan")),
        )

        walletPages.forEach { page ->
            assertFalse(shouldOpenDeferredDeeplink(page, isHardwareCardLocked = true), page::class.simpleName)
            assertTrue(shouldOpenDeferredDeeplink(page, isHardwareCardLocked = false), page::class.simpleName)
        }
    }

    @Test
    fun isPublicMarketDeeplink_recognizesHierarchicalAndOpaqueMarketUris() {
        assertTrue(isPublicMarketDeeplink("pcash://coin-page?uid=bitcoin"))
        assertTrue(isPublicMarketDeeplink("pcash:coin-page?uid=bitcoin"))
        assertTrue(isPublicMarketDeeplink("pcash://top-platforms?uid=ethereum&title=Ethereum"))
        assertTrue(isPublicMarketDeeplink("pcash:top-platforms?uid=ethereum&title=Ethereum"))
    }

    @Test
    fun isPublicMarketDeeplink_rejectsWalletAndSpoofedUris() {
        listOf(
            "pcash://swap?to_token=pirate",
            "pcash://swap?to_token=coin-page",
            "pcash://premium",
            "pcash://auth?token=jwt&next=top-platforms",
            "wc:topic@2?relay-protocol=irn&symKey=key",
            "tc://?v=2&id=1",
            "bitcoin:placeholder",
            "",
            null,
        ).forEach { uri ->
            assertFalse(isPublicMarketDeeplink(uri), "Expected false for $uri")
        }
    }
}
