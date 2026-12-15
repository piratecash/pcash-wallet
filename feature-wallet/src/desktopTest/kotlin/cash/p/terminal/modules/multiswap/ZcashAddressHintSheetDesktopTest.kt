package cash.p.terminal.modules.multiswap

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ZcashAddressHintSheetDesktopTest {

    private val transparent = zec(AddressSpecType.Transparent)
    private val unified = zec(AddressSpecType.Unified)
    private val shielded = zec(AddressSpecType.Shielded)
    private var confirmed: Token? = null

    @Test
    fun confirm_nothingTapped_returnsBestType() = showSheet {
        onNodeWithText("Shielded", substring = true).performClick()

        assertEquals(shielded, confirmed)
    }

    @Test
    fun rowTap_availableType_changesConfirmedType() = showSheet {
        onNodeWithText("≈ 4").performClick()
        onNodeWithText("Transparent", substring = true).performClick()

        assertEquals(transparent, confirmed)
    }

    @Test
    fun rowTap_unavailableType_keepsSelection() = showSheet {
        onNodeWithText("UNIFIED").performClick()
        onNodeWithText("Shielded", substring = true).performClick()

        assertEquals(shielded, confirmed)
    }

    private fun showSheet(check: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest {
        setContent {
            ComposeAppTheme {
                ZcashAddressHintContent(
                    hint = ZcashAddressHint(
                        options = listOf(
                            ZcashAddressOption(transparent, BigDecimal("4")),
                            ZcashAddressOption(unified, null),
                            ZcashAddressOption(shielded, BigDecimal("5")),
                        ),
                        best = shielded,
                    ),
                    coinCodeIn = "COSA",
                    formatEstimate = BigDecimal::toPlainString,
                    onConfirm = { confirmed = it },
                    onClose = {},
                )
            }
        }
        check()
    }

    private fun zec(type: AddressSpecType) = Token(
        coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
        blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
        type = TokenType.AddressSpecTyped(type),
        decimals = 8,
    )
}
