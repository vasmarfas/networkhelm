package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.appVersion
import com.vasmarfas.networkhelm.update.RELEASES_LIMIT
import com.vasmarfas.networkhelm.update.RELEASES_URL
import com.vasmarfas.networkhelm.update.ReleaseAsset
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val TIMEOUT_MILLIS = 6_000

// no answer, for whatever reason, means no notice
suspend fun fetchReleases(): String? = withContext(Dispatchers.IO) {
    val connection = URI(RELEASES_URL).toURL().openConnection() as? HttpURLConnection ?: return@withContext null
    try {
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "NetworkHelm/$appVersion")
        if (connection.responseCode == HttpURLConnection.HTTP_OK) connection.inputStream.use { it.readLimited(RELEASES_LIMIT) } else null
    } catch (e: IOException) {
        null
    } finally {
        connection.disconnect()
    }
}

internal suspend fun copyVerified(input: InputStream, output: OutputStream, asset: ReleaseAsset, progress: (Int) -> Unit): Boolean {
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    var percent = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        if (total > asset.size) return false
        hash.update(buffer, 0, count)
        output.write(buffer, 0, count)
        val next = (100 * total / asset.size).toInt().coerceAtMost(99)
        if (percent != next) {
            percent = next
            progress(percent)
        }
    }
    if (total != asset.size || "sha256:" + hash.digest().toHexString() != asset.digest) return false
    progress(100)
    return true
}

suspend fun downloadUpdate(asset: ReleaseAsset, file: File, progress: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
    var url = URI(asset.url)
    repeat(4) {
        require(url.scheme == "https" && url.port == -1 && url.userInfo == null &&
            url.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"))
        val connection = url.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "NetworkHelm/$appVersion")
            connection.setRequestProperty("Accept-Encoding", "identity")
            when (connection.responseCode) {
                301, 302, 303, 307, 308 -> url = url.resolve(connection.getHeaderField("Location"))
                200 -> return@withContext connection.inputStream.use { input ->
                    file.outputStream().use { output -> copyVerified(input, output, asset, progress) }
                }
                else -> throw IOException("Update download: HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Too many redirects")
}
