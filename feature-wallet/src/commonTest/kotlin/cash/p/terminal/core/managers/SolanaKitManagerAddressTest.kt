package cash.p.terminal.core.managers

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SolanaKitManagerAddressTest {

    private val manager = SolanaKitManager(
        rpcSourceManager = mockk(relaxed = true),
        walletManager = mockk(relaxed = true),
        backgroundManager = mockk(relaxed = true),
        hardwarePublicKeyStorage = mockk(relaxed = true),
        deviceSigners = mockk(relaxed = true),
        platformContexts = mockk(relaxed = true),
        backgroundKeepAliveManager = mockk(relaxed = true),
        networkErrorTracker = mockk(relaxed = true),
        offlineModeManager = mockk(relaxed = true),
        solanaKitDatabaseKeyProvider = mockk(relaxed = true),
    )

    // Ledger Live (speculos) address at m/44'/501'/0'.
    @Test
    fun getAddress_ledgerScheme_matchesLedgerLiveAddress() = runTest {
        assertEquals(
            "2SjBBhnRiESRWYPqSti1mM2u47aBa6vBg2YHVqcEmTKH",
            manager.getAddress(account(MnemonicScheme.Ledger))
        )
    }

    // P.CASH address at m/44'/501'/0'/0', unchanged by the Ledger scheme.
    @Test
    fun getAddress_standardScheme_keepsPcashAddress() = runTest {
        assertEquals(
            "EDUded8fGxKkRTWWjE9YFzCmrW54aXXabVKLn3NyvHqV",
            manager.getAddress(account(MnemonicScheme.Standard))
        )
    }

    private fun account(scheme: MnemonicScheme) = Account(
        id = "id",
        name = "name",
        type = AccountType.Mnemonic(PHRASE.split(" "), "", scheme),
        origin = AccountOrigin.Restored,
        level = 0,
    )

    private companion object {
        const val PHRASE = "glory promote mansion idle axis finger extra february uncover one trip resource " +
            "lawn turtle enact monster seven myth punch hobby comfort wild raise skin"
    }
}
