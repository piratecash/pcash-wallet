package cash.p.terminal.modules.transactionInfo

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.modules.transactionInfo.options.TransactionSpeedUpCancelPage
import cash.p.terminal.modules.transactionInfo.resendbitcoin.ResendBitcoinPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

/** Opened from the transaction list, these pages have no locked page below to take them away. */
class SpeedUpPagesWalletLockTest {
    private val root = object : HSPage() {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    @Test
    fun popWalletPages_bitcoinSpeedUpOverRoot_closesIt() = assertClosed(ResendBitcoinPage(mockk()))

    @Test
    fun popWalletPages_evmSpeedUpOverRoot_closesIt() = assertClosed(TransactionSpeedUpCancelPage(mockk(), mockk()))

    private fun assertClosed(page: HSPage) {
        val navigation = HSNavigation(NavBackStack(root, page))

        navigation.popWalletPages()

        assertEquals(listOf(root), navigation.backStack.toList())
    }
}
