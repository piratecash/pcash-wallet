package cash.p.terminal.modules.settings.terms

import cash.p.terminal.core.WalletOnboardingStorage
import cash.p.terminal.core.managers.TermsManager
import cash.p.terminal.modules.settings.terms.TermsModule.TermType
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlatformTermsDesktopTest {

    @Test
    fun terms_desktop_showsDesktopTermsInsteadOfPhoneOnes() {
        val terms = TermsManager(mockk<WalletOnboardingStorage>(relaxed = true)).terms

        assertFalse(TermType.DisablingPin in terms)
        assertFalse(TermType.JailBraking in terms)
        assertTrue(terms.containsAll(listOf(TermType.DesktopPassword, TermType.DesktopSecurity)))
    }
}
