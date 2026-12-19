package cash.p.terminal.modules.multiswap

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import cash.p.terminal.core.testBtc
import cash.p.terminal.core.testTon
import cash.p.terminal.core.testZec
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.terminal.wallet.entities.TokenType.Derivation
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class SwapAddressHintSheetDesktopTest {

    private val transparent = testZec(AddressSpecType.Transparent)
    private val unified = testZec(AddressSpecType.Unified)
    private val shielded = testZec(AddressSpecType.Shielded)
    private val btcBip84 = testBtc(Derivation.Bip84)
    private val btcBip86 = testBtc(Derivation.Bip86)
    private val tonV4r2 = testTon(TokenType.Native)
    private val tonW5 = testTon(TokenType.TonW5Native)
    private var confirmed: Token? = null

    @Test
    fun confirm_nothingTapped_returnsBestType() = showZecSheet {
        onNodeWithText("Shielded", substring = true).performClick()

        assertEquals(shielded, confirmed)
    }

    @Test
    fun rowTap_availableType_changesConfirmedType() = showZecSheet {
        onNodeWithText("≈ 4").performClick()
        onNodeWithText("Transparent", substring = true).performClick()

        assertEquals(transparent, confirmed)
    }

    @Test
    fun rowTap_unavailableType_keepsSelection() = showZecSheet {
        onNodeWithText("UNIFIED").performClick()
        onNodeWithText("Shielded", substring = true).performClick()

        assertEquals(shielded, confirmed)
    }

    @Test
    fun btcSheet_showsBtcTitleAndBip84ReceiveButton() = showSheet(
        hint = SwapAddressHint(
            options = listOf(
                SwapAddressOption(btcBip84, BigDecimal("0.5")),
                SwapAddressOption(btcBip86, null),
            ),
            best = btcBip84,
        ),
        coinCodeOut = "BTC",
    ) {
        onNodeWithText("Swap to BTC").assertExists()
        onNodeWithText("BIP84").assertExists()
        onNodeWithText("Receive to BTC BIP84").performClick()

        assertEquals(btcBip84, confirmed)
    }

    @Test
    fun tonSheet_showsCatalogCodeAndVersionBadge() = showSheet(
        hint = SwapAddressHint(
            options = listOf(
                SwapAddressOption(tonV4r2, BigDecimal("10")),
                SwapAddressOption(tonW5, null),
            ),
            best = tonV4r2,
        ),
        coinCodeOut = tonV4r2.coin.code,
    ) {
        onNodeWithText("Swap to ${tonV4r2.coin.code}").assertExists()
        onNodeWithText("V4R2").assertExists()
        onNodeWithText("W5").assertExists()
        onNodeWithText("Receive to ${tonV4r2.coin.code} V4R2").performClick()

        assertEquals(tonV4r2, confirmed)
    }

    private fun showZecSheet(check: ComposeUiTest.() -> Unit) = showSheet(
        hint = SwapAddressHint(
            options = listOf(
                SwapAddressOption(transparent, BigDecimal("4")),
                SwapAddressOption(unified, null),
                SwapAddressOption(shielded, BigDecimal("5")),
            ),
            best = shielded,
        ),
        coinCodeOut = "ZEC",
        check = check,
    )

    private fun showSheet(
        hint: SwapAddressHint,
        coinCodeOut: String,
        check: ComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest {
        confirmed = null
        setContent {
            ComposeAppTheme {
                SwapAddressHintContent(
                    hint = hint,
                    coinCodeIn = "COSA",
                    coinCodeOut = coinCodeOut,
                    formatEstimate = BigDecimal::toPlainString,
                    onConfirm = { confirmed = it },
                    onClose = {},
                )
            }
        }
        check()
    }
}
