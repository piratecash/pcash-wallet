package cash.p.terminal.modules.contacts.screen

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import cash.p.terminal.modules.contacts.ContactsFileStorage
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.contacts.Mode
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.contacts.model.ContactAddress
import cash.p.terminal.modules.contacts.viewmodel.ContactsViewModel
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.MarketKitWrapper
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ContactsScreenDesktopTest {

    private val ethereum = Blockchain(BlockchainType.Ethereum, "Ethereum", null)

    private val mainDispatcher = UnconfinedTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(mainDispatcher)

    @AfterTest
    fun tearDown() {
        // A closed window's dismiss grace is a delay on Main: run it out, or the open modal leaks into later tests.
        mainDispatcher.scheduler.advanceUntilIdle()
        Dispatchers.resetMain()
    }

    @Test
    fun replaceConfirmation_leftAndRestored_stillShowsTheWarning() = runComposeUiTest {
        val shown = openReplaceConfirmation(repositoryWithAlice())

        shown.value = false
        waitForIdle()
        onNodeWithText("Ethereum", substring = true).assertDoesNotExist()
        shown.value = true
        waitForIdle()

        onNodeWithText("Ethereum", substring = true).assertExists()
    }

    @Test
    fun replaceConfirmation_contactErasedWhileAway_isNotRestored() = runComposeUiTest {
        val repository = repositoryWithAlice()
        val shown = openReplaceConfirmation(repository)

        shown.value = false
        waitForIdle()
        repository.restore(emptyList(), writeSynchronously = true)
        shown.value = true
        waitForIdle()

        onNodeWithText("Replace").assertDoesNotExist()
    }

    private fun repositoryWithAlice() =
        ContactsRepository(mockk<MarketKitWrapper>(relaxed = true), InMemoryStorage()).apply {
            restore(
                listOf(Contact("uid-1", "Alice", listOf(ContactAddress(ethereum, ADDRESS)))),
                writeSynchronously = true,
            )
        }

    /** Opens the replace warning for Alice; flipping the returned flag leaves and re-enters, as a lock and an unlock do. */
    private fun ComposeUiTest.openReplaceConfirmation(repository: ContactsRepository): MutableState<Boolean> {
        val viewModel = ContactsViewModel(
            repository,
            Mode.AddAddressToExistingContact(BlockchainType.Ethereum, "0x2222222222222222222222222222222222222222"),
        )
        val shown = mutableStateOf(true)
        setContent {
            val holder = rememberSaveableStateHolder()
            ComposeAppTheme {
                if (shown.value) holder.SaveableStateProvider("contacts") {
                    ContactsScreen(
                        viewModel,
                        onNavigateToBack = {},
                        onNavigateToCreateContact = {},
                        onNavigateToContact = {},
                        onNavigateToSettings = {},
                    )
                }
            }
        }
        onNodeWithText("Alice").performClick()
        waitForIdle()
        onNodeWithText("Ethereum", substring = true).assertExists()
        return shown
    }

    private class InMemoryStorage : ContactsFileStorage {
        private var json: String? = null
        override fun read(): String? = json
        override fun write(json: String) {
            this.json = json
        }
    }

    private companion object {
        const val ADDRESS = "0x1111111111111111111111111111111111111111"
    }
}
