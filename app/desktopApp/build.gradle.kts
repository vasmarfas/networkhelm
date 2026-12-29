import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.transform.InputArtifact
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
import org.gradle.api.attributes.Attribute
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.attributes.java.TargetJvmEnvironment
import org.gradle.api.file.FileSystemLocation
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.jar.Attributes
import java.util.jar.JarFile
import java.util.jar.Manifest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

// the windows draw their title bar through the custom title bar of the JetBrains Runtime; -PlegacyJava=true builds the flavour
// for Windows 7 and 8, where Java 17 is the last runtime that loads and the window keeps the title bar of the system
val legacy = providers.gradleProperty("legacyJava").orNull == "true"
val arm = System.getProperty("os.arch") in listOf("aarch64", "arm64")
val flavor = if (legacy) "-legacy" else if (arm) "-arm64" else ""
val buildNumber = rootProject.extra["appVersionCode"] as Int
// MSI compares three numbers and the Store reserves the fourth, so the patch and stage share the third
val windowsVersion = "${buildNumber / 1_000_000}.${buildNumber / 10_000 % 100}.${buildNumber % 10_000}"

val jetBrainsRuntime: JavaToolchainSpec.() -> Unit = {
    languageVersion.set(JavaLanguageVersion.of(if (legacy) 17 else 25))
    vendor.set(JvmVendorSpec.JETBRAINS)
}

layout.buildDirectory.set(layout.projectDirectory.dir(if (legacy) "build/legacy" else "build"))

kotlin {
    jvmToolchain(jetBrainsRuntime)
    sourceSets.main { kotlin.setSrcDirs(listOf(if (legacy) "src/legacy/kotlin" else "src/main/kotlin")) }
}

val legacyCheckClasspath = configurations.create("legacyCheckClasspath") {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.STANDARD_JVM))
    }
}

dependencies {
    implementation(project(":app:shared"))

    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.kotlinx.coroutinesSwing)
    if (!legacy) {
        implementation(libs.jewel.decoratedWindow) {
            // the icons bring IntelliJ's fork of kotlinx.coroutines 1.10 in the same packages, and Ktor needs 1.11
            exclude(group = "org.jetbrains.intellij.deps.kotlinx")
        }
    }

    implementation(libs.compose.uiToolingPreview)

    legacyCheckClasspath(project(":app:shared"))
    legacyCheckClasspath(libs.compose.ui)
    legacyCheckClasspath(libs.compose.foundation)
    legacyCheckClasspath(libs.kotlinx.coroutinesSwing)
}

// jbr-api seals com.jetbrains: in an installed app the class data archive comes from another folder, a class taken from it defines
// the package unsealed, and the next class loaded from the jar stopped the start with "can't seal package com.jetbrains"
abstract class PatchJars : TransformAction<TransformParameters.None> {
    @get:InputArtifact
    abstract val jar: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val source = jar.get().asFile
        if (!source.name.startsWith("jbr-api-")) {
            outputs.file(source)
            return
        }
        ZipFile(source).use { zip ->
            ZipOutputStream(outputs.file(source.name).outputStream()).use { target ->
                for (entry in zip.entries()) {
                    if (entry.name == JarFile.MANIFEST_NAME) {
                        val manifest = zip.getInputStream(entry).use { Manifest(it) }
                        manifest.mainAttributes.remove(Attributes.Name.SEALED)
                        manifest.mainAttributes.putValue("NetworkHelm-Modification", "Removed package sealing for AppCDS")
                        manifest.entries.values.forEach { it.remove(Attributes.Name.SEALED) }
                        target.putNextEntry(ZipEntry(entry.name).apply { time = entry.time })
                        manifest.write(target)
                    } else {
                        target.putNextEntry(ZipEntry(entry).apply { compressedSize = -1 })
                        zip.getInputStream(entry).use { it.copyTo(target) }
                    }
                    target.closeEntry()
                }
            }
        }
    }
}

val patched = Attribute.of("networkhelm.patchedJars", Boolean::class.javaObjectType)
dependencies {
    attributesSchema { attribute(patched) }
    artifactTypes.getByName(ArtifactTypeDefinition.JAR_TYPE) { attributes.attribute(patched, false) }
    registerTransform(PatchJars::class) {
        from.attribute(patched, false).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ArtifactTypeDefinition.JAR_TYPE)
        to.attribute(patched, true).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ArtifactTypeDefinition.JAR_TYPE)
    }
}
configurations.runtimeClasspath { attributes.attribute(patched, true) }

val innoSetup = listOfNotNull(
    providers.environmentVariable("INNO_SETUP").orNull,
    providers.environmentVariable("LOCALAPPDATA").orNull?.let { "$it\\Programs\\Inno Setup 6\\ISCC.exe" },
    "C:\\Program Files (x86)\\Inno Setup 6\\ISCC.exe",
).firstOrNull { File(it).isFile }

val appCds = tasks.register("appCds") {
    group = "compose desktop"
    description = "Trains the Windows AOT cache or AppCDS archives on the login screen and a demo table"
    dependsOn("createDistributable")
    onlyIf { System.getProperty("os.name").startsWith("Windows") }
    val image = layout.buildDirectory.dir("compose/binaries/main/app/NetworkHelm").get().asFile
    val home = temporaryDir
    val useRootDir = !legacy
    val aot = useRootDir && providers.gradleProperty("desktopAot").orNull != "false"
    // Java names the base archive after the object headers it was written with
    val base = image.resolve(if (legacy) "runtime/bin/server/classes.jsa" else "runtime/bin/server/classes_coh.jsa")
    doLast {
        // AppCDS checks jar timestamps before main. The DOS time in a zip has a two-second step.
        image.resolve("app").listFiles { file -> file.extension == "jar" }.orEmpty().forEach { jar ->
            Files.setLastModifiedTime(jar.toPath(), FileTime.fromMillis(jar.lastModified() / 2000 * 2000))
        }
        val config = image.resolve("app/NetworkHelm.cfg")
        val plain = config.readText()
        fun options(vararg added: String) = plain.replace("[JavaOptions]", (listOf("[JavaOptions]") + added.map { "java-options=$it" }).joinToString(System.lineSeparator()))
        fun start(stage: String, vararg added: String, verify: Boolean = false) {
            // JBR 17 checks the recorded jar paths against the working directory before main
            val settings = options(*added)
            config.writeText(if (verify) settings else settings.replace("app.classpath=\$APPDIR\\", "app.classpath=app\\"))
            val log = home.resolve("$stage.log")
            val launcher = ProcessBuilder(image.resolve("NetworkHelm.exe").path, "--new")
                .directory(if (verify) home else image)
                .redirectErrorStream(true)
                .redirectOutput(log)
            launcher.environment()["NETWORKHELM_HOME"] = home.path
            val process = launcher.start()
            check(process.waitFor(5, TimeUnit.MINUTES)) {
                process.destroyForcibly()
                "the launcher timed out during $stage, see $log"
            }
            check(process.exitValue() == 0) { "the launcher exited with ${process.exitValue()} during $stage, see $log" }
        }
        val archive = if (aot) "-XX:AOTCache=\$APPDIR\\networkhelm.aot" else "-XX:SharedArchiveFile=\$APPDIR\\networkhelm.jsa"
        val directory = "-Duser.dir=\$ROOTDIR"
        try {
            if (aot) {
                val training = "-XX:AOTConfiguration=${home.resolve("networkhelm.aotconf")}"
                start("record", "-XX:AOTMode=record", training, "-Dnetworkhelm.appcds=train")
                // JBR 25 can assign the same cached adapter to different method signatures.
                start("create", "-XX:AOTMode=create", training, archive, "-XX:+UnlockDiagnosticVMOptions", "-XX:-AOTAdapterCaching")
                check(image.resolve("app/networkhelm.aot").length() > 0) { "no AOT cache was written" }
                start("verify", archive, directory, "-XX:AOTMode=on", "-Xlog:aot=info", "-Dnetworkhelm.appcds=verify", verify = true)
            } else {
                start("dump", "-Xshare:dump")
                start("train", "-XX:ArchiveClassesAtExit=\$APPDIR\\networkhelm.jsa", "-Dnetworkhelm.appcds=train")
                check(base.isFile && image.resolve("app/networkhelm.jsa").isFile) { "no class data archive was written" }
            }
        } finally {
            config.writeText(plain)
        }
        val modules = image.resolve("runtime/release").readText()
        check("jdk.accessibility" in modules) { "the runtime lacks jdk.accessibility, and Windows with the Java Access Bridge enabled would not start the app" }
        check("jdk.security.auth" in modules && "jdk.net" in modules) { "the runtime lacks jdk.security.auth or jdk.net, and the file dialog of Linux would fail on D-Bus" }
        config.writeText(if (useRootDir) options(archive, directory) else options(archive))
    }
}

tasks.matching { it.name == "packageMsi" || it.name == "packageExe" }.configureEach { dependsOn(appCds) }

val verifyLegacyWin7 = tasks.register("verifyLegacyWin7") {
    group = "verification"
    description = "Verifies the Windows legacy image for Windows 7 SP1 compatibility and runs a smoke launch"
    dependsOn(appCds)
    val isLegacy = legacy
    onlyIf { isLegacy && System.getProperty("os.name").startsWith("Windows") }
    val image = layout.buildDirectory.dir("compose/binaries/main/app/NetworkHelm").get().asFile
    val workDir = temporaryDir
    doLast {
        val release = image.resolve("runtime/release").readText()
        check("JAVA_VERSION=\"17." in release) { "legacy runtime is not Java 17: ${release.lineSequence().firstOrNull()}" }
        check("jdk.accessibility" in release && "jdk.security.auth" in release && "jdk.net" in release) {
            "legacy runtime misses required modules"
        }

        val config = image.resolve("app/NetworkHelm.cfg")
        val cfgText = config.readText()
        for (expected in listOf(
            "win.norestart=true",
            "-Dskiko.renderApi=SOFTWARE_COMPAT",
            "-Dskiko.library.path=\$APPDIR",
            "-XX:SharedArchiveFile=\$APPDIR\\networkhelm.jsa",
            "-XX:-UseBASE64Intrinsics",
        )) {
            check(expected in cfgText) { "NetworkHelm.cfg lacks $expected" }
        }
        check("-XX:+UseCompactObjectHeaders" !in cfgText) { "legacy NetworkHelm.cfg must not set -XX:+UseCompactObjectHeaders" }
        check(image.resolve("runtime/bin/server/classes.jsa").let { it.isFile && it.length() > 0 }) { "missing classes.jsa" }
        check(image.resolve("app/networkhelm.jsa").let { it.isFile && it.length() > 0 }) { "missing networkhelm.jsa" }

        val bundled = image.walkTopDown()
            .filter { it.isFile && it.extension.equals("dll", ignoreCase = true) }
            .map { it.name.lowercase() }
            .toSet()
        val jbrDelayLoad = setOf("awt.dll", "java.dll", "net.dll", "splashscreen.dll")

        Win7Skiko.auditPe(image.resolve("NetworkHelm.exe").readBytes(), "NetworkHelm.exe", bundled, allowDelayLoad = false)
        Win7Skiko.auditPe(image.resolve("app/skiko-windows-x64.dll").readBytes(), "app/skiko-windows-x64.dll", bundled, allowDelayLoad = false)
        image.resolve("runtime/bin").walkTopDown()
            .filter { it.isFile && it.extension.equals("dll", ignoreCase = true) }
            .forEach { dll ->
                val lower = dll.name.lowercase()
                if (lower == "ucrtbase.dll" || lower.startsWith("api-ms-win-")) return@forEach
                Win7Skiko.auditPe(dll.readBytes(), "runtime/bin/${dll.name}", bundled, allowDelayLoad = lower in jbrDelayLoad)
            }
        val appJars = image.resolve("app").listFiles { f -> f.isFile && f.extension == "jar" }.orEmpty().sortedBy { it.name }
        check(appJars.isNotEmpty()) { "no jars in app/" }
        for (jar in appJars) {
            Win7Skiko.auditJar(jar, bundled, skipSkikoDll = true)
        }

        // smoke launch with the final cfg (including AppCDS) while forcing os.version=6.1 to exercise the Windows 7 branch in main()
        val home = workDir.resolve("home").apply { deleteRecursively(); mkdirs() }
        val tmp = workDir.resolve("tmp").apply { deleteRecursively(); mkdirs() }
        val smokeLog = workDir.resolve("smoke.log")
        val withWin7 = cfgText.replace(
            "[JavaOptions]",
            listOf(
                "[JavaOptions]",
                "java-options=-Dos.version=6.1",
                "java-options=-Xshare:on",
                "java-options=-Djava.io.tmpdir=${tmp.absolutePath}",
                "java-options=-Dnetworkhelm.appcds=true",
            ).joinToString(System.lineSeparator()),
        )
        val exitCode = try {
            config.writeText(withWin7)
            val proc = ProcessBuilder(image.resolve("NetworkHelm.exe").path, "--new")
                .directory(image)
                .redirectErrorStream(true)
                .redirectOutput(smokeLog)
                .apply { environment()["NETWORKHELM_HOME"] = home.path }
                .start()
            check(proc.waitFor(2, TimeUnit.MINUTES)) {
                proc.destroyForcibly()
                "legacy smoke launch timed out"
            }
            proc.exitValue()
        } finally {
            config.writeText(cfgText)
        }
        val startupLog = tmp.resolve("NetworkHelm-startup-error.log")
        val windowLog = tmp.resolve("NetworkHelm-error.log")
        check(!startupLog.isFile) { "legacy smoke launch wrote startup error:\n${startupLog.readText()}" }
        check(!windowLog.isFile) { "legacy smoke launch wrote window error:\n${windowLog.readText()}" }
        check(exitCode == 0) {
            "legacy smoke launch exited with $exitCode:\n${if (smokeLog.isFile) smokeLog.readText() else ""}"
        }
    }
}

val checkWin7Compatibility = tasks.register("checkWin7Compatibility") {
    group = "verification"
    description = "Checks Windows 7 compatibility of Skiko, bundled x64 native DLLs and Java 17 bytecode on any OS"
    val jars = legacyCheckClasspath.incoming.files
    val report = layout.buildDirectory.file("reports/win7-compatibility.txt")
    val workDir = temporaryDir
    inputs.files(jars)
    outputs.file(report)
    doLast {
        val jarFiles = jars.files.filter { it.isFile && it.extension == "jar" }.sortedBy { it.name }
        var skikoDll: ByteArray? = null
        var skikoJarName = ""
        for (jar in jarFiles) {
            if (jar.name.startsWith("skiko-awt-runtime-")) {
                ZipFile(jar).use { zf ->
                    val entry = zf.entries().asSequence().firstOrNull { it.name.endsWith("skiko-windows-x64.dll") }
                    if (entry != null) {
                        skikoDll = zf.getInputStream(entry).use { it.readBytes() }
                        skikoJarName = jar.name
                    }
                }
            }
        }
        val originalSkiko = checkNotNull(skikoDll) { "skiko-windows-x64.dll not found on legacyCheckClasspath" }
        Win7Skiko.selfTest(originalSkiko, workDir)

        val patchedFile = workDir.resolve("skiko-windows-x64.dll")
        patchedFile.writeBytes(originalSkiko)
        try {
            Win7Skiko.patch(patchedFile)
            val afterFirst = patchedFile.readBytes()
            Win7Skiko.patch(patchedFile)
            check(patchedFile.readBytes().contentEquals(afterFirst)) { "Win7Skiko.patch is not idempotent" }
        } finally {
            patchedFile.delete()
        }

        var checkedClasses = 0
        var checkedDlls = 1
        for (jar in jarFiles) {
            val (classes, dlls) = Win7Skiko.auditJar(jar, Win7Skiko.ucrtBundledDlls, skipSkikoDll = true)
            checkedClasses += classes
            checkedDlls += dlls
        }
        val out = report.get().asFile
        out.parentFile.mkdirs()
        out.writeText("ok: skiko=$skikoJarName classes=$checkedClasses dlls=$checkedDlls\n")
    }
}

tasks.named("check") { dependsOn(checkWin7Compatibility) }

tasks.register<Exec>("packageInnoSetup") {
    group = "compose desktop"
    description = "Builds the Windows installer with Inno Setup"
    dependsOn(appCds, verifyLegacyWin7)
    val compiler = innoSetup
    val image = layout.buildDirectory.dir("compose/binaries/main/app/NetworkHelm").get().asFile
    val manifest = temporaryDir.resolve(".image-files")
    val checks = temporaryDir.resolve("ImageChecks.iss")
    val output = layout.buildDirectory.dir("compose/binaries/main/inno").get().asFile
    val version = rootProject.extra["appVersionName"] as String
    val suffix = flavor
    inputs.dir(image)
    inputs.dir("installer")
    outputs.dir(output)
    executable = compiler ?: "ISCC.exe"
    args("/Q", "/DAppVersion=$windowsVersion", "/DAppVersionName=$version", "/DAppImage=$image", "/DOutputDir=$output")
    if (legacy) args("/DLegacy=1")
    if (arm) args("/DArm64=1")
    args("/DImageFiles=$manifest", "/DImageChecks=$checks", file("installer/NetworkHelm.iss"))
    doFirst {
        check(compiler != null) { "Inno Setup 6 is not installed: set INNO_SETUP to its ISCC.exe" }
        val entries = image.walkTopDown().drop(1).sortedBy { it.path }.toList()
        manifest.writeText(entries.joinToString("\n") { it.relativeTo(image).invariantSeparatorsPath })
        checks.bufferedWriter().use { output ->
            for (file in entries) {
                if (!file.isFile) continue
                val path = file.relativeTo(image).path
                check("{#" !in path && "{%" !in path) { "Invalid Inno Setup path: $path" }
                output.appendLine("  if not ImageFile(Dir + '${path.replace("'", "''")}', ${file.length()}) then Exit;")
            }
        }
    }
}

// the app keeps its data in the folder beside its launcher, so the unpacked archive leaves nothing in the profile of the user
tasks.register("packagePortableZip") {
    group = "compose desktop"
    description = "Packs the Windows app image and an empty folder for its data into the portable archive"
    dependsOn(appCds, verifyLegacyWin7)
    val image = layout.buildDirectory.dir("compose/binaries/main/app/NetworkHelm").get().asFile
    val name = "NetworkHelm-${rootProject.extra["appVersionName"]}$flavor-portable.zip"
    val output = layout.buildDirectory.file("compose/binaries/main/portable/$name").get().asFile
    val auth = javaToolchains.launcherFor(jetBrainsRuntime).map { it.metadata.installationPath.file("jmods/jdk.security.auth.jmod") }
    inputs.file(auth)
    inputs.dir(image)
    outputs.file(output)
    doLast {
        val times = StringBuilder()
        val app = image.resolve("app")
        ZipFile(auth.get().asFile).use { module ->
            val jaas = module.getEntry("lib/jaas.dll") ?: module.getEntry("bin/jaas.dll") ?: error("Missing jaas.dll in jdk.security.auth")
            module.getInputStream(jaas).use {
                check(it.readBytes().contentEquals(image.resolve("runtime/bin/jaas.dll").readBytes())) {
                    "Packaged jaas.dll differs from jdk.security.auth"
                }
            }
        }
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            for (file in image.walkTopDown().sortedBy { it.path }) {
                val path = file.relativeTo(image.parentFile).invariantSeparatorsPath
                val entry = ZipEntry(if (file.isDirectory) "$path/" else path)
                // Store UTC as well for unpackers in another time zone.
                entry.lastModifiedTime = Files.getLastModifiedTime(file.toPath())
                zip.putNextEntry(entry)
                if (file.isFile) file.inputStream().use { it.copyTo(zip) }
                if (file.parentFile == app && file.extension == "jar") {
                    times.append(file.name).append('\t').append(entry.lastModifiedTime).append('\n')
                }
            }
            zip.putNextEntry(ZipEntry("NetworkHelm/NetworkHelm data/"))
            zip.putNextEntry(ZipEntry("NetworkHelm/app/jar-times.txt"))
            zip.write(times.toString().toByteArray())
        }
    }
}

val desktopWeb = tasks.register<Zip>("desktopWeb") {
    from(project(":app:webApp").layout.buildDirectory.dir("bundle"))
    archiveFileName.set("web.zip")
    destinationDirectory.set(layout.buildDirectory.dir("desktopWeb"))
    dependsOn(":app:webApp:webAppBundle")
}
val webAppResources = tasks.register<Sync>("webAppResources") {
    from(desktopWeb)
    into(layout.buildDirectory.dir("appResources/common/web"))
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { mustRunAfter(webAppResources) }
tasks.matching { it.name == "createDistributable" || it.name == "createReleaseDistributable" }.configureEach { dependsOn(webAppResources) }

// Skiko 0.152+ links GetSystemTimePreciseAsFileTime (Win 8) and DiscardVirtualMemory (Win 8.1) statically from KERNEL32.dll;
// rewriting those two import names in place keeps the PE layout intact and lets Windows 7 load the legacy build
private object Win7Skiko {
    private val win7SystemDlls = setOf(
        "advapi32.dll",
        "bcrypt.dll",
        "comctl32.dll",
        "comdlg32.dll",
        "crypt32.dll",
        "d2d1.dll",
        "d3d9.dll",
        "d3d11.dll",
        "dbghelp.dll",
        "dnsapi.dll",
        "dsound.dll",
        "dwmapi.dll",
        "dwrite.dll",
        "dxgi.dll",
        "gdi32.dll",
        "gdiplus.dll",
        "imm32.dll",
        "iphlpapi.dll",
        "kernel32.dll",
        "mpr.dll",
        "msimg32.dll",
        "msvcrt.dll",
        "mswsock.dll",
        "ncrypt.dll",
        "netapi32.dll",
        "ntdll.dll",
        "ole32.dll",
        "oleacc.dll",
        "oleaut32.dll",
        "opengl32.dll",
        "pdh.dll",
        "powrprof.dll",
        "propsys.dll",
        "psapi.dll",
        "rpcrt4.dll",
        "secur32.dll",
        "setupapi.dll",
        "shell32.dll",
        "shlwapi.dll",
        "user32.dll",
        "userenv.dll",
        "usp10.dll",
        "uxtheme.dll",
        "version.dll",
        "winhttp.dll",
        "wininet.dll",
        "winmm.dll",
        "winspool.drv",
        "wintrust.dll",
        "ws2_32.dll",
        "wsock32.dll",
        "wtsapi32.dll",
    )

    val ucrtBundledDlls = setOf(
        "msvcp140.dll",
        "ucrtbase.dll",
        "vcruntime140.dll",
        "vcruntime140_1.dll",
    )

    private val postWin7Functions = setOf(
        "AddDllDirectory",
        "AdjustWindowRectExForDpi",
        "AreDpiAwarenessContextsEqual",
        "ClosePseudoConsole",
        "CopyFile2",
        "CreateAppContainerProfile",
        "CreateFile2",
        "CreateFileMapping2",
        "CreatePseudoConsole",
        "DiscardVirtualMemory",
        "EnableNonClientDpiScaling",
        "GetAwarenessFromDpiAwarenessContext",
        "GetCurrentPackageFullName",
        "GetCurrentThreadStackLimits",
        "GetDpiForMonitor",
        "GetDpiForSystem",
        "GetDpiForWindow",
        "GetFileInformationByName",
        "GetOverlappedResultEx",
        "GetPackageFamilyName",
        "GetPointerInfo",
        "GetPointerPenInfo",
        "GetPointerTouchInfo",
        "GetPointerType",
        "GetProcessInformation",
        "GetProcessMitigationPolicy",
        "GetSystemCpuSetInformation",
        "GetSystemMetricsForDpi",
        "GetSystemTimeAdjustmentPrecise",
        "GetSystemTimePreciseAsFileTime",
        "GetThreadDescription",
        "GetThreadDpiAwarenessContext",
        "GetWindowDpiAwarenessContext",
        "IsValidDpiAwarenessContext",
        "MapViewOfFile3",
        "OfferVirtualMemory",
        "PrefetchVirtualMemory",
        "ReclaimVirtualMemory",
        "RemoveDllDirectory",
        "ResizePseudoConsole",
        "RoGetActivationFactory",
        "RoInitialize",
        "SetDefaultDllDirectories",
        "SetProcessDefaultCpuSets",
        "SetProcessDpiAwareness",
        "SetProcessDpiAwarenessContext",
        "SetProcessInformation",
        "SetProcessMitigationPolicy",
        "SetThreadDescription",
        "SetThreadDpiAwarenessContext",
        "SetThreadSelectedCpuSets",
        "SystemParametersInfoForDpi",
        "VirtualAlloc2",
        "VirtualAlloc2FromApp",
        "WaitOnAddress",
        "WakeByAddressAll",
        "WakeByAddressSingle",
    )

    private data class Section(val name: String, val vSize: Int, val va: Int, val rawSize: Int, val rawOff: Int)
    private data class ImportEntry(val name: String, val nameRvas: List<Int>, val iatRva: Int)
    private data class PeView(
        val bytes: ByteArray,
        val buf: ByteBuffer,
        val is64: Boolean,
        val osMajor: Int,
        val osMinor: Int,
        val subMajor: Int,
        val subMinor: Int,
        val optOff: Int,
        val importRva: Int,
        val securitySize: Int,
        val delayRva: Int,
        val sections: List<Section>,
    ) {
        fun rvaToOff(rva: Int): Int {
            val sec = sections.firstOrNull { rva >= it.va && rva < it.va + maxOf(it.vSize, it.rawSize) }
                ?: error("RVA 0x${rva.toString(16)} outside sections")
            return sec.rawOff + (rva - sec.va)
        }

        fun cstr(off: Int): String {
            var end = off
            while (end < bytes.size && bytes[end].toInt() != 0) end++
            return String(bytes, off, end - off, Charsets.US_ASCII)
        }

        fun readImports(requireUnboundKernel32: Boolean = false): Map<String, List<ImportEntry>> {
            val result = LinkedHashMap<String, List<ImportEntry>>()
            if (importRva == 0) return result
            var off = rvaToOff(importRva)
            while (true) {
                val ilt = buf.getInt(off)
                val ts = buf.getInt(off + 4)
                val nameRva = buf.getInt(off + 12)
                val iat = buf.getInt(off + 16)
                if (ilt == 0 && nameRva == 0 && iat == 0) break
                val dll = cstr(rvaToOff(nameRva))
                if (requireUnboundKernel32 && dll.equals("kernel32.dll", ignoreCase = true)) {
                    check(ts == 0) { "bound KERNEL32.dll import" }
                }
                val list = mutableListOf<ImportEntry>()
                val tableRva = if (ilt != 0) ilt else iat
                val step = if (is64) 8 else 4
                var idx = 0
                while (true) {
                    val v1 = if (is64) buf.getLong(rvaToOff(tableRva + idx * step)) else buf.getInt(rvaToOff(tableRva + idx * step)).toLong()
                    if (v1 == 0L) break
                    val isOrdinal = if (is64) v1 < 0L else (v1 and 0x80000000L) != 0L
                    if (!isOrdinal) {
                        val rva1 = (v1 and 0x7FFFFFFFL).toInt()
                        val fn = cstr(rvaToOff(rva1) + 2)
                        val rvas = mutableListOf(rva1)
                        if (ilt != 0 && iat != 0 && ts == 0) {
                            val v2 = if (is64) buf.getLong(rvaToOff(iat + idx * step)) else buf.getInt(rvaToOff(iat + idx * step)).toLong()
                            val ord2 = if (is64) v2 < 0L else (v2 and 0x80000000L) != 0L
                            if (!ord2) {
                                val rva2 = (v2 and 0x7FFFFFFFL).toInt()
                                if (rva2 != rva1) rvas.add(rva2)
                            }
                        }
                        list.add(ImportEntry(fn, rvas, iat + idx * step))
                    }
                    idx++
                }
                result[dll] = list
                off += 20
            }
            return result
        }
    }

    private fun parsePe(bytes: ByteArray, label: String): PeView {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        check(bytes.size >= 0x40 && bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte()) { "not a PE file: $label" }
        val peOff = buf.getInt(0x3C)
        check(bytes[peOff] == 'P'.code.toByte() && bytes[peOff + 1] == 'E'.code.toByte() && bytes[peOff + 2].toInt() == 0 && bytes[peOff + 3].toInt() == 0) {
            "missing PE header in $label"
        }
        val numSections = buf.getShort(peOff + 6).toInt() and 0xFFFF
        val optSize = buf.getShort(peOff + 20).toInt() and 0xFFFF
        val optOff = peOff + 24
        val magic = buf.getShort(optOff).toInt() and 0xFFFF
        check(magic == 0x20B || magic == 0x10B) { "unknown PE magic 0x${magic.toString(16)} in $label" }
        val is64 = magic == 0x20B
        val ddOff = optOff + (if (is64) 112 else 96)
        val sections = List(numSections) { i ->
            val s = optOff + optSize + i * 40
            val nameEnd = (0 until 8).firstOrNull { bytes[s + it].toInt() == 0 } ?: 8
            Section(
                name = String(bytes, s, nameEnd, Charsets.US_ASCII),
                vSize = buf.getInt(s + 8),
                va = buf.getInt(s + 12),
                rawSize = buf.getInt(s + 16),
                rawOff = buf.getInt(s + 20),
            )
        }
        return PeView(
            bytes = bytes,
            buf = buf,
            is64 = is64,
            osMajor = buf.getShort(optOff + 40).toInt() and 0xFFFF,
            osMinor = buf.getShort(optOff + 42).toInt() and 0xFFFF,
            subMajor = buf.getShort(optOff + 48).toInt() and 0xFFFF,
            subMinor = buf.getShort(optOff + 50).toInt() and 0xFFFF,
            optOff = optOff,
            importRva = buf.getInt(ddOff + 8),
            securitySize = buf.getInt(ddOff + 4 * 8 + 4),
            delayRva = buf.getInt(ddOff + 13 * 8),
            sections = sections,
        )
    }

    fun patch(file: File) {
        check(file.isFile) { "missing ${file.path}" }
        val pe = parsePe(file.readBytes(), file.path)
        check(pe.is64) { "expected PE32+ in ${file.path}" }
        check(pe.importRva != 0) { "missing import table in ${file.path}" }
        check(pe.securitySize == 0) { "signed PE cannot be patched in place: ${file.path}" }
        check(pe.delayRva == 0) { "unexpected delay-load imports in ${file.path}" }

        fun rewriteImportName(entry: ImportEntry, replacement: String) {
            check(replacement.length <= entry.name.length) { "replacement $replacement longer than ${entry.name}" }
            val rep = replacement.toByteArray(Charsets.US_ASCII)
            for (rva in entry.nameRvas) {
                val off = pe.rvaToOff(rva)
                // clear hint so the loader resolves strictly by name
                pe.bytes[off] = 0
                pe.bytes[off + 1] = 0
                rep.copyInto(pe.bytes, off + 2)
                for (i in rep.size..entry.name.length) pe.bytes[off + 2 + i] = 0
            }
        }

        val imports = pe.readImports(requireUnboundKernel32 = true)
        val kernel32 = imports.entries.firstOrNull { it.key.equals("kernel32.dll", ignoreCase = true) }?.value
            ?: error("KERNEL32.dll import missing in ${file.path}")
        val byName = kernel32.associateBy { it.name }
        var changed = false

        byName["GetSystemTimePreciseAsFileTime"]?.let { entry ->
            rewriteImportName(entry, "GetSystemTimeAsFileTime")
            changed = true
        }
        byName["DiscardVirtualMemory"]?.let { entry ->
            val virtualAlloc = byName["VirtualAlloc"] ?: error("VirtualAlloc import missing in ${file.path}")
            val text = pe.sections.firstOrNull { it.name == ".text" } ?: error(".text section missing in ${file.path}")
            verifyDiscardFallback(pe.bytes, pe.buf, text, entry.iatRva, virtualAlloc.iatRva)
            // GetCurrentProcessId leaves RCX/RDX, stack and LastError intact and returns a non-zero PID, taking the VirtualAlloc(MEM_RESET) fallback
            rewriteImportName(entry, "GetCurrentProcessId")
            changed = true
        }

        auditPe(pe.bytes, file.name, bundledDlls = emptySet(), allowDelayLoad = false)

        if (changed) {
            if (pe.buf.getInt(pe.optOff + 64) != 0) pe.buf.putInt(pe.optOff + 64, peChecksum(pe.bytes, pe.optOff + 64))
            file.writeBytes(pe.bytes)
        }
    }

    fun auditPe(bytes: ByteArray, label: String, bundledDlls: Set<String>, allowDelayLoad: Boolean) {
        val pe = parsePe(bytes, label)
        check(pe.osMajor < 6 || (pe.osMajor == 6 && pe.osMinor <= 1)) {
            "$label requires OS ${pe.osMajor}.${pe.osMinor} (newer than Windows 7)"
        }
        check(pe.subMajor < 6 || (pe.subMajor == 6 && pe.subMinor <= 1)) {
            "$label requires Subsystem ${pe.subMajor}.${pe.subMinor} (newer than Windows 7)"
        }
        if (!allowDelayLoad) check(pe.delayRva == 0) { "$label has unexpected delay-load imports" }

        val bad = mutableListOf<String>()
        for ((dll, entries) in pe.readImports()) {
            val lower = dll.lowercase()
            val isAllowedDll = lower in win7SystemDlls || lower in bundledDlls || lower.startsWith("api-ms-win-crt-")
            if (!isAllowedDll) bad.add("DLL:$dll")
            for (entry in entries) {
                if (entry.name in postWin7Functions) bad.add("$dll!${entry.name}")
            }
        }
        check(bad.isEmpty()) { "$label uses post-Windows 7 imports: ${bad.joinToString(", ")}" }
    }

    fun auditJar(jar: File, bundledDlls: Set<String>, skipSkikoDll: Boolean): Pair<Int, Int> {
        var classes = 0
        var dlls = 0
        ZipFile(jar).use { zf ->
            for (entry in zf.entries()) {
                val name = entry.name
                when {
                    name.endsWith(".class") && !name.startsWith("META-INF/versions/") && name.substringAfterLast('/') != "module-info.class" -> {
                        val header = ByteArray(8)
                        val read = zf.getInputStream(entry).use { it.read(header) }
                        if (read == 8 && header[0] == 0xCA.toByte() && header[1] == 0xFE.toByte() && header[2] == 0xBA.toByte() && header[3] == 0xBE.toByte()) {
                            val major = ((header[6].toInt() and 0xFF) shl 8) or (header[7].toInt() and 0xFF)
                            check(major <= 61) { "${jar.name}!$name targets Java bytecode major $major (> 61 / Java 17)" }
                            classes++
                        }
                    }
                    name.endsWith(".dll", ignoreCase = true) -> {
                        val lower = name.lowercase()
                        if ("arm64" in lower || "aarch64" in lower || lower.endsWith("conpty.dll")) continue
                        if (skipSkikoDll && lower.endsWith("skiko-windows-x64.dll")) continue
                        val data = zf.getInputStream(entry).use { it.readBytes() }
                        val pe = parsePe(data, "${jar.name}!$name")
                        if (!pe.is64) continue
                        auditPe(data, "${jar.name}!$name", bundledDlls, allowDelayLoad = false)
                        dlls++
                    }
                }
            }
        }
        return classes to dlls
    }

    fun selfTest(originalSkiko: ByteArray, workDir: File) {
        fun expectFail(label: String, block: () -> Unit) {
            val failed = try {
                block()
                false
            } catch (_: IllegalStateException) {
                true
            }
            check(failed) { "Win7Skiko self-test failed: $label did not reject invalid binary" }
        }

        val pe = parsePe(originalSkiko.copyOf(), "selftest")
        val k32 = pe.readImports().entries.first { it.key.equals("kernel32.dll", ignoreCase = true) }.value

        // 1. Unknown post-Win7 function must fail audit
        val badFn = originalSkiko.copyOf()
        val sample = k32.first { it.name.length >= "WaitOnAddress".length && it.name != "DiscardVirtualMemory" && it.name != "GetSystemTimePreciseAsFileTime" }
        val fnOff = pe.rvaToOff(sample.nameRvas.first()) + 2
        "WaitOnAddress\u0000".toByteArray(Charsets.US_ASCII).copyInto(badFn, fnOff)
        val fnFile = workDir.resolve("selftest-fn.dll")
        try {
            fnFile.writeBytes(badFn)
            expectFail("post-Win7 function WaitOnAddress") { patch(fnFile) }
        } finally {
            fnFile.delete()
        }

        // 2. Non-Win7 DLL import must fail audit
        val badDll = originalSkiko.copyOf()
        var descOff = pe.rvaToOff(pe.importRva)
        var replacedDll = false
        while (true) {
            val nr = pe.buf.getInt(descOff + 12)
            if (nr == 0) break
            val dllOff = pe.rvaToOff(nr)
            val dll = pe.cstr(dllOff)
            if (!dll.equals("kernel32.dll", ignoreCase = true) && dll.length >= "shcore.dll".length) {
                "shcore.dll\u0000".toByteArray(Charsets.US_ASCII).copyInto(badDll, dllOff)
                replacedDll = true
                break
            }
            descOff += 20
        }
        check(replacedDll) { "self-test could not find a DLL import to replace" }
        val dllFile = workDir.resolve("selftest-dll.dll")
        try {
            dllFile.writeBytes(badDll)
            expectFail("post-Win7 DLL shcore.dll") { patch(dllFile) }
        } finally {
            dllFile.delete()
        }

        // 3. Broken fallback around DiscardVirtualMemory must be rejected before patching
        val discard = k32.firstOrNull { it.name == "DiscardVirtualMemory" }
        if (discard != null) {
            val brokenFb = originalSkiko.copyOf()
            val text = pe.sections.first { it.name == ".text" }
            val brokenBuf = ByteBuffer.wrap(brokenFb).order(ByteOrder.LITTLE_ENDIAN)
            // corrupt MEM_RESET (0x00080000) in the fallback near the first caller
            val start = text.rawOff
            val end = text.rawOff + text.rawSize
            var corrupted = false
            for (p in start + 2 until end - 4) {
                val b0 = brokenFb[p - 2].toInt() and 0xFF
                val b1 = brokenFb[p - 1].toInt() and 0xFF
                if (b0 == 0xFF && b1 == 0x25 && text.va + (p - start) + 4 + brokenBuf.getInt(p) == discard.iatRva) {
                    val thunkRva = text.va + (p - start) - 2
                    for (c in start until end - 5) {
                        if ((brokenFb[c].toInt() and 0xFF) == 0xE8 && text.va + (c - start) + 5 + brokenBuf.getInt(c + 1) == thunkRva) {
                            brokenFb[c + 5] = 0x90.toByte()
                            corrupted = true
                            break
                        }
                    }
                    if (corrupted) break
                }
            }
            check(corrupted) { "self-test could not locate DiscardVirtualMemory caller" }
            val fbFile = workDir.resolve("selftest-fb.dll")
            try {
                fbFile.writeBytes(brokenFb)
                expectFail("missing DiscardVirtualMemory fallback") { patch(fbFile) }
            } finally {
                fbFile.delete()
            }
        }
    }

    private fun verifyDiscardFallback(bytes: ByteArray, buf: ByteBuffer, text: Section, discardIatRva: Int, virtualAllocIatRva: Int) {
        val start = text.rawOff
        val end = text.rawOff + text.rawSize
        fun callTargets(iatRva: Int, rejectAddressTaken: Boolean): Pair<List<Int>, List<Int>> {
            val directAfter = mutableListOf<Int>()
            val thunks = mutableListOf<Int>()
            for (p in start + 3 until end - 4) {
                val b0 = bytes[p - 2].toInt() and 0xFF
                val b1 = bytes[p - 1].toInt() and 0xFF
                val nextRva = text.va + (p - start) + 4
                if (b0 == 0xFF && (b1 == 0x15 || b1 == 0x25) && nextRva + buf.getInt(p) == iatRva) {
                    if (b1 == 0x15) directAfter.add(nextRva) else thunks.add(nextRva - 6)
                } else if (rejectAddressTaken) {
                    val rex = bytes[p - 3].toInt() and 0xFF
                    val op = b0
                    val modrm = b1
                    if ((rex == 0x48 || rex == 0x4C) && (op == 0x8B || op == 0x8D) && (modrm and 0xC7) == 0x05 && nextRva + buf.getInt(p) == iatRva) {
                        error("DiscardVirtualMemory IAT address taken at 0x${(nextRva - 7).toString(16)}")
                    }
                }
            }
            return directAfter to thunks
        }

        val (directCalls, thunks) = callTargets(discardIatRva, rejectAddressTaken = true)
        val callSites = directCalls.toMutableList()
        for (thunk in thunks) {
            for (p in start until end - 5) {
                val op = bytes[p].toInt() and 0xFF
                if (op == 0xE8 || op == 0xE9) {
                    val nextRva = text.va + (p - start) + 5
                    if (nextRva + buf.getInt(p + 1) == thunk) {
                        check(op == 0xE8) { "tail-jump to DiscardVirtualMemory thunk at 0x${(nextRva - 5).toString(16)}" }
                        callSites.add(nextRva)
                    }
                }
            }
        }
        check(callSites.isNotEmpty()) { "no call sites found for DiscardVirtualMemory" }

        val (_, vaThunks) = callTargets(virtualAllocIatRva, rejectAddressTaken = false)
        val vaThunkSet = vaThunks.toSet()
        for (afterCall in callSites) {
            val off = start + (afterCall - text.va)
            var p = off
            if ((bytes[p].toInt() and 0xFF) == 0x48) p++
            check((bytes[p].toInt() and 0xFF) == 0x85 && (bytes[p + 1].toInt() and 0xFF) == 0xC0) {
                "DiscardVirtualMemory caller at 0x${afterCall.toString(16)} does not test eax"
            }
            p += 2
            val jcc = bytes[p].toInt() and 0xFF
            val (fbStart, fbEnd) = when {
                jcc == 0x74 -> {
                    val rel = bytes[p + 1].toInt()
                    check(rel > 0) { "unexpected short je at 0x${afterCall.toString(16)}" }
                    (p + 2) to (p + 2 + rel)
                }
                jcc == 0x0F && (bytes[p + 1].toInt() and 0xFF) == 0x84 -> {
                    val rel = buf.getInt(p + 2)
                    check(rel in 1..256) { "unexpected near je at 0x${afterCall.toString(16)}" }
                    (p + 6) to (p + 6 + rel)
                }
                jcc == 0x75 -> {
                    val target = p + 2 + bytes[p + 1].toInt()
                    target to minOf(end, target + 64)
                }
                jcc == 0x0F && (bytes[p + 1].toInt() and 0xFF) == 0x85 -> {
                    val target = p + 6 + buf.getInt(p + 2)
                    target to minOf(end, target + 64)
                }
                else -> error("DiscardVirtualMemory caller at 0x${afterCall.toString(16)} has no zero check after test eax")
            }
            var hasMemReset = false
            var callsVirtualAlloc = false
            for (q in fbStart until fbEnd - 4) {
                if (buf.getInt(q) == 0x00080000) hasMemReset = true
                val b0 = bytes[q].toInt() and 0xFF
                val b1 = bytes[q + 1].toInt() and 0xFF
                if (b0 == 0xFF && b1 == 0x15 && q + 6 <= fbEnd) {
                    val nextRva = text.va + (q - start) + 6
                    if (nextRva + buf.getInt(q + 2) == virtualAllocIatRva) callsVirtualAlloc = true
                }
                if (b0 == 0xE8 && q + 5 <= fbEnd) {
                    val nextRva = text.va + (q - start) + 5
                    if ((nextRva + buf.getInt(q + 1)) in vaThunkSet) callsVirtualAlloc = true
                }
            }
            check(hasMemReset && callsVirtualAlloc) {
                "DiscardVirtualMemory caller at 0x${afterCall.toString(16)} lacks VirtualAlloc(MEM_RESET) fallback"
            }
        }
    }

    private fun peChecksum(bytes: ByteArray, checksumOff: Int): Int {
        var sum = 0L
        var i = 0
        while (i < bytes.size) {
            val word = if (i == checksumOff || i == checksumOff + 2) {
                0L
            } else {
                val lo = bytes[i].toInt() and 0xFF
                val hi = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
                (lo or (hi shl 8)).toLong()
            }
            sum += word
            sum = (sum and 0xFFFFL) + (sum ushr 16)
            i += 2
        }
        sum = (sum and 0xFFFFL) + (sum ushr 16)
        return (sum + bytes.size.toLong()).toInt()
    }
}

// the Linux launcher reads the JVM arguments from a pipe in one go, which can truncate a long classpath
if (System.getProperty("os.name") == "Linux") {
    tasks.matching { it.name == "createDistributable" || it.name == "createReleaseDistributable" }.configureEach {
        val variant = if (name == "createDistributable") "main" else "main-release"
        val app = layout.buildDirectory.dir("compose/binaries/$variant/app/NetworkHelm/lib/app")
        doLast {
            val dir = app.get().asFile
            val config = dir.resolve("NetworkHelm.cfg")
            val lines = config.readLines()
            val prefix = "app.classpath=\$APPDIR/"
            val entries = lines.filter { it.startsWith(prefix) }
            if (entries.size < 2) return@doLast
            val index = dir.resolve("classpath.jar")
            val manifest = Manifest()
            manifest.mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            manifest.mainAttributes[Attributes.Name.CLASS_PATH] = entries.joinToString(" ") { entry ->
                val file = dir.resolve(entry.removePrefix(prefix))
                check(file.isFile && file != index) { "Invalid classpath entry $entry" }
                dir.toURI().relativize(file.toURI()).toASCIIString()
            }
            ZipOutputStream(index.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(JarFile.MANIFEST_NAME).apply { time = 0 })
                manifest.write(zip)
                zip.closeEntry()
            }
            val settings = lines.filterNot { it.startsWith(prefix) }.toMutableList()
            settings.add(lines.indexOf(entries.first()), prefix + index.name)
            config.writeText(settings.joinToString("\n", postfix = "\n"))
        }
    }
}

// the launcher for Windows starts itself again to put its folder on PATH, and the window belongs to that second process: a program
// that shows the window of the process it started, MobaXterm among them, finds none. The folder holds no library loaded through PATH
tasks.matching { it.name == "createDistributable" || it.name == "createReleaseDistributable" }.configureEach {
    val appDir = layout.buildDirectory.dir("compose/binaries/${if (name == "createDistributable") "main" else "main-release"}/app/NetworkHelm/app")
    val patchWin7 = legacy
    val jdkRelease = javaToolchains.launcherFor(jetBrainsRuntime).map { it.metadata.installationPath.file("release") }
    val sourceInfo = layout.buildDirectory.file("jvm-release")
    inputs.file(jdkRelease)
    outputs.file(sourceInfo)
    val bundle = appDir.map { it.asFile.parentFile.parentFile }
    doLast {
        val os = System.getProperty("os.name")
        val runtime = bundle.get().resolve(when {
            os.startsWith("Mac") -> "NetworkHelm.app/Contents/runtime/Contents/Home"
            os.startsWith("Windows") -> "NetworkHelm/runtime"
            else -> "NetworkHelm/lib/runtime"
        })
        check(runtime.resolve("legal/java.base/LICENSE").isFile) { "Missing Java license in $runtime" }
        jdkRelease.get().asFile.copyTo(sourceInfo.get().asFile, overwrite = true)
        if (!os.startsWith("Windows")) return@doLast
        val dir = appDir.get().asFile
        val config = dir.resolve("NetworkHelm.cfg")
        val text = config.readText()
        if ("win.norestart=true" !in text) {
            config.writeText(text.replace("[Application]", "[Application]${System.lineSeparator()}win.norestart=true"))
        }
        if (patchWin7) {
            check("-Dskiko.library.path=\$APPDIR" in config.readText()) { "NetworkHelm.cfg lacks -Dskiko.library.path=\$APPDIR" }
            Win7Skiko.patch(dir.resolve("skiko-windows-x64.dll"))
            dir.resolve("skiko-windows-x64.dll.NOTICE.txt").writeText(
                "NetworkHelm modified the timing and virtual memory imports in skiko-windows-x64.dll for Windows 7 and 8.\n",
            )
        }
    }
}

val developerIdIdentity = providers.environmentVariable("APPLE_DEVELOPER_ID_IDENTITY").orNull?.takeIf { it.isNotBlank() }
// -PmacAppStore leaves the image unsigned: tools/release/mac_app_store.py signs it with Apple Distribution, which Compose cannot name
val macAppStore = providers.gradleProperty("macAppStore").map { it.isEmpty() || it.toBoolean() }.getOrElse(false)
val desktopVersion = (rootProject.extra["appVersionName"] as String).substringBefore('-')

// the sandbox quarantines a library unpacked to a temporary file and dlopen hangs on it, so the store build loads them from the app
val nativeJars = configurations.runtimeClasspath.map { classpath ->
    classpath.incoming.artifactView {
        componentFilter { it is ModuleComponentIdentifier && it.group in setOf("net.java.dev.jna", "io.github.dokar3") }
    }.files
}
val macAppStoreNatives = tasks.register<Sync>("macAppStoreNatives") {
    preserve { include("luci/**") }
    from(nativeJars.map { jars -> jars.map { zipTree(it) } }) {
        include("com/sun/jna/darwin-${if (arm) "aarch64" else "x86-64"}/libjnidispatch.jnilib", "jni/macos_${if (arm) "aarch64" else "x64"}/libquickjs.dylib")
        eachFile { path = name }
        includeEmptyDirs = false
    }
    into(layout.buildDirectory.dir("appResources/macos"))
}
if (macAppStore) tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(macAppStoreNatives) }

if (System.getProperty("os.name").startsWith("Mac")) {
    val luciWeb by tasks.registering(Exec::class) {
        if (macAppStore) mustRunAfter(macAppStoreNatives)
        val source = layout.projectDirectory.file("src/macos/LuciWeb.m")
        val lib = layout.buildDirectory.file("appResources/macos/luci/libLuciWeb.dylib").get().asFile
        inputs.file(source)
        outputs.file(lib)
        commandLine(
            "xcrun", "clang", "-fobjc-arc", "-dynamiclib", "-framework", "Cocoa", "-framework", "WebKit",
            "-arch", if (arm) "arm64" else "x86_64", "-mmacosx-version-min=11.0", "-o", lib.absolutePath, source.asFile.absolutePath,
        )
    }
    tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(luciWeb) }
}

if (System.getProperty("os.name").startsWith("Linux")) {
    val luciWeb by tasks.registering(Copy::class) {
        from("src/linux/LuciWeb.py")
        into(layout.buildDirectory.dir("appResources/linux/luci"))
    }
    tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(luciWeb) }
}

if (!legacy && System.getProperty("os.name").startsWith("Windows")) {
    val version = "1.0.3537.50"
    val digest = "5ea526bbd728adda0da4d31219267e96460494a427e4894c4e09d9f320f4b9aa"
    val sdk = layout.buildDirectory.file("webview2/$version.nupkg")
    val source = layout.projectDirectory.file("src/windows/LuciWeb.cs")
    val folder = layout.buildDirectory.dir("appResources/windows/luci")
    val arch = if (arm) "arm64" else "x64"
    val offline = gradle.startParameter.isOffline
    val luciWeb by tasks.registering {
        inputs.file(source)
        inputs.property("arch", arch)
        inputs.property("sdk", digest)
        outputs.dir(folder)
        doLast {
            val archive = sdk.get().asFile
            fun verified() = archive.isFile && MessageDigest.getInstance("SHA-256").digest(archive.readBytes()).joinToString("") { "%02x".format(it) } == digest
            if (!verified()) {
                check(!offline) { "WebView2 SDK $version is missing from the offline build" }
                archive.parentFile.mkdirs()
                val url = URI("https://api.nuget.org/v3-flatcontainer/microsoft.web.webview2/$version/microsoft.web.webview2.$version.nupkg").toURL()
                url.openConnection().apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                }.getInputStream().use { input -> archive.outputStream().use { input.copyTo(it) } }
                check(verified()) { "Unexpected digest for the WebView2 SDK" }
            }
            val dir = folder.get().asFile.apply { mkdirs() }
            val core = "Microsoft.Web.WebView2.Core.dll"
            val forms = "Microsoft.Web.WebView2.WinForms.dll"
            ZipFile(archive).use { zip ->
                for (path in listOf("lib/net462/$core", "lib/net462/$forms", "build/native/$arch/WebView2Loader.dll", "LICENSE.txt")) {
                    zip.getInputStream(zip.getEntry(path)).use { input ->
                        dir.resolve(path.substringAfterLast('/')).outputStream().use { input.copyTo(it) }
                    }
                }
            }
            val csc = File(System.getenv("SystemRoot"), "Microsoft.NET/Framework64/v4.0.30319/csc.exe")
            val compiler = ProcessBuilder(
                csc.absolutePath, "/nologo", "/target:winexe", "/optimize+", "/out:LuciWeb.exe",
                "/reference:$core", "/reference:$forms", "/reference:System.Windows.Forms.dll", "/reference:System.Drawing.dll",
                source.asFile.absolutePath,
            ).directory(dir).inheritIO().start()
            check(compiler.waitFor() == 0) { "Could not build the WebView2 host" }
        }
    }
    tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(luciWeb) }
}

compose.desktop {
    application {
        mainClass = "com.vasmarfas.networkhelm.MainKt"
        javaHome = javaToolchains.launcherFor(jetBrainsRuntime).get().metadata.installationPath.asFile.absolutePath
        // --enable-native-access: JDK 25 warns at the first native call of each library, JNA and Skia among them. -Xms: Java commits the whole
        // -Xmx at the start on a machine with much memory, and a small start keeps the young generation and its pages small
        jvmArgs("-Xms32m", "-Xmx1g", "-XX:ParallelGCThreads=4", "-XX:ConcGCThreads=1", "-XX:G1PeriodicGCInterval=15000", "-XX:MaxHeapFreeRatio=30", "-XX:MinHeapFreeRatio=10", "--enable-native-access=ALL-UNNAMED")
        // Skia keeps up to 256 MB of textures on the graphics card when nothing limits it
        jvmArgs("-Dskiko.gpu.resourceCacheLimit=128M")
        // the first compiler alone: with ten windows open 50-60 MB less memory and half the processor time up to the start, the same in idle
        jvmArgs("-XX:TieredStopAtLevel=1")
        // CVE-2026-114938: the Base64 decoder of HotSpot writes past its array on x86 with AVX-512 VBMI. JBR 25 has the fix from 25.0.5.1,
        // JBR 17 of the legacy build has no release with it
        jvmArgs("-XX:-UseBASE64Intrinsics")
        // object headers of 8 bytes instead of 12. Java 17 of the legacy build has no such option, and appCds writes its archives with the same options
        if (!legacy) jvmArgs("-XX:+UseCompactObjectHeaders")
        // Windows 7 and 8 have no Direct3D 12; Skia draws in memory and Java2D puts the picture on the window, no OpenGL driver involved
        if (legacy) jvmArgs("-Dskiko.renderApi=SOFTWARE_COMPAT", "-Dnetworkhelm.legacy=true")
        if (macAppStore) {
            jvmArgs(
                "-Dnetworkhelm.store=apple",
                "-Djna.boot.library.path=\$APPDIR/resources",
                "-Djna.nounpack=true",
                "-Dcom.dokar.quickjs.library.path=\$APPDIR/resources",
            )
        }

        nativeDistributions {
            // KSafe uses sun.misc.Unsafe through JNA. Netty uses JNDI and JFR. The Java Access Bridge loads jdk.accessibility.
            // the HTTP client of synchronisation runs on java.net.http. D-Bus of the file dialog of Linux (XDG portal) reads the id of the user from jdk.security.auth
            // and the credentials of its unix socket from jdk.net
            modules("jdk.unsupported", "java.naming", "jdk.jfr", "jdk.accessibility", "java.net.http", "jdk.security.auth", "jdk.net", "jdk.zipfs")
            appResourcesRootDir.set(layout.buildDirectory.dir("appResources"))
            targetFormats(
                TargetFormat.Dmg,
                TargetFormat.Msi,
                TargetFormat.Exe,
                TargetFormat.Deb,
                TargetFormat.Rpm,
            )
            packageName = "NetworkHelm"
            packageVersion = desktopVersion
            vendor = "vasmarfas"
            description = "NetworkHelm, a client for MikroTik RouterOS and OpenWrt routers"
            licenseFile.set(rootProject.file("LICENSE"))

            windows {
                packageVersion = windowsVersion
                menuGroup = "NetworkHelm"
                shortcut = true
                perUserInstall = true
                iconFile.set(project.file("icons/networkhelm.ico"))
                upgradeUuid = "11C055CB-1DC3-4CC0-B7F4-A167C93DEDD5"
            }
            macOS {
                bundleID = "com.vasmarfas.networkhelm"
                minimumSystemVersion = "12.0"
                iconFile.set(project.file("icons/networkhelm.icns"))
                packageBuildVersion = buildNumber.toString()
                entitlementsFile.set(project.file("macos/entitlements.plist"))
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>NetworkHelm connects to routers on your network and listens for their discovery announcements.</string>
                        <key>ITSAppUsesNonExemptEncryption</key>
                        <false/>
                    """.trimIndent()
                }
                if (macAppStore) {
                    appStore = true
                    appCategory = "public.app-category.utilities"
                } else if (developerIdIdentity != null) {
                    signing {
                        sign.set(true)
                        identity.set(developerIdIdentity)
                    }
                    val appleId = System.getenv("APPLE_ID")
                    if (!appleId.isNullOrBlank()) {
                        notarization {
                            appleID.set(appleId)
                            password.set(System.getenv("APPLE_ID_PASSWORD"))
                            teamID.set(System.getenv("APPLE_TEAM_ID"))
                        }
                    }
                }
            }
            linux {
                iconFile.set(project.file("icons/networkhelm.png"))
                packageName = "networkhelm"
                appRelease = buildNumber.toString()
                menuGroup = "Network"
                rpmLicenseType = "LicenseRef-vasmarfas-Personal-1.0"
            }
        }
    }
}
