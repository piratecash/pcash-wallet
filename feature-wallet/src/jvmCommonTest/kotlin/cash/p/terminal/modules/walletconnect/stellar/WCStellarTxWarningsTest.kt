package cash.p.terminal.modules.walletconnect.stellar

import cash.p.terminal.modules.walletconnect.stellar.WCStellarTxSummary.Warning
import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.stellar.sdk.Account
import org.stellar.sdk.KeyPair
import org.stellar.sdk.MuxedAccount
import org.stellar.sdk.Network
import org.stellar.sdk.TransactionBuilder
import org.stellar.sdk.operations.Operation
import org.stellar.sdk.operations.SetOptionsOperation

class WCStellarTxWarningsTest : WCStellarTxTestBase() {

    @Test
    fun warnings_setOptionsAndUnknown_returnsBothInSeverityOrder() {
        val setOptions = SetOptionsOperation.builder().masterKeyWeight(0).build()
        val decoded = WCStellarTxSummary.decode(transaction(manageData(), setOptions))

        assertEquals(
            listOf(Warning.AccountControlChange, Warning.UnreadableOperation(listOf("ManageData"))),
            WCStellarTxSummary.warnings(decoded, source)
        )
    }

    @Test
    fun warnings_accountMerge_returnsAccountMerge() {
        val decoded = WCStellarTxSummary.decode(transaction(accountMerge()))

        assertEquals(listOf(Warning.AccountMerge), WCStellarTxSummary.warnings(decoded, source))
    }

    @Test
    fun warnings_foreignTransactionSource_returnsForeignSource() {
        val decoded = WCStellarTxSummary.decode(transaction(nativePayment()))

        assertEquals(listOf(Warning.ForeignSource), WCStellarTxSummary.warnings(decoded, KeyPair.random().accountId))
    }

    @Test
    fun warnings_muxedSourceOfWallet_skipsForeignSource() {
        val muxed = MuxedAccount(source, BigInteger.valueOf(7)).address
        val tx = TransactionBuilder(Account(muxed, 1L), Network.PUBLIC).setBaseFee(100).setTimeout(0)
            .addOperation(nativePayment()).build()

        assertTrue(WCStellarTxSummary.warnings(WCStellarTxSummary.decode(tx), source).isEmpty())
    }

    @Test
    fun warnings_authChallengeFromForeignSource_returnsEmpty() {
        val decoded = WCStellarTxSummary.decode(authTransaction(manageData(), manageData()))

        assertTrue(WCStellarTxSummary.warnings(decoded, KeyPair.random().accountId).isEmpty())
    }

    @Test
    fun warnings_manageDataWithRealSequence_keepsWarnings() {
        val decoded = WCStellarTxSummary.decode(transaction(manageData(), manageData()))

        assertEquals(
            listOf(Warning.ForeignSource, Warning.UnreadableOperation(listOf("ManageData", "ManageData"))),
            WCStellarTxSummary.warnings(decoded, KeyPair.random().accountId)
        )
    }

    @Test
    fun warnings_zeroSequenceWithPayment_keepsWarnings() {
        val decoded = WCStellarTxSummary.decode(authTransaction(manageData(), nativePayment()))

        assertEquals(
            listOf(Warning.ForeignSource, Warning.UnreadableOperation(listOf("ManageData"))),
            WCStellarTxSummary.warnings(decoded, KeyPair.random().accountId)
        )
    }

    @Test
    fun warnings_contractOperation_returnsEmpty() {
        val decoded = WCStellarTxSummary.decode(transaction(extendFootprintTtl()))

        assertTrue(WCStellarTxSummary.warnings(decoded, source).isEmpty())
    }

    @Test
    fun warnings_plainPaymentFromWallet_returnsEmpty() {
        val decoded = WCStellarTxSummary.decode(transaction(nativePayment()))

        assertTrue(WCStellarTxSummary.warnings(decoded, source).isEmpty())
    }

    @Test
    fun warnings_unknownWalletAddress_skipsForeignSource() {
        val decoded = WCStellarTxSummary.decode(transaction(nativePayment()))

        assertTrue(WCStellarTxSummary.warnings(decoded, null).isEmpty())
    }

    // Sequence -1 makes the built transaction carry sequence 0, as a SEP-10 challenge does.
    private fun authTransaction(vararg operations: Operation) = transaction(*operations, sequence = -1L)
}
