package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.appVersion
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.discovery.mndpSightings
import com.vasmarfas.networkhelm.discovery.requestMndpRefresh
import com.vasmarfas.networkhelm.miknative.connectMacTelnetOnInterface
import com.vasmarfas.networkhelm.miknative.connectNativeHost
import com.vasmarfas.networkhelm.miknative.macTelnetInterfaces
import com.vasmarfas.networkhelm.miknative.nativeSide
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.routeros.schema.FileSchemaCache
import com.vasmarfas.networkhelm.session.connectWithSsh
import com.vasmarfas.networkhelm.transport.FileTrustStore
import com.vasmarfas.networkhelm.ui.files.LocalFile
import com.vasmarfas.networkhelm.ui.sync.bookmarkedFolder
import com.vasmarfas.networkhelm.ui.sync.syncLock
import com.vasmarfas.networkhelm.update.Version
import eu.anifantakis.lib.ksafe.KSafe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlin.concurrent.thread

// the Windows image builds its class archive with a local table as well as the login screen
suspend fun Shell.trainTables() {
    delay(1500)
    val host = demoHosts.getValue(Platform.RouterOs)
    add(checkNotNull(demoRouter(host)), host)
    routers.last().open(MenuEntry("Firewall", "ip/firewall/address-list"))
    delay(4500)
}

fun desktopServices(directory: File): Services {
    // Skia picks the way it draws at the first window, before the settings load; a launcher that names it, as the one for Windows 7 does, keeps it
    val renderChoice = System.getProperty("skiko.renderApi") == null && System.getenv("SKIKO_RENDER_API").isNullOrBlank()
    if (renderChoice) {
        val software = drawsInMemory(File(directory, "settings.json")) ||
            System.getProperty("os.name") == "Linux" && softwareDisplay(System.getenv(), File("/dev"))
        if (software) System.setProperty("skiko.renderApi", "SOFTWARE")
    }
    System.getenv("LOCALAPPDATA")?.let { File(it, "NetworkHelm\\portable") }?.takeIf { it.isDirectory }?.let { copies ->
        thread(isDaemon = true, priority = Thread.MIN_PRIORITY) { removeUnpackedCopies(copies, directory) }
    }
    val storage = FileStorage(directory)
    val trust = FileTrustStore(File(directory, "known-routers"))
    val vault = File(directory, "secrets")
    val secrets = FolderSecrets(vault) { KSafe(fileName = "routers", baseDir = vault) }
    val schemas = FileSchemaCache(File(directory, "schema"))
    val store = desktopStore()
    val installer = if (store == null) desktopInstaller() else null
    return Services(
        storage,
        trust,
        mndpSightings(),
        secrets,
        refreshNeighbors = ::requestMndpRefresh,
        sshAgent = true,
        sshHome = sshHome(File(System.getProperty("user.home")), System.getProperty("user.name")),
        renderChoice = renderChoice,
        connectOpenWrt = ::connectOpenWrtWithForms,
        connect = { login, trust, scope -> connectWithSsh(login, trust, scope, schemas, login.nativeSide(scope)) },
        browserAccess = DesktopGateway(File(directory, "gateway"), webApp(), storage, secrets, trust),
        networkInterfaces = ::macTelnetInterfaces,
        connectMacTelnet = { mac, user, pass, iface, encoding, radius, scope -> connectMacTelnetOnInterface(mac, user, pass, iface, encoding, scope, schemas, radius, storage) },
        connectTcp8291 = { host, port, user, pass, encoding, radius, scope -> connectNativeHost(host, port, user, pass, encoding, scope, radius, schemas, storage) },
        connectRomon = { host, port, user, pass, target, encoding, scope -> connectNativeHost(host, port, user, pass, encoding, scope, schemaCache = schemas, via = target) },
        releases = ::fetchReleases,
        store = store,
        installer = installer,
        standardWindowsDownload = installer?.let { standardWindowsDownload(System.getProperty("os.version"), it.file(appVersion)) },
        changelog = ::fetchChangelog,
        syncLock = syncLock(directory),
        syncFolder = ::bookmarkedFolder,
    )
}

internal fun standardWindowsDownload(osVersion: String, installer: String): String? {
    val major = osVersion.substringBefore('.').toIntOrNull() ?: return null
    if (major < 10) return null
    val name = when (installer) {
        "NetworkHelm-$appVersion-windows-legacy-portable.zip" -> "NetworkHelm-$appVersion-windows-portable.zip"
        "NetworkHelm-$appVersion-windows-legacy-setup.exe" -> "NetworkHelm-$appVersion-windows-setup.exe"
        else -> return null
    }
    return "https://github.com/vasmarfas/networkhelm/releases/download/v$appVersion/$name"
}

// a mask is taken in the name of the file only, as config.d/*
internal fun sshHome(home: File, user: String) = SshHome(user) { path ->
    val wanted = when {
        path.startsWith("~/") -> File(home, path.drop(2))
        File(path).isAbsolute -> File(path)
        else -> File(File(home, ".ssh"), path)
    }
    val found = if (wanted.name.none { it in "*?[" }) {
        listOf(wanted).filter { it.isFile }
    } else {
        val mask = FileSystems.getDefault().getPathMatcher("glob:" + wanted.name)
        wanted.parentFile?.listFiles().orEmpty().filter { it.isFile && mask.matches(it.toPath().fileName) }.sortedBy { it.name }
    }
    found.map { file -> LocalFile(file.name, file.length()) { withContext(Dispatchers.IO) { file.readBytes() } } }
}

private fun webApp(): File? = System.getProperty("compose.application.resources.dir")?.let {
    val web = File(it, "web")
    web.resolve("web.zip").takeIf(File::isFile) ?: web.takeIf { it.resolve("index.html").isFile }
}

internal const val PORTABLE_DATA = "NetworkHelm data"

// On virtual X displays the GL driver can hang on exit even after Skia falls back to CPU rendering.
internal fun softwareDisplay(env: Map<String, String>, devices: File): Boolean {
    val forced = env["LIBGL_ALWAYS_SOFTWARE"]
    if (forced == "1" || forced.equals("true", ignoreCase = true)) return true
    val display = env["DISPLAY"] ?: return false
    if (!display.startsWith(':') && !display.startsWith("unix:")) return false
    if (!env["WAYLAND_DISPLAY"].isNullOrBlank() || !env["VGL_DISPLAY"].isNullOrBlank()) return false
    if (devices.resolve("dri").isDirectory || devices.resolve("nvidiactl").exists()) return false
    return !devices.resolve("dxg").exists() || display !in setOf(":0", ":0.0", "unix:0", "unix:0.0")
}

// a file this version cannot read is reported when the settings load
internal fun drawsInMemory(settings: File) = try {
    settings.isFile && AppSettings.json.decodeFromString(Settings.serializer(), settings.readText()).softwareRendering
} catch (e: IllegalArgumentException) {
    false
} catch (e: IOException) {
    System.err.println("Cannot read the rendering setting: ${e.message}")
    false
}

internal fun removeUnpackedCopies(root: File, directory: File) {
    val current = Version.parse(appVersion) ?: return
    val profile: Path
    val portable: Path
    try {
        val attrs = Files.readAttributes(root.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        if (!attrs.isDirectory || attrs.isOther || attrs.isSymbolicLink) return
        portable = root.toPath().toRealPath()
        val home = directory.toPath().toAbsolutePath().normalize()
        var existing = home
        while (Files.notExists(existing)) existing = existing.parent ?: return
        profile = existing.toRealPath().resolve(existing.relativize(home))
        if (portable.startsWith(profile)) return
    } catch (e: IOException) {
        System.err.println("Cannot check portable directory: ${e.message}")
        return
    }
    val versionName = Regex("""\d+\.\d+\.\d+(-[a-zA-Z0-9.]+)?""")
    for (copy in portable.toFile().listFiles().orEmpty()) {
        val version = copy.name.removeSuffix("-legacy").removeSuffix("-arm64")
        if (!versionName.matches(version) || (Version.parse(version) ?: continue) >= current) continue
        try {
            val base = copy.toPath()
            val attrs = Files.readAttributes(base, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            if (!attrs.isDirectory || attrs.isOther || attrs.isSymbolicLink || profile.startsWith(base)) continue
            val mark = base.resolve(".unpacked")
            val image = base.resolve(".image-files")
            if (!Files.isRegularFile(mark, NOFOLLOW_LINKS) || Files.readString(mark).trim() != version) continue
            if (!Files.isRegularFile(image, NOFOLLOW_LINKS)) continue
            val names = Files.readAllLines(image).toSet()
            if ("NetworkHelm.exe" !in names) continue
            val invalid = names.any { name ->
                '\\' in name || ':' in name || name.split('/').any { it.isEmpty() || it == "." || it == ".." }
            }
            if (invalid) continue
            val files = ArrayList<Path>()
            var complete = false
            Files.walkFileTree(base, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isOther || attrs.isSymbolicLink || dir.fileName.toString().equals(PORTABLE_DATA, ignoreCase = true)) return FileVisitResult.TERMINATE
                    if (dir != base && base.relativize(dir).toFile().invariantSeparatorsPath !in names) return FileVisitResult.TERMINATE
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (!attrs.isRegularFile || attrs.isOther || attrs.isSymbolicLink) return FileVisitResult.TERMINATE
                    if (file == mark || file == image) return FileVisitResult.CONTINUE
                    if (base.relativize(file).toFile().invariantSeparatorsPath !in names) return FileVisitResult.TERMINATE
                    files.add(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, failed: IOException?): FileVisitResult {
                    if (failed != null) throw failed
                    if (dir == base) complete = true else files.add(dir)
                    return FileVisitResult.CONTINUE
                }
            })
            if (!complete) continue
            // a running launcher is locked, so try it before any of its libraries
            val launcher = base.resolve("NetworkHelm.exe")
            if (files.remove(launcher)) Files.delete(launcher)
            for (file in files) Files.delete(file)
            Files.delete(image)
            Files.delete(mark)
            Files.delete(base)
        } catch (e: IOException) {
            System.err.println("Cannot clean portable copy ${copy.name}: ${e.message}")
        }
    }
    portable.toFile().delete()
}

// the class archive of the app is used only by jars with the times it recorded, which an unpacked zip gives in whole seconds
internal fun restoreJarTimes(app: File) {
    val list = File(app, "jar-times.txt")
    if (!Files.isRegularFile(list.toPath(), NOFOLLOW_LINKS)) return
    val lines = try {
        list.readLines()
    } catch (e: IOException) {
        System.err.println("Cannot read jar-times.txt: ${e.message}")
        return
    }
    val jarName = Regex("""[A-Za-z0-9_+.() -]+\.jar""")
    for (line in lines) {
        val name = line.substringBefore('\t')
        if (!jarName.matches(name)) continue
        try {
            val time = FileTime.from(Instant.parse(line.substringAfter('\t')))
            val jar = Files.getFileAttributeView(app.toPath().resolve(name), BasicFileAttributeView::class.java, NOFOLLOW_LINKS)
            val attributes = jar.readAttributes()
            if (attributes.isRegularFile && attributes.lastModifiedTime() != time) jar.setTimes(time, null, null)
        } catch (e: DateTimeParseException) {
            System.err.println("Invalid timestamp for $name")
        } catch (e: IOException) {
            System.err.println("Cannot restore timestamp for $name: ${e.message}")
        }
    }
}

fun applicationDirectory(): File {
    System.getenv("NETWORKHELM_HOME")?.takeIf { it.isNotBlank() }?.let { return File(it) }
    // the portable archive carries this folder beside the launcher, and nothing then goes to the profile of the user
    System.getProperty("jpackage.app-path")?.let { File(it).parentFile }?.takeIf { File(it, PORTABLE_DATA).isDirectory }?.let { launcher ->
        restoreJarTimes(File(launcher, "app"))
        return File(launcher, PORTABLE_DATA)
    }
    val home = System.getProperty("user.home")
    val os = System.getProperty("os.name").lowercase()
    return when {
        "win" in os -> File(System.getenv("APPDATA") ?: "$home\\AppData\\Roaming", "NetworkHelm")
        "mac" in os -> File(home, "Library/Application Support/NetworkHelm")
        else -> File(System.getenv("XDG_CONFIG_HOME") ?: "$home/.config", "networkhelm")
    }
}
