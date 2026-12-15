package cash.p.terminal.modules.send.zcash

import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendZCashMemoServiceTest {

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun setAddress_unifiedAddress_allowsMemo() {
        val service = SendZCashMemoService(memoSupportedByAccount = true)

        service.setAddress("u1recipient")

        assertTrue(service.stateFlow.value.memoIsAllowed)
    }

    @Test
    fun setAddress_transparentAddress_forbidsMemo() {
        val service = SendZCashMemoService(memoSupportedByAccount = true)

        service.setAddress("t1recipient")

        assertFalse(service.stateFlow.value.memoIsAllowed)
    }

    @Test
    fun setAddress_accountWithoutMemoSupport_forbidsMemoAndClearsIt() {
        val service = SendZCashMemoService(memoSupportedByAccount = false)
        service.setMemo("order-42")

        service.setAddress("u1recipient")

        assertFalse(service.stateFlow.value.memoIsAllowed)
        assertEquals("", service.stateFlow.value.memo)
    }

    @Test
    fun setAddress_accountWithoutMemoSupportOnSaplingAddress_forbidsMemo() {
        val service = SendZCashMemoService(memoSupportedByAccount = false)

        service.setAddress("zs1recipient")

        assertFalse(service.stateFlow.value.memoIsAllowed)
    }

    @Test
    fun setAddress_combinedRevision2Tu1Unified_allowsMemo() {
        mockkStatic("cash.p.zcash.ZcashSdkKt")
        every { ZcashSdk.addressKind("tu1combined", any()) } returns ZcashAddressKind.UNIFIED
        val service = SendZCashMemoService(memoSupportedByAccount = true)

        service.setAddress(" tu1combined\n")

        assertTrue(service.stateFlow.value.memoIsAllowed)
    }

    @Test
    fun setAddress_postQuantumOnlyTu1_forbidsMemo() {
        mockkStatic("cash.p.zcash.ZcashSdkKt")
        every { ZcashSdk.addressKind("tu1pqonly", any()) } returns ZcashAddressKind.POST_QUANTUM
        val service = SendZCashMemoService(memoSupportedByAccount = true)

        service.setAddress("tu1pqonly")

        assertFalse(service.stateFlow.value.memoIsAllowed)
    }

    @Test
    fun setAddress_expiringOrTransparentOnlyTu1_forbidsMemo() {
        mockkStatic("cash.p.zcash.ZcashSdkKt")
        every { ZcashSdk.addressKind("tu1invalid", any()) } returns null
        val service = SendZCashMemoService(memoSupportedByAccount = true)

        service.setAddress("tu1invalid")

        assertFalse(service.stateFlow.value.memoIsAllowed)
    }

    @Test
    fun setAddress_shieldedRevision2Zu1Unified_allowsMemo() {
        mockkStatic("cash.p.zcash.ZcashSdkKt")
        every { ZcashSdk.addressKind("zu1shielded", any()) } returns ZcashAddressKind.UNIFIED
        val service = SendZCashMemoService(memoSupportedByAccount = true)

        service.setAddress(" zu1shielded\n")

        assertTrue(service.stateFlow.value.memoIsAllowed)
    }

    @Test
    fun setAddress_expiringOrInvalidZu1_forbidsMemo() {
        mockkStatic("cash.p.zcash.ZcashSdkKt")
        every { ZcashSdk.addressKind("zu1expiring", any()) } returns null
        val service = SendZCashMemoService(memoSupportedByAccount = true)

        service.setAddress("zu1expiring")

        assertFalse(service.stateFlow.value.memoIsAllowed)
    }
}
