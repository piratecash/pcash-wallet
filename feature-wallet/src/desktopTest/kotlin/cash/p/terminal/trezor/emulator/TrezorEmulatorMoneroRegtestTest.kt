package cash.p.terminal.trezor.emulator

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.MoneroKitWrapper
import cash.p.terminal.core.managers.MoneroTrezorOperationGateway
import cash.p.terminal.core.managers.MoneroTrezorReadiness
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.trezor.domain.TrezorAccountIdentityValidator
import cash.p.terminal.wallet.AdapterState
import com.m2049r.xmrwallet.model.CoinsInfo
import com.m2049r.xmrwallet.model.TransactionInfo
import com.m2049r.xmrwallet.model.WalletManager
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.math.BigDecimal
import kotlin.time.Duration.Companion.minutes

/** Every test restores its wallet from the current chain tip, so the wallets of one phrase never see each other's coins. */
class TrezorEmulatorMoneroRegtestTest {
    private class Spending(val balance: Long, val coins: Set<CoinsInfo>)
    private class Payment(val txId: String, val amount: Long)

    @get:Rule
    val folder = TemporaryFolder()

    private val account = TrezorEmulator.account("trezor-regtest", Mnemonic().toSeed(phrase))
    private val gateway = MoneroTrezorOperationGateway(
        TrezorEmulator.coordinator(phrase.joinToString(" ")),
        MoneroTrezorReadiness(TrezorAccountIdentityValidator(mockk(relaxed = true))),
        TestDispatcherProvider(Dispatchers.IO, CoroutineScope(Dispatchers.IO)),
        mockk(relaxed = true),
    )

    // After the first mockk(): its agent cannot attach to a JVM that has libmonerujo loaded.
    private val restoreHeight = MoneroRegtest.height
    private val app by lazy { MoneroAppStack(folder.root, gateway) }

    @After
    fun closeApp() = app.close()

    @Test
    fun sync_minedOutputs_showsRewardsAndUnlocksOldOnes() = runBlocking {
        val wallet = openTrezorWallet()
        val unlocked = MoneroRegtest.mine(2, wallet.getAddress())
        MoneroRegtest.mine(COINBASE_LOCK)
        val locked = MoneroRegtest.mine(1, wallet.getAddress())

        wallet.sync()

        val balances = requireNotNull(wallet.getBalances())
        assertEquals(unlocked + locked, balances.total)
        assertEquals(unlocked, balances.unlocked)
    }

    @Test
    fun sync_stoppedAtBatchBoundary_resumesToSameHeightAndBalance() = runBlocking {
        val wallet = openTrezorWallet()
        val address = wallet.getAddress()
        val firstBatch = MoneroRegtest.mine(3, address)
        // One answer carries up to BLOCK_BATCH blocks, so only a later one can bring the last rewards.
        MoneroRegtest.mine(BLOCK_BATCH)
        val lastBatch = MoneroRegtest.mine(3, address)
        app.background.leaves = { wallet.syncState.value is AdapterState.Syncing }

        TrezorEmulator.confirming { wallet.refreshHardwareKeyImages() }

        assertTrue(wallet.syncState.value.toString(), wallet.syncState.value is AdapterState.Syncing)
        wallet.stop()
        app.background.leaves = { false }
        val (stoppedAt, balance) = storedHeightAndBalance()
        assertTrue("the stop was ignored", stoppedAt < MoneroRegtest.height)
        assertEquals(firstBatch, balance)

        val resumed = startTrezorWallet()

        assertEquals(firstBatch + lastBatch, resumed.getBalance())
    }

    @Test
    fun send_everyDestination_confirmsAndMarksInputsSpent() = runBlocking {
        val payee = RegtestPayee(folder.root)
        val wallet = openTrezorWallet()
        val own = wallet.getAddress()
        val reward = MoneroRegtest.mine(1, own)
        val rewards = reward + MoneroRegtest.mine(MORE_OUTPUTS, own)
        MoneroRegtest.mine(COINBASE_LOCK - 1 - MORE_OUTPUTS)
        wallet.sync()
        assertEquals("only the first output is unlocked", reward, wallet.getBalances()?.unlocked)

        val toAddress = wallet.pay(payee.address, XMR)
        val firstBlock = MoneroRegtest.height
        MoneroRegtest.mine(OUTPUT_LOCK)
        wallet.sync()
        val toSubaddress = wallet.pay(payee.subaddress, reward * 5 / 2)
        val toIntegrated = wallet.pay(payee.integratedAddress, XMR)
        val toSelf = wallet.pay(own, XMR)
        val secondBlock = MoneroRegtest.height
        MoneroRegtest.mine(1)
        wallet.sync()

        assertEquals("inputs", 1, assertConfirmed(wallet, toAddress, firstBlock).inputs)
        assertEquals("inputs", 3, assertConfirmed(wallet, toSubaddress, secondBlock).inputs)
        assertConfirmed(wallet, toIntegrated, secondBlock)
        assertConfirmed(wallet, toSelf, secondBlock)
        assertSpending(wallet, rewards, paid = listOf(toAddress, toSubaddress, toIntegrated), toSelf = listOf(toSelf))

        wallet.stop()
        val received = payee.received()
        assertEquals(
            listOf(toAddress, toSubaddress, toIntegrated).associate { it.txId to it.amount },
            received.mapValues { it.value.amount },
        )
        assertEquals(payee.paymentId, received.getValue(toIntegrated.txId).paymentId)
    }

    @Test
    fun rescan_afterSending_restoresSameSpentAccounting() = runBlocking {
        val payee = RegtestPayee(folder.root)
        val wallet = openTrezorWallet()
        val rewards = MoneroRegtest.mine(3, wallet.getAddress())
        MoneroRegtest.mine(COINBASE_LOCK)
        wallet.sync()
        val payment = wallet.pay(payee.address, XMR)
        MoneroRegtest.mine(1)
        wallet.sync()
        val before = assertSpending(wallet, rewards, paid = listOf(payment))

        TrezorEmulator.confirming { wallet.rescan(MoneroRegtest.height) }
        assertEquals("nothing is above the tip", 0L, wallet.getBalance())
        TrezorEmulator.confirming { wallet.rescan(restoreHeight) }

        val after = assertSpending(wallet, rewards, paid = listOf(payment))
        assertEquals(before.coins, after.coins)
        assertEquals(before.balance, after.balance)
    }

    @Test
    fun getTransactions_firstPaymentWhileHistoryIsRead_keepsProcessAndNotes() = runBlocking {
        val payee = RegtestPayee(folder.root)
        val software = app.createSoftwareAccount("software", restoreHeight)
        val wallet = app.wrapper(software)
        wallet.start()
        wallet.awaitTip()
        val address = wallet.getAddress()

        val firstPayments = async(Dispatchers.IO) { wallet.readHistoryUntil { it.isNotEmpty() } }
        MoneroRegtest.mine(FIRST_PAYMENTS, address)
        firstPayments.await()
        MoneroRegtest.mine(COINBASE_LOCK)
        wallet.readHistoryUntil { it.size == FIRST_PAYMENTS }
        wallet.awaitTip()

        val txId = wallet.send(XMR.toXmr(), payee.address, NOTE)
        MoneroRegtest.mine(1)
        wallet.awaitTip()
        assertEquals(NOTE, wallet.noteOf(txId))

        wallet.stop()
        val reopened = app.wrapper(software)
        reopened.start()
        reopened.awaitTip()
        assertEquals(NOTE, reopened.noteOf(txId))
        assertEquals(FIRST_PAYMENTS + 1, reopened.getTransactions().size)
    }

    @Test
    fun sync_nodeGoesSilent_failsAndNextPassSucceeds() = runBlocking {
        assumeLongRun()
        SilentRelay().use { relay ->
            app.node = relay.address
            val wallet = openTrezorWallet()
            val rewards = MoneroRegtest.mine(3, wallet.getAddress())
            // One answer carries up to BLOCK_BATCH blocks, so the pass needs a second one.
            MoneroRegtest.mine(BLOCK_BATCH)
            relay.goSilentOn("/getblocks.bin", passFirst = 1)

            val error = runCatching {
                TrezorEmulator.confirming { wallet.refreshHardwareKeyImages() }
            }.exceptionOrNull()

            val code = (error as? HardwareWalletOperationException)?.error
            println("Silent node: $code, $error")
            assertTrue("the node never went silent", relay.isSilent)
            assertTrue(wallet.syncState.value.toString(), wallet.syncState.value is AdapterState.NotSynced)

            relay.restore()
            wallet.sync()
            assertEquals(rewards, wallet.getBalance())
            assertEquals(HardwareWalletErrorCode.Network, code)
        }
    }

    private suspend fun openTrezorWallet(): MoneroKitWrapper {
        TrezorEmulator.confirming { app.provision(account, restoreHeight) }
        return startTrezorWallet()
    }

    private suspend fun startTrezorWallet() = app.wrapper(account).also {
        // The first unattended open after a pairing asks for a confirmed session, which sync() gives.
        tryOrNull { it.start() }
        it.sync()
    }

    private suspend fun MoneroKitWrapper.sync() {
        TrezorEmulator.confirming { refreshHardwareKeyImages() }
        assertEquals(AdapterState.Synced, syncState.value)
        assertEquals(MoneroRegtest.height, app.service.wallet?.blockChainHeight)
    }

    private suspend fun MoneroKitWrapper.pay(address: String, amount: Long) =
        Payment(TrezorEmulator.confirming { send(amount.toXmr(), address, memo = null) }, amount)

    private fun assertConfirmed(wallet: MoneroKitWrapper, payment: Payment, block: Long): MoneroRegtest.Transaction {
        val onChain = MoneroRegtest.transaction(payment.txId)
        val inHistory = wallet.getTransactions().single {
            it.hash == payment.txId && it.direction == TransactionInfo.Direction.Direction_Out
        }
        assertEquals(block, onChain.blockHeight)
        assertEquals(block, inHistory.blockheight)
        assertEquals(onChain.fee, inHistory.fee)
        return onChain
    }

    /** The node knows the fees and the inputs of [paid] and [toSelf]; the wallet must have counted exactly those. */
    private fun assertSpending(
        wallet: MoneroKitWrapper,
        rewards: Long,
        paid: List<Payment>,
        toSelf: List<Payment> = emptyList(),
    ): Spending {
        val onChain = (paid + toSelf).map { MoneroRegtest.transaction(it.txId) }
        val coins = requireNotNull(app.service.wallet).getCoinsInfos(false).toSet()
        val balance = requireNotNull(wallet.getBalance())
        assertEquals(rewards - paid.sumOf { it.amount } - onChain.sumOf { it.fee }, balance)
        assertEquals(balance, coins.filterNot { it.isSpent }.sumOf { it.amount })
        assertEquals(onChain.sumOf { it.inputs }, coins.count { it.isSpent })
        return Spending(balance, coins)
    }

    private suspend fun storedHeightAndBalance(): Pair<Long, Long> = TrezorEmulator.confirming {
        gateway.execute(account) {
            val file = File(folder.root, account.id)
            val wallet = WalletManager.getInstance().openWallet(file.path, MoneroAppStack.PASSWORD)
            try {
                wallet.blockChainHeight to wallet.balance
            } finally {
                wallet.close(false)
            }
        }
    }

    /** Asks for a refresh and re-reads the history without a pause, as a screen redrawn on every event would. */
    private suspend fun MoneroKitWrapper.readHistoryUntil(complete: (List<TransactionInfo>) -> Boolean) =
        withTimeout(WAIT) {
            val refreshing = launch(Dispatchers.IO) { while (isActive) refresh() }
            while (!complete(getTransactions())) {
                ensureActive()
                app.service.wallet?.refreshHistory()
            }
            refreshing.cancel()
        }

    private suspend fun MoneroKitWrapper.awaitTip() = withTimeout(WAIT) {
        val tip = MoneroRegtest.height
        refresh()
        lastBlockInfoFlow.first { it?.height?.toLong() == tip }
        syncState.first { it is AdapterState.Synced }
    }

    private fun MoneroKitWrapper.noteOf(txId: String) = getTransactions().single { it.hash == txId }.notes

    /** The core gives a silent node minutes, so these run only on request and never on CI. */
    private fun assumeLongRun() =
        assumeTrue("MONERO_REGTEST_LONG is not set", System.getenv("MONERO_REGTEST_LONG") != null)

    private fun Long.toXmr() = BigDecimal.valueOf(this, XMR_DECIMALS)

    private companion object {
        val phrase = Mnemonic().generate()
        const val XMR_DECIMALS = 12
        const val XMR = 1_000_000_000_000L
        const val COINBASE_LOCK = 60
        const val OUTPUT_LOCK = 10
        const val MORE_OUTPUTS = 7
        const val BLOCK_BATCH = 1000
        const val FIRST_PAYMENTS = 20
        const val NOTE = "rent, December"
        val WAIT = 2.minutes
    }
}
