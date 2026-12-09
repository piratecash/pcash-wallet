package cash.p.terminal.core

import cash.p.terminal.core.managers.EvmMessageSigning
import cash.p.terminal.trezor.client.TrezorPublicKeySpecs
import cash.p.terminal.trezor.domain.TrezorCancelledException
import cash.p.terminal.trezor.domain.TrezorModelSupport
import cash.p.terminal.trezor.domain.TrezorMoneroAdmissionPolicy
import cash.p.terminal.trezor.domain.TrezorSigningException
import cash.p.terminal.trezor.domain.TrezorZcashAdmissionPolicy
import cash.p.terminal.trezor.domain.model.TrezorModel
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.ExternalEvmMessageSigner
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.signer.Signer

/** The Trezor members of [HardwareWalletSupport], shared by both platforms. */
internal object TrezorWalletSupport {
    fun supports(device: AccountType.TrezorDevice, blockchainType: BlockchainType): Boolean =
        TrezorModelSupport.isSupported(TrezorModel.fromInternalModel(device.model), blockchainType)

    fun supports(device: AccountType.TrezorDevice, blockchainType: BlockchainType, tokenType: TokenType): Boolean =
        TrezorMoneroAdmissionPolicy.supportsStoredToken(device.model, blockchainType, tokenType) ||
            TrezorPublicKeySpecs.supports(TrezorModel.fromInternalModel(device.model), blockchainType, tokenType)

    fun supportsZcashUnifiedAddress(device: AccountType.TrezorDevice): Boolean =
        TrezorZcashAdmissionPolicy.supportsUnifiedAddress(device.model, device.firmwareVersion)

    const val ZCASH_UNIFIED_ADDRESS_FIRMWARE: String = TrezorZcashAdmissionPolicy.MIN_UNIFIED_FIRMWARE_VERSION

    fun trezorDisplayName(model: String?): String? = TrezorModel.fromInternalModel(model)?.displayName

    fun isCancellation(error: Throwable): Boolean = error is TrezorCancelledException

    fun isSigningFailure(error: Throwable): Boolean = error is TrezorSigningException

    fun supportsTypedData(device: AccountType.TrezorDevice): Boolean =
        TrezorModelSupport.supportsTypedData(TrezorModel.fromInternalModel(device.model), device.firmwareVersion)

    suspend fun signTypedDataOnDevice(signer: Signer, rawJson: String, cardPrompt: String?): ByteArray? =
        if (signer is ExternalEvmMessageSigner) {
            EvmMessageSigning.signTypedData(signer, rawJson, cardPrompt)
        } else {
            null
        }
}
