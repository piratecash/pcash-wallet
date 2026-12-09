package cash.p.terminal.trezor.emulator

import cash.p.terminal.trezor.domain.model.TrezorModel
import cash.p.terminal.trezor.signer.TrezorEvmSigner
import io.horizontalsystems.ethereumkit.core.signer.Signer
import io.horizontalsystems.ethereumkit.crypto.InternalBouncyCastleProvider
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.Chain
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.RawTransaction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.math.BigInteger
import java.security.Security

/** Trezor and the kit's software signer both use RFC 6979 nonces, so each device signature equals the mnemonic's. */
class TrezorEmulatorEvmTest {

    private val chain = Chain.Ethereum
    private val softwareSigner by lazy { Signer.getInstance(TrezorEmulator.seed, chain) }

    @Before
    fun setUp() {
        Security.addProvider(InternalBouncyCastleProvider.getInstance())
    }

    @Test
    fun signTransaction_eip1559Transfer_matchesMnemonicSignature() = runBlocking {
        val transaction = RawTransaction(
            gasPrice = GasPrice.Eip1559(maxFeePerGas = 2_000_000_000, maxPriorityFeePerGas = 1_000_000_000),
            gasLimit = 21_000,
            to = Address(RECIPIENT),
            value = BigInteger.TEN.pow(16),
            nonce = 7,
        )

        val signed = TrezorEmulator.confirming { signer().signTransaction(transaction) }

        val expected = softwareSigner.signature(transaction)
        assertEquals(expected.v, signed.signature.v)
        assertArrayEquals(expected.r, signed.signature.r)
        assertArrayEquals(expected.s, signed.signature.s)
    }

    @Test
    fun signPersonalMessage_eip191_matchesMnemonicSignature() = runBlocking {
        val message = "Sign in to the swap service".encodeToByteArray()

        val signature = TrezorEmulator.confirming { signer().signPersonalMessage(message) }

        assertArrayEquals(softwareSigner.signByteArray(message), signature)
    }

    @Test
    fun signTypedDataMessage_eip712Mail_matchesMnemonicSignature() = runBlocking {
        val signature = TrezorEmulator.confirming { signer().signTypedDataMessage(MAIL_JSON) }

        assertArrayEquals(softwareSigner.signTypedData(MAIL_JSON), signature)
    }

    private suspend fun signer(): TrezorEvmSigner {
        val address = Signer.address(TrezorEmulator.seed, chain)
        val firmwareVersion = emulatorTrezorClient.connect { getFeatures() }.firmwareVersion
        return TrezorEvmSigner(address, chain, PATH, emulatorTrezorClient, TrezorModel.Safe5, firmwareVersion)
    }

    private companion object {
        const val PATH = "m/44'/60'/0'/0/0"
        const val RECIPIENT = "0x1111111111111111111111111111111111111111"

        // The EIP-712 specification's own example.
        const val MAIL_JSON = """
            {
              "types": {
                "EIP712Domain": [
                  {"name": "name", "type": "string"},
                  {"name": "version", "type": "string"},
                  {"name": "chainId", "type": "uint256"},
                  {"name": "verifyingContract", "type": "address"}
                ],
                "Person": [{"name": "name", "type": "string"}, {"name": "wallet", "type": "address"}],
                "Mail": [
                  {"name": "from", "type": "Person"},
                  {"name": "to", "type": "Person"},
                  {"name": "contents", "type": "string"}
                ]
              },
              "primaryType": "Mail",
              "domain": {
                "name": "Ether Mail",
                "version": "1",
                "chainId": 1,
                "verifyingContract": "0xCcCCccccCCCCcCCCCCCcCcCccCcCCCcCcccccccC"
              },
              "message": {
                "from": {"name": "Cow", "wallet": "0xCD2a3d9F938E13CD947Ec05AbC7FE734Df8DD826"},
                "to": {"name": "Bob", "wallet": "0xbBbBBBBbbBBBbbbBbbBbbbbBBbBbbbbBbBbbBBbB"},
                "contents": "Hello, Bob!"
              }
            }
        """
    }
}
