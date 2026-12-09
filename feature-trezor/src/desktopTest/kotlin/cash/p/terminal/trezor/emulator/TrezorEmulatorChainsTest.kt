package cash.p.terminal.trezor.emulator

import cash.p.terminal.trezor.emulator.TrezorFirmwareVectors.SOLANA_ADDRESS
import cash.p.terminal.trezor.emulator.TrezorFirmwareVectors.TRON_ADDRESS
import cash.p.terminal.trezor.signer.TrezorSolanaSigner
import cash.p.terminal.trezor.signer.TrezorStellarSigner
import cash.p.terminal.trezor.signer.TrezorTronSigner
import com.google.protobuf.ByteString
import com.satoshilabs.trezor.lib.protobuf.TrezorMessageTron.TronRawTransaction
import com.satoshilabs.trezor.lib.protobuf.TrezorMessageTron.TronRawTransaction.TronRawContract
import com.satoshilabs.trezor.lib.protobuf.TrezorMessageTron.TronTransferContract
import com.solana.core.PublicKey
import com.solana.core.Transaction
import com.solana.programs.SystemProgram
import io.horizontalsystems.ethereumkit.crypto.InternalBouncyCastleProvider
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.stellarkit.StellarWallet
import io.horizontalsystems.tronkit.models.Address
import io.horizontalsystems.tronkit.network.CreatedTransaction
import io.horizontalsystems.tronkit.network.Network as TronNetwork
import io.horizontalsystems.tronkit.network.RawData
import io.horizontalsystems.tronkit.transaction.Signer as TronSigner
import kotlinx.coroutines.runBlocking
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.stellar.sdk.Account
import org.stellar.sdk.Asset
import org.stellar.sdk.KeyPair
import org.stellar.sdk.Network
import org.stellar.sdk.TimeBounds
import org.stellar.sdk.TransactionBuilder
import org.stellar.sdk.TransactionPreconditions
import org.stellar.sdk.operations.PaymentOperation
import java.math.BigDecimal
import java.security.Security

/** Ed25519 signatures are checked against the account key; Tron's RFC 6979 signature must equal the mnemonic's. */
class TrezorEmulatorChainsTest {

    @Before
    fun setUp() {
        Security.addProvider(InternalBouncyCastleProvider.getInstance())
    }

    @Test
    fun sign_solanaTransfer_verifiesAgainstAccountKey() = runBlocking {
        val owner = PublicKey(SOLANA_ADDRESS)
        val message = Transaction()
            .add(SystemProgram.transfer(owner, PublicKey(ByteArray(PUBLIC_KEY_SIZE) { 7 }), 1_000_000))
            .apply {
                feePayer = owner
                recentBlockhash = PublicKey(ByteArray(PUBLIC_KEY_SIZE) { 9 }).toBase58()
            }
            .serializeMessage()

        val signature = TrezorEmulator.confirming {
            TrezorSolanaSigner(owner, "m/44'/501'/0'/0'", emulatorTrezorClient).sign(message)
        }

        assertTrue(ed25519Verifies(owner.toByteArray(), message, signature))
    }

    @Test
    fun sign_tronTransfer_matchesMnemonicSignature() = runBlocking {
        val transaction = tronTransfer()

        val signature = TrezorEmulator.confirming {
            TrezorTronSigner(TRON_ADDRESS, "m/44'/195'/0'/0/0", emulatorTrezorClient).sign(transaction)
        }

        assertArrayEquals(TronSigner.getInstance(TrezorEmulator.seed, TronNetwork.Mainnet).sign(transaction), signature)
    }

    @Test
    fun signTransaction_stellarPayment_verifiesAgainstAccountKey() = runBlocking {
        val account = KeyPair.fromAccountId(StellarKit.getAccountId(StellarWallet.Seed(TrezorEmulator.seed)))
        val payment = PaymentOperation.builder()
            .destination(KeyPair.fromPublicKey(ByteArray(PUBLIC_KEY_SIZE) { 7 }).accountId)
            .asset(Asset.createNativeAsset())
            .amount(BigDecimal("1.5"))
            .build()
        val transaction = TransactionBuilder(Account(account.accountId, 4L), Network.PUBLIC)
            .setBaseFee(100)
            .addOperation(payment)
            .addPreconditions(TransactionPreconditions.builder().timeBounds(TimeBounds(0, 1_900_000_000)).build())
            .build()
        val signer = TrezorStellarSigner(
            account.publicKey,
            "m/44'/148'/0'",
            Network.PUBLIC.networkPassphrase,
            emulatorTrezorClient,
        )

        val signature = TrezorEmulator.confirming { signer.signTransaction(transaction) }

        assertTrue(account.verify(transaction.hash(), signature.signature.signature))
    }

    private fun ed25519Verifies(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean =
        Ed25519Signer().run {
            init(false, Ed25519PublicKeyParameters(publicKey, 0))
            update(message, 0, message.size)
            verifySignature(signature)
        }

    private fun tronTransfer(): CreatedTransaction {
        val transfer = TronTransferContract.newBuilder()
            .setOwnerAddress(ByteString.copyFrom(Address.fromBase58(TRON_ADDRESS).raw))
            .setToAddress(ByteString.copyFrom(byteArrayOf(TRON_ADDRESS_PREFIX) + ByteArray(TRON_ADDRESS_SIZE) { 0x11 }))
            .setAmount(1_000_000)
            .build()
        val contract = TronRawContract.newBuilder()
            .setType(TronRawContract.TronRawContractType.TransferContract)
            .setParameter(
                TronRawContract.TronRawParameter.newBuilder()
                    .setTypeUrl("type.googleapis.com/protocol.TransferContract")
                    .setValue(transfer.toByteString()),
            )
        val rawData = TronRawTransaction.newBuilder()
            .setRefBlockBytes(ByteString.copyFrom(byteArrayOf(0x12, 0x34)))
            .setRefBlockHash(ByteString.copyFrom(ByteArray(TRON_REF_BLOCK_HASH_SIZE) { 0x56 }))
            .setExpiration(1_800_000_060_000)
            .addContract(contract)
            .setTimestamp(1_800_000_000_000)
            .build()
            .toByteArray()
        return CreatedTransaction(
            visible = false,
            txID = "",
            raw_data = RawData(emptyList(), "", "", 0, 0, null),
            raw_data_hex = rawData.joinToString("") { "%02x".format(it) },
            Error = null,
        )
    }

    private companion object {
        const val PUBLIC_KEY_SIZE = 32
        const val TRON_ADDRESS_PREFIX: Byte = 0x41
        const val TRON_ADDRESS_SIZE = 20
        const val TRON_REF_BLOCK_HASH_SIZE = 8
    }
}
