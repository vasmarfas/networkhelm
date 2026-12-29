package com.vasmarfas.networkhelm.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.appVersion
import com.vasmarfas.networkhelm.update.ReleaseAsset
import com.vasmarfas.networkhelm.update.ReleaseChannels
import com.vasmarfas.networkhelm.update.Version
import com.vasmarfas.networkhelm.update.isNewerThan
import com.vasmarfas.networkhelm.update.releaseChannels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Store(val label: String, val url: String) {
    Play("Google Play", "https://play.google.com/store/apps/details?id=com.vasmarfas.networkhelm"),
    RuStore("RuStore", "https://www.rustore.ru/catalog/app/com.vasmarfas.networkhelm"),
    Apple("App Store", "https://apps.apple.com/app/id6832219383"),
    Microsoft("Microsoft Store", "https://apps.microsoft.com/detail/9N9L8MS1M008"),
}

enum class InstallResult { Opened, Saved, Permission, Failed, Unverified }

enum class PlayStatus { Idle, Checking, Available, Starting, Downloading, Ready, Installing, Failed }

interface PlayUpdates {
    val status: PlayStatus
    val percent: Int?
    val versionCode: Int?
    fun check()
    fun start()
    fun complete()
}

interface AppInstaller {
    fun file(version: String): String
    suspend fun install(asset: ReleaseAsset, progress: (Int) -> Unit): InstallResult
}

class AppUpdates(private val services: Services, private val settings: AppSettings) {
    private var channels by mutableStateOf<ReleaseChannels?>(null)
    val testing get() = settings.current.testingUpdates ?: (Version.parse(appVersion)?.prerelease == true)
    val latest get() = channels?.latest(testing)
    val newer get() = latest?.takeIf { it.isNewerThan(appVersion) }
    val store get() = services.store
    val play = services.playUpdates?.takeIf { services.store == Store.Play }
    private val releases = services.releases.takeIf { store == null }
    val canCheck = play != null || releases != null
    val playAvailable get() = when (play?.status) {
        PlayStatus.Available, PlayStatus.Downloading, PlayStatus.Ready, PlayStatus.Installing, PlayStatus.Starting -> true
        else -> false
    }
    val manual get() = asset?.name?.let { it.endsWith(".zip") || it.endsWith(".AppImage") } == true
    val asset: ReleaseAsset?
        get() {
            val release = newer ?: return null
            val installer = services.installer ?: return null
            return if (store == null) release.installer(installer.file(release.version)) else null
        }
    var checking by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var progress by mutableStateOf<Int?>(null)
        private set
    var result by mutableStateOf<InstallResult?>(null)
        private set

    suspend fun check(manual: Boolean = false) {
        if (!manual && !settings.current.checkUpdates) {
            channels = null
            return
        }
        if (checking || progress != null) return
        play?.check()
        val fetch = releases ?: return
        checking = true
        failed = false
        result = null
        try {
            val text = fetch()
            channels = text?.let { withContext(Dispatchers.Default) { releaseChannels(it) } }
            failed = channels == null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            channels = null
            failed = true
        } finally {
            checking = false
        }
    }

    suspend fun select(testing: Boolean) {
        if (store != null || progress != null) return
        result = null
        settings.arrange { it.copy(testingUpdates = testing) }
    }

    suspend fun install() {
        val installer = services.installer ?: return
        val file = asset ?: return
        if (checking || progress != null) return
        progress = 0
        result = null
        try {
            result = installer.install(file) { progress = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result = InstallResult.Failed
        } finally {
            progress = null
        }
    }
}
