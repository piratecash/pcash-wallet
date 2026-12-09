package cash.p.terminal.core.managers

import cash.p.terminal.tangem.signer.HardwareWalletTronSigner
import cash.p.terminal.wallet.entities.HardwarePublicKey
import io.horizontalsystems.tronkit.transaction.Signer

class AndroidTronHardwareSigners(trezor: TrezorHardwareSigners) : TronHardwareSigners by trezor {

    override fun cardSigner(hardwarePublicKey: HardwarePublicKey, expectedPublicKeyBytes: ByteArray): Signer =
        HardwareWalletTronSigner(
            hardwarePublicKey = hardwarePublicKey,
            expectedPublicKeyBytes = expectedPublicKeyBytes
        )
}
