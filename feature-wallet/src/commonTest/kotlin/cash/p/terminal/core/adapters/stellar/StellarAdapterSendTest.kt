package cash.p.terminal.core.adapters.stellar

import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.managers.StellarKitWrapper
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.stellarkit.SyncState
import io.horizontalsystems.stellarkit.TransactionError
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.stellar.sdk.exception.BadRequestException
import java.io.IOException
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class StellarAdapterSendTest {

    private val stellarKit = mockk<StellarKit>(relaxed = true) {
        every { syncStateFlow } returns MutableStateFlow(SyncState.Synced)
    }
    private val native = StellarAdapter(StellarKitWrapper(stellarKit))
    private val asset = StellarAssetAdapter(StellarKitWrapper(stellarKit), "USDC", ISSUER)
    private val unconfirmed = TransactionError.BroadcastUnconfirmed(HASH, IOException("https://horizon.example/?key=1"))

    @Test
    fun send_nativeUnconfirmed_throwsMaybeSentWithHashAndCause() = runTest {
        coEvery { stellarKit.sendNative(any(), any(), any()) } throws unconfirmed

        assertMaybeSent { native.send(BigDecimal.ONE, RECIPIENT, null) }
    }

    @Test
    fun send_assetUnconfirmed_throwsMaybeSentWithHashAndCause() = runTest {
        coEvery { stellarKit.sendAsset(any(), any(), any(), any()) } throws unconfirmed

        assertMaybeSent { asset.send(BigDecimal.ONE, RECIPIENT, null) }
    }

    @Test
    fun activate_unconfirmed_throwsMaybeSentWithHashAndCause() = runTest {
        coEvery { stellarKit.enableAsset(any(), any()) } throws unconfirmed

        assertMaybeSent { asset.activate() }
    }

    @Test
    fun send_refused_keepsTheKitError() = runTest {
        val refusal = mockk<BadRequestException>(relaxed = true)
        coEvery { stellarKit.sendNative(any(), any(), any()) } throws refusal

        assertSame(refusal, assertFailsWith<BadRequestException> { native.send(BigDecimal.ONE, RECIPIENT, null) })
    }

    private suspend fun assertMaybeSent(send: suspend () -> Unit) {
        val error = assertFailsWith<TransactionMaybeSentException> { send() }

        assertEquals(HASH, error.transactionHash)
        assertSame(unconfirmed, error.cause)
        assertNull(error.nodeAnswer)
    }

    private companion object {
        const val HASH = "stellar-hash"
        const val ISSUER = "GA5ZSEJYB37JRC5AVCIA5MOP4RHTM335X2KGX3IHOJAPP5RE34K4KZVN"
        const val RECIPIENT = "GBRPYHIL2CI3FNQ4BXLFMNDLFJUNPU2HY3ZMFSHONUCEOASW7QC7OX2H"
    }
}
