package cash.p.terminal.core.managers

import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.core.UnsupportedException
import cash.p.terminal.core.adapters.BitcoinDeviceSigner
import cash.p.terminal.core.adapters.BitcoinHardwareSigners
import cash.p.terminal.core.adapters.HardwareDeviceBtcSigner
import cash.p.terminal.core.adapters.KitBtcPreviousTransactionProvider
import cash.p.terminal.core.adapters.zcash.TrezorZcashSigner
import cash.p.terminal.core.adapters.zcash.ZcashHardwareSigners
import cash.p.terminal.core.adapters.zcash.ZcashTransactionSigner
import cash.p.terminal.tangem.domain.model.AddressBytesWithPublicKey
import cash.p.terminal.trezor.domain.TrezorAccountIdentityValidator
import cash.p.terminal.trezor.domain.TrezorFirmwareVersionRecorder
import cash.p.terminal.trezor.domain.model.TrezorModel
import cash.p.terminal.trezor.signer.TrezorBtcSigner
import cash.p.terminal.trezor.signer.TrezorEvmSigner
import cash.p.terminal.trezor.signer.TrezorSolanaSigner
import cash.p.terminal.trezor.signer.TrezorStellarSigner
import cash.p.terminal.trezor.signer.TrezorTronSigner
import cash.p.terminal.trezorkit.client.ITrezorClient
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.ExternalEvmTransactionSigner
import com.solana.core.Account
import com.solana.core.PublicKey
import io.horizontalsystems.bitcoincore.transactions.builder.IInputSigner
import io.horizontalsystems.bitcoincore.transactions.builder.ISchnorrInputSigner
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.signer.Signer
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.Chain
import io.horizontalsystems.ethereumkit.models.RawTransaction
import io.horizontalsystems.ethereumkit.models.Signature
import kotlinx.coroutines.runBlocking
import io.horizontalsystems.stellarkit.Signer as StellarSigner
import io.horizontalsystems.tronkit.transaction.Signer as TronSigner

/** The Trezor signers of every chain; a platform with Tangem cards overrides the card members. */
class TrezorHardwareSigners(
    private val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
    private val trezorClient: ITrezorClient,
    private val identityValidator: TrezorAccountIdentityValidator,
    private val firmwareVersionRecorder: TrezorFirmwareVersionRecorder,
) : EvmHardwareSigners,
    BitcoinHardwareSigners,
    SolanaHardwareSigners,
    TronHardwareSigners,
    StellarHardwareSigners,
    ZcashHardwareSigners {

    override fun trezorSigner(
        device: AccountType.TrezorDevice,
        publicKey: HardwarePublicKey,
        key: AddressBytesWithPublicKey,
        chain: Chain,
    ): Signer = TrezorEvmSigner(
        address = Address(key.addressBytes),
        chain = chain,
        derivationPath = publicKey.derivationPath,
        trezorClient = trezorClient,
        model = TrezorModel.fromInternalModel(device.model),
        firmwareVersion = device.firmwareVersion
    )

    override suspend fun signReconciled(
        signer: Signer,
        rawTransaction: RawTransaction,
    ): Pair<RawTransaction, Signature>? =
        (signer as? ExternalEvmTransactionSigner)?.signTransaction(rawTransaction)
            ?.let { it.rawTransaction to it.signature }

    override fun trezorSigner(
        accountId: String,
        blockchainType: BlockchainType,
        tokenType: TokenType,
        coin: String,
    ): BitcoinDeviceSigner {
        val previousTransactions = KitBtcPreviousTransactionProvider()
        val signer = TrezorBtcSigner(
            coin = coin,
            derivationPath = hardwarePublicKeyStorage.exactKey(accountId, blockchainType, tokenType).derivationPath,
            trezorClient = trezorClient
        )
        signer.setPreviousTransactionProvider(previousTransactions)
        return HardwareDeviceBtcSigner(signer, signer, previousTransactions)
    }

    override fun trezorAccount(publicKey: PublicKey, hardwarePublicKey: HardwarePublicKey): Account =
        TrezorSolanaSigner(
            publicKey = publicKey,
            derivationPath = hardwarePublicKey.derivationPath,
            trezorClient = trezorClient
        )

    override fun trezorSigner(expectedAddressBase58: String, derivationPath: String): TronSigner =
        TrezorTronSigner(
            expectedAddressBase58 = expectedAddressBase58,
            derivationPath = derivationPath,
            trezorClient = trezorClient
        )

    override fun trezorSigner(publicKey: ByteArray, derivationPath: String, networkPassphrase: String): StellarSigner =
        TrezorStellarSigner(
            publicKey = publicKey,
            derivationPath = derivationPath,
            networkPassphrase = networkPassphrase,
            trezorClient = trezorClient
        )

    override fun trezorSigner(wallet: Wallet, device: AccountType.TrezorDevice): ZcashTransactionSigner {
        val hardwareKey = wallet.hardwarePublicKey
            ?: throw UnsupportedException("Trezor does not have a key for Zcash")
        return TrezorZcashSigner(
            accountId = wallet.account.id,
            deviceId = device.deviceId,
            derivationPath = hardwareKey.derivationPath,
            trezorClient = trezorClient,
            identityValidator = identityValidator,
            firmwareVersionRecorder = firmwareVersionRecorder,
        )
    }

    override fun cardSigner(publicKey: HardwarePublicKey, key: AddressBytesWithPublicKey, chain: Chain): Signer =
        throw UnsupportedAccountException()

    override fun cardEcdsaSigner(
        accountId: String,
        blockchainType: BlockchainType,
        tokenType: TokenType,
    ): IInputSigner = throw UnsupportedAccountException()

    override fun cardSchnorrSigner(
        accountId: String,
        blockchainType: BlockchainType,
        tokenType: TokenType,
    ): ISchnorrInputSigner = throw UnsupportedAccountException()

    override fun cardAccount(publicKey: PublicKey, hardwarePublicKey: HardwarePublicKey): Account =
        throw UnsupportedAccountException()

    override fun cardSigner(hardwarePublicKey: HardwarePublicKey, expectedPublicKeyBytes: ByteArray): TronSigner =
        throw UnsupportedAccountException()

    override fun cardSigner(hardwarePublicKey: HardwarePublicKey): StellarSigner =
        throw UnsupportedAccountException()
}

// By token type: a hardware account may hold several Bitcoin derivations at once.
internal fun IHardwarePublicKeyStorage.exactKey(
    accountId: String,
    blockchainType: BlockchainType,
    tokenType: TokenType,
): HardwarePublicKey = runBlocking { requireNotNull(getKey(accountId, blockchainType, tokenType)) }
