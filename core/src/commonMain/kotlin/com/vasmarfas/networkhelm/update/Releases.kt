package com.vasmarfas.networkhelm.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

class Release(val version: String, val url: String, val body: String = "", val assets: List<ReleaseAsset> = emptyList()) {
    fun installer(name: String): ReleaseAsset? {
        val tag = url.removePrefix("https://github.com/vasmarfas/networkhelm/releases/tag/")
        if (tag != "v$version" || Version.parse(version) == null) return null
        val expected = "https://github.com/vasmarfas/networkhelm/releases/download/$tag/$name"
        return assets.singleOrNull {
            it.name == name && it.url == expected && it.size in 1..1_073_741_824L &&
                it.digest?.matches(Regex("sha256:[a-f0-9]{64}")) == true
        }
    }
}

@Serializable
class ReleaseAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long,
    val digest: String? = null,
)

@Serializable
private class Listed(
    @SerialName("tag_name") val tag: String,
    @SerialName("html_url") val url: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val body: String? = null,
    val assets: List<ReleaseAsset> = emptyList(),
)

private const val GITHUB = "https://github.com/"

private val listing = Json { ignoreUnknownKeys = true }

class ReleaseChannels(val stable: Release?, val testing: Release?) {
    fun latest(testing: Boolean) = if (testing) this.testing else stable
}

fun releaseChannels(text: String): ReleaseChannels? {
    val listed = try {
        listing.decodeFromString(ListSerializer(Listed.serializer()), text)
    } catch (e: SerializationException) {
        return null
    }
    val versions = listed.asSequence()
        .filter { !it.draft && it.url.startsWith(GITHUB) }
        .mapNotNull { entry -> Version.parse(entry.tag)?.let { it to entry } }
        .sortedByDescending { it.first }
        .toList()
    fun Listed.release() = Release(tag.removePrefix("v"), url, body.orEmpty(), assets)
    val stable = versions.firstOrNull { !it.first.prerelease && !it.second.prerelease }?.second?.release()
    return ReleaseChannels(stable, versions.firstOrNull()?.second?.release())
}

fun Release.isNewerThan(running: String): Boolean {
    val current = Version.parse(running) ?: return false
    return (Version.parse(version) ?: return false) > current
}

fun newerRelease(text: String, running: String): Release? =
    releaseChannels(text)?.latest(Version.parse(running)?.prerelease == true)?.takeIf { it.isNewerThan(running) }

class Version private constructor(private val numbers: List<Int>, private val stage: String?) : Comparable<Version> {
    val prerelease: Boolean get() = stage != null

    override fun compareTo(other: Version): Int {
        for (index in 0 until maxOf(numbers.size, other.numbers.size)) {
            val order = numbers.getOrElse(index) { 0 }.compareTo(other.numbers.getOrElse(index) { 0 })
            if (order != 0) return order
        }
        val mine = stage?.let(::stageOrder) ?: return if (other.stage == null) 0 else 1
        val theirs = other.stage?.let(::stageOrder) ?: return -1
        return compareValuesBy(mine, theirs, { it.first }, { it.second })
    }

    companion object {
        private val pattern = Regex("""^\s*v?(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.]+))?\s*$""")
        private val stagePattern = Regex("""([A-Za-z]*)\.?(\d*)""")

        fun parse(text: String): Version? {
            val (major, minor, patch, stage) = pattern.matchEntire(text)?.destructured ?: return null
            val numbers = listOf(major, minor, patch.ifEmpty { "0" }).map { it.toIntOrNull() ?: return null }
            return Version(numbers, stage.ifEmpty { null })
        }

        private fun stageOrder(stage: String): Pair<String, Int> {
            val (name, number) = stagePattern.matchEntire(stage)?.destructured ?: return stage to 0
            return name to (number.toIntOrNull() ?: 0)
        }
    }
}
