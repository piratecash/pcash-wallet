package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.zcash.AddressReceivers
import cash.p.zcash.Addresses
import cash.p.zcash.SyncState
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashNetwork
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import cash.p.zcash.addressReceivers
import cash.p.zcash.orchardOnlyAddress
import cash.p.zcash.transparentAddressOfTex
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    // region Self-send, whitespace, PQ, expiring UA, and ZIP 219 Sapling closure

    @Test
    fun validate_whitespacePaddedAddress_trimsBeforeValidating() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        adapter = createAdapter(AddressSpecType.Unified)

        assertEquals(
            ZcashAdapter.ZCashAddressType.Unified,
            adapter.validate("  $UNIFIED_ADDRESS\n"),
        )
    }

    @Test
    fun validate_sameReceiveAddress_throwsSendToSelfNotAllowed() = runTest(dispatcher) {
        every { ZcashSdk.addressKind("u1test", any()) } returns ZcashAddressKind.UNIFIED
        adapter = createAdapter(AddressSpecType.Unified)

        assertFailsWith<ZcashAdapter.ZcashError.SendToSelfNotAllowed> {
            adapter.validate("u1test")
        }
    }

    @Test
    fun validate_uppercaseBech32ReceiveAddress_throwsSendToSelfNotAllowed() = runTest(dispatcher) {
        every { ZcashSdk.addressKind("U1TEST", any()) } returns ZcashAddressKind.UNIFIED
        adapter = createAdapter(AddressSpecType.Unified)

        assertFailsWith<ZcashAdapter.ZcashError.SendToSelfNotAllowed> {
            adapter.validate(" U1TEST\n")
        }
    }

    @Test
    fun validate_transparentReceiveAddressWrongCase_doesNotThrowSelfSend() = runTest(dispatcher) {
        every { ZcashSdk.addressKind("T1TEST", any()) } returns ZcashAddressKind.TRANSPARENT
        adapter = createAdapter(AddressSpecType.Transparent)

        assertEquals(ZcashAdapter.ZCashAddressType.Transparent, adapter.validate("T1TEST"))
    }

    @Test
    fun validate_shieldedWalletSendingToOwnUnifiedAddress_isAllowed() = runTest(dispatcher) {
        every { ZcashSdk.addressKind("u1test", any()) } returns ZcashAddressKind.UNIFIED
        adapter = createAdapter(AddressSpecType.Shielded)

        assertEquals(ZcashAdapter.ZCashAddressType.Unified, adapter.validate("u1test"))
    }

    @Test
    fun validate_mnemonicAccount_postQuantumAddress_returnsPostQuantum() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(PQ_ADDRESS, any()) } returns ZcashAddressKind.POST_QUANTUM
        adapter = createAdapter(AddressSpecType.Unified)

        assertEquals(ZcashAdapter.ZCashAddressType.PostQuantum, adapter.validate(PQ_ADDRESS))
    }

    @Test
    fun validate_trezorAccount_postQuantumAddress_throwsTrezorPostQuantumRecipient() = runTest(dispatcher) {
        stubTrezorAccount()
        every { ZcashSdk.addressKind(PQ_ADDRESS, any()) } returns ZcashAddressKind.POST_QUANTUM
        adapter = createAdapter(AddressSpecType.Transparent)

        assertFailsWith<ZcashAdapter.ZcashError.TrezorPostQuantumRecipient> {
            adapter.validate(PQ_ADDRESS)
        }
    }

    @Test
    fun validate_ledgerAccount_postQuantumAddress_throwsLedgerPostQuantumRecipient() = runTest(dispatcher) {
        stubLedgerAccount()
        every { ZcashSdk.addressKind(PQ_ADDRESS, any()) } returns ZcashAddressKind.POST_QUANTUM
        adapter = createAdapter(AddressSpecType.Unified)

        assertFailsWith<ZcashAdapter.ZcashError.LedgerPostQuantumRecipient> {
            adapter.validate(PQ_ADDRESS)
        }
    }

    @Test
    fun validate_postQuantumWallet_texAddress_throwsPostQuantumToTex() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter(AddressSpecType.PostQuantum)

        assertFailsWith<ZcashAdapter.ZcashError.PostQuantumToTex> {
            adapter.validate(TEX_ADDRESS)
        }
    }

    @Test
    fun recipientRefusal_postQuantumWallet_texAddressIsRefusedAndTransparentIsNot() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        every { ZcashSdk.addressKind(TRANSPARENT_ADDRESS, any()) } returns ZcashAddressKind.TRANSPARENT
        adapter = createAdapter(AddressSpecType.PostQuantum)

        assertEquals(ZcashAdapter.ZcashError.PostQuantumToTex, adapter.recipientRefusal(TEX_ADDRESS))
        assertEquals(null, adapter.recipientRefusal(TRANSPARENT_ADDRESS))
    }

    @Test
    fun paysInTwoSteps_postQuantumWalletTexAddress_isFalse() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(TEX_ADDRESS, any()) } returns ZcashAddressKind.TEX
        adapter = createAdapter(AddressSpecType.PostQuantum)

        assertFalse(adapter.paysInTwoSteps(TEX_ADDRESS))
    }

    @Test
    fun validate_expiringOrTransparentOnlyRevision2UnifiedAddress_throwsInvalidAddressOnSoftwareAndTrezor() =
        runTest(dispatcher) {
            every { ZcashSdk.addressKind(INVALID_REVISION2_UA, any()) } returns null
            val unifiedAdapter = createAdapter(AddressSpecType.Unified)
            assertFailsWith<ZcashAdapter.ZcashError.InvalidAddress> {
                unifiedAdapter.validate(INVALID_REVISION2_UA)
            }

            stubTrezorAccount()
            val trezorAdapter = createAdapter(AddressSpecType.Transparent)
            assertFailsWith<ZcashAdapter.ZcashError.InvalidAddress> {
                trezorAdapter.validate(INVALID_REVISION2_UA)
            }
        }

    @Test
    fun saplingPoolClosedFlow_boundaryHeights_flipsAtTip3684999() = runTest(dispatcher) {
        adapter = createAdapter(AddressSpecType.Unified)
        adapter.start()
        advanceUntilIdle()
        assertFalse(adapter.saplingPoolClosedFlow.value)

        emitSessionSyncState(SyncState.Syncing(current = 3_684_997, target = 3_684_998))
        advanceUntilIdle()
        assertFalse(adapter.saplingPoolClosedFlow.value)

        emitSessionSyncState(SyncState.Syncing(current = 3_684_998, target = 3_684_999))
        advanceUntilIdle()
        assertTrue(adapter.saplingPoolClosedFlow.value)
    }

    @Test
    fun validate_unifiedWalletAfterNu8_saplingAddress_throwsSaplingPoolClosed() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(SAPLING_ADDRESS, any()) } returns ZcashAddressKind.SAPLING
        adapter = createAdapter(AddressSpecType.Unified)
        activateNu8()

        assertFailsWith<ZcashAdapter.ZcashError.SaplingPoolClosed> {
            adapter.validate(SAPLING_ADDRESS)
        }
    }

    @Test
    fun validate_transparentWalletAfterNu8_saplingAddress_throwsSaplingPoolClosed() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(SAPLING_ADDRESS, any()) } returns ZcashAddressKind.SAPLING
        adapter = createAdapter(AddressSpecType.Transparent)
        activateNu8()

        assertFailsWith<ZcashAdapter.ZcashError.SaplingPoolClosed> {
            adapter.validate(SAPLING_ADDRESS)
        }
    }

    @Test
    fun validate_unifiedWalletAfterNu8_saplingOnlyUnifiedAddress_throwsSaplingPoolClosed() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, ZcashNetwork.MAIN) } returns
            AddressReceivers(hasTransparent = true, hasSapling = true, hasOrchard = false)
        adapter = createAdapter(AddressSpecType.Unified)
        activateNu8()

        assertFailsWith<ZcashAdapter.ZcashError.SaplingPoolClosed> {
            adapter.validate(UNIFIED_ADDRESS)
        }
    }

    @Test
    fun validate_publicOutputAllowed_saplingOnlyUnifiedAddress_returnsUnified() = runTest(dispatcher) {
        stubSaplingUnifiedAddress()
        adapter = createAdapter(AddressSpecType.Unified)
        activateNu8()

        assertTrue(adapter.paysPublicly(" $UNIFIED_ADDRESS\n"))
        assertNull(adapter.recipientRefusal(UNIFIED_ADDRESS, allowPublicOutput = true))
        assertEquals(
            ZcashAdapter.ZCashAddressType.Unified,
            adapter.validate(UNIFIED_ADDRESS, allowPublicOutput = true),
        )
    }

    @Test
    fun validate_publicOutputAllowed_recipientWithoutTransparentReceiver_throwsSaplingPoolClosed() =
        runTest(dispatcher) {
            stubSaplingUnifiedAddress(hasTransparent = false)
            every { ZcashSdk.addressKind(SAPLING_ADDRESS, any()) } returns ZcashAddressKind.SAPLING
            adapter = createAdapter(AddressSpecType.Unified)
            activateNu8()

            listOf(UNIFIED_ADDRESS, SAPLING_ADDRESS).forEach { address ->
                assertFalse(adapter.paysPublicly(address))
                assertFailsWith<ZcashAdapter.ZcashError.SaplingPoolClosed> {
                    adapter.validate(address, allowPublicOutput = true)
                }
            }
        }

    @Test
    fun validate_publicOutputAllowedOnLedger_saplingOnlyUnifiedAddress_throwsLedgerSaplingRecipient() =
        runTest(dispatcher) {
            stubLedgerAccount()
            stubSaplingUnifiedAddress()
            every { ZcashSdk.orchardOnlyAddress(UNIFIED_ADDRESS, any()) } returns null
            adapter = createAdapter(AddressSpecType.Unified)
            activateNu8()

            assertFalse(adapter.paysPublicly(UNIFIED_ADDRESS))
            assertFailsWith<ZcashAdapter.ZcashError.LedgerSaplingRecipient> {
                adapter.validate(UNIFIED_ADDRESS, allowPublicOutput = true)
            }
        }

    @Test
    fun paysPublicly_shieldedWalletAfterNu8_isFalse() = runTest(dispatcher) {
        stubSaplingUnifiedAddress()
        adapter = createAdapter(AddressSpecType.Shielded)
        activateNu8()

        assertFalse(adapter.paysPublicly(UNIFIED_ADDRESS))
    }

    @Test
    fun paysPublicly_trezorWalletAfterNu8_isFalse() = runTest(dispatcher) {
        stubTrezorAccount()
        stubSaplingUnifiedAddress()
        adapter = createAdapter(AddressSpecType.Transparent)
        activateNu8()

        assertFalse(adapter.paysPublicly(UNIFIED_ADDRESS))
    }

    @Test
    fun paysPublicly_unifiedWalletBeforeNu8_isFalse() = runTest(dispatcher) {
        stubSaplingUnifiedAddress()
        adapter = createAdapter(AddressSpecType.Unified)

        assertFalse(adapter.paysPublicly(UNIFIED_ADDRESS))
    }

    @Test
    fun validate_unifiedWalletAfterNu8_combinedOrchardAndSaplingUnifiedAddress_returnsUnified() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, ZcashNetwork.MAIN) } returns
            AddressReceivers(hasTransparent = false, hasSapling = true, hasOrchard = true)
        adapter = createAdapter(AddressSpecType.Unified)
        activateNu8()

        assertEquals(ZcashAdapter.ZCashAddressType.Unified, adapter.validate(UNIFIED_ADDRESS))
    }

    @Test
    fun validate_unifiedWalletAfterNu8_combinedOrchardAndPqUnifiedAddress_returnsUnified() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, ZcashNetwork.MAIN) } returns
            AddressReceivers(hasTransparent = false, hasSapling = false, hasOrchard = true)
        adapter = createAdapter(AddressSpecType.Unified)
        activateNu8()

        assertEquals(ZcashAdapter.ZCashAddressType.Unified, adapter.validate(UNIFIED_ADDRESS))
    }

    @Test
    fun validate_shieldedWalletAfterNu8_saplingAddress_returnsShielded() = runTest(dispatcher) {
        every { ZcashSdk.addressKind(SAPLING_ADDRESS, any()) } returns ZcashAddressKind.SAPLING
        adapter = createAdapter(AddressSpecType.Shielded)
        activateNu8()

        assertEquals(ZcashAdapter.ZCashAddressType.Shielded, adapter.validate(SAPLING_ADDRESS))
    }

    @Test
    fun validate_trezorWalletAfterNu8_saplingAndTransparentUnified_returnsUnified() = runTest(dispatcher) {
        stubTrezorAccount(storedModel = "T2B1", storedFirmwareVersion = "2.6.0")
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, any()) } returns
            AddressReceivers(hasTransparent = true, hasSapling = true, hasOrchard = false)
        adapter = createAdapter(AddressSpecType.Transparent)
        activateNu8()

        assertEquals(ZcashAdapter.ZCashAddressType.Unified, adapter.validate(UNIFIED_ADDRESS))
    }

    @Test
    fun getOwnAddresses_includesSaplingUnifiedAndOrchard() = runTest(dispatcher) {
        coEvery { addressDeriver.addresses(any()) } returns Addresses(
            unified = "u1test",
            sapling = "zs1test",
            orchard = "u1orchard",
            transparent = "t1test",
            diversifierIndex = 0,
        )
        adapter = createAdapter(AddressSpecType.Unified)

        assertEquals(listOf("zs1test", "u1test", "u1orchard"), adapter.getOwnAddresses())
    }

    @Test
    fun isUnseenOwnPostQuantum_ownPostQuantumOnlyWhileServerRefusesItsHistory() = runTest(dispatcher) {
        coEvery { addressDeriver.addresses(any()) } returns Addresses(
            unified = "u1test",
            sapling = "zs1test",
            orchard = "u1orchard",
            transparent = "t1test",
            diversifierIndex = 0,
            postQuantum = PQ_ADDRESS,
        )
        adapter = createAdapter(AddressSpecType.Unified)
        adapter.start()
        advanceUntilIdle()
        coEvery { zcashWallet.postQuantumHistoryAvailable() } returns false

        assertTrue(adapter.isUnseenOwnPostQuantum(" $PQ_ADDRESS\n"))
        assertFalse(adapter.isUnseenOwnPostQuantum("tu1SomeoneElsesPostQuantum"))
        assertFalse(adapter.isUnseenOwnPostQuantum("u1test"))

        coEvery { zcashWallet.postQuantumHistoryAvailable() } returns true
        assertFalse(adapter.isUnseenOwnPostQuantum(PQ_ADDRESS))

        coEvery { zcashWallet.postQuantumHistoryAvailable() } throws IllegalStateException("wallet closed")
        assertFalse(adapter.isUnseenOwnPostQuantum(PQ_ADDRESS))
    }

    private fun stubSaplingUnifiedAddress(hasTransparent: Boolean = true) {
        every { ZcashSdk.addressKind(UNIFIED_ADDRESS, any()) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers(UNIFIED_ADDRESS, any()) } returns
            AddressReceivers(hasTransparent = hasTransparent, hasSapling = true, hasOrchard = false)
    }

    private fun TestScope.activateNu8() {
        adapter.start()
        advanceUntilIdle()
        emitSessionSyncState(SyncState.Syncing(current = 3_684_998, target = 3_684_999))
        advanceUntilIdle()
        assertTrue(adapter.saplingPoolClosedFlow.value)
    }

    // endregion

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
        const val PQ_ADDRESS = "tu1PostQuantumOnlyAddress"
        const val INVALID_REVISION2_UA = "tu1ExpiringOrTransparentOnly"
        const val SAPLING_SPENDING_KEY = "secret-extended-key-main1qsaplingspendingkey"
    }
}
