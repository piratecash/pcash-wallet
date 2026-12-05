package cash.p.terminal.core.managers

import cash.p.terminal.tangem.signer.HardwareWalletSolanaAccountSigner
import cash.p.terminal.wallet.entities.HardwarePublicKey
import com.solana.core.Account
import com.solana.core.PublicKey

class AndroidSolanaHardwareSigners(trezor: TrezorHardwareSigners) : SolanaHardwareSigners by trezor {

    override fun cardAccount(publicKey: PublicKey, hardwarePublicKey: HardwarePublicKey): Account =
        HardwareWalletSolanaAccountSigner(publicKey = publicKey, hardwarePublicKey = hardwarePublicKey)
}
