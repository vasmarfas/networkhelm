package com.vasmarfas.networkhelm.ui.connect

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.MemorySecrets
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.withDemo
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.transport.TrustKind
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// a router of the test keeps its versions between its sessions, as a real one does, and is down for a few logins after a reboot
private class Box(
    var installed: String,
    val channel: String = "stable",
    // the latest version the router found on its last check, and what its next check finds
    val known: String = "",
    val found: String = installed,
    val password: String = "",
    val tls: Boolean = false,
    val hangs: Boolean = false,
    var current: String? = null,
    var upgrade: String? = null,
) {
    var down = 0
    val ran = mutableListOf<String>()

    fun session(): DeviceSession {
        val update = mapOf("channel" to channel, "installed-version" to installed, "latest-version" to known, "status" to "")
        val board = current?.let { mapOf("routerboard" to "true", "current-firmware" to it, "upgrade-firmware" to upgrade.orEmpty()) }
        val rows = listOfNotNull("system/package/update" to listOf(Item("", update)), board?.let { "system/routerboard" to listOf(Item("", it)) }).toMap()
        val base = FakeRouter(rows = rows, version = "$installed ($channel)")
        return object : DeviceSession by base {
            override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> = flow {
                ran += "$path/$command"
                when (command) {
                    "check-for-updates" -> {
                        if (hangs) awaitCancellation()
                        val status = when (found) {
                            "" -> "ERROR: could not resolve dns name"
                            installed -> "System is already up to date"
                            else -> "New version is available"
                        }
                        emit(Item("", mapOf("latest-version" to found, "status" to status)))
                    }
                    "install" -> {
                        emit(Item("", mapOf("status" to "Downloaded 100%")))
                        installed = found
                        // the new RouterOS brings its RouterBOOT, which goes in on the next reboot after an upgrade
                        if (current != null) upgrade = found
                        down = 2
                        throw DeviceException(ErrorCategory.ConnectionLost, "the router closed the connection")
                    }
                    "reboot" -> {
                        current = upgrade
                        down = 1
                        throw DeviceException(ErrorCategory.ConnectionLost, "the router closed the connection")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class RouterVersionsTest {
    private val secrets = MemorySecrets()

    private fun services(boxes: Map<String, Box>) = Services(MemoryStorage(), MemoryTrustStore(), null, secrets) { login, policy, _ ->
        val box = boxes[login.host] ?: throw DeviceException(ErrorCategory.ConnectionLost, "no route to host")
        if (box.down > 0) {
            box.down--
            throw DeviceException(ErrorCategory.ConnectionLost, "the router does not answer")
        }
        if (box.tls && !policy.confirm(login.host, login.port, TrustKind.Tls, "4f".repeat(32), null)) {
            throw DeviceException(ErrorCategory.PermissionDenied, "${login.host}: the certificate was not accepted")
        }
        if (login.password != box.password) throw DeviceException(ErrorCategory.PermissionDenied, "invalid user name or password (6)")
        box.session()
    }

    private fun router(address: String, via: String = "") = SavedRouter(address, "admin", Access.ApiSsl, via = via)

    private fun TestScope.finish(versions: RouterVersions, start: () -> Unit) {
        start()
        advanceUntilIdle()
        assertFalse(versions.running)
    }

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    @Test
    fun theFileOfAChannelFollowsTheMajorVersionAndTheRouterWinsWithANewerVersion() {
        assertEquals("NEWESTa7.stable", newestFile("7.24.1 (stable)", "stable"))
        assertEquals("NEWEST6.long-term", newestFile("6.48.6", "long-term"))
        assertNull(newestFile("8.1", "stable"))
        assertNull(newestFile("7.24.1", "../stable"))
        assertNull(newestFile("7.24.1", null))
        assertEquals("7.25.2", newestVersion("7.25.2 1764000000\n"))
        assertNull(newestVersion("<html>"))
        assertEquals("7.26rc2", latestOf("7.26rc1", "7.26rc2"))
        assertEquals("7.26rc1", latestOf("7.26rc1", "7.26beta3"))
        assertEquals("7.25.2", latestOf("7.25.2", null))
        assertEquals(VersionState.Available, verdict("7.26beta3", "7.26rc1"))
        assertEquals(VersionState.Current, verdict("7.26", "7.26rc1"))
        assertEquals(VersionState.Unknown, verdict("7.24.1", null))
    }

    @Test
    fun aCheckReadsEveryRouterInASessionOfItsOwnAndAsksTheSiteOnceForAChannel() = runTest {
        val boxes = mapOf(
            "192.0.2.1" to Box("7.24.1"),
            "192.0.2.2" to Box("7.25.2"),
            "192.0.2.3" to Box("6.48.6", channel = "long-term"),
            "192.0.2.4" to Box("7.26beta3", channel = "testing", known = "7.26rc2"),
            "192.0.2.5" to Box("7.24.1", password = "right"),
            "192.0.2.6" to Box("7.24.1", tls = true),
            "192.0.2.8" to Box("7.20.4"),
        )
        val files = mapOf("NEWESTa7.stable" to "7.25.2 1764000000\n", "NEWEST6.long-term" to "6.49.23 1760000000\n", "NEWESTa7.testing" to "7.26rc1 1765000000\n")
        val asked = mutableListOf<String>()
        val versions = RouterVersions(services(boxes), this) { file ->
            asked += file
            files[file]
        }
        val routers = boxes.keys.map { router(it) } + router("192.0.2.9") + router("10.0.0.7", via = "192.0.2.1")
        finish(versions) { versions.check(routers) }

        fun of(address: String) = versions.of(routers.first { it.address == address })
        assertEquals(RouterVersion(VersionState.Available, "7.24.1", "stable", "x86_64", "7.25.2"), of("192.0.2.1"))
        assertEquals(VersionState.Current, of("192.0.2.2")?.state)
        assertEquals("6.49.23", of("192.0.2.3")?.latest)
        assertEquals(VersionState.Available, of("192.0.2.3")?.state)
        assertEquals("7.26rc2", of("192.0.2.4")?.latest)
        assertEquals(VersionState.Denied, of("192.0.2.5")?.state)
        assertEquals(VersionState.Untrusted, of("192.0.2.6")?.state)
        assertEquals(VersionState.Unreachable, of("192.0.2.9")?.state)
        assertEquals(VersionState.Through, of("10.0.0.7")?.state)
        assertEquals(files.keys.sorted(), asked.sorted())
        assertTrue(boxes.values.all { it.ran.isEmpty() }, "the site answered, so no router checks by itself")

        // a failed check keeps the versions read before
        boxes.getValue("192.0.2.8").down = 1
        finish(versions) { versions.check(listOf(router("192.0.2.8"))) }
        assertEquals(RouterVersion(VersionState.Unreachable, "7.20.4", "stable", "x86_64", "7.25.2", "the router does not answer"), versions.of(router("192.0.2.8")))
    }

    @Test
    fun withoutTheSiteEachRouterChecksItsChannelItself() = runTest {
        val boxes = mapOf("192.0.2.1" to Box("7.24.1", found = "7.25.2"), "192.0.2.2" to Box("7.24.1", found = ""))
        val versions = RouterVersions(services(boxes), this, newest = null)
        finish(versions) { versions.check(boxes.keys.map { router(it) }) }
        assertEquals(VersionState.Available, versions.of(router("192.0.2.1"))?.state)
        assertEquals("7.25.2", versions.of(router("192.0.2.1"))?.latest)
        assertEquals(listOf("system/package/update/check-for-updates"), boxes.getValue("192.0.2.1").ran)
        assertEquals(RouterVersion(VersionState.Unknown, "7.24.1", "stable", "x86_64", null, "ERROR: could not resolve dns name"), versions.of(router("192.0.2.2")))
    }

    @Test
    fun anUpdateInstallsAndShowsTheNewVersionOnceTheRouterIsBackFromTheReboot() = runTest {
        val box = Box("7.24.1", found = "7.25.2")
        val versions = RouterVersions(services(mapOf("192.0.2.1" to box)), this, newest = null)
        val router = router("192.0.2.1")
        finish(versions) { versions.update(listOf(router), firmware = true) }
        assertEquals(RouterVersion(VersionState.Current, "7.25.2", "stable", "x86_64", "7.25.2"), versions.of(router))
        assertEquals(listOf("system/package/update/check-for-updates", "system/package/update/install"), box.ran)

        // a router on the newest version is left as it is
        finish(versions) { versions.update(listOf(router), firmware = false) }
        assertEquals(RouterVersion(VersionState.Current, "7.25.2", "stable", "x86_64", "7.25.2"), versions.of(router))
        assertEquals(1, box.ran.count { it.endsWith("/install") })
    }

    @Test
    fun theFirmwareOfARouterBoardGoesInWithOneMoreReboot() = runTest {
        val board = Box("7.24.1", found = "7.25.2", current = "7.24.1", upgrade = "7.24.1")
        val versions = RouterVersions(services(mapOf("192.0.2.1" to board)), this, newest = null)
        finish(versions) { versions.update(listOf(router("192.0.2.1")), firmware = true) }
        assertEquals(VersionState.Current, versions.of(router("192.0.2.1"))?.state)
        assertEquals("7.25.2", board.current)
        assertEquals(listOf("check-for-updates", "install", "upgrade", "reboot"), board.ran.map { it.substringAfterLast('/') })
    }

    @Test
    fun aStoppedRunLeavesTheRouterItWasReadingStopped() = runTest {
        val versions = RouterVersions(services(mapOf("192.0.2.1" to Box("7.24.1", hangs = true))), this, newest = null)
        versions.check(listOf(router("192.0.2.1")))
        advanceTimeBy(1_000)
        assertEquals(VersionState.Checking, versions.of(router("192.0.2.1"))?.state)
        versions.stop()
        advanceUntilIdle()
        assertEquals(VersionState.Stopped, versions.of(router("192.0.2.1"))?.state)
        assertFalse(versions.running)
    }

    @Test
    fun theWindowChecksTheDemoRouterAndUpdatesItInPlace() = runDesktopComposeUiTest(1280, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking {
            saved.save(SavedRouter("routeros.demo", "demo", Access.RestSsl, "Demo", "hAP ax2"))
            saved.save(SavedRouter("192.0.2.7", "admin", Access.ApiSsl, "Office", "behind the demo", via = "routeros.demo"))
        }
        val services = Services(storage, MemoryTrustStore(), null, secrets).withDemo()
        val asked = mutableListOf<String>()
        setContent {
            val scope = rememberCoroutineScope()
            val versions = remember {
                RouterVersions(services, scope) { file ->
                    asked += file
                    if (file == "NEWESTa7.stable") "7.25.2 1764000000\n" else null
                }
            }
            NetworkHelmTheme(dark = true) { RouterVersionsDialog(versions, saved, TableLayouts(storage)) {} }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("routeros.demo")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("versions-check").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Update available")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Through a jump host", substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertEquals(listOf("NEWESTa7.stable"), asked)
        picture("router-versions")

        onNodeWithText("routeros.demo").performClick()
        onNodeWithTag("versions-update").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Routers to update: 1", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("7.25.2")).fetchSemanticsNodes().size >= 2)
        picture("router-versions-confirm")
        onNodeWithText("Update").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Up to date")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("7.25.2")).fetchSemanticsNodes().size >= 2, "the installed and the latest version are both the new one")
        picture("router-versions-updated")
    }
}
