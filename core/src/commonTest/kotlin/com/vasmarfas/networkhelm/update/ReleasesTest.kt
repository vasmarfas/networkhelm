package com.vasmarfas.networkhelm.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ReleasesTest {

    private fun entry(tag: String, draft: Boolean = false, prerelease: Boolean = false, url: String = "https://github.com/example/app/releases/tag/$tag") =
        """{"tag_name":"$tag","html_url":"$url","draft":$draft,"prerelease":$prerelease,"name":"x","assets":[]}"""

    private fun listing(vararg entries: String) = entries.joinToString(prefix = "[", postfix = "]")

    @Test
    fun aNewerStableReleaseIsOffered() {
        val text = listing(entry("v1.2.0"), entry("v1.1.0"), entry("v1.0.0"))
        val release = assertNotNull(newerRelease(text, "1.1.0"))
        assertEquals("1.2.0", release.version)
        assertEquals("https://github.com/example/app/releases/tag/v1.2.0", release.url)
    }

    @Test
    fun theRunningVersionOrAnOlderOneOffersNothing() {
        val text = listing(entry("v1.0.0"), entry("v0.9.4"))
        assertNull(newerRelease(text, "1.0.0"))
        assertNull(newerRelease(text, "1.0.1"))
    }

    @Test
    fun aReleaseCandidateIsOlderThanItsRelease() {
        val text = listing(entry("v1.0.0"), entry("v1.0.0-rc2", prerelease = true))
        assertEquals("1.0.0", newerRelease(text, "1.0.0-rc1")?.version)
        assertEquals("1.0.0", newerRelease(text, "1.0.0-rc2")?.version)
    }

    @Test
    fun candidatesAreComparedByTheirNumber() {
        val text = listing(entry("v1.0.0-rc10", prerelease = true), entry("v1.0.0-rc9", prerelease = true))
        assertEquals("1.0.0-rc10", newerRelease(text, "1.0.0-rc2")?.version)
        assertNull(newerRelease(text, "1.0.0-rc10"))
    }

    @Test
    fun aStableBuildIsNotOfferedPrereleasesOrDrafts() {
        val text = listing(entry("v1.1.0-rc1", prerelease = true), entry("v1.2.0", draft = true), entry("v1.0.0"))
        assertNull(newerRelease(text, "1.0.0"))
        assertEquals("1.1.0-rc1", newerRelease(text, "1.0.0-rc3")?.version)
    }

    @Test
    fun aLinkOutsideGitHubIsDropped() {
        val text = listing(entry("v2.0.0", url = "https://example.com/get"), entry("v1.5.0"))
        assertEquals("1.5.0", newerRelease(text, "1.0.0")?.version)
    }

    @Test
    fun anAnswerThatIsNotTheListingOffersNothing() {
        assertNull(newerRelease("""{"message":"API rate limit exceeded"}""", "1.0.0"))
        assertNull(newerRelease("", "1.0.0"))
        assertNull(newerRelease("<html>", "1.0.0"))
        assertNull(newerRelease(listing(entry("nightly")), "1.0.0"))
    }

    @Test
    fun aVersionTheAppCannotReadOffersNothing() {
        assertNull(newerRelease(listing(entry("v1.0.0")), "dev"))
    }

    @Test
    fun testingIncludesTheStableReleaseAndStableSkipsAnUnmarkedCandidate() {
        val channels = assertNotNull(releaseChannels(listing(entry("v2.1.0-rc3"), entry("v2.0.0"), entry("v2.2.0", draft = true))))
        assertEquals("2.0.0", channels.latest(false)?.version)
        assertEquals("2.1.0-rc3", channels.latest(true)?.version)
        assertEquals("2.0.0", releaseChannels(listing(entry("v2.0.0"), entry("v2.0.0-rc9", prerelease = true)))?.testing?.version)
    }

    @Test
    fun notesSkipDownloadsReportsAndTheOtherLanguage() {
        val body = """
            | APK | EXE |
            <details>
            VirusTotal
            </details>
            [English](#english) | [Русский](#русский)
            ## English
            - **Faster** login
            ---
            ## Русский
            - Ускорен [вход](https://example.org)
            **Full Changelog**: compare
        """.trimIndent()
        val release = Release("2.0.0", "", body)
        assertEquals("- Faster login", release.notes("en"))
        assertEquals("- Ускорен вход", release.notes("ru-RU"))
        assertEquals("- Faster login", release.notes("de"))
        val rc = Release("2.0.0-rc2", "", "## What's new since RC1\r\nFix\r\n## Что изменилось с RC1\r\nПравка")
        assertEquals("Правка", rc.notes("ru"))
        assertEquals("Fix", rc.notes("en"))
        assertEquals("Fix", Release("2.0.0", "", "## English\nFix").notes("ru"))
        val report = Release("2.0.0", "", "<a id=\"ru\"></a>\n| Протокол | Время |\n| --- | ---: |\n| API | 41 мс |")
        assertEquals("Протокол: API, Время: 41 мс", report.notes("ru"))
    }

    @Test
    fun installationRequiresTheMatchingRepositoryTagNameAndDigest() {
        val base = "https://github.com/vasmarfas/networkhelm/releases"
        val name = "NetworkHelm-2.0.0.apk"
        val hash = "sha256:" + "a".repeat(64)
        val url = "$base/download/v2.0.0/$name"
        fun asset(path: String = url, digest: String? = hash) = ReleaseAsset(name, path, 12, digest)
        fun release(vararg files: ReleaseAsset) = Release("2.0.0", "$base/tag/v2.0.0", assets = files.toList())
        assertNotNull(release(asset()).installer(name))
        assertNull(release(asset(), asset()).installer(name))
        assertNull(release(asset(digest = null)).installer(name))
        assertNull(release(asset(url.replace("2.0.0/", "2.0.1/"))).installer(name))
        assertNull(release(asset(url.replace("github.com", "example.com"))).installer(name))
        assertNull(release(asset()).installer("other.apk"))
    }
}
