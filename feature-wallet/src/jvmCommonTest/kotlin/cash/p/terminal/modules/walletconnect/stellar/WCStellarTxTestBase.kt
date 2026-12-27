package cash.p.terminal.modules.walletconnect.stellar

import java.math.BigDecimal
import org.stellar.sdk.Account
import org.stellar.sdk.AssetTypeNative
import org.stellar.sdk.KeyPair
import org.stellar.sdk.Memo
import org.stellar.sdk.Network
import org.stellar.sdk.Transaction
import org.stellar.sdk.TransactionBuilder
import org.stellar.sdk.operations.AccountMergeOperation
import org.stellar.sdk.operations.ExtendFootprintTTLOperation
import org.stellar.sdk.operations.ManageDataOperation
import org.stellar.sdk.operations.Operation
import org.stellar.sdk.operations.PaymentOperation

abstract class WCStellarTxTestBase {

    protected val source = KeyPair.random().accountId
    protected val destination = KeyPair.random().accountId
    protected val issuer = KeyPair.random().accountId

    protected fun transaction(vararg operations: Operation, memo: Memo? = null, sequence: Long = 1L): Transaction {
        val builder = TransactionBuilder(Account(source, sequence), Network.PUBLIC)
            .setBaseFee(100)
            .setTimeout(0)
        operations.forEach { builder.addOperation(it) }
        memo?.let { builder.addMemo(it) }
        return builder.build()
    }

    protected fun extendFootprintTtl() = ExtendFootprintTTLOperation.builder().extendTo(100L).build()

    protected fun nativePayment(amount: BigDecimal = BigDecimal.ONE) =
        PaymentOperation.builder().destination(destination).asset(AssetTypeNative()).amount(amount).build()

    protected fun accountMerge() = AccountMergeOperation.builder().destination(destination).build()

    protected fun manageData() = ManageDataOperation.builder().name("k").value("v".toByteArray()).build()
}
