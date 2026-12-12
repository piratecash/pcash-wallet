package cash.p.terminal.modules.send.bitcoin

import cash.p.terminal.core.ISendBitcoinAdapter
import cash.p.terminal.entities.Address
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SwapSettings_Error_InvalidAddress
import cash.p.terminal.resources.send_error_p2mr_not_supported_yet
import io.horizontalsystems.bitcoincore.exceptions.AddressFormatException
import io.horizontalsystems.bitcoincore.exceptions.UnsupportedAddressTypeException
import io.horizontalsystems.core.Translator
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

class SendBitcoinAddressServiceTest {

    private val adapter = mockk<ISendBitcoinAdapter>()

    @Before
    fun mockTranslations() {
        mockkObject(Translator)
        every { Translator.getString(Res.string.send_error_p2mr_not_supported_yet) } returns P2MR_NOT_SUPPORTED
        every { Translator.getString(Res.string.SwapSettings_Error_InvalidAddress) } returns INVALID_ADDRESS
    }

    @After
    fun clearTranslations() = unmockkObject(Translator)

    @Test
    fun setAddress_kitRejectsP2mr_showsNotSupportedYetAndBlocksSending() {
        every { adapter.validate(any(), any()) } throws UnsupportedAddressTypeException()

        val state = stateAfterSetting("bc1z")

        assertEquals(P2MR_NOT_SUPPORTED, state.addressError?.message)
        assertFalse(state.canBeSend)
    }

    @Test
    fun setAddress_kitRejectsMalformedAddress_showsInvalidAddress() {
        every { adapter.validate(any(), any()) } throws AddressFormatException("bad")

        val state = stateAfterSetting("bc1p")

        assertEquals(INVALID_ADDRESS, state.addressError?.message)
        assertFalse(state.canBeSend)
    }

    private fun stateAfterSetting(address: String): SendBitcoinAddressService.State {
        val service = SendBitcoinAddressService(adapter)
        service.setAddress(Address(address))
        return service.stateFlow.value
    }

    private companion object {
        const val P2MR_NOT_SUPPORTED = "p2mr not supported"
        const val INVALID_ADDRESS = "invalid address"
    }
}
