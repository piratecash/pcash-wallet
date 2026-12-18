package cash.p.terminal.core.adapters

import cash.p.dogecoinkit.DogecoinKit
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.bitcoincore.AbstractKit
import io.horizontalsystems.bitcoincore.core.IConnectionManager
import io.horizontalsystems.cosantakit.CosantaKit
import io.horizontalsystems.dashkit.DashKit
import io.horizontalsystems.ecash.ECashKit
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.horizontalsystems.piratecashkit.PirateCashKit
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The companion must give the address a freshly built kit shows on the Receive screen. */
class Bip44FirstAddressKitDesktopTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val account = AccountType.Mnemonic(
        Mnemonic().generate(Mnemonic.EntropyStrength.VeryHigh),
        "",
        MnemonicScheme.Standard,
    )
    private val connectionManager = mockk<IConnectionManager>(relaxed = true)
    private val databaseKey = ByteArray(32) { 3 }
    private val walletId = "wallet"

    @Test
    fun firstAddress_dash_equalsKitReceiveAddress() = runBlocking {
        val dataDir = folder.newFolder().path
        DashKit.migrateDatabases(dataDir, DashKit.NetworkType.MainNet, walletId, databaseKey)
        val kit = DashKit(dataDir, databaseKey, connectionManager, account.seed, walletId)

        assertReceiveAddress(kit, DashAdapter.firstAddress(account))
    }

    @Test
    fun firstAddress_dogecoin_equalsKitReceiveAddress() = runBlocking {
        val dataDir = folder.newFolder().path
        DogecoinKit.migrateDatabases(dataDir, DogecoinKit.NetworkType.MainNet, walletId, databaseKey)
        val kit = DogecoinKit(dataDir, databaseKey, connectionManager, account.seed, walletId)

        assertReceiveAddress(kit, DogecoinAdapter.firstAddress(account))
    }

    @Test
    fun firstAddress_eCash_equalsKitCashAddrReceiveAddress() = runBlocking {
        val dataDir = folder.newFolder().path
        ECashKit.migrateDatabases(dataDir, ECashKit.NetworkType.MainNet, walletId, databaseKey)
        val kit = ECashKit(dataDir, databaseKey, connectionManager, account.seed, walletId)

        assertReceiveAddress(kit, ECashAdapter.firstAddress(account))
    }

    @Test
    fun firstAddress_pirateCash_equalsKitReceiveAddress() = runBlocking {
        val dataDir = folder.newFolder().path
        PirateCashKit.migrateDatabases(dataDir, PirateCashKit.NetworkType.MainNet, walletId, databaseKey)
        val kit = PirateCashKit(dataDir, databaseKey, connectionManager, account.seed, walletId)

        assertReceiveAddress(kit, PirateCashAdapter.firstAddress(account))
    }

    @Test
    fun firstAddress_cosanta_equalsKitReceiveAddress() = runBlocking {
        val dataDir = folder.newFolder().path
        CosantaKit.migrateDatabases(dataDir, CosantaKit.NetworkType.MainNet, walletId, databaseKey)
        val kit = CosantaKit(dataDir, databaseKey, connectionManager, account.seed, walletId)

        assertReceiveAddress(kit, CosantaAdapter.firstAddress(account))
    }

    private fun assertReceiveAddress(kit: AbstractKit, firstAddress: String?) {
        assertEquals(kit.receiveAddress(), firstAddress)
    }
}
