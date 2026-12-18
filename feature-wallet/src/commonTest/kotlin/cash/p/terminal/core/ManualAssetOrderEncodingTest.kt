package cash.p.terminal.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ManualAssetOrderEncodingTest {

    @Test
    fun decodeManualAssetOrder_idsWithSeparatorCharacters_roundTrip() {
        val ids = listOf("ethereum|eip20:0xabc", "custom,id", "line\nbreak", "ton|jetton:EQ:x", "")

        assertEquals(ids, decodeManualAssetOrder(encodeManualAssetOrder(ids)))
    }

    @Test
    fun decodeManualAssetOrder_malformedOrMissing_isEmpty() {
        assertEquals(emptyList(), decodeManualAssetOrder("not json"))
        assertEquals(emptyList(), decodeManualAssetOrder("{\"a\":1}"))
        assertEquals(emptyList(), decodeManualAssetOrder(null))
    }
}
