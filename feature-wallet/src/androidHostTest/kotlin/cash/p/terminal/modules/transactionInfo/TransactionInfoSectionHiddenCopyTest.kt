package cash.p.terminal.modules.transactionInfo

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.feature.wallet.R
import cash.p.terminal.modules.manageaccount.ui.rememberCopyWithHud
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.strings.helpers.shorten
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TransactionInfoSectionHiddenCopyTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val clipboard = mockk<IClipboardManager>(relaxed = true)

    @Before
    fun startKoinWithClipboard() {
        startKoin { modules(module { single { clipboard } }) }
    }

    @After
    fun stopKoinAfterTest() = stopKoin()

    @Test
    fun transactionHash_hidden_showsMaskAndCopiesRealHashAsSensitive() {
        setSection(TransactionInfoViewItem.TransactionHash(HASH), hidden = true)

        composeTestRule.onNodeWithText(HASH, substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText(HASH.shorten()).assertDoesNotExist()
        composeTestRule.onNodeWithText(MASK).performClick()

        verify { clipboard.copySensitive(HASH) }
        verify(exactly = 0) { clipboard.copyText(any()) }
    }

    @Test
    fun transactionHash_shown_showsHashAndCopiesItAsPlainText() {
        setSection(TransactionInfoViewItem.TransactionHash(HASH), hidden = false)

        composeTestRule.onNodeWithText(HASH.shorten()).performClick()

        verify { clipboard.copyText(HASH) }
        verify(exactly = 0) { clipboard.copySensitive(any()) }
    }

    @Test
    fun address_hidden_showsMaskAndCopiesRealAddressAsSensitive() {
        setSection(
            TransactionInfoViewItem.Address(
                title = "To",
                value = ADDRESS,
                showAdd = false,
                blockchainType = BlockchainType.Ethereum,
            ),
            hidden = true,
        )

        composeTestRule.onNodeWithText(ADDRESS, substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText(ADDRESS.shorten()).assertDoesNotExist()
        composeTestRule.onNodeWithText(MASK).assertExists()
        composeTestRule.onNode(hasClickAction() and !hasText(MASK)).performClick()

        verify { clipboard.copySensitive(ADDRESS) }
        verify(exactly = 0) { clipboard.copyText(any()) }
    }

    @Test
    fun rememberCopyWithHud_callbackHeldAcrossHide_copiesAsSensitive() {
        val hidden = mutableStateOf(false)
        var heldCopy: ((String) -> Unit)? = null
        composeTestRule.activity.setTheme(R.style.Theme_AppCompat)
        composeTestRule.setContent {
            val copy = rememberCopyWithHud(sensitive = hidden.value)
            if (heldCopy == null) heldCopy = copy
        }

        hidden.value = true
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { requireNotNull(heldCopy).invoke(ADDRESS) }

        verify { clipboard.copySensitive(ADDRESS) }
        verify(exactly = 0) { clipboard.copyText(any()) }
    }

    private fun setSection(item: TransactionInfoViewItem, hidden: Boolean) {
        // The "Copied" HUD is a Material Snackbar, which refuses a non-AppCompat theme.
        composeTestRule.activity.setTheme(R.style.Theme_AppCompat)
        composeTestRule.setContent {
            ComposeAppTheme {
                TransactionInfoSection(
                    section = listOf(item),
                    navigation = HSNavigation(NavBackStack()),
                    onSensitiveValueClick = {},
                    getRawTransaction = { null },
                    hideSensitiveInfo = hidden,
                )
            }
        }
    }

    private companion object {
        const val MASK = "*****"
        const val HASH = "0x8f3a5c0e9b1d4f7a2c6e8b0d3f5a7c9e1b3d5f7a9c1e3b5d7f9a1c3e5b7d9f1a"
        const val ADDRESS = "0x579fedB9253ccA1b3114d5e2fA44F8158d61e436"
    }
}
