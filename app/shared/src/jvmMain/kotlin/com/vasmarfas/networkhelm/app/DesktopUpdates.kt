package com.vasmarfas.networkhelm.app

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import com.vasmarfas.networkhelm.update.ReleaseAsset
import java.awt.Desktop
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val launcherDirectory get() = System.getProperty("jpackage.app-path")?.let { File(it).parentFile }

internal fun desktopStore(): Store? {
    val directory = launcherDirectory
    return when {
        System.getProperty("networkhelm.store") == "apple" || System.getenv("APP_SANDBOX_CONTAINER_ID") != null -> Store.Apple
        directory != null && (File(directory, "app/microsoft-store").exists() || File(directory, "AppxManifest.xml").exists() ||
            directory.path.contains("\\WindowsApps\\", ignoreCase = true)) -> Store.Microsoft
        else -> null
    }
}

internal fun desktopInstaller(): AppInstaller? {
    val directory = launcherDirectory ?: return null
    val arm = when (System.getProperty("os.arch").lowercase()) {
        "arm64", "aarch64" -> true
        "amd64", "x86_64" -> false
        else -> return null
    }
    val suffix = when {
        System.getProperty("os.name").startsWith("Windows") -> {
            val legacy = System.getProperty("networkhelm.legacy").toBoolean()
            val portable = File(directory, PORTABLE_DATA).isDirectory || File(directory, ".unpacked").isFile
            val inno = directory.list().orEmpty().any { it.startsWith("unins") && it.endsWith(".exe") }
            windowsSuffix(arm, legacy, portable, inno)
        }
        System.getProperty("os.name").startsWith("Mac") -> macSuffix(arm, ::runningUnderRosetta)
        System.getProperty("os.name") == "Linux" -> when {
            System.getenv("APPIMAGE") != null -> if (arm) "linux-aarch64.AppImage" else "linux-x86_64.AppImage"
            File("/etc/debian_version").exists() -> if (arm) "linux-arm64.deb" else "linux-amd64.deb"
            File("/usr/bin/rpm").exists() -> if (arm) "linux-aarch64.rpm" else "linux-x86_64.rpm"
            else -> if (arm) "linux-aarch64.AppImage" else "linux-x86_64.AppImage"
        }
        else -> return null
    }
    return DesktopInstaller(suffix)
}

private interface MacSystem : Library {
    fun sysctlbyname(name: String, value: IntByReference, size: LongByReference, newValue: Pointer?, newSize: Long): Int
}

private fun runningUnderRosetta(): Boolean {
    val system = Native.load("/usr/lib/libSystem.B.dylib", MacSystem::class.java)
    val value = IntByReference()
    val size = LongByReference(Int.SIZE_BYTES.toLong())
    return system.sysctlbyname("sysctl.proc_translated", value, size, null, 0L) == 0 && value.value == 1
}

internal fun macSuffix(arm: Boolean, translated: () -> Boolean): String {
    val appleSilicon = try {
        arm || translated()
    } catch (e: LinkageError) {
        false
    } catch (e: RuntimeException) {
        false
    }
    return if (appleSilicon) "macos-arm64.dmg" else "macos-x64.dmg"
}

internal fun windowsSuffix(arm: Boolean, legacy: Boolean, portable: Boolean, inno: Boolean): String {
    val flavor = when {
        legacy -> "-legacy"
        arm -> "-arm64"
        else -> ""
    }
    if (!portable && !inno && flavor.isEmpty()) return "windows.msi"
    return "windows$flavor-" + if (portable) "portable.zip" else "setup.exe"
}

private class DesktopInstaller(private val suffix: String) : AppInstaller {
    override fun file(version: String) = "NetworkHelm-$version-$suffix"

    override suspend fun install(asset: ReleaseAsset, progress: (Int) -> Unit): InstallResult = withContext(Dispatchers.IO) {
        val folder = Files.createTempDirectory("NetworkHelm-update-").toFile()
        val file = File(folder, asset.name)
        var keep = false
        try {
            if (!downloadUpdate(asset, file, progress)) return@withContext InstallResult.Unverified
            currentCoroutineContext().ensureActive()
            val manual = file.extension == "zip" || file.extension == "AppImage"
            if (file.extension == "AppImage") check(file.setExecutable(true, true))
            when {
                manual -> Desktop.getDesktop().open(folder)
                file.extension == "exe" && !Desktop.isDesktopSupported() -> ProcessBuilder(file.absolutePath).start()
                file.extension == "dmg" -> ProcessBuilder("/usr/bin/open", file.absolutePath).start()
                else -> Desktop.getDesktop().open(file)
            }
            keep = true
            if (manual) InstallResult.Saved else InstallResult.Opened
        } finally {
            if (!keep) {
                Files.deleteIfExists(file.toPath())
                Files.deleteIfExists(folder.toPath())
            }
        }
    }
}
