package cash.p.terminal.network.pirate.data.entity

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class LinksDto(
    val homepage: List<String>? = null,
    @SerialName("blockchain_site")
    val blockchainSite: List<String>? = null,
    @SerialName("official_forum_url")
    val officialForumUrl: List<String>? = null,
    @SerialName("chat_url")
    val chatUrl: List<String>? = null,
    @SerialName("announcement_url")
    val announcementUrl: List<String>? = null,
    @SerialName("twitter_screen_name")
    val twitterScreenName: String? = null,
    @SerialName("facebook_username")
    val facebookUsername: String? = null,
    @SerialName("bitcointalk_identifier")
    val bitcointalkIdentifier: String? = null,
    @SerialName("telegram_channel_identifier")
    val telegramChannelIdentifier: String? = null,
    @SerialName("subreddit_url")
    val subredditUrl: String? = null,
    @SerialName("repos_url")
    val reposUrl: ReposUrlDto? = null,
)

@Serializable
internal data class ReposUrlDto(
    val github: List<String>? = null,
    val bitbucket: List<String>? = null,
)
