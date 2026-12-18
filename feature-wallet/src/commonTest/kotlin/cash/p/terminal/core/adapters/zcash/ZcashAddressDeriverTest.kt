package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.resources.Res
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.terminal.resources.zcash_duress_post_quantum_recipient
import cash.p.zcash.AddressReceivers
import cash.p.zcash.Addresses
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashNetwork
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import cash.p.zcash.addressReceivers
import cash.p.zcash.deriveAddresses
import cash.p.zcash.deriveAddressesFromKey
import cash.p.zcash.orchardOnlyAddress
import cash.p.zcash.saplingOnlyAddress
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A phrase is derived through the seed; every standalone key — viewing or spending, transparent
 * or shielded — is handed to the SDK as-is, which is what lets an imported key have an address.
 */
class ZcashAddressDeriverTest {

    private val deriver = ZcashAddressDeriver()

    @Before
    fun stubSdk() {
        mockkStatic(ZCASH_SDK_EXTENSIONS)
        coEvery { ZcashSdk.deriveAddresses(any(), any(), any(), any()) } returns ADDRESSES
        coEvery { ZcashSdk.deriveAddressesFromKey(any(), any()) } returns ADDRESSES
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun addresses_phrase_derivesFromTheSeed() = runTest {
        val words = List(12) { "abandon" }

        assertSame(ADDRESSES, deriver.addresses(ZcashKey.Phrase(words, "pass")))

        coVerify {
            ZcashSdk.deriveAddresses(words.joinToString(" "), ZcashNetwork.MAIN, 0, "pass")
        }
    }

    @Test
    fun addresses_emptyPassphrase_forwardsItVerbatim() = runTest {
        deriver.addresses(ZcashKey.Phrase(List(12) { "abandon" }, ""))

        coVerify { ZcashSdk.deriveAddresses(any(), ZcashNetwork.MAIN, 0, "") }
    }

    @Test
    fun addresses_viewingKey_derivesFromTheKey() = runTest {
        assertSame(ADDRESSES, deriver.addresses(ZcashKey.ViewingKey(UFVK)))

        coVerify { ZcashSdk.deriveAddressesFromKey(UFVK, ZcashNetwork.MAIN) }
    }

    @Test
    fun addresses_spendingKey_derivesFromTheKey() = runTest {
        assertSame(ADDRESSES, deriver.addresses(ZcashKey.SpendingKey(SAPLING_SPENDING_KEY)))

        coVerify { ZcashSdk.deriveAddressesFromKey(SAPLING_SPENDING_KEY, ZcashNetwork.MAIN) }
    }

    @Test
    fun isOwnRecipient_uppercaseSaplingWithWhitespace_returnsTrue() {
        assertTrue(FULL_ADDRESSES.isOwnRecipient("  ZS1TEST \n"))
    }

    @Test
    fun isOwnRecipient_transparentAddress_isCaseSensitive() {
        assertTrue(FULL_ADDRESSES.isOwnRecipient(" t1test "))
        every { ZcashSdk.addressKind("T1TEST", ZcashNetwork.MAIN) } returns ZcashAddressKind.TRANSPARENT
        assertFalse(FULL_ADDRESSES.isOwnRecipient("T1TEST"))
    }

    @Test
    fun isOwnRecipient_unifiedWithOwnOrchardReceiver_returnsTrue() {
        val combinedUa = "u1combinedorchardpq"
        every { ZcashSdk.addressKind(combinedUa, ZcashNetwork.MAIN) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.orchardOnlyAddress(combinedUa, ZcashNetwork.MAIN) } returns "U1ORCHARDONLY"
        every { ZcashSdk.saplingOnlyAddress(combinedUa, ZcashNetwork.MAIN) } returns null

        assertTrue(FULL_ADDRESSES.isOwnRecipient(" $combinedUa\n"))
    }

    @Test
    fun isOwnRecipient_saplingKeyAccountWithOwnSaplingOnlyUa_returnsTrue() {
        val saplingOnlyUa = "u1saplingonlywrapper"
        val saplingOnlyAccount = Addresses(
            unified = null,
            sapling = "zs1test",
            orchard = null,
            transparent = null,
            diversifierIndex = 0,
        )
        every { ZcashSdk.addressKind(saplingOnlyUa, ZcashNetwork.MAIN) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.saplingOnlyAddress(saplingOnlyUa, ZcashNetwork.MAIN) } returns "ZS1TEST"

        assertTrue(saplingOnlyAccount.isOwnRecipient(saplingOnlyUa))
    }

    @Test
    fun isOwnRecipient_unrelatedUnifiedAddress_returnsFalse() {
        val foreignUa = "u1foreign"
        every { ZcashSdk.addressKind(foreignUa, ZcashNetwork.MAIN) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.orchardOnlyAddress(foreignUa, ZcashNetwork.MAIN) } returns "u1otherorchard"
        every { ZcashSdk.saplingOnlyAddress(foreignUa, ZcashNetwork.MAIN) } returns "zs1othersapling"

        assertFalse(FULL_ADDRESSES.isOwnRecipient(foreignUa))
    }

    @Test
    fun zcashAddressReceivers_throwsOnNonUa_returnsNull() {
        every { ZcashSdk.addressReceivers("zs1sapling", ZcashNetwork.MAIN) } throws ZcashException("not a UA")

        assertNull(zcashAddressReceivers(" zs1sapling\n"))
    }

    @Test
    fun isSaplingOnlyZcashRecipient_distinguishesSaplingOnlyFromOrchardBearingUa() {
        every { ZcashSdk.addressKind("zs1only", ZcashNetwork.MAIN) } returns ZcashAddressKind.SAPLING
        every { ZcashSdk.addressKind("u1saplingtransparent", ZcashNetwork.MAIN) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers("u1saplingtransparent", ZcashNetwork.MAIN) } returns
            AddressReceivers(hasTransparent = true, hasSapling = true, hasOrchard = false)
        every { ZcashSdk.addressKind("u1orchardsapling", ZcashNetwork.MAIN) } returns ZcashAddressKind.UNIFIED
        every { ZcashSdk.addressReceivers("u1orchardsapling", ZcashNetwork.MAIN) } returns
            AddressReceivers(hasTransparent = false, hasSapling = true, hasOrchard = true)
        every { ZcashSdk.addressKind("tu1pq", ZcashNetwork.MAIN) } returns ZcashAddressKind.POST_QUANTUM

        assertTrue(isSaplingOnlyZcashRecipient(" zs1only\n"))
        assertTrue(isSaplingOnlyZcashRecipient("u1saplingtransparent"))
        assertFalse(isSaplingOnlyZcashRecipient("u1orchardsapling"))
        assertFalse(isSaplingOnlyZcashRecipient("tu1pq"))
        assertTrue(isValidZcashAddress(" tu1pq "))
        assertEquals(ZcashAddressKind.POST_QUANTUM, zcashAddressKind(" tu1pq "))
    }

    @Test
    fun zcashDuressRecipientErrorRes_postQuantumAddress_explainsThatMessagesAreImpossible() {
        every { ZcashSdk.addressKind("tu1pq", ZcashNetwork.MAIN) } returns ZcashAddressKind.POST_QUANTUM

        assertEquals(
            Res.string.zcash_duress_post_quantum_recipient,
            zcashDuressRecipientErrorRes("tu1pq", ownAddresses = null)
        )
    }

    @Test
    fun selectZcashReceiver_postQuantumSpec_isThePostQuantumAddress() {
        val addresses = FULL_ADDRESSES.copy(postQuantum = "tu1pq")

        assertEquals(
            "tu1pq",
            AddressSpecType.PostQuantum.selectZcashReceiver(
                addresses,
                AccountType.Mnemonic(emptyList(), "", MnemonicScheme.Standard),
            ),
        )
    }

    private companion object {
        const val ZCASH_SDK_EXTENSIONS = "cash.p.zcash.ZcashSdkKt"
        const val UFVK = "uview1qunifiedviewingkey"
        const val SAPLING_SPENDING_KEY = "secret-extended-key-main1qsaplingspendingkey"

        val ADDRESSES = Addresses(
            unified = "u1test",
            sapling = "zs1test",
            orchard = null,
            transparent = "t1test",
            diversifierIndex = 0,
        )

        val FULL_ADDRESSES = Addresses(
            unified = "u1test",
            sapling = "zs1test",
            orchard = "u1orchardonly",
            transparent = "t1test",
            diversifierIndex = 0,
        )
    }
}
