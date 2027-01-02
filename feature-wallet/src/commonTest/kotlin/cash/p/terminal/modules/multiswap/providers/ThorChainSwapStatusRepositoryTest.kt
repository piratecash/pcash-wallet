package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ThorChainSwapStatusRepositoryTest {

    private val destinationAddress = "thor1destination"

    @Test
    fun mapTxStatus_noStages_returnsWaiting() {
        val txStatus = ThornodeAPI.Response.TxStatus(
            stages = null,
            outTxs = null,
            plannedOutTxs = null,
        )

        val result = mapTxStatus(txStatus, destinationAddress)

        assertEquals(TransactionStatusEnum.WAITING, result.status)
        assertNull(result.finishedAt)
    }

    @Test
    fun mapTxStatus_inboundObservedOnly_returnsConfirming() {
        val txStatus = ThornodeAPI.Response.TxStatus(
            stages = ThornodeAPI.Response.TxStatus.Stages(
                inboundObserved = ThornodeAPI.Response.TxStatus.StageObserved(completed = true),
                inboundConfirmationCounted = null,
                inboundFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = false),
                swapStatus = null,
                swapFinalised = null,
                outboundSigned = null,
            ),
            outTxs = null,
            plannedOutTxs = null,
        )

        val result = mapTxStatus(txStatus, destinationAddress)

        assertEquals(TransactionStatusEnum.CONFIRMING, result.status)
        assertNull(result.finishedAt)
    }

    @Test
    fun mapTxStatus_inboundFinalisedSwapPending_returnsExchanging() {
        val txStatus = ThornodeAPI.Response.TxStatus(
            stages = ThornodeAPI.Response.TxStatus.Stages(
                inboundObserved = ThornodeAPI.Response.TxStatus.StageObserved(completed = true),
                inboundConfirmationCounted = null,
                inboundFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
                swapStatus = ThornodeAPI.Response.TxStatus.SwapStatus(pending = true),
                swapFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = false),
                outboundSigned = null,
            ),
            outTxs = null,
            plannedOutTxs = null,
        )

        val result = mapTxStatus(txStatus, destinationAddress)

        assertEquals(TransactionStatusEnum.EXCHANGING, result.status)
        assertNull(result.finishedAt)
    }

    @Test
    fun mapTxStatus_swapFinalisedOutboundNotSigned_returnsSending() {
        val txStatus = ThornodeAPI.Response.TxStatus(
            stages = ThornodeAPI.Response.TxStatus.Stages(
                inboundObserved = ThornodeAPI.Response.TxStatus.StageObserved(completed = true),
                inboundConfirmationCounted = null,
                inboundFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
                swapStatus = ThornodeAPI.Response.TxStatus.SwapStatus(pending = false),
                swapFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
                outboundSigned = ThornodeAPI.Response.TxStatus.StageCompleted(completed = false),
            ),
            outTxs = null,
            plannedOutTxs = null,
        )

        val result = mapTxStatus(txStatus, destinationAddress)

        assertEquals(TransactionStatusEnum.SENDING, result.status)
        assertNull(result.finishedAt)
    }

    @Test
    fun mapTxStatus_outboundSigned_returnsFinishedWithAmountAndFinishedAt() {
        val txStatus = ThornodeAPI.Response.TxStatus(
            stages = ThornodeAPI.Response.TxStatus.Stages(
                inboundObserved = ThornodeAPI.Response.TxStatus.StageObserved(completed = true),
                inboundConfirmationCounted = null,
                inboundFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
                swapStatus = ThornodeAPI.Response.TxStatus.SwapStatus(pending = false),
                swapFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
                outboundSigned = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
            ),
            outTxs = listOf(
                ThornodeAPI.Response.TxStatus.OutTx(
                    chain = "ETH",
                    toAddress = destinationAddress,
                    coins = listOf(
                        ThornodeAPI.Response.TxStatus.Coin(asset = "ETH.ETH", amount = BigDecimal(100_000_000)),
                    ),
                ),
            ),
            plannedOutTxs = null,
        )

        val result = mapTxStatus(txStatus, destinationAddress)

        assertEquals(TransactionStatusEnum.FINISHED, result.status)
        assertEquals(BigDecimal(1).setScale(8), result.amountOutReal?.setScale(8))
        assertNotNull(result.finishedAt)
    }

    @Test
    fun mapTxStatus_refundFlagWithOutboundSigned_returnsRefunded() {
        val txStatus = ThornodeAPI.Response.TxStatus(
            stages = ThornodeAPI.Response.TxStatus.Stages(
                inboundObserved = ThornodeAPI.Response.TxStatus.StageObserved(completed = true),
                inboundConfirmationCounted = null,
                inboundFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
                swapStatus = ThornodeAPI.Response.TxStatus.SwapStatus(pending = false),
                swapFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
                outboundSigned = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
            ),
            outTxs = null,
            plannedOutTxs = listOf(
                ThornodeAPI.Response.TxStatus.PlannedOutTx(
                    refund = true,
                    chain = "ETH",
                    toAddress = "thor1sender",
                    coin = ThornodeAPI.Response.TxStatus.Coin(asset = "ETH.ETH", amount = BigDecimal(50_000_000)),
                ),
            ),
        )

        val result = mapTxStatus(txStatus, destinationAddress)

        assertEquals(TransactionStatusEnum.REFUNDED, result.status)
        assertNotNull(result.finishedAt)
    }

    @Test
    fun mapTxStatus_swapFinalisedNoOutboundStageWithOutTxs_returnsFinished() {
        val result = mapTxStatus(nativeOutputStatus(outTxs = listOf(runeOutTx())), destinationAddress)

        assertEquals(TransactionStatusEnum.FINISHED, result.status)
        assertNotNull(result.finishedAt)
    }

    @Test
    fun mapTxStatus_refundNoOutboundStageWithOutTxs_returnsRefunded() {
        val txStatus = nativeOutputStatus(
            outTxs = listOf(runeOutTx()),
            plannedOutTxs = listOf(
                ThornodeAPI.Response.TxStatus.PlannedOutTx(
                    refund = true,
                    chain = "THOR",
                    toAddress = destinationAddress,
                    coin = ThornodeAPI.Response.TxStatus.Coin(asset = "THOR.RUNE", amount = BigDecimal(50_000_000)),
                ),
            ),
        )

        assertEquals(TransactionStatusEnum.REFUNDED, mapTxStatus(txStatus, destinationAddress).status)
    }

    @Test
    fun mapTxStatus_swapFinalisedNoOutboundStageEmptyOutTxs_returnsSending() {
        val result = mapTxStatus(nativeOutputStatus(outTxs = emptyList()), destinationAddress)

        assertEquals(TransactionStatusEnum.SENDING, result.status)
        assertNull(result.finishedAt)
    }

    @Test
    fun mapTxStatus_cacaoOutTx_scalesAmountByTenDecimals() {
        val cacaoOutTx = ThornodeAPI.Response.TxStatus.OutTx(
            chain = "MAYA",
            toAddress = destinationAddress,
            coins = listOf(
                ThornodeAPI.Response.TxStatus.Coin(asset = "MAYA.CACAO", amount = BigDecimal(15_000_000_000)),
            ),
        )

        val result = mapTxStatus(nativeOutputStatus(outTxs = listOf(cacaoOutTx)), destinationAddress)

        assertEquals(0, BigDecimal("1.5").compareTo(result.amountOutReal))
    }

    @Test
    fun mapTxStatus_fullRefund_hasNoReceivedAmount() {
        val txStatus = nativeOutputStatus(outTxs = listOf(zecRefundOutTx()), plannedOutTxs = listOf(zecRefundPlan()))

        val result = mapTxStatus(txStatus, destinationAddress)

        assertEquals(TransactionStatusEnum.REFUNDED, result.status)
        assertNull(result.amountOutReal)
    }

    @Test
    fun mapTxStatus_partialRefund_keepsThePayoutToTheRecipient() {
        val txStatus = nativeOutputStatus(
            outTxs = listOf(zecRefundOutTx(), runeOutTx()),
            plannedOutTxs = listOf(zecRefundPlan()),
        )

        assertEquals(0, BigDecimal.ONE.compareTo(mapTxStatus(txStatus, destinationAddress).amountOutReal))
    }

    @Test
    fun mapTxStatus_partialRefundWithAChecksummedPayout_matchesTheLowercaseRecipient() {
        val payout = runeOutTx().copy(toAddress = "0x52908400098527886E0F7030069857D2E4169EE7")
        val txStatus = nativeOutputStatus(
            outTxs = listOf(zecRefundOutTx(), payout),
            plannedOutTxs = listOf(zecRefundPlan()),
        )

        val result = mapTxStatus(txStatus, "0x52908400098527886e0f7030069857d2e4169ee7")

        assertEquals(0, BigDecimal.ONE.compareTo(result.amountOutReal))
    }

    @Test
    fun mapTxStatus_finishedWithUnknownRecipient_takesTheFirstPayout() {
        val result = mapTxStatus(nativeOutputStatus(outTxs = listOf(runeOutTx())), "other")

        assertEquals(TransactionStatusEnum.FINISHED, result.status)
        assertEquals(0, BigDecimal.ONE.compareTo(result.amountOutReal))
    }

    @Test
    fun mapTxStatus_onlyTheAffiliateFeeIsPaidOut_hasNoReceivedAmount() {
        val fee = ThornodeAPI.Response.TxStatus.Coin(asset = "MAYA.CACAO", amount = BigDecimal(2_041_413_663))
        val txStatus = nativeOutputStatus(
            outTxs = listOf(ThornodeAPI.Response.TxStatus.OutTx("MAYA", "maya1affiliate", listOf(fee))),
            plannedOutTxs = listOf(
                ThornodeAPI.Response.TxStatus.PlannedOutTx(
                    refund = false,
                    chain = "THOR",
                    toAddress = destinationAddress,
                    coin = ThornodeAPI.Response.TxStatus.Coin(asset = "THOR.RUNE", amount = BigDecimal(823_751_914)),
                ),
                ThornodeAPI.Response.TxStatus.PlannedOutTx(false, "MAYA", "maya1affiliate", fee),
            ),
        )

        assertNull(mapTxStatus(txStatus, destinationAddress).amountOutReal)
    }

    private fun zecRefundOutTx() = ThornodeAPI.Response.TxStatus.OutTx(
        chain = "ZEC",
        toAddress = "t1sender",
        coins = listOf(ThornodeAPI.Response.TxStatus.Coin(asset = "ZEC.ZEC", amount = BigDecimal(4_000_000))),
    )

    private fun zecRefundPlan() = ThornodeAPI.Response.TxStatus.PlannedOutTx(
        refund = true,
        chain = "ZEC",
        toAddress = "t1sender",
        coin = ThornodeAPI.Response.TxStatus.Coin(asset = "ZEC.ZEC", amount = BigDecimal(4_000_000)),
    )

    private fun runeOutTx() = ThornodeAPI.Response.TxStatus.OutTx(
        chain = "THOR",
        toAddress = destinationAddress,
        coins = listOf(ThornodeAPI.Response.TxStatus.Coin(asset = "THOR.RUNE", amount = BigDecimal(100_000_000))),
    )

    // THORNode pays native outputs in-chain, so tx/status has no outbound_signed stage at all.
    private fun nativeOutputStatus(
        outTxs: List<ThornodeAPI.Response.TxStatus.OutTx>,
        plannedOutTxs: List<ThornodeAPI.Response.TxStatus.PlannedOutTx>? = null,
    ) = ThornodeAPI.Response.TxStatus(
        stages = ThornodeAPI.Response.TxStatus.Stages(
            inboundObserved = ThornodeAPI.Response.TxStatus.StageObserved(completed = true),
            inboundConfirmationCounted = null,
            inboundFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
            swapStatus = ThornodeAPI.Response.TxStatus.SwapStatus(pending = false),
            swapFinalised = ThornodeAPI.Response.TxStatus.StageCompleted(completed = true),
            outboundSigned = null,
        ),
        outTxs = outTxs,
        plannedOutTxs = plannedOutTxs,
    )
}
