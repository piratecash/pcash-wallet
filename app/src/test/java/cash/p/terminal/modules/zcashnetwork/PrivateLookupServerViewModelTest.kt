package cash.p.terminal.modules.zcashnetwork

import cash.p.terminal.core.managers.ZcashPrivateLookupManager
import cash.p.terminal.modules.zcashnetwork.privatelookup.PrivateLookupServerViewModel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.zcash_private_lookup_invalid_url
import cash.p.zcash.DEFAULT_PRIVATE_LOOKUP_URL
import cash.p.zcash.PrivateLookupConfig
import cash.p.zcash.PrivateLookupMode
import io.horizontalsystems.core.Translator
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val OWN_URL = "https://search.example.com"

class PrivateLookupServerViewModelTest {

    private val manager = mockk<ZcashPrivateLookupManager> {
        every { config } returns PrivateLookupConfig(PrivateLookupMode.ON, OWN_URL)
        every { setServer(any()) } returns true
    }
    private val viewModel = PrivateLookupServerViewModel(manager)

    @Before
    fun setUp() {
        // Translator has no Android context here; the resource key itself identifies the message.
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun onSave_validAddressWithSpaces_savesItTrimmedAndCloses() {
        viewModel.onUrlChange(" https://other.example.com ")

        viewModel.onSave()

        verify(exactly = 1) { manager.setServer("https://other.example.com") }
        assertTrue(viewModel.uiState.closeScreen)
    }

    @Test
    fun onSave_invalidAddress_staysWithACautionUntilTheNextEdit() {
        every { manager.setServer(any()) } returns false
        viewModel.onUrlChange("http://other.example.com")

        viewModel.onSave()

        assertFalse(viewModel.uiState.closeScreen)
        assertEquals(Res.string.zcash_private_lookup_invalid_url.key, viewModel.uiState.caution?.text)

        viewModel.onUrlChange("https://other.example.com")

        assertNull(viewModel.uiState.caution)
    }

    @Test
    fun onReset_ownServer_fillsInTheDefaultWithoutSaving() {
        assertTrue(viewModel.uiState.canReset)

        viewModel.onReset()

        assertEquals(DEFAULT_PRIVATE_LOOKUP_URL, viewModel.uiState.url)
        assertFalse(viewModel.uiState.canReset)
        verify(exactly = 0) { manager.setServer(any()) }
    }
}
