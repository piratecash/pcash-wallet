package cash.p.terminal.core.utils

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.slip39.Slip39AccountTypeFactory
import cash.p.terminal.wallet.slip39.Slip39SecretSize
import com.m2049r.xmrwallet.model.WalletManager
import com.piratecash.monero.MoneroNative
import io.horizontalsystems.hdwalletkit.Mnemonic
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MoneroAddressDeriverNativeDesktopTest {

    @get:Rule
    val folder = TemporaryFolder()

    // A previous test in this JVM may have stubbed MoneroNative.load() while Wallet initialized.
    @Before
    fun loadMoneroLibrary() {
        MoneroNative.load()
    }

    @Test
    fun address_generatedMnemonics_equalNativeWalletAddress() {
        listOf("", "passphrase").forEachIndexed { index, passphrase ->
            val account = AccountType.Mnemonic(
                Mnemonic().generate(Mnemonic.EntropyStrength.VeryHigh),
                passphrase,
                MnemonicScheme.Standard,
            )

            val nativeAddress = nativeAddress(MoneroWalletSeedConverter.getLegacySeed(account), "wallet-$index")

            assertEquals(nativeAddress, MoneroAddressDeriver.address(account))
        }
    }

    @Test
    fun address_generatedSlip39Account_equalsNativeWalletAddress() = runTest {
        val dispatchers = TestDispatcherProvider(StandardTestDispatcher(testScheduler), backgroundScope)
        val account = Slip39AccountTypeFactory(dispatchers).createNew(Slip39SecretSize.Bits256, "")

        val nativeAddress = nativeAddress(MoneroWalletSeedConverter.getLegacySeed(account), "wallet-slip39")

        assertEquals(nativeAddress, MoneroAddressDeriver.address(account))
    }

    private fun nativeAddress(legacySeed: List<String>, fileName: String): String {
        val manager = WalletManager.getInstance()
        val walletFile = File(folder.root, fileName)
        val wallet = manager.recoveryWallet(walletFile, "password", legacySeed.joinToString(" "), "", 0)
        val status = wallet.status
        val address = if (status.isOk) wallet.address else null
        check(manager.close(wallet, false)) { "Monero wallet did not close" }
        return checkNotNull(address) { "Monero wallet was not restored: ${status.errorString}" }
    }
}
