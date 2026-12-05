package cash.p.terminal.trezor.emulator

import cash.p.terminal.trezor.client.TrezorDerivationPath
import cash.p.terminal.trezor.emulator.TrezorFirmwareVectors.BTC_BIP44_ADDRESS
import cash.p.terminal.trezor.signer.BtcPreviousTransactionProvider
import cash.p.terminal.trezor.signer.TrezorBtcSigner
import cash.p.terminal.trezorkit.client.TrezorBtcInput
import cash.p.terminal.trezorkit.client.TrezorBtcOutput
import cash.p.terminal.trezorkit.client.TrezorBtcSignTx
import cash.p.terminal.trezorkit.client.TrezorInputScriptType
import cash.p.terminal.trezorkit.client.TrezorOutputScriptType
import io.horizontalsystems.bitcoincore.extensions.toHexString
import io.horizontalsystems.bitcoincore.extensions.toReversedHex
import io.horizontalsystems.bitcoincore.messages.StandardMessage
import io.horizontalsystems.bitcoincore.models.PublicKey
import io.horizontalsystems.bitcoincore.models.Transaction
import io.horizontalsystems.bitcoincore.models.TransactionInput
import io.horizontalsystems.bitcoincore.models.TransactionOutput
import io.horizontalsystems.bitcoincore.serializers.BaseTransactionSerializer
import io.horizontalsystems.bitcoincore.storage.FullTransaction
import io.horizontalsystems.bitcoincore.storage.InputToSign
import io.horizontalsystems.bitcoincore.transactions.builder.MutableTransaction
import io.horizontalsystems.bitcoincore.transactions.scripts.OpCodes
import io.horizontalsystems.bitcoincore.transactions.scripts.ScriptType
import io.horizontalsystems.bitcoincore.utils.Base58AddressConverter
import io.horizontalsystems.bitcoincore.utils.HashUtils
import io.horizontalsystems.bitcoincore.utils.SegwitAddressConverter
import io.horizontalsystems.bitcoincore.utils.Utils
import io.horizontalsystems.hdwalletkit.Base58
import io.horizontalsystems.hdwalletkit.ECKey
import io.horizontalsystems.hdwalletkit.HDKey
import io.horizontalsystems.hdwalletkit.HDKeychain
import kotlinx.coroutines.runBlocking
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.ASN1Sequence
import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import org.bouncycastle.crypto.signers.ECDSASigner
import org.bouncycastle.jce.ECNamedCurveTable
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/**
 * Bitcoin signatures must equal the mnemonic's RFC 6979 ones; the Zcash v5 signature is verified against the
 * ZIP-244 digest computed here, since no software Zcash transparent signer is at hand.
 */
class TrezorEmulatorBitcoinTest {

    private val keychain by lazy { HDKeychain(TrezorEmulator.seed) }

    @Test
    fun signFullTransaction_p2wpkhSpendWithChange_matchesMnemonicSignature() = runBlocking {
        val inputKey = keychain.getKeyByPath("$BTC_ACCOUNT/0/0")
        val changeKey = keychain.getKeyByPath("$BTC_ACCOUNT/1/0")
        val inputPublicKey = publicKey(inputKey, external = true)
        val changePublicKey = publicKey(changeKey, external = false)
        val changeAddress = SegwitAddressConverter("bc").convert(changePublicKey, ScriptType.P2WPKH)
        val recipient = Base58AddressConverter(0, 5).convert(BTC_BIP44_ADDRESS)
        val previous = previousTransaction(p2wpkhScript(inputPublicKey))
        val mutableTransaction = MutableTransaction().apply {
            transaction.version = 2
            inputsToSign.add(
                InputToSign(
                    TransactionInput(previous.header.hash, 0, sequence = 0xFFFFFFFDL),
                    previous.outputs.single(),
                    inputPublicKey,
                ),
            )
            outputs = listOf(
                TransactionOutput(50_000, 0, recipient.lockingScript, ScriptType.P2PKH, recipient.stringValue),
                TransactionOutput(49_000, 1, changeAddress.lockingScript, ScriptType.P2WPKH, changeAddress.stringValue),
            )
            this.changeAddress = changeAddress
            this.changePublicKey = changePublicKey
        }
        val serializer = BaseTransactionSerializer()
        val signer = TrezorBtcSigner("Bitcoin", BTC_ACCOUNT, emulatorTrezorClient).apply {
            setTransactionSerializer(serializer)
            setPreviousTransactionProvider(previousProvider(previous, serializer))
        }

        val signed = TrezorEmulator.confirming { signer.signFullTransaction(mutableTransaction) }

        val sighashPreimage = serializer.serializeForSignature(
            transaction = mutableTransaction.transaction,
            inputsToSign = mutableTransaction.inputsToSign,
            outputs = mutableTransaction.outputs,
            inputIndex = 0,
            isWitness = true,
        ) + byteArrayOf(SIGHASH_ALL, 0, 0, 0)
        val expected = inputKey.createSignature(sighashPreimage).toHexString()
        assertEquals(listOf(expected), signed.signatures)
        assertTrue(expected in signed.serializedTx)
    }

    @Test
    fun signStandardMessage_p2wpkhKey_matchesMnemonicSignature() = runBlocking {
        val key = keychain.getKeyByPath("$BTC_ACCOUNT/0/0")
        val publicKey = publicKey(key, external = true)
        val message = "Sign this message to prove ownership"

        val signature = TrezorEmulator.confirming {
            TrezorBtcSigner("Bitcoin", BTC_ACCOUNT, emulatorTrezorClient)
                .signStandardMessage(publicKey, ScriptType.P2WPKH, message)
        }

        val compact = Base64.getDecoder().decode(key.signMessage(message)).copyOfRange(1, COMPACT_SIGNATURE_END)
        val hash = ECKey.messageHash(message)
        val expected = StandardMessage.signature(hash, compact, publicKey.publicKey, ScriptType.P2WPKH)
        assertArrayEquals(expected, signature)
    }

    @Test
    fun signBitcoin_zcashV5Transparent_verifiesAgainstZip244Digest() = runBlocking {
        val inputKey = keychain.getKeyByPath("$ZCASH_ACCOUNT/0/0")
        val recipientKey = keychain.getKeyByPath("$ZCASH_ACCOUNT/0/1")
        val recipientHash = Utils.sha256Hash160(recipientKey.pubKey)
        val input = TrezorBtcInput(
            addressN = TrezorDerivationPath.parse("$ZCASH_ACCOUNT/0/0"),
            prevHash = ByteArray(HASH_SIZE) { 3 },
            prevIndex = 1,
            amount = 100_000,
            scriptType = TrezorInputScriptType.SPENDADDRESS,
            sequence = 0xFFFFFFFFL,
        )
        val signTx = TrezorBtcSignTx(
            version = 5,
            lockTime = 0,
            inputs = listOf(input),
            outputs = listOf(
                TrezorBtcOutput.Address(zcashAddress(recipientHash), 90_000, TrezorOutputScriptType.PAYTOADDRESS),
            ),
            expiry = 3_000_000,
            versionGroupId = ZCASH_V5_VERSION_GROUP_ID,
            branchId = ZCASH_NU5_BRANCH_ID,
        )

        val result = TrezorEmulator.confirming {
            emulatorTrezorClient.connect { signBitcoin("Zcash", signTx, emptyMap()) }
        }

        val digest = zip244SignatureDigest(
            signTx,
            inputScript = p2pkhScript(Utils.sha256Hash160(inputKey.pubKey)),
            outputScripts = listOf(p2pkhScript(recipientHash)),
        )
        assertTrue(ecdsaVerifies(inputKey.pubKey, digest, result.signatures.single()))
    }

    private fun publicKey(key: HDKey, external: Boolean) =
        PublicKey(0, 0, external, key.pubKey, Utils.sha256Hash160(key.pubKey))

    private fun p2wpkhScript(publicKey: PublicKey) = OpCodes.push(0) + OpCodes.push(publicKey.publicKeyHash)

    private fun p2pkhScript(publicKeyHash: ByteArray) =
        OpCodes.p2pkhStart + OpCodes.push(publicKeyHash) + OpCodes.p2pkhEnd

    private fun previousTransaction(lockingScript: ByteArray): FullTransaction {
        val input = TransactionInput(ByteArray(HASH_SIZE) { 7 }, 0, sequence = 0xFFFFFFFFL)
            .apply { sigScript = byteArrayOf(0x51) }
        val output = TransactionOutput(100_000, 0, lockingScript, ScriptType.P2WPKH)
        return FullTransaction(Transaction(version = 2, lockTime = 0), listOf(input), listOf(output))
    }

    private fun previousProvider(previous: FullTransaction, serializer: BaseTransactionSerializer) =
        object : BtcPreviousTransactionProvider {
            override fun getRawTransaction(hash: String): String? =
                serializer.serialize(previous).toHexString().takeIf { hash == previous.header.hash.toReversedHex() }
        }

    private fun zcashAddress(publicKeyHash: ByteArray): String {
        val payload = ZCASH_P2PKH_PREFIX + publicKeyHash
        return Base58.encode(payload + HashUtils.doubleSha256(payload).copyOf(CHECKSUM_SIZE))
    }

    // ZIP-244 signature digest of the single transparent input under SIGHASH_ALL, with no shielded parts.
    private fun zip244SignatureDigest(
        tx: TrezorBtcSignTx,
        inputScript: ByteArray,
        outputScripts: List<ByteArray>,
    ): ByteArray {
        val input = tx.inputs.single()
        val branchId = requireNotNull(tx.branchId).toInt()
        val prevout = input.prevHash.reversedArray() + int32(input.prevIndex)
        val sequence = int32(input.sequence.toInt())
        val outputs = tx.outputs.zip(outputScripts).fold(ByteArray(0)) { acc, (output, script) ->
            acc + int64(output.amount) + field(script)
        }
        val header = blake2b(
            "ZTxIdHeadersHash",
            int32(tx.version or OVERWINTERED_FLAG),
            int32(requireNotNull(tx.versionGroupId).toInt()),
            int32(branchId),
            int32(tx.lockTime.toInt()),
            int32(requireNotNull(tx.expiry).toInt()),
        )
        val transparent = blake2b(
            "ZTxIdTranspaHash",
            byteArrayOf(SIGHASH_ALL),
            blake2b("ZTxIdPrevoutHash", prevout),
            blake2b("ZTxTrAmountsHash", int64(input.amount)),
            blake2b("ZTxTrScriptsHash", field(inputScript)),
            blake2b("ZTxIdSequencHash", sequence),
            blake2b("ZTxIdOutputsHash", outputs),
            blake2b("Zcash___TxInHash", prevout, int64(input.amount), field(inputScript), sequence),
        )
        return blake2b(
            "ZcashTxHash_".encodeToByteArray() + int32(branchId),
            header,
            transparent,
            blake2b("ZTxIdSaplingHash"),
            blake2b("ZTxIdOrchardHash"),
        )
    }

    private fun blake2b(personalization: String, vararg parts: ByteArray) =
        blake2b(personalization.encodeToByteArray(), *parts)

    private fun blake2b(personalization: ByteArray, vararg parts: ByteArray): ByteArray {
        val digest = Blake2bDigest(null, HASH_SIZE, null, personalization)
        parts.forEach { digest.update(it, 0, it.size) }
        return ByteArray(HASH_SIZE).also { digest.doFinal(it, 0) }
    }

    private fun field(script: ByteArray) = byteArrayOf(script.size.toByte()) + script

    private fun int32(value: Int) = littleEndian(Int.SIZE_BYTES).putInt(value).array()

    private fun int64(value: Long) = littleEndian(Long.SIZE_BYTES).putLong(value).array()

    private fun littleEndian(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun ecdsaVerifies(publicKey: ByteArray, digest: ByteArray, derSignature: ByteArray): Boolean {
        val curve = ECNamedCurveTable.getParameterSpec("secp256k1")
        val domain = ECDomainParameters(curve.curve, curve.g, curve.n, curve.h)
        val signature = ASN1Sequence.getInstance(derSignature)
        return ECDSASigner().run {
            init(false, ECPublicKeyParameters(curve.curve.decodePoint(publicKey), domain))
            verifySignature(
                digest,
                ASN1Integer.getInstance(signature.getObjectAt(0)).value,
                ASN1Integer.getInstance(signature.getObjectAt(1)).value,
            )
        }
    }

    private companion object {
        const val BTC_ACCOUNT = "m/84'/0'/0'"
        const val ZCASH_ACCOUNT = "m/44'/133'/0'"
        const val SIGHASH_ALL: Byte = 1
        const val HASH_SIZE = 32
        const val CHECKSUM_SIZE = 4
        const val COMPACT_SIGNATURE_END = 65
        const val OVERWINTERED_FLAG = Int.MIN_VALUE
        const val ZCASH_V5_VERSION_GROUP_ID = 0x26A7270AL
        const val ZCASH_NU5_BRANCH_ID = 0xC2D6D0B4L
        val ZCASH_P2PKH_PREFIX = byteArrayOf(0x1C, 0xB8.toByte())
    }
}
