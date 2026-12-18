package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferBanner.Status
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class EmergencyTransferBannerProviderTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val source = testAccount("source")
    private val destination = testAccount("dest")
    private val other = testAccount("other")

    private val activeState = MutableStateFlow<ActiveAccountState>(ActiveAccountState.ActiveAccount(destination))
    private val levelAccounts = MutableStateFlow(listOf(source, destination, other))
    private val accountManager = mockk<IAccountManager> {
        every { activeAccountStateFlow } returns activeState
        every { accountsFlow } returns levelAccounts
        every { accounts } answers { levelAccounts.value }
    }
    private val involvingDestination = MutableStateFlow<List<EmergencyTransferWithDetails>>(emptyList())
    private val involvingSource = MutableStateFlow<List<EmergencyTransferWithDetails>>(emptyList())
    private val storage = mockk<EmergencyTransferStorage> {
        every { observeInvolving(any()) } returns MutableStateFlow(emptyList())
        every { observeInvolving("dest") } returns involvingDestination
        every { observeInvolving("source") } returns involvingSource
    }

    @Test
    fun observe_destinationActiveSomethingWaiting_confirmingWithWaitingAssetCount() = runTest(dispatcher) {
        involvingDestination.value = listOf(
            record(
                "BTC" to listOf(attempt("BTC", 1, "NotSent", "Offline"), attempt("BTC", 2, "Sent")),
                "ETH" to listOf(attempt("ETH", 1, "Unacknowledged")),
                "TRX" to listOf(attempt("TRX", 1, "Confirmed")),
            )
        )

        assertEquals(banner(Status.Confirming, 2), latest())
    }

    @Test
    fun observe_sourceActive_showsTheTransferItSent() = runTest(dispatcher) {
        activeState.value = ActiveAccountState.ActiveAccount(source)
        involvingSource.value = listOf(record("BTC" to listOf(attempt("BTC", 1, "Sent"))))

        assertEquals(banner(Status.Confirming, 1), latest())
    }

    @Test
    fun observe_nothingWaitingSomethingLeft_notTransferredWithRemainingAssetCount() = runTest(dispatcher) {
        involvingDestination.value = listOf(
            record(
                "BTC" to listOf(attempt("BTC", 1, "NotSent", "Offline")),
                "ETH" to listOf(attempt("ETH", 1, "NotConfirmed")),
                "TRX" to listOf(attempt("TRX", 1, "Confirmed")),
            )
        )

        assertEquals(banner(Status.NotTransferred, 2), latest())
    }

    @Test
    fun observe_everythingConfirmed_hidden() = runTest(dispatcher) {
        involvingDestination.value = listOf(record("BTC" to listOf(attempt("BTC", 1, "Confirmed"))))

        assertNull(latest())
    }

    @Test
    fun observe_dismissed_hidden() = runTest(dispatcher) {
        involvingDestination.value = listOf(record("BTC" to listOf(attempt("BTC", 1, "Sent")), dismissedAt = 1L))

        assertNull(latest())
    }

    @Test
    fun observe_sourceMovedToAnotherLevel_hidden() = runTest(dispatcher) {
        involvingDestination.value = listOf(record("BTC" to listOf(attempt("BTC", 1, "Sent"))))
        val emitted = collect()

        levelAccounts.value = listOf(destination, other)

        assertNull(emitted.last())
    }

    @Test
    fun observe_destinationMovedToAnotherLevel_hidden() = runTest(dispatcher) {
        activeState.value = ActiveAccountState.ActiveAccount(source)
        involvingSource.value = listOf(record("BTC" to listOf(attempt("BTC", 1, "Sent"))))
        val emitted = collect()

        levelAccounts.value = listOf(source, other)

        assertNull(emitted.last())
    }

    @Test
    fun observe_lastWaitingAssetConfirmed_switchesToRemainingThenDisappears() = runTest(dispatcher) {
        val sent = attempt("BTC", 1, "Sent")
        val offline = attempt("ETH", 1, "NotSent", "Offline")
        involvingDestination.value = listOf(record("BTC" to listOf(sent), "ETH" to listOf(offline)))
        val emitted = collect()
        val confirmed = sent.copy(state = "Confirmed")

        involvingDestination.value = listOf(record("BTC" to listOf(confirmed), "ETH" to listOf(offline)))
        assertEquals(banner(Status.NotTransferred, 1), emitted.last())

        involvingDestination.value = listOf(
            record("BTC" to listOf(confirmed), "ETH" to listOf(attempt("ETH", 2, "Confirmed")))
        )
        assertNull(emitted.last())
    }

    @Test
    fun observe_importEmitsOnlyTheImportedAccount_stillShown() = runTest(dispatcher) {
        val emissions = MutableStateFlow(listOf(source, destination, other))
        every { accountManager.accountsFlow } returns emissions
        involvingDestination.value = listOf(record("BTC" to listOf(attempt("BTC", 1, "Sent"))))
        val emitted = collect()

        emissions.value = listOf(testAccount("imported"))

        assertEquals(banner(Status.Confirming, 1), emitted.last())
    }

    @Test
    fun observe_otherAccountBecomesActive_hidden() = runTest(dispatcher) {
        involvingDestination.value = listOf(record("BTC" to listOf(attempt("BTC", 1, "Sent"))))
        val emitted = collect()

        activeState.value = ActiveAccountState.ActiveAccount(other)

        assertNull(emitted.last())
    }

    @Test
    fun observe_twoShownTransfers_newestWins() = runTest(dispatcher) {
        involvingDestination.value = listOf(
            record("BTC" to listOf(attempt("BTC", 1, "Sent")), id = "old", createdAt = 1L),
            record("BTC" to listOf(attempt("BTC", 1, "NotSent", "Offline")), id = "new", createdAt = 2L),
        )

        assertEquals(banner(Status.NotTransferred, 1, transferId = "new"), latest())
    }

    private fun TestScope.collect(): List<EmergencyTransferBanner?> {
        val emitted = mutableListOf<EmergencyTransferBanner?>()
        backgroundScope.launch { provider().observe().collect { emitted += it } }
        return emitted
    }

    private fun TestScope.latest(): EmergencyTransferBanner? = collect().last()

    private fun provider() = EmergencyTransferBannerProvider(
        accountManager,
        storage,
        TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
    )

    private fun banner(status: Status, count: Int, transferId: String = ID) =
        EmergencyTransferBanner(destination.id, transferId, status, count)

    private fun record(
        vararg assets: Pair<String, List<EmergencyTransferAttempt>>,
        id: String = ID,
        createdAt: Long = 0L,
        dismissedAt: Long? = null,
    ) = EmergencyTransferWithDetails(
        transfer = EmergencyTransfer(id, destination.id, source.id, createdAt, "Normal", true, dismissedAt),
        assets = assets.map { (token, _) -> EmergencyTransferAsset(id, token, "to", "from", null, plannedAt = 0L) },
        attempts = assets.flatMap { (_, attempts) -> attempts.map { it.copy(transferId = id) } },
    )

    private fun attempt(token: String, number: Int, state: String, reason: String? = null) = EmergencyTransferAttempt(
        id = attemptId(ID, token, number),
        transferId = ID,
        tokenQueryId = token,
        attempt = number,
        txHashes = emptyList(),
        amount = null,
        fee = null,
        feeTokenQueryId = null,
        feeFiat = null,
        state = state,
        reason = reason,
        startedAt = number.toLong(),
    )

    private companion object {
        const val ID = "transfer"
    }
}
