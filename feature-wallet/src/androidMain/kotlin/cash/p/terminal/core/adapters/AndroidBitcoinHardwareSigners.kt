package cash.p.terminal.core.adapters

import cash.p.terminal.core.managers.TrezorHardwareSigners
import cash.p.terminal.core.managers.exactKey
import cash.p.terminal.tangem.signer.HardwareWalletEcdaSigner
import cash.p.terminal.tangem.signer.HardwareWalletSchnorrSigner
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType

class AndroidBitcoinHardwareSigners(
    private val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
    trezor: TrezorHardwareSigners,
) : BitcoinHardwareSigners by trezor {

    override fun cardEcdsaSigner(accountId: String, blockchainType: BlockchainType, tokenType: TokenType) =
        HardwareWalletEcdaSigner(hardwarePublicKeyStorage.exactKey(accountId, blockchainType, tokenType))

    override fun cardSchnorrSigner(accountId: String, blockchainType: BlockchainType, tokenType: TokenType) =
        HardwareWalletSchnorrSigner(hardwarePublicKeyStorage.exactKey(accountId, blockchainType, tokenType))
}
