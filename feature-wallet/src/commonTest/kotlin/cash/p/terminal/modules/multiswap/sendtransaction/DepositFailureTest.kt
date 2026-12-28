package cash.p.terminal.modules.multiswap.sendtransaction

import cash.p.terminal.core.EvmError
import cash.p.terminal.core.HardwareWalletSupport
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.ledger.domain.LedgerNotFoundException
import cash.p.terminal.ledger.domain.LedgerUsbPermissionDeniedException
import cash.p.terminal.ledgerkit.apdu.LedgerException
import cash.p.terminal.modules.offline.OfflineOperationBlockedException
import cash.p.terminal.wallet.hardware.HardwareSigningException
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.bitcoincore.managers.SendValueErrors
import io.horizontalsystems.core.Translator
import io.horizontalsystems.ethereumkit.api.core.RpcResponse
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class DepositFailureTest {

    private val cardError = IllegalStateException("card is lost")

    @Before
    fun setUp() {
        mockkObject(Translator, HardwareWalletSupport)
        every { Translator.getString(any(), *anyVararg()) } returns "text"
        every { HardwareWalletSupport.isReportedBySdk(cardError) } returns true
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun isBeforeBroadcast_failureRaisedBeforeTheBroadcast_isTrue() {
        val failures = listOf(
            HardwareWalletOperationException(HardwareWalletErrorCode.Cancelled, "cancelled"),
            HardwareSigningException("signing failed"),
            LedgerNotFoundException(),
            LedgerUsbPermissionDeniedException(),
            OfflineOperationBlockedException("Bitcoin"),
            EvmError.InsufficientBalanceWithFee,
            SendValueErrors.InsufficientUnspentOutputs,
            IllegalStateException(SendValueErrors.InsufficientUnspentOutputs),
            cardError,
        )

        assertEquals(emptyList<Throwable>(), failures.filterNot { it.isBeforeBroadcast() })
    }

    @Test
    fun isBeforeBroadcast_failureThatMayFollowTheBroadcast_isFalse() {
        val failures = listOf(
            IOException("timeout"),
            // Another endpoint may have accepted the transaction before this one refused it.
            rpcError("insufficient funds for gas * price + value: balance 1, tx cost 2"),
            LedgerException.TransportClosed(),
            HardwareWalletOperationException(HardwareWalletErrorCode.Network, "network"),
            TransactionMaybeSentException("hash", nodeAnswer = null, cause = null),
        )

        assertEquals(emptyList<Throwable>(), failures.filter { it.isBeforeBroadcast() })
    }

    private fun rpcError(message: String) =
        JsonRpc.ResponseError.RpcError(RpcResponse.Error(-32000, message))
}
