package cash.p.terminal.modules.configuredtoken

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Restore_BirthdayHeight
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.PirateContracts
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class TokenGuideContentDesktopTest {

    private val clipboard = mockk<IClipboardManager>(relaxed = true)
    private val urlOpener = object : UrlOpener {
        override fun open(url: String) = Unit
    }

    @BeforeTest
    fun setUp() {
        startKoin { modules(module { single { clipboard } }) }
    }

    @AfterTest
    fun tearDown() = stopKoin()

    @Test
    fun contractPill_everyNetworkContract_copiesFullAddress() {
        showGuide(BlockchainType.PirateCash, TokenType.Native) {
            onNodeWithText("0xaFCC…AC05").performScrollTo().performClick()
            onNodeWithText("EQDC…u8XY").performScrollTo().performClick()
        }
        showGuide(BlockchainType.Cosanta, TokenType.Native) {
            onNodeWithText("0x5F98…5839").performScrollTo().performClick()
        }

        verify(exactly = 1) { clipboard.copyText(PirateContracts.PIRATE_CONTRACT) }
        verify(exactly = 1) { clipboard.copyText(PirateContracts.PIRATE_JETTON_ADDRESS) }
        verify(exactly = 1) { clipboard.copyText(PirateContracts.COSANTA_CONTRACT) }
    }

    @Test
    fun birthdayHeight_saved_copiesNumber() {
        showGuide(BlockchainType.Litecoin, TokenType.Mweb, TokenGuideDetails(birthdayHeight = 2850624)) {
            onNodeWithText("2850624").performScrollTo().performClick()
        }

        verify(exactly = 1) { clipboard.copyText("2850624") }
    }

    @Test
    fun birthdayHeight_missing_notShown() =
        showGuide(BlockchainType.Litecoin, TokenType.Mweb) {
            onNodeWithText(runBlocking { getString(Res.string.Restore_BirthdayHeight) }).assertDoesNotExist()
        }

    @Test
    fun cards_wideWindow_twoColumns() =
        showGuide(BlockchainType.Litecoin, TokenType.Mweb, width = 720.dp) {
            assertEquals(top("BIP-44"), top("BIP-49"))
        }

    @Test
    fun cards_phoneWidth_oneColumn() =
        showGuide(BlockchainType.Litecoin, TokenType.Mweb, width = 400.dp) {
            assertTrue(top("BIP-44") < top("BIP-49"))
        }

    private fun ComposeUiTest.top(text: String): Dp = onNodeWithText(text).getUnclippedBoundsInRoot().top

    private fun showGuide(
        blockchainType: BlockchainType,
        type: TokenType,
        details: TokenGuideDetails = TokenGuideDetails(),
        width: Dp = 400.dp,
        assertions: ComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest {
        val guide = checkNotNull(token(blockchainType.uid, blockchainType, type).guide)
        setContent {
            ComposeAppTheme {
                CompositionLocalProvider(
                    LocalUrlOpener provides urlOpener,
                    LocalHudMessenger provides mockk(relaxed = true),
                ) {
                    Column(Modifier.width(width).verticalScroll(rememberScrollState())) {
                        TokenGuideContent(guide, details, blockchainType.uid, ColorPainter(Color.Gray))
                    }
                }
            }
        }
        assertions()
    }
}
