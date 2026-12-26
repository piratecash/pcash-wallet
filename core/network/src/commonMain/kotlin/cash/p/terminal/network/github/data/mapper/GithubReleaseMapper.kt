package cash.p.terminal.network.github.data.mapper

import cash.p.terminal.network.github.data.entity.GithubReleaseDto
import cash.p.terminal.network.github.domain.entity.AppRelease
import cash.p.terminal.network.github.domain.entity.ReleaseAsset
import kotlin.time.Instant

internal class GithubReleaseMapper {

    fun map(dto: GithubReleaseDto): AppRelease {
        val version = parseVersion(dto.tagName)
        return AppRelease(
            version = version,
            minor = toMinor(version),
            tagName = dto.tagName,
            publishedAt = Instant.fromEpochMilliseconds(dto.publishedAt.toEpochMilli()),
            htmlUrl = dto.htmlUrl,
            assets = dto.assets.map { ReleaseAsset(it.name, it.size, it.browserDownloadUrl) },
        )
    }

    /** "v0.57.2-fdroid" -> "0.57.2". Falls back to the trimmed tag when no semver is present. */
    private fun parseVersion(tagName: String): String =
        SEMVER.find(tagName)?.value ?: tagName.removePrefix("v").substringBefore('-')

    /** "0.57.2" -> "0.57". */
    private fun toMinor(version: String): String {
        val parts = version.split('.')
        return if (parts.size >= 2) "${parts[0]}.${parts[1]}" else version
    }

    private companion object {
        val SEMVER = Regex("""\d+\.\d+(\.\d+)?""")
    }
}
