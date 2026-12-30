package cash.p.terminal.core.adapters

import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.managers.TonKitWrapper
import io.horizontalsystems.tonkit.Address
import io.horizontalsystems.tonkit.core.TonKit
import io.horizontalsystems.tonkit.core.TonWallet
import io.horizontalsystems.tonkit.models.Network
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertIs

// Robolectric: the request is built with org.json, which the plain Android stubs do not implement.
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class TonDomainRenewalUnconfirmedTest {

    @Test
    fun renewDomains_secondTransactionUnconfirmed_returnsFirstDomainAndMaybeSent() = runTest {
        val tonKit = mockk<TonKit>(relaxed = true) {
            every { account } returns null
            every { network } returns Network.MainNet
            coEvery { getAccountSeqno() } returnsMany listOf(7, 8)
            coEvery { sign(any(), any(), any()) } returns "boc"
            coEvery { send("boc") } returns Unit andThenThrows
                TonKit.WalletError.BroadcastUnconfirmed("message-hash", IOException("lost"))
        }
        val wrapper = mockk<TonKitWrapper>(relaxed = true) {
            every { this@mockk.tonKit } returns tonKit
            // An external signer takes one message per transaction.
            every { tonWallet } returns mockk<TonWallet.ExternalSigner>()
        }
        val domains = listOf("01", "02").map { Address.parse("0:" + it.repeat(32)).toUserFriendly(true) }

        val result = TonAdapter(wrapper).renewDomains(domains)

        assertEquals(domains.take(1), result.broadcast)
        assertEquals("message-hash", assertIs<TransactionMaybeSentException>(result.error).transactionHash)
    }
}
