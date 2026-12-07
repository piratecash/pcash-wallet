package cash.p.terminal.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopPresentationTest {

    @Test
    fun desktopWindow_windowPage_carriesItsPresentation() {
        val presentation = DesktopPresentation.Window(closeOnClickOutside = false)
        val page = WindowPage(presentation)

        assertEquals(presentation, page.entry().desktopWindow)
    }

    @Test
    fun desktopWindow_screenPageAndScreenSheet_absent() {
        assertNull(TestPage().entry().desktopWindow)
        assertNull(ScreenSheet().entry().desktopWindow)
    }

    private fun HSPage.entry() = NavEntry(this, contentKey(), metadata()) {}

    private class WindowPage(presentation: DesktopPresentation) : HSPage(desktopPresentation = presentation) {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    private class ScreenSheet : HSBottomSheet(DesktopPresentation.Screen) {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }
}
