package cash.p.terminal.modules.walletconnect.stellar

import cash.p.terminal.modules.walletconnect.stellar.WCStellarTxSummary.AssetInfo
import cash.p.terminal.modules.walletconnect.stellar.WCStellarTxSummary.Op
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.stellar.sdk.Asset
import org.stellar.sdk.AssetTypeNative
import org.stellar.sdk.ChangeTrustAsset
import org.stellar.sdk.KeyPair
import org.stellar.sdk.LiquidityPool
import org.stellar.sdk.Memo
import org.stellar.sdk.Price
import org.stellar.sdk.SignerKey
import org.stellar.sdk.operations.ChangeTrustOperation
import org.stellar.sdk.operations.ManageBuyOfferOperation
import org.stellar.sdk.operations.PaymentOperation
import org.stellar.sdk.operations.SetOptionsOperation

class WCStellarTxSummaryTest : WCStellarTxTestBase() {

    @Test
    fun decode_nativePayment_showsDestinationAmountAndMemo() {
        val tx = transaction(nativePayment(BigDecimal("12.5")), memo = Memo.text("order-42"))

        val decoded = WCStellarTxSummary.decode(tx)

        assertEquals(source, decoded.sourceAccount)
        assertEquals("order-42", decoded.memo)
        assertEquals(
            listOf(Op.Payment(destination, BigDecimal("12.5000000"), AssetInfo("XLM", null), null)),
            decoded.operations
        )
    }

    @Test
    fun decode_creditAssetPayment_carriesIssuer() {
        val tx = transaction(
            PaymentOperation.builder()
                .destination(destination)
                .asset(Asset.createNonNativeAsset("USDC", issuer))
                .amount(BigDecimal("100"))
                .build()
        )

        val op = WCStellarTxSummary.decode(tx).operations.single() as Op.Payment

        assertEquals(AssetInfo("USDC", issuer), op.asset)
    }

    @Test
    fun decode_accountMerge_carriesDestination() {
        val tx = transaction(accountMerge())

        assertEquals(Op.AccountMerge(destination, null), WCStellarTxSummary.decode(tx).operations.single())
    }

    @Test
    fun decode_setOptions_carriesEveryFieldItChanges() {
        val newSigner = KeyPair.random().accountId
        val tx = transaction(
            SetOptionsOperation.builder()
                .signer(SignerKey.fromEd25519PublicKey(newSigner))
                .signerWeight(1)
                .masterKeyWeight(0)
                .lowThreshold(1)
                .mediumThreshold(1)
                .highThreshold(1)
                .homeDomain("example.com")
                .build()
        )

        assertEquals(
            Op.SetOptions(
                signer = newSigner,
                signerWeight = 1,
                masterKeyWeight = 0,
                lowThreshold = 1,
                mediumThreshold = 1,
                highThreshold = 1,
                setFlags = null,
                clearFlags = null,
                homeDomain = "example.com",
                inflationDestination = null,
                sourceAccount = null,
            ),
            WCStellarTxSummary.decode(tx).operations.single()
        )
    }

    @Test
    fun decode_unsupportedOperation_isUnknown() {
        val tx = transaction(manageData())

        assertEquals(Op.Unknown("ManageData", null), WCStellarTxSummary.decode(tx).operations.single())
    }

    @Test
    fun decode_poolShareTrustline_isUnknown() {
        val pool = LiquidityPool(AssetTypeNative(), Asset.createNonNativeAsset("USDC", issuer))
        val tx = transaction(
            ChangeTrustOperation.builder().asset(ChangeTrustAsset(pool)).limit(BigDecimal("1000")).build()
        )

        assertEquals(Op.Unknown("ChangeTrust", null), WCStellarTxSummary.decode(tx).operations.single())
    }

    @Test
    fun decode_tinyOfferPrice_isNotRoundedToZero() {
        val tx = transaction(
            ManageBuyOfferOperation.builder()
                .selling(AssetTypeNative())
                .buying(Asset.createNonNativeAsset("TOKEN", issuer))
                .amount(BigDecimal("1000"))
                .price(Price(1, 25_000_000))
                .build()
        )

        val op = WCStellarTxSummary.decode(tx).operations.single() as Op.ManageOffer

        assertEquals(0, BigDecimal("0.00000004").compareTo(op.price))
    }

    @Test
    fun decode_extendFootprintTtl_isContract() {
        val tx = transaction(extendFootprintTtl())

        assertEquals(Op.Contract("ExtendFootprintTTL", null), WCStellarTxSummary.decode(tx).operations.single())
    }

    @Test
    fun decode_noMemo_memoIsNull() {
        assertNull(WCStellarTxSummary.decode(transaction(nativePayment())).memo)
    }
}
