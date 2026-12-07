package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.discovery.mndpSightings
import com.vasmarfas.networkhelm.discovery.requestMndpRefresh
import com.vasmarfas.networkhelm.miknative.connectMacTelnetOnInterface
import com.vasmarfas.networkhelm.miknative.connectNativeHost
import com.vasmarfas.networkhelm.miknative.macTelnetInterfaces
import com.vasmarfas.networkhelm.miknative.nativeSide
import com.vasmarfas.networkhelm.routeros.schema.FileSchemaCache
import com.vasmarfas.networkhelm.session.connectWithSsh
import com.vasmarfas.networkhelm.transport.FileTrustStore
import com.vasmarfas.networkhelm.ui.files.LocalFile
import com.vasmarfas.networkhelm.ui.sync.bookmarkedFolder
import com.vasmarfas.networkhelm.ui.sync.syncLock
import eu.anifantakis.lib.ksafe.KSafe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.time.Instant
import kotlin.concurrent.thread

fun desktopServices(directory: File): Services {
    // Skia picks the way it draws at the first window, before the settings load; a launcher that names it, as the one for Windows 7 does, keeps it
    val renderChoice = System.getProperty("skiko.renderApi") == null
    if (renderChoice && drawsInMemory(File(directory, "settings.json"))) System.setProperty("skiko.renderApi", "SOFTWARE")
    System.getenv("LOCALAPPDATA")?.let { File(it, "NetworkHelm\\portable") }?.takeIf { it.isDirectory }?.let { copies ->
        thread(isDaemon = true, priority = Thread.MIN_PRIORITY) { removeUnpackedCopies(copies) }
    }
    val storage = FileStorage(directory)
    val trust = FileTrustStore(File(directory, "known-routers"))
    val vault = File(directory, "secrets")
    val secrets = FolderSecrets(vault) { KSafe(fileName = "routers", baseDir = vault) }
    val schemas = FileSchemaCache(File(directory, "schema"))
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
        // only a Mac App Store build runs in the sandbox, and the store updates it itself
        releases = if (System.getenv("APP_SANDBOX_CONTAINER_ID") == null) ::fetchReleases else null,
        changelog = ::fetchChangelog,
        syncLock = syncLock(directory),
        syncFolder = ::bookmarkedFolder,
    )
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

private fun webApp(): File? = System.getProperty("compose.application.resources.dir")?.let { File(it, "web") }?.takeIf { File(it, "index.html").isFile }

private const val PORTABLE_DATA = "NetworkHelm data"

// a file this version cannot read is reported when the settings load
internal fun drawsInMemory(settings: File) = try {
    settings.isFile && AppSettings.json.decodeFromString(Settings.serializer(), settings.readText()).softwareRendering
} catch (e: IllegalArgumentException) {
    false
}

// the portable EXE of 1.4 unpacked every version into the local application data and left it there, the data of the user stayed beside the EXE
internal fun removeUnpackedCopies(root: File) {
    for (copy in root.listFiles().orEmpty().filter { File(it, ".unpacked").isFile }) {
        try {
            // the mark goes last, and a copy that runs now keeps it for a later start
            for (part in copy.listFiles().orEmpty().filter { it.name != ".unpacked" }) Files.walkFileTree(part.toPath(), Removal)
            Files.walkFileTree(copy.toPath(), Removal)
        } catch (e: IOException) {
            // a copy that runs now keeps its files until a later start
        }
    }
    root.delete()
}

// a junction inside goes as a link, and what it points to stays
private object Removal : SimpleFileVisitor<Path>() {
    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
        if (!attrs.isOther) return FileVisitResult.CONTINUE
        Files.delete(dir)
        return FileVisitResult.SKIP_SUBTREE
    }

    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
        Files.delete(file)
        return FileVisitResult.CONTINUE
    }

    override fun postVisitDirectory(dir: Path, failed: IOException?): FileVisitResult {
        if (failed != null) throw failed
        Files.delete(dir)
        return FileVisitResult.CONTINUE
    }
}

// the class archive of the app is used only by jars with the times it recorded, which an unpacked zip gives in whole seconds
private fun restoreJarTimes(app: File) {
    val list = File(app, "jar-times.txt").takeIf { it.isFile } ?: return
    for (line in list.readLines()) {
        val jar = File(app, line.substringBefore('\t')).toPath()
        val time = FileTime.from(Instant.parse(line.substringAfter('\t')))
        if (Files.isRegularFile(jar) && Files.getLastModifiedTime(jar) != time) Files.setLastModifiedTime(jar, time)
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
