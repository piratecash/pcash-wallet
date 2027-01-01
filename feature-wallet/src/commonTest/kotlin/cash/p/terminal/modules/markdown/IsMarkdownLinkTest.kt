package cash.p.terminal.modules.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IsMarkdownLinkTest {

    @Test
    fun isMarkdownLink_mdAndMarkdownSuffixCaseInsensitive_true() {
        assertTrue(isMarkdownLink("https://host/a/guide.md"))
        assertTrue(isMarkdownLink("https://host/a/GUIDE.MARKDOWN"))
    }

    @Test
    fun isMarkdownLink_schemeLessMarkdownHost_true() {
        assertTrue(isMarkdownLink("host/guide.md"))
    }

    @Test
    fun isMarkdownLink_webPageBlankOrQueryAfterSuffix_false() {
        assertFalse(isMarkdownLink("https://host/page.html"))
        assertFalse(isMarkdownLink(" "))
        assertFalse(isMarkdownLink("https://host/guide.md?x=1"))
    }

    @Test
    fun validUrlOrNull_withoutScheme_prependsHttps() {
        assertEquals("https://host/guide.md", validUrlOrNull("host/guide.md"))
        assertEquals("https://host:8080/a", validUrlOrNull("host:8080/a"))
        assertNull(validUrlOrNull(""))
    }

    @Test
    fun validUrlOrNull_withScheme_returnsSameLink() {
        val link = "https://host:8080/a%20b?x=%2F&y=1|2#part"

        assertEquals(link, validUrlOrNull(link))
    }

    @Test
    fun validUrlOrNull_strayPercentSign_returnsSameLink() {
        assertEquals("https://host/100%", validUrlOrNull("https://host/100%"))
    }

    @Test
    fun validUrlOrNull_spacesAroundAndUpperCaseScheme_normalized() {
        assertEquals("https://Host/A", validUrlOrNull(" HTTPS://Host/A\n"))
    }

    @Test
    fun validUrlOrNull_invalidPortOrHost_null() {
        assertNull(validUrlOrNull("https://host:port/a"))
        assertNull(validUrlOrNull("not a url"))
    }
}
