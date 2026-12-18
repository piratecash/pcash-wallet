package cash.p.terminal.modules.unlinkaccount

import cash.p.terminal.modules.emergencytransfer.EmergencyTransferStorage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountDeletionBlockedException
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cash.p.terminal.wallet.MnemonicScheme

class UnlinkAccountViewModelTest {
    private val account = Account(
        id = "account", name = "Account", type = AccountType.EvmAddress("address"),
        origin = AccountOrigin.Created, level = 0, isBackedUp = false, isFileBackedUp = false,
    )
    private val manager = mockk<IAccountManager>(relaxed = true) {
        every { accounts } returns listOf(account, DESTINATION)
    }
    private val unconfirmed = MutableStateFlow<String?>(null)
    private val transferStorage = mockk<EmergencyTransferStorage> {
        every { observeUnconfirmedDestination(any(), any()) } returns flowOf(null)
        every { observeUnconfirmedDestination(account.id, setOf(account.id, DESTINATION.id)) } returns unconfirmed
    }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun mnemonicAccount_requiresBothConfirmationsBeforeUnlinkIsEnabled() {
        val viewModel = UnlinkAccountViewModel(
            account.copy(type = AccountType.Mnemonic(emptyList(), "", MnemonicScheme.Standard)),
            manager,
            transferStorage,
        )

        assertEquals(
            listOf(ConfirmationType.ConfirmationRemove, ConfirmationType.ConfirmationLos),
            viewModel.confirmations.map(ConfirmationItem::confirmationType),
        )
        assertFalse(viewModel.unlinkEnabled)

        viewModel.confirmations.toList().forEach(viewModel::toggleConfirm)

        assertTrue(viewModel.unlinkEnabled)
    }

    @Test
    fun onUnlink_blocked_showsBlockedStateAndKeepsScreenOpen() = runTest {
        coEvery { manager.delete(account.id) } throws AccountDeletionBlockedException()
        val viewModel = UnlinkAccountViewModel(account, manager, transferStorage)

        checkNotNull(viewModel.onUnlink()).join()

        coVerify(exactly = 1) { manager.delete("account") }
        assertTrue(viewModel.deletionState.blocked)
        assertFalse(viewModel.closeScreen)
        assertTrue(viewModel.unlinkEnabled)
    }

    @Test
    fun onUnlink_allowed_closesOnlyAfterDeletionCompletes() = runTest {
        val viewModel = UnlinkAccountViewModel(account, manager, transferStorage)
        coEvery { manager.delete(account.id) } answers { assertFalse(viewModel.closeScreen) }

        checkNotNull(viewModel.onUnlink()).join()

        assertFalse(viewModel.deletionState.blocked)
        assertTrue(viewModel.closeScreen)
    }

    @Test
    fun onUnlink_secondTapWhileDeleting_deletesOnce() = runTest {
        val deletionGate = CompletableDeferred<Unit>()
        coEvery { manager.delete(account.id) } coAnswers { deletionGate.await() }
        val viewModel = UnlinkAccountViewModel(account, manager, transferStorage)

        val deletion = checkNotNull(viewModel.onUnlink())

        assertNull(viewModel.onUnlink())
        assertFalse(viewModel.unlinkEnabled)

        deletionGate.complete(Unit)
        deletion.join()

        coVerify(exactly = 1) { manager.delete(account.id) }
        assertTrue(viewModel.closeScreen)
    }

    @Test
    fun init_unconfirmedTransferToVisibleDestination_namesDestinationDeletionStaysAllowed() {
        unconfirmed.value = DESTINATION.id

        val viewModel = UnlinkAccountViewModel(account, manager, transferStorage)

        assertEquals("Destination", viewModel.emergencyTransferDestinationName)
        assertTrue(viewModel.unlinkEnabled)
    }

    @Test
    fun init_transferStartsSendingWhileSheetOpen_namesDestination() {
        val viewModel = UnlinkAccountViewModel(account, manager, transferStorage)

        unconfirmed.value = DESTINATION.id

        assertEquals("Destination", viewModel.emergencyTransferDestinationName)
    }

    @Test
    fun init_noUnconfirmedTransfer_noWarning() {
        val viewModel = UnlinkAccountViewModel(account, manager, transferStorage)

        assertNull(viewModel.emergencyTransferDestinationName)
    }

    private companion object {
        val DESTINATION = Account(
            id = "destination", name = "Destination", type = AccountType.EvmAddress("other"),
            origin = AccountOrigin.Created, level = 0,
        )
    }
}
