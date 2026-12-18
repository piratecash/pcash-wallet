package cash.p.terminal.core.utils

import cash.p.terminal.core.hexToByteArray
import cash.p.terminal.core.toRawHexString
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.hdwalletkit.Mnemonic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneroAddressDeriverTest {

    @Test
    fun publicKey_scalarOne_isEncodedBasePoint() {
        val one = ByteArray(32).also { it[0] = 1 }

        assertEquals(
            "5866666666666666666666666666666666666666666666666666666666666666",
            Ed25519.publicKey(one).toRawHexString(),
        )
    }

    // Public test phrase, offline only: the Trezor emulator's Monero wallet has this address.
    @Test
    fun primaryAddress_trezorEmulatorSeed_matchesDeviceWalletAddress() {
        val seed = Mnemonic().toSeed(List(12) { "all" })
        val keys = MoneroWalletSeedConverter.getSecretKeys(MoneroWalletSeedConverter.getLegacySeedFromSeed(seed))

        val address = MoneroAddressDeriver.primaryAddress(keys.spendKey.hexToByteArray(), keys.viewKey.hexToByteArray())

        assertEquals(
            "47epDGnbMoYMZh2HzbKPyjeAKvkxomBMACV9gSDWSTm5EeQZeSG6724j9rZMLaFjoC3HZtkPePDE6V4pvHRu9xAQMvqsh4K",
            address,
        )
    }

    @Test
    fun address_moneroPhraseOfMnemonicAccount_equalsMnemonicAccountAddress() {
        val mnemonic = AccountType.Mnemonic(
            Mnemonic().generate(Mnemonic.EntropyStrength.VeryHigh),
            "",
            MnemonicScheme.Standard,
        )
        val moneroOnly = AccountType.MnemonicMonero(
            words = MoneroWalletSeedConverter.getLegacySeed(mnemonic),
            password = "",
            height = 0,
            walletInnerName = "wallet",
        )

        assertEquals(MoneroAddressDeriver.address(mnemonic), MoneroAddressDeriver.address(moneroOnly))
    }

    @Test
    fun address_otherPassphrase_returnsOtherAddress() {
        val words = Mnemonic().generate(Mnemonic.EntropyStrength.VeryHigh)

        assertNotEquals(
            MoneroAddressDeriver.address(AccountType.Mnemonic(words, "", MnemonicScheme.Standard)),
            MoneroAddressDeriver.address(AccountType.Mnemonic(words, "other", MnemonicScheme.Standard)),
        )
    }

    @Test
    fun address_accountWithoutMoneroKeys_returnsNull() {
        assertNull(MoneroAddressDeriver.address(AccountType.EvmAddress("0x0000000000000000000000000000000000000001")))
    }
}
