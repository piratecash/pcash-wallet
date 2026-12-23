package cash.p.terminal.modules.coin.page

import cash.p.terminal.core.urlDisplayHostOrNull
import cash.p.terminal.network.pirate.domain.market.CoinCard
import cash.p.terminal.network.pirate.domain.market.CoinLinks

enum class LinkGroupKind { Websites, Explorers, Community, SourceCode }

data class CoinLink(val url: String, val host: String)

/** Never empty. */
data class LinkGroup(val kind: LinkGroupKind, val links: List<CoinLink>)

/** The busiest pair of the coin; [share] is the part of the 24h volume in percent. */
data class TopMarketAnswer(val exchange: String, val pair: String, val share: String)

data class DayPriceAnswer(val from: String, val to: String, val change: String)

/** Values for the three questions; a question without data is null and is not shown. */
data class CoinFaq(
    val topMarket: TopMarketAnswer? = null,
    val dayPrice: DayPriceAnswer? = null,
    val circulatingSupply: String? = null,
)

/** [description] is plain text, null when there is none. */
data class CoinAbout(
    val description: String?,
    val categories: List<String>,
    val faq: CoinFaq,
    val links: List<LinkGroup>,
    val apiId: String,
)

private const val RUSSIAN = "ru"
private const val ENGLISH = "en"
private val PARAGRAPH = Regex("<br\\s*/?>|</p>|</li>", RegexOption.IGNORE_CASE)
private val TAG = Regex("<[^>]*>")
private val BLANK_LINES = Regex("\\s*\\n\\s*")
private val ENTITIES = listOf(
    "&nbsp;" to " ", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&amp;" to "&",
)

/** Russian for the Russian interface when the server has it, English otherwise. */
internal fun CoinCard.plainDescription(language: String): String? {
    val translated = description[RUSSIAN].takeIf { language == RUSSIAN && !it.isNullOrBlank() }
    return (translated ?: description[ENGLISH])?.withoutHtml()?.ifEmpty { null }
}

internal fun String.withoutHtml(): String {
    val text = replace(PARAGRAPH, "\n").replace(TAG, "")
    return ENTITIES.fold(text) { acc, (entity, char) -> acc.replace(entity, char) }
        .replace(BLANK_LINES, "\n").trim()
}

internal fun CoinLinks.groups(): List<LinkGroup> = listOf(
    LinkGroupKind.Websites to homepage,
    LinkGroupKind.Explorers to blockchainSite,
    LinkGroupKind.Community to communityUrls(),
    LinkGroupKind.SourceCode to github + bitbucket,
).map { (kind, urls) -> LinkGroup(kind, urls.toLinks()) }.filter { it.links.isNotEmpty() }

private fun CoinLinks.communityUrls() = listOfNotNull(
    twitterScreenName.profileUrl("https://x.com/"),
    telegramChannelIdentifier.profileUrl("https://t.me/"),
    facebookUsername.profileUrl("https://www.facebook.com/"),
    // The server sends the bare site address for a coin without a subreddit.
    subredditUrl?.takeIf { "/r/" in it },
    bitcointalkIdentifier.profileUrl("https://bitcointalk.org/index.php?topic="),
) + officialForum + chat + announcement

private fun String?.profileUrl(prefix: String) = this?.trim()?.takeIf { it.isNotEmpty() }?.let { prefix + it }

/** Only web addresses: the text comes from outside and is opened by the system. */
internal fun List<String>.toLinks() = map { it.trim() }.distinct()
    .filter { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
    .mapNotNull { url -> url.urlDisplayHostOrNull()?.let { CoinLink(url, it) } }
