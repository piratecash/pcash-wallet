package cash.p.terminal.modules.settings.terms

import cash.p.terminal.core.WalletOnboardingStorage
import cash.p.terminal.core.managers.TermsManager
import cash.p.terminal.modules.settings.terms.TermsModule.TermType
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlatformTermsAndroidTest {

    @Test
    fun terms_android_showsPhoneTermsAndNoDesktopOnes() {
        val terms = TermsManager(mockk<WalletOnboardingStorage>(relaxed = true)).terms

        assertTrue(terms.containsAll(listOf(TermType.DisablingPin, TermType.JailBraking)))
        assertFalse(TermType.DesktopPassword in terms)
        assertFalse(TermType.DesktopSecurity in terms)
    }
}
