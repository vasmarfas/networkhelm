package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.update.ReleaseAsset
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdatesTest {
    private val url = "https://github.com/vasmarfas/networkhelm/releases"
    private val apk = "NetworkHelm-99.0.0.apk"
    private val digest = "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val listing = """[
        {"tag_name":"v99.0.0","html_url":"$url/tag/v99.0.0","assets":[
            {"name":"$apk","browser_download_url":"$url/download/v99.0.0/$apk","size":3,"digest":"$digest"}]},
        {"tag_name":"v99.1.0-rc1","html_url":"$url/tag/v99.1.0-rc1","prerelease":true}
    ]"""

    @Test
    fun aStoreAlwaysBlocksTheInstallerAndSwitchingChannelsReusesTheListing() = runBlocking {
        var requests = 0
        var installs = 0
        val installer = object : AppInstaller {
            override fun file(version: String) = apk
            override suspend fun install(asset: ReleaseAsset, progress: (Int) -> Unit): InstallResult {
                installs++
                return InstallResult.Opened
            }
        }
        val storage = MemoryStorage()
        val settings = AppSettings(storage)
        fun updates(store: Store?) = AppUpdates(Services(storage, MemoryTrustStore(), null, store = store, installer = installer, releases = {
            requests++
            listing
        }), settings)
        val direct = updates(null)
        direct.check()
        direct.select(false)
        assertEquals(apk, direct.asset?.name)
        direct.install()
        assertEquals(InstallResult.Opened, direct.result)
        direct.select(true)
        assertEquals("99.1.0-rc1", direct.latest?.version)
        val reloaded = AppSettings(storage)
        reloaded.load()
        assertEquals(true, reloaded.current.testingUpdates)
        assertNull(direct.asset)
        assertEquals(1, requests)
        direct.select(false)
        for (store in Store.entries) {
            val client = updates(store)
            client.check()
            client.check(manual = true)
            client.select(true)
            assertNull(client.latest)
            assertFalse(client.failed)
            assertNull(client.asset)
            client.install()
        }
        assertEquals(false, settings.current.testingUpdates)
        assertEquals(1, requests)
        assertEquals(1, installs)
    }

    @Test
    fun disablingAutomaticChecksStillAllowsAnExplicitCheck() = runBlocking {
        val storage = MemoryStorage()
        val settings = AppSettings(storage)
        settings.change { it.copy(checkUpdates = false) }
        var requests = 0
        val client = AppUpdates(Services(storage, MemoryTrustStore(), null, releases = {
            requests++
            listing
        }), settings)
        client.check()
        assertEquals(0, requests)
        client.check(manual = true)
        assertEquals(1, requests)
        assertTrue(client.latest != null)
    }

    @Test
    fun onlyPlayChecksTheStoreAndRespectsDisabledStartupChecks() = runBlocking {
        val storage = MemoryStorage()
        val settings = AppSettings(storage)
        val play = object : PlayUpdates {
            var checks = 0
            override val status = PlayStatus.Idle
            override val percent: Int? = null
            override val versionCode: Int? = null
            override fun check() { checks++ }
            override fun start() = error("Unexpected update")
            override fun complete() = error("Unexpected restart")
        }
        fun client(store: Store?) = AppUpdates(Services(storage, MemoryTrustStore(), null, store = store, playUpdates = play), settings)
        for (store in listOf(null, Store.RuStore, Store.Apple, Store.Microsoft)) client(store).check(manual = true)
        settings.change { it.copy(checkUpdates = false) }
        val updates = client(Store.Play)
        updates.check()
        assertEquals(0, play.checks)
        updates.check(manual = true)
        assertEquals(1, play.checks)
    }

    @Test
    fun corruptedTruncatedAndLongDownloadsAreRejected() = runBlocking {
        val asset = ReleaseAsset(apk, url, 3, digest)
        suspend fun copy(text: String) = copyVerified(text.byteInputStream(), ByteArrayOutputStream(), asset) {}
        assertTrue(copy("abc"))
        assertFalse(copy("xxx"))
        assertFalse(copy("ab"))
        assertFalse(copy("abcd"))
    }

    @Test
    fun anIntelAppUnderRosettaUpdatesToTheNativeMacBuild() {
        assertEquals("macos-arm64.dmg", macSuffix(false) { true })
        assertEquals("macos-arm64.dmg", macSuffix(true) { error("Unexpected Rosetta check") })
        assertEquals("macos-x64.dmg", macSuffix(false) { false })
        assertEquals("macos-x64.dmg", macSuffix(false) { throw UnsatisfiedLinkError() })
        assertEquals("macos-x64.dmg", macSuffix(false) { throw SecurityException() })
    }

    @Test
    fun windowsKeepsTheInstallerAndArchitecture() {
        assertEquals("windows.msi", windowsSuffix(false, false, false, false))
        assertEquals("windows-setup.exe", windowsSuffix(false, false, false, true))
        assertEquals("windows-legacy-setup.exe", windowsSuffix(false, true, false, true))
        assertEquals("windows-arm64-portable.zip", windowsSuffix(true, false, true, false))
    }
}
