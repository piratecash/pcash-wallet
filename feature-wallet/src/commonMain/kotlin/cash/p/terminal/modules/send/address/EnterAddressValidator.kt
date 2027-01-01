package cash.p.terminal.modules.send.address

import cash.p.terminal.core.ISendBitcoinAdapter
import cash.p.terminal.core.ISendMemoAdapter
import cash.p.terminal.core.ISendTronAdapter
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.entities.Address
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Error_SendToSelf
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import com.m2049r.xmrwallet.model.Wallet
import io.horizontalsystems.core.Translator
import io.horizontalsystems.ethereumkit.core.AddressValidator
import io.horizontalsystems.tonkit.FriendlyAddress

interface EnterAddressValidator {
    @Throws
    suspend fun validate(address: Address)
}

class BitcoinAddressValidator(
    private val token: Token,
    private val adapterManager: IAdapterManager
) : EnterAddressValidator {
    private val sendAdapter by lazy { adapterManager.getAdapterForToken<ISendBitcoinAdapter>(token) }

    override suspend fun validate(address: Address) {
        val adapter = sendAdapter ?: throw AddressValidationError.NoAdapter()

        adapter.validate(address.hex, null)
    }
}

class EvmAddressValidator :
    EnterAddressValidator {
    override suspend fun validate(address: Address) {
        AddressValidator.validate(address.hex)
        io.horizontalsystems.ethereumkit.models.Address(address.hex)
    }
}

class SolanaAddressValidator :
    EnterAddressValidator {
    override suspend fun validate(address: Address) {
        io.horizontalsystems.solanakit.models.Address(address.hex)
    }
}

class TonAddressValidator :
    EnterAddressValidator {
    override suspend fun validate(address: Address) {
        FriendlyAddress.parse(address.hex)
    }
}

class MemoAddressValidator(private val token: Token) :
    EnterAddressValidator {
    private val sendAdapter by lazy {
        getKoinInstance<IAdapterManager>().getAdapterForToken<ISendMemoAdapter>(
            token
        )
    }

    override suspend fun validate(address: Address) {
        val adapter = sendAdapter ?: throw AddressValidationError.NoAdapter()
        adapter.validate(address.hex)
    }
}

class MoneroAddressValidator: EnterAddressValidator {
    override suspend fun validate(address: Address) {
        Wallet.isAddressValid(address.hex)
    }
}

class TronAddressValidator(
    private val token: Token,
    private val adapterManager: IAdapterManager
) : EnterAddressValidator {
    private val sendAdapter by lazy { adapterManager.getAdapterForToken<ISendTronAdapter>(token) }
    override suspend fun validate(address: Address) {
        val adapter = sendAdapter ?: throw AddressValidationError.NoAdapter()

        val validAddress = io.horizontalsystems.tronkit.models.Address.fromBase58(address.hex)
        if (token.type == TokenType.Native && adapter.isOwnAddress(validAddress)) {
            throw AddressValidationError.SendToSelfForbidden(
                Translator.getString(Res.string.Send_Error_SendToSelf, "TRX")
            )
        }
    }
}

class ZcashAddressValidator(
    private val token: Token,
    private val adapterManager: IAdapterManager,
) : EnterAddressValidator {
    private val sendAdapter by lazy { adapterManager.getAdapterForToken<ISendZcashAdapter>(token) }

    override suspend fun validate(address: Address) {
        val adapter = sendAdapter ?: throw AddressValidationError.NoAdapter()

        try {
            adapter.validate(address.hex, allowPublicOutput = true)
        } catch (e: ZcashAdapter.ZcashError.SendToSelfNotAllowed) {
            throw AddressValidationError.SendToSelfForbidden(
                Translator.getString(Res.string.Send_Error_SendToSelf, "ZEC")
            )
        }
    }
}

sealed class AddressValidationError : Throwable() {
    class NoAdapter : AddressValidationError() {
        override val message = "Send adapter is not found"
    }

    class SendToSelfForbidden(override val message: String) : AddressValidationError()
}
