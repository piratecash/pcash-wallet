package cash.p.terminal.modules.unlinkaccount

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferStorage
import cash.p.terminal.modules.emergencytransfer.testAccount
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.emergency_transfer_delete_warning
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class UnlinkAccountSheetDesktopTest {

    private val account = testAccount("source")
    private val destination = testAccount("destination")
    private val unconfirmed = MutableStateFlow<String?>(null)
    private val storage = mockk<EmergencyTransferStorage> {
        every { observeUnconfirmedDestination(any(), any()) } returns unconfirmed
    }
    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { accounts } returns listOf(account, destination)
    }
    private val warning = runBlocking { getString(Res.string.emergency_transfer_delete_warning, destination.name) }

    @BeforeTest
    fun setUp() {
        startKoin {
            modules(module { viewModel { (input: Account) -> UnlinkAccountViewModel(input, accountManager, storage) } })
        }
    }

    @AfterTest
    fun tearDown() = stopKoin()

    @Test
    fun getContent_unconfirmedTransfersFromAccount_showsDeleteWarning() = runDesktopComposeUiTest {
        unconfirmed.value = destination.id
        showSheet()

        onNodeWithText(warning).assertExists()
    }

    @Test
    fun getContent_noUnconfirmedTransfers_noDeleteWarning() = runDesktopComposeUiTest {
        showSheet()

        onNodeWithText(warning).assertDoesNotExist()
    }

    private fun ComposeUiTest.showSheet() {
        val sheet = UnlinkAccountSheet(account)
        setContent {
            CompositionLocalProvider(LocalHudMessenger provides mockk<HudMessenger>(relaxed = true)) {
                sheet.GetContent(HSNavigation(NavBackStack<HSPage>(sheet)))
            }
        }
    }
}
