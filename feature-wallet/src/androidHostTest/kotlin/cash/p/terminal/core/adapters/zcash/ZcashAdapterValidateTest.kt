package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.zcash.AddressReceivers
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import cash.p.zcash.addressReceivers
import cash.p.zcash.orchardOnlyAddress
import cash.p.zcash.transparentAddressOfTex
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith

/**
 * `validate` gates what a Zcash wallet may send to. A Trezor account can only sign a
 * transparent bundle, so on top of the ordinary address-kind check it refuses shielded/TEX
 * addresses outright and refuses a unified address unless it both carries a transparent
 * receiver and the account's stored firmware is known to support one. A non-Trezor account is
 * unrestricted, and that must not regress.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ZcashAdapterValidateTest : ZcashAdapterTestFixture() {

    @Before
    fun stubAddressParsing() {
        mockkStatic("cash.p.zcash.ZcashSdkKt")
    }

    // region Non-Trezor account is unrestricted (regression)

    @Test
    fun validate_nonTrezorAccount_transparentAddress_returnsTransparent() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(TRANSPARENT_ADDRESS, any()) } returns ZcashAddressKind.TRANSPARENT
        adapter = createAdapter()

        assertEquals(ZcashAdapter.ZCashAddressType.Transparent, adapter.validate(TRANSPARENT_ADDRESS))
    }

    @Test
    fun validate_nonTrezorAccount_saplingAddress_returnsShielded() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(SAPLING_ADDRESS, any()) } returns ZcashAddressKind.SAPLING
        adapter = createAdapter()

        assertEquals(ZcashAdapter.ZCashAddressType.Shielded, adapter.validate(SAPLING_ADDRESS))
    }

    @Test
    fun validate_nonTrezorAccount_unifiedAddressWithoutTransparentReceiver_returnsUnified() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        adapter = createAdapter()

        assertEquals(ZcashAdapter.ZCashAddressType.Unified, adapter.validate(UNIFIED_ADDRESS))
    }

    // endregion

    // region Trezor account: transparent-only bundle

    @Test
    fun validate_trezorAccount_transparentAddress_returnsTransparent() = runTest(dispatcher) {
        stubTrezorAccount()
        every { ZcashSdk.addressKind(TRANSPARENT_ADDRESS, any()) } returns ZcashAddressKind.TRANSPARENT
        adapter = createAdapter()

        assertEquals(ZcashAdapter.ZCashAddressType.Transparent, adapter.validate(TRANSPARENT_ADDRESS))
    }

    @Test
    fun validate_trezorAccount_saplingAddress_throwsTrezorTransparentOnly() = runTest(dispatcher) {
        stubTrezorAccount()
        every { ZcashSdk.addressKind(SAPLING_ADDRESS, any()) } returns ZcashAddressKind.SAPLING
        adapter = createAdapter()

        assertFailsWith<ZcashAdapter.ZcashError.TrezorTransparentOnly> {
            adapter.validate(SAPLING_ADDRESS)
        }
    }

    @Test
    fun validate_trezorAccount_texAddress_throwsTrezorTransparentOnly() = runTest(dispatcher) {
        stubTrezorAccount()
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter()

        assertFailsWith<ZcashAdapter.ZcashError.TrezorTransparentOnly> {
            adapter.validate(TEX_ADDRESS)
        }
    }

    // endregion

    // region Ledger account: no Sapling

    @Test
    fun validate_ledgerAccount_saplingAddress_throwsLedgerSaplingRecipient() = runTest(dispatcher) {
        stubLedgerAccount()
        every { ZcashSdk.addressKind(SAPLING_ADDRESS, any()) } returns ZcashAddressKind.SAPLING
        adapter = createAdapter()

        assertFailsWith<ZcashAdapter.ZcashError.LedgerSaplingRecipient> {
            adapter.validate(SAPLING_ADDRESS)
        }
    }

    @Test
    fun validate_ledgerAccount_unifiedAddress_returnsUnified() = runTest(dispatcher) {
        stubLedgerAccount()
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.orchardOnlyAddress(UNIFIED_ADDRESS, any()) } returns ORCHARD_ONLY_ADDRESS
        adapter = createAdapter()

        assertEquals(ZcashAdapter.ZCashAddressType.Unified, adapter.validate(UNIFIED_ADDRESS))
    }

    @Test
    fun validate_ledgerAccount_unifiedAddressWithoutOrchard_throwsLedgerSaplingRecipient() = runTest(dispatcher) {
        stubLedgerAccount()
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.orchardOnlyAddress(UNIFIED_ADDRESS, any()) } returns null
        adapter = createAdapter()

        assertFailsWith<ZcashAdapter.ZcashError.LedgerSaplingRecipient> {
            adapter.validate(UNIFIED_ADDRESS)
        }
    }

    @Test
    fun validate_mnemonicAccount_unifiedAddressWithoutOrchard_returnsUnified() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.orchardOnlyAddress(UNIFIED_ADDRESS, any()) } returns null
        adapter = createAdapter()

        assertEquals(ZcashAdapter.ZCashAddressType.Unified, adapter.validate(UNIFIED_ADDRESS))
    }

    @Test
    fun addressShownOnDevice_ledgerAccount_unifiedAddressAsItsOrchardReceiver() = runTest(dispatcher) {
        stubLedgerAccount()
        every { ZcashSdk.orchardOnlyAddress(UNIFIED_ADDRESS, any()) } returns ORCHARD_ONLY_ADDRESS
        every { ZcashSdk.orchardOnlyAddress(TRANSPARENT_ADDRESS, any()) } returns null
        every { ZcashSdk.transparentAddressOfTex(TRANSPARENT_ADDRESS, any()) } returns null
        adapter = createAdapter()

        assertEquals(ORCHARD_ONLY_ADDRESS, adapter.addressShownOnDevice(UNIFIED_ADDRESS))
        assertEquals(TRANSPARENT_ADDRESS, adapter.addressShownOnDevice(TRANSPARENT_ADDRESS))
    }

    @Test
    fun addressShownOnDevice_ledgerAccount_texAddressAsItsTransparentAddress() = runTest(dispatcher) {
        stubLedgerAccount()
        every { ZcashSdk.orchardOnlyAddress(ZIP320_TEX_ADDRESS, any()) } returns null
        every { ZcashSdk.transparentAddressOfTex(ZIP320_TEX_ADDRESS, any()) } returns ZIP320_TRANSPARENT_ADDRESS
        adapter = createAdapter()

        assertEquals(ZIP320_TRANSPARENT_ADDRESS, adapter.addressShownOnDevice(ZIP320_TEX_ADDRESS))
    }

    @Test
    fun addressShownOnDevice_mnemonicAccount_texAddressUnchanged() = runTest(dispatcher) {
        every { ZcashSdk.transparentAddressOfTex(ZIP320_TEX_ADDRESS, any()) } returns ZIP320_TRANSPARENT_ADDRESS
        adapter = createAdapter()

        assertEquals(ZIP320_TEX_ADDRESS, adapter.addressShownOnDevice(ZIP320_TEX_ADDRESS))
    }

    @Test
    fun addressShownOnDevice_mnemonicAndTrezorAccounts_unifiedAddressUnchanged() = runTest(dispatcher) {
        every { ZcashSdk.orchardOnlyAddress(UNIFIED_ADDRESS, any()) } returns ORCHARD_ONLY_ADDRESS
        assertEquals(UNIFIED_ADDRESS, createAdapter().addressShownOnDevice(UNIFIED_ADDRESS))

        stubTrezorAccount()
        assertEquals(UNIFIED_ADDRESS, createAdapter().addressShownOnDevice(UNIFIED_ADDRESS))
    }

    // endregion

    // region Trezor account: unified address needs a transparent receiver

    @Test
    fun validate_trezorAccount_unifiedAddressWithoutTransparentReceiver_throwsNoTransparentReceiver() =
        runTest(dispatcher) {
            stubTrezorAccount()
            every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
            every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, any()) } returns
                AddressReceivers(hasTransparent = false)
            adapter = createAdapter()

            assertFailsWith<ZcashAdapter.ZcashError.TrezorUnifiedAddressNoTransparentReceiver> {
                adapter.validate(UNIFIED_ADDRESS)
            }
        }

    // endregion

    // region Trezor account: unified address also needs firmware that can route it

    @Test
    fun validate_trezorAccount_unifiedAddressOnSupportedFirmware_returnsUnified() = runTest(dispatcher) {
        stubTrezorAccount(storedModel = "T2B1", storedFirmwareVersion = "2.6.0")
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, any()) } returns
            AddressReceivers(hasTransparent = true)
        adapter = createAdapter()

        assertEquals(ZcashAdapter.ZCashAddressType.Unified, adapter.validate(UNIFIED_ADDRESS))
    }

    @Test
    fun validate_trezorAccount_unifiedAddressOnStaleFirmware_throwsFirmwareRequired() = runTest(dispatcher) {
        stubTrezorAccount(storedModel = "T2B1", storedFirmwareVersion = "2.4.0")
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, any()) } returns
            AddressReceivers(hasTransparent = true)
        adapter = createAdapter()

        assertFailsWith<ZcashAdapter.ZcashError.TrezorFirmwareRequired> {
            adapter.validate(UNIFIED_ADDRESS)
        }
    }

    @Test
    fun validate_trezorAccount_unifiedAddressOnTrezorOne_throwsFirmwareRequired() = runTest(dispatcher) {
        // Trezor One never supports unified addresses, regardless of firmware.
        stubTrezorAccount(storedModel = "T1B1", storedFirmwareVersion = "9.9.9")
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, any()) } returns
            AddressReceivers(hasTransparent = true)
        adapter = createAdapter()

        assertFailsWith<ZcashAdapter.ZcashError.TrezorFirmwareRequired> {
            adapter.validate(UNIFIED_ADDRESS)
        }
    }

    @Test
    fun validate_trezorAccount_unifiedAddressWithAbsentAccountMetadata_throwsFirmwareRequired() = runTest(dispatcher) {
        // Legacy/unreadable stored metadata must fail closed, with the same refusal as stale firmware.
        stubTrezorAccount(storedModel = null)
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, any()) } returns
            AddressReceivers(hasTransparent = true)
        adapter = createAdapter()

        assertFailsWith<ZcashAdapter.ZcashError.TrezorFirmwareRequired> {
            adapter.validate(UNIFIED_ADDRESS)
        }
    }

    // endregion

    // region TEX (ZIP 320): paid from transparent inputs only

    @Test
    fun validate_ledgerUnifiedAccount_texAddress_throwsLedgerTexFromShielded() = runTest(dispatcher) {
        stubLedgerAccount()
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter(AddressSpecType.Unified)

        assertFailsWith<ZcashAdapter.ZcashError.LedgerTexFromShielded> {
            adapter.validate(TEX_ADDRESS)
        }
    }

    @Test
    fun validate_ledgerTransparentAccount_texAddress_returnsShielded() = runTest(dispatcher) {
        stubLedgerAccount()
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter(AddressSpecType.Transparent)

        assertEquals(ZcashAdapter.ZCashAddressType.Shielded, adapter.validate(TEX_ADDRESS))
    }

    @Test
    fun validate_saplingKeyAccount_texAddress_throwsTexNotSupported() = runTest(dispatcher) {
        stubSaplingKeyAccount()
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter(AddressSpecType.Shielded)

        assertFailsWith<ZcashAdapter.ZcashError.TexNotSupported> {
            adapter.validate(TEX_ADDRESS)
        }
    }

    @Test
    fun validate_mnemonicUnifiedAccount_texAddress_returnsShielded() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter(AddressSpecType.Unified)

        assertEquals(ZcashAdapter.ZCashAddressType.Shielded, adapter.validate(TEX_ADDRESS))
    }

    /** The duress notification sends without [ZcashAdapter.validate], so the send path refuses too. */
    @Test
    fun send_ledgerUnifiedAccount_texAddress_failsBeforeTheBroadcast() = runTest(dispatcher) {
        stubLedgerAccount()
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter(AddressSpecType.Unified)
        adapter.start()
        advanceUntilIdle()

        val failure = assertFailsWith<NotBroadcastException> {
            adapter.send(BigDecimal("0.001"), TEX_ADDRESS, memo = "")
        }

        assertTrue(failure.cause is ZcashAdapter.ZcashError.LedgerTexFromShielded)
        coVerify(exactly = 0) { zcashWallet.prepare(any(), any(), any()) }
    }

    @Test
    fun paysInTwoSteps_unifiedWalletTexAddress_isTrue() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter(AddressSpecType.Unified)

        assertTrue(adapter.paysInTwoSteps(TEX_ADDRESS))
    }

    @Test
    fun paysInTwoSteps_transparentWalletTexAddress_isFalse() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter(AddressSpecType.Transparent)

        assertFalse(adapter.paysInTwoSteps(TEX_ADDRESS))
    }

    @Test
    fun paysInTwoSteps_unifiedWalletUnifiedAddress_isFalse() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        adapter = createAdapter(AddressSpecType.Unified)

        assertFalse(adapter.paysInTwoSteps(UNIFIED_ADDRESS))
    }

    @Test
    fun isTransparentZcashAddress_texAddress_isTrue() {
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX

        assertTrue(isTransparentZcashAddress(TEX_ADDRESS))
    }

    private fun stubSaplingKeyAccount() {
        val account = mockk<Account>(relaxed = true) {
            every { id } returns ACCOUNT_ID
            every { type } returns AccountType.ZCashSaplingKey(SAPLING_SPENDING_KEY)
        }
        every { wallet.account } returns account
    }

    // endregion

    private companion object {
        const val TRANSPARENT_ADDRESS = "t1RecipientAddress"
        const val SAPLING_ADDRESS = "zs1RecipientAddress"
        const val UNIFIED_ADDRESS = "u1RecipientAddress"
        const val ORCHARD_ONLY_ADDRESS = "u1OrchardOnlyAddress"

        // ZIP-320 test vector.
        const val ZIP320_TEX_ADDRESS = "tex1s2rt77ggv6q989lr49rkgzmh5slsksa9khdgte"
        const val ZIP320_TRANSPARENT_ADDRESS = "t1VmmGiyjVNeCjxDZzg7vZmd99WyzVby9yC"
        const val TEX_ADDRESS = "tex1RecipientAddress"
        const val SAPLING_SPENDING_KEY = "secret-extended-key-main1qsaplingspendingkey"
    }
}
