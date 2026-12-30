package cash.p.terminal.trezor.emulator

import cash.p.terminal.core.managers.MoneroHardwareGateway
import com.m2049r.xmrwallet.model.TransactionInfo
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A software wallet whose node takes a payment while the answer never comes back. */
class MoneroLostAnswerRegtestTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val gateway = mockk<MoneroHardwareGateway>()

    // After the first mockk(): its agent cannot attach to a JVM that has libmonerujo loaded.
    private val restoreHeight = MoneroRegtest.height
    private val app by lazy { MoneroAppStack(folder.root, gateway) }

    @After
    fun closeApp() = app.close()

    @Test
    fun send_answerLost_isSentAndDeductedOnce() = runBlocking {
        SilentRelay().use { relay ->
            app.node = relay.address
            val payee = RegtestPayee(folder.root)
            val wallet = app.wrapper(app.createSoftwareAccount("software", restoreHeight))
            wallet.start()
            wallet.awaitTip()
            val rewards = MoneroRegtest.mine(3, wallet.getAddress())
            MoneroRegtest.mine(COINBASE_LOCK)
            wallet.awaitTip()
            relay.loseAnswerTo("/sendrawtransaction")

            val txId = wallet.send(XMR.toXmr(), payee.address, memo = null)

            assertTrue("the answer was not lost", relay.isAnswerLost)
            MoneroRegtest.mine(1)
            wallet.awaitTip()
            assertEquals(rewards - XMR - MoneroRegtest.transaction(txId).fee, wallet.getBalance())
            val sent = wallet.getTransactions().single { it.direction == TransactionInfo.Direction.Direction_Out }
            assertEquals(txId to XMR, sent.hash to sent.amount)
        }
    }

    private companion object {
        const val XMR = 1_000_000_000_000L
        const val COINBASE_LOCK = 60
    }
}
