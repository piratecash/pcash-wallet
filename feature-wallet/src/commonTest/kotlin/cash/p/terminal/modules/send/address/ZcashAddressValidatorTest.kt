package cash.p.terminal.modules.send.address

import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.entities.Address
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.Translator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import kotlin.test.assertFailsWith

class ZcashAddressValidatorTest {

    private val token = mockk<Token>()
    private val adapter = mockk<ISendZcashAdapter>()
    private val adapterManager = mockk<IAdapterManager> {
        every { getAdapterForToken<ISendZcashAdapter>(token) } returns adapter
    }
    private val validator = ZcashAddressValidator(token, adapterManager)

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun validate_recipientPayableOnlyInPublic_isAccepted() = runTest {
        coEvery { adapter.validate(RECIPIENT, allowPublicOutput = false) } throws
            ZcashAdapter.ZcashError.SaplingPoolClosed
        coEvery { adapter.validate(RECIPIENT, allowPublicOutput = true) } returns ZcashAdapter.ZCashAddressType.Unified

        validator.validate(Address(RECIPIENT))

        coVerify(exactly = 1) { adapter.validate(RECIPIENT, allowPublicOutput = true) }
    }

    @Test
    fun validate_ownAddress_throwsSendToSelfForbidden() = runTest {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns "self"
        coEvery { adapter.validate(any(), any()) } throws ZcashAdapter.ZcashError.SendToSelfNotAllowed

        assertFailsWith<AddressValidationError.SendToSelfForbidden> { validator.validate(Address(RECIPIENT)) }
    }

    private companion object {
        const val RECIPIENT = "u1saplingAndTransparent"
    }
}
