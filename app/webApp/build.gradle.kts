import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpack
import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenExec
import java.security.MessageDigest

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        binaries.executable()
    }

    js {
        browser()
        binaries.executable()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":app:shared"))

            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
        }
    }
}

tasks.withType<KotlinWebpack>().configureEach {
    if (name.endsWith("ProductionWebpack")) sourceMaps = false
}

// The default passes depend on whether the wasm file already exists at configuration time.
if (System.getProperty("os.name").startsWith("Windows")) {
    tasks.withType<BinaryenExec>().configureEach {
        val common = binaryenArguments.get().takeWhile { it != "--closed-world" && !it.startsWith("-O") }
        binaryenArguments.set(common + listOf("--closed-world", "-O2", "-Oz"))
    }
}

// both builds carry skiko inside them and fetch its wasm by the hashed name, so its plain copies from the JavaScript build are never asked for
val bundleExcludes = arrayOf(
    "*.map", "composeResources/com.composables.composeunstyled_platformtheme.generated.resources/**",
    "skiko.wasm", "skiko.mjs", "skikod8.mjs", "js-reexport-symbols.mjs",
)

// the app stores byte offsets into the translation files
fun Sync.versionWebFiles(compatibility: Boolean) {
    val targets = if (compatibility) listOf("index.html", "webApp.js") else listOf("index.html")
    filesMatching(targets) {
        val root = file.parentFile
        val digest = MessageDigest.getInstance("SHA-256")
        val scripts = if (compatibility) listOf("originJsWebApp.js", "originWasmWebApp.js") else listOf("webApp.js")
        for (script in scripts) digest.update(root.resolve(script).readBytes())
        val strings = root.resolve("composeResources").walk().filter { it.extension == "cvr" }.sortedBy { it.path }
        for (resource in strings) digest.update(resource.readBytes())
        val revision = digest.digest().take(12).joinToString("") { "%02x".format(it) }
        if (name == "index.html") {
            filter { line -> line.replace("<head>", """<head><meta name="nh-build" content="$revision">""")
                .replace("'webApp.js'", "'webApp.js?v=$revision'") }
        } else {
            filter { line -> line.replace("WebApp.js\"", "WebApp.js?v=$revision\"") }
        }
    }
}

// both builds side by side: WebAssembly where the browser has WebAssembly GC, JavaScript where it has not
tasks.register<Sync>("webAppBundle") {
    from(tasks.named("composeCompatibilityBrowserDistribution"))
    versionWebFiles(compatibility = true)
    exclude(*bundleExcludes)
    into(layout.buildDirectory.dir("bundle"))
}

// the router keeps the page in its flash, so its package takes the WebAssembly build alone and leaves out 21 MB of the JavaScript one
val webAppWasmBundle = tasks.register<Sync>("webAppWasmBundle") {
    from(tasks.named("wasmJsBrowserDistribution"))
    versionWebFiles(compatibility = false)
    exclude(*bundleExcludes)
    into(layout.buildDirectory.dir("bundle-wasm"))
}

tasks.register<Tar>("openWrtPackage") {
    from(webAppWasmBundle) { into("www/networkhelm") }
    from("openwrt/networkhelm.json") { into("usr/share/rpcd/acl.d") }
    from("openwrt/networkhelm") {
        into("usr/libexec/rpcd")
        filePermissions { unix("755") }
    }
    compression = Compression.GZIP
    archiveFileName.set("networkhelm-openwrt-${rootProject.extra["appVersionName"]}.tar.gz")
    destinationDirectory.set(layout.buildDirectory.dir("openwrt"))
}

tasks.register<Sync>("pagesBundle") {
    val version = rootProject.extra["appVersionName"].toString()
    val head = """    <meta name="networkhelm-mode" content="standalone">
    <meta name="theme-color" content="#14202b">
    <link rel="manifest" href="manifest.webmanifest">
    <link rel="apple-touch-icon" href="pwa-192.png">
"""
    val tail = """    <script type="application/javascript">
        if ('serviceWorker' in navigator) window.addEventListener('load', () => navigator.serviceWorker.register('sw.js'));
    </script>
"""
    from(tasks.named("webAppBundle"))
    from("pages")
    // the page of the downloads answers at /download and /downloads
    from("pages/download.html") { rename { "downloads.html" } }
    filesMatching("index.html") {
        filter { line ->
            when (line.trim()) {
                "</head>" -> head + line
                "</body>" -> tail + line
                else -> line
            }
        }
    }
    filesMatching("sw.js") { filter { it.replace("@VERSION@", version) } }
    into(layout.buildDirectory.dir("pages"))
}
