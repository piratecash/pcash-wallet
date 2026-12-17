package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MnemonicScheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class EmergencyDestinationFilterTest {

    private val sourceWords = List(12) { "source$it" }
    private val source = account("source", AccountType.Mnemonic(sourceWords, "", MnemonicScheme.Standard))
    private val dispatcher = UnconfinedTestDispatcher()
    private var storedLevels = mapOf<String, Int>()
    private val storageRouter = mockk<StorageRouter> {
        every { levelOf(any()) } answers { storedLevels[firstArg()] ?: 0 }
    }

    @Test
    fun destinations_mixedAccounts_keepsOnlyOtherKeysOfSameLevelThatCanSign() = runTest(dispatcher) {
        val eligible = account("eligible", AccountType.Mnemonic(List(24) { "other$it" }, "", MnemonicScheme.Standard))
        val otherPassphrase = account("passphrase", AccountType.Mnemonic(
            sourceWords,
            "secret",
            MnemonicScheme.Standard,
        ))
        val all = listOf(
            source,
            eligible,
            otherPassphrase,
            account("duplicate", AccountType.Mnemonic(sourceWords, "", MnemonicScheme.Standard)),
            account("otherLevel", AccountType.Mnemonic(List(24) { "level$it" }, "", MnemonicScheme.Standard)),
            account("watch", AccountType.EvmAddress("0x1111111111111111111111111111111111111111")),
            account("hardware", AccountType.LedgerDevice("ledger", "nanoSP", "key")),
        )
        storedLevels = mapOf("otherLevel" to 1)

        assertEquals(listOf(eligible, otherPassphrase), filter(all).destinations(source))
    }

    @Test
    fun destinations_duressLevelChangedOnlyInStorage_followsStoredLevels() = runTest(dispatcher) {
        val moved = account("moved", AccountType.Mnemonic(List(24) { "moved$it" }, "", MnemonicScheme.Standard))
        val stayed = account("stayed", AccountType.Mnemonic(List(24) { "stayed$it" }, "", MnemonicScheme.Standard))
        // The cached accounts all say level 0: only storage knows the source and one destination went to 1.
        storedLevels = mapOf(source.id to 1, moved.id to 1)

        assertEquals(listOf(moved), filter(listOf(source, moved, stayed)).destinations(source))
    }

    @Test
    fun destinations_sourceNotInStorage_none() = runTest(dispatcher) {
        val other = account("other", AccountType.Mnemonic(List(24) { "other$it" }, "", MnemonicScheme.Standard))
        every { storageRouter.levelOf(source.id) } returns null

        assertEquals(emptyList<Account>(), filter(listOf(source, other)).destinations(source))
    }

    @Test
    fun destinations_moneroDuplicateUnderOtherWalletFile_excluded() = runTest(dispatcher) {
        val words = List(25) { "monero$it" }
        val moneroSource = account("monero", AccountType.MnemonicMonero(words, "", 1, "wallet1"))
        val duplicate = account("copy", AccountType.MnemonicMonero(words, "", 2, "wallet2"))

        assertEquals(emptyList<Account>(), filter(listOf(moneroSource, duplicate)).destinations(moneroSource))
    }

    private fun filter(all: List<Account>) = EmergencyDestinationFilter(
        mockk<IAccountManager> { every { accounts } returns all },
        storageRouter,
        TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
    )

    private fun account(id: String, type: AccountType) = Account(id, id, type, AccountOrigin.Created, level = 0)
}
