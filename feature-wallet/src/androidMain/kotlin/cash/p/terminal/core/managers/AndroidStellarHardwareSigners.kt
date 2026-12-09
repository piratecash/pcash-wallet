package cash.p.terminal.core.managers

import cash.p.terminal.tangem.signer.HardwareWalletStellarSigner
import cash.p.terminal.wallet.entities.HardwarePublicKey
import io.horizontalsystems.stellarkit.Signer

class AndroidStellarHardwareSigners(trezor: TrezorHardwareSigners) : StellarHardwareSigners by trezor {

    override fun cardSigner(hardwarePublicKey: HardwarePublicKey): Signer =
        HardwareWalletStellarSigner(hardwarePublicKey = hardwarePublicKey)
}
