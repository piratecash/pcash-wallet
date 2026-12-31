package cash.p.terminal.shared.desktop.settings

import cash.p.terminal.shared.desktop.journal.DesktopLoginJournalSecrets
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopAdvancedSecurityViewModelTest {

    private val changeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var secureResetSet = false
    private var deleteContactsSet = false
    private val secrets = mockk<DesktopLoginJournalSecrets> {
        every { changes } returns changeEvents
        every { isSecureResetSet() } answers { secureResetSet }
        every { isDeleteContactsSecretSet() } answers { deleteContactsSet }
        every { disableSecureReset() } answers {
            secureResetSet = false
            changeEvents.tryEmit(Unit)
        }
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun init_secretsSet_readsTheSwitchesFromThem() {
        secureResetSet = true

        val viewModel = DesktopAdvancedSecurityViewModel(secrets)

        assertEquals(
            DesktopAdvancedSecurityUiState(secureResetSet = true, deleteContactsSet = false),
            viewModel.uiState,
        )
    }

    @Test
    fun changes_secretSetOnAnotherPage_refreshesTheSwitches() {
        val viewModel = DesktopAdvancedSecurityViewModel(secrets)

        deleteContactsSet = true
        changeEvents.tryEmit(Unit)

        assertEquals(
            DesktopAdvancedSecurityUiState(secureResetSet = false, deleteContactsSet = true),
            viewModel.uiState,
        )
    }

    @Test
    fun onSecureResetDisabled_secureResetOn_turnsItsSwitchOff() {
        secureResetSet = true
        val viewModel = DesktopAdvancedSecurityViewModel(secrets)

        viewModel.onSecureResetDisabled()

        assertEquals(false, viewModel.uiState.secureResetSet)
    }
}
