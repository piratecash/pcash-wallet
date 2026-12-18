package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.mockk
import kotlinx.coroutines.CoroutineDispatcher
import kotlin.coroutines.CoroutineContext

internal fun testToken(
    blockchainType: BlockchainType,
    type: TokenType = TokenType.Native,
    code: String = blockchainType.uid,
    decimals: Int = 8,
) = Token(
    coin = Coin(uid = code, name = code, code = code),
    blockchain = Blockchain(blockchainType, blockchainType.uid, null),
    type = type,
    decimals = decimals,
)

/** A fresh random phrase: tests never touch a publicly known one. */
internal fun testAccount(id: String, level: Int = 0) = Account(
    id = id,
    name = id,
    type = AccountType.Mnemonic(Mnemonic().generate(Mnemonic.EntropyStrength.VeryHigh), "", MnemonicScheme.Standard),
    origin = AccountOrigin.Created,
    level = level,
)

internal fun testWallet(token: Token, account: Account): Wallet =
    requireNotNull(WalletFactory(mockk(relaxed = true)).create(token, account, null))

/** Runs on [delegate]; [isCurrent] is true only inside a block it dispatched, so a test sees where a call ran. */
internal class MarkingDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
    private val running = ThreadLocal.withInitial { false }
    val isCurrent: Boolean get() = running.get()

    override fun isDispatchNeeded(context: CoroutineContext) = true

    override fun dispatch(context: CoroutineContext, block: Runnable) = delegate.dispatch(context) {
        running.set(true)
        try {
            block.run()
        } finally {
            running.set(false)
        }
    }
}
