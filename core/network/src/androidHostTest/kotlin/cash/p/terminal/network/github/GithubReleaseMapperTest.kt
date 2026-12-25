package cash.p.terminal.network.github

import cash.p.terminal.network.github.data.entity.GithubAssetDto
import cash.p.terminal.network.github.data.entity.GithubReleaseDto
import cash.p.terminal.network.github.data.mapper.GithubReleaseMapper
import cash.p.terminal.network.github.domain.entity.ReleaseAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class GithubReleaseMapperTest {

    private val mapper = GithubReleaseMapper()

    @Test
    fun map_releaseTag_parsesVersionMinorAndPublishDate() {
        val result = mapper.map(release(tagName = "v0.57.2-fdroid", assets = emptyList()))

        assertEquals("0.57.2", result.version)
        assertEquals("0.57", result.minor)
        assertEquals(PUBLISHED_AT_MILLIS, result.publishedAt.toEpochMilliseconds())
    }

    @Test
    fun map_severalAssets_keepsAllWithSizeAndUrl() {
        val dto = release(
            tagName = "v0.57.2-fdroid",
            assets = listOf(
                asset("p.cash.apk.sha256", 84),
                asset("p.cash.apk", 172_337_195),
            ),
        )

        assertEquals(
            listOf(
                ReleaseAsset("p.cash.apk.sha256", 84, "https://p.cash.apk.sha256"),
                ReleaseAsset("p.cash.apk", 172_337_195, "https://p.cash.apk"),
            ),
            mapper.map(dto).assets,
        )
    }

    @Test
    fun assetEndingWith_checksumListedFirst_returnsTheApk() {
        val dto = release(
            tagName = "v0.57.2-fdroid",
            assets = listOf(asset("p.cash.apk.sha256", 84), asset("p.cash.apk", 172_337_195)),
        )

        val apk = mapper.map(dto).assetEndingWith(".apk")

        assertEquals(172_337_195L, apk?.sizeBytes)
        assertEquals("https://p.cash.apk", apk?.downloadUrl)
    }

    @Test
    fun assetEndingWith_noApk_returnsNull() {
        val dto = release(tagName = "v0.55.0-fdroid", assets = listOf(asset("notes.txt", 10)))

        assertNull(mapper.map(dto).assetEndingWith(".apk"))
    }

    @Test
    fun map_tagWithoutSemver_fallsBackToTrimmedTag() {
        val result = mapper.map(release(tagName = "nightly-fdroid", assets = emptyList()))

        assertEquals("nightly", result.version)
    }

    private fun release(tagName: String, assets: List<GithubAssetDto>) = GithubReleaseDto(
        tagName = tagName,
        name = null,
        body = null,
        htmlUrl = "https://example",
        publishedAt = Instant.ofEpochMilli(PUBLISHED_AT_MILLIS),
        assets = assets,
    )

    private fun asset(name: String, size: Long) = GithubAssetDto(
        name = name,
        size = size,
        browserDownloadUrl = "https://$name",
        contentType = null,
    )

    private companion object {
        const val PUBLISHED_AT_MILLIS = 1_700_000_000_000L
    }
}
