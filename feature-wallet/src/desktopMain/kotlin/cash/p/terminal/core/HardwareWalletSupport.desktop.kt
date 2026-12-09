package cash.p.terminal.core

import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.signer.Signer

internal actual object HardwareWalletSupport {
    actual fun supports(device: AccountType.TrezorDevice, blockchainType: BlockchainType): Boolean =
        TrezorWalletSupport.supports(device, blockchainType)

    actual fun supports(
        device: AccountType.TrezorDevice,
        blockchainType: BlockchainType,
        tokenType: TokenType,
    ): Boolean = TrezorWalletSupport.supports(device, blockchainType, tokenType)

    actual fun supportsZcashUnifiedAddress(device: AccountType.TrezorDevice): Boolean =
        TrezorWalletSupport.supportsZcashUnifiedAddress(device)

    actual val zcashUnifiedAddressFirmware: String = TrezorWalletSupport.ZCASH_UNIFIED_ADDRESS_FIRMWARE

    actual fun trezorDisplayName(model: String?): String? = TrezorWalletSupport.trezorDisplayName(model)

    actual fun isUserCancellation(error: Throwable): Boolean = TrezorWalletSupport.isCancellation(error)

    // No Tangem on desktop: no SDK shows its own error UI.
    actual fun isReportedBySdk(error: Throwable): Boolean = false

    actual fun isTrezorCancellation(error: Throwable): Boolean = TrezorWalletSupport.isCancellation(error)

    actual fun isSigningFailure(error: Throwable): Boolean = TrezorWalletSupport.isSigningFailure(error)

    actual fun supportsTypedData(device: AccountType.TrezorDevice): Boolean =
        TrezorWalletSupport.supportsTypedData(device)

    actual suspend fun signTypedDataOnDevice(signer: Signer, rawJson: String, cardPrompt: String?): ByteArray? =
        TrezorWalletSupport.signTypedDataOnDevice(signer, rawJson, cardPrompt)
}
