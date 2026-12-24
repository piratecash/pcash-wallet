package cash.p.terminal.modules.coin.page

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoinAboutTest {

    @Test
    fun plainDescription_russianInterface_fallsBackToEnglishWhenTheTranslationIsEmpty() {
        val translated = coinCard("x", description = mapOf("en" to "Coin", "ru" to "Монета"))
        val empty = coinCard("x", description = mapOf("en" to "Coin", "ru" to ""))

        assertEquals("Монета", translated.plainDescription("ru"))
        assertEquals("Coin", translated.plainDescription("de"))
        assertEquals("Coin", empty.plainDescription("ru"))
        assertNull(coinCard("x", description = mapOf("en" to " <p></p> ")).plainDescription("en"))
    }

    @Test
    fun withoutHtml_tagsAndEntities_becomePlainParagraphs() {
        val html = "<p>One <a href=\"https://x.io\">link</a></p>\r\n\r\n<p>Q&amp;A &amp;lt;b&amp;gt;</p>"

        assertEquals("One link\nQ&A &lt;b&gt;", html.withoutHtml())
    }

    @Test
    fun groups_emptyGroupsAndUnsafeAddresses_areDropped() {
        val links = noLinks.copy(
            homepage = listOf("https://www.bitcoin.org", "", "https://www.bitcoin.org", "javascript:alert(1)"),
            github = listOf("intent://evil"),
            twitterScreenName = "bitcoin",
            facebookUsername = " ",
            subredditUrl = "https://www.reddit.com",
        )

        val groups = links.groups()

        assertEquals(listOf(LinkGroupKind.Websites, LinkGroupKind.Community), groups.map { it.kind })
        assertEquals(listOf(CoinLink("https://www.bitcoin.org", "bitcoin.org")), groups.first().links)
        assertEquals(listOf("https://x.com/bitcoin"), groups.last().links.map { it.url })
    }
}
