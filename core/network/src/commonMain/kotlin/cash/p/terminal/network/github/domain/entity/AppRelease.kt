package cash.p.terminal.network.github.domain.entity

import kotlin.time.Instant

data class AppRelease(
    val version: String,
    val minor: String,
    val tagName: String,
    val publishedAt: Instant,
    val htmlUrl: String,
    val assets: List<ReleaseAsset>,
) {
    fun assetEndingWith(ending: String): ReleaseAsset? =
        assets.firstOrNull { it.name.endsWith(ending, ignoreCase = true) }
}

data class ReleaseAsset(
    val name: String,
    val sizeBytes: Long,
    val downloadUrl: String,
)
