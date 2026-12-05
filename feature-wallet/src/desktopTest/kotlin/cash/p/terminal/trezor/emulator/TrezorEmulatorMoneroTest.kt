package cash.p.terminal.trezor.emulator

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.DefaultMoneroDeviceWalletNative
import cash.p.terminal.core.managers.MoneroTrezorOperationGateway
import cash.p.terminal.core.managers.MoneroTrezorReadiness
import cash.p.terminal.trezor.domain.TrezorAccountIdentityValidator
import cash.p.terminal.wallet.AccountType
import com.m2049r.xmrwallet.model.WalletManager
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TrezorEmulatorMoneroTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun create_deviceWalletThroughGateway_hasMnemonicMoneroAddress() = runBlocking {
        val account = TrezorEmulator.account
        val gateway = MoneroTrezorOperationGateway(
            TrezorEmulator.coordinator(),
            MoneroTrezorReadiness(TrezorAccountIdentityValidator(mockk(relaxed = true))),
            TestDispatcherProvider(Dispatchers.IO, CoroutineScope(Dispatchers.IO)),
            mockk(relaxed = true),
        )
        val walletFile = File(folder.root, "trezor-device")

        val walletPublicKey = TrezorEmulator.confirming {
            DefaultMoneroDeviceWalletNative(gateway).create(walletFile, PASSWORD, RESTORE_HEIGHT, account)
        }
        val address = TrezorEmulator.confirming { gateway.execute(account) { openAddress(walletFile) } }

        assertEquals((account.type as AccountType.TrezorDevice).walletPublicKey, walletPublicKey)
        assertEquals(MONERO_ADDRESS, address)
    }

    private fun openAddress(walletFile: File): String {
        val manager = WalletManager.getInstance()
        val wallet = manager.openWallet(walletFile.path, PASSWORD)
        val status = wallet.status
        val address = if (status.isOk) wallet.address else null
        check(manager.close(wallet, false)) { "Monero device wallet did not close" }
        return checkNotNull(address) { "Monero device wallet did not open: ${status.errorString}" }
    }

    private companion object {
        const val PASSWORD = "emulator"
        const val RESTORE_HEIGHT = 3_000_000L

        // Derived off-device from TrezorEmulator.MNEMONIC: SLIP-10 ed25519 m/44'/128'/0', spend = sc_reduce32(key),
        // view = sc_reduce32(keccak(spend)), mainnet address.
        const val MONERO_ADDRESS =
            "47epDGnbMoYMZh2HzbKPyjeAKvkxomBMACV9gSDWSTm5EeQZeSG6724j9rZMLaFjoC3HZtkPePDE6V4pvHRu9xAQMvqsh4K"
    }
}
