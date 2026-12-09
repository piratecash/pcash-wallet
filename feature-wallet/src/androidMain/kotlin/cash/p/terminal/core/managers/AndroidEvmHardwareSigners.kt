package cash.p.terminal.core.managers

import cash.p.terminal.tangem.domain.model.AddressBytesWithPublicKey
import cash.p.terminal.tangem.signer.HardwareWalletEvmSigner
import cash.p.terminal.wallet.entities.HardwarePublicKey
import io.horizontalsystems.ethereumkit.core.signer.Signer
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.Chain

class AndroidEvmHardwareSigners(trezor: TrezorHardwareSigners) : EvmHardwareSigners by trezor {

    override fun cardSigner(publicKey: HardwarePublicKey, key: AddressBytesWithPublicKey, chain: Chain): Signer =
        HardwareWalletEvmSigner(
            address = Address(key.addressBytes),
            publicKey = publicKey,
            chain = chain,
            expectedPublicKeyBytes = key.publicKey
        )
}
