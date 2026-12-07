package com.vasmarfas.networkhelm.ui.connect

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.MemorySecrets
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.sshHome
import com.vasmarfas.networkhelm.app.sshKeyKey
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.files.FileExchange
import com.vasmarfas.networkhelm.ui.files.LocalFile
import com.vasmarfas.networkhelm.ui.files.LocalFileExchange
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class ConnectSshImportTest {

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    private fun SkikoComposeUiTest.show(services: Services, saved: SavedRouters, exchange: FileExchange) {
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } }
            }
        }
    }

    private fun SkikoComposeUiTest.importedAs(text: String) {
        onNodeWithTag("import-ssh").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theHostsOfTheSshConfigOfTheComputerComeInWithTheirHopsAndKeysOnce() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val home = Files.createTempDirectory("nh-ssh").toFile()
        try {
            val ssh = File(home, ".ssh")
            File(ssh, "config.d").mkdirs()
            File(ssh, "config").writeText(
                """
                Include config.d/*
                Host bastion
                  HostName 192.0.2.50
                  Port 2222
                  IdentityFile ~/.ssh/id_rd_test
                Host db
                  HostName 10.0.0.9
                  ProxyJump bastion
                Host chr
                  HostName 192.0.2.80
                Host *
                  User rd-test
                """.trimIndent(),
            )
            File(ssh, "config.d/10-lab").writeText("Host lab\n  HostName 10.0.0.20\n  ProxyJump admin@192.0.2.60:2201\n")
            File(ssh, "id_rd_test").writeText("rd-test key")
            val storage = MemoryStorage()
            val saved = SavedRouters(storage)
            val secrets = MemorySecrets()
            runBlocking { saved.save(SavedRouter("192.0.2.80", "rd-test", Access.ApiSsl, comment = "CHR")) }
            val services = Services(storage, MemoryTrustStore(), null, secrets, sshHome = sshHome(home, "local"))
            val exchange = object : FileExchange {
                override suspend fun pick(): List<LocalFile> = error("the file of the computer is taken without a dialog")
                override suspend fun save(name: String, bytes: ByteArray) = false
            }
            show(services, saved, exchange)
            importedAs("Imported: 5, skipped: 0")
            assertEquals(
                setOf(
                    SavedRouter("192.0.2.60:2201", "admin", Access.Ssh),
                    SavedRouter("10.0.0.20", "rd-test", Access.Ssh, comment = "lab", via = "192.0.2.60:2201"),
                    SavedRouter("192.0.2.50:2222", "rd-test", Access.Ssh, comment = "bastion"),
                    SavedRouter("10.0.0.9", "rd-test", Access.Ssh, comment = "db", via = "192.0.2.50:2222"),
                    // a router saved before keeps its protocol and comment
                    SavedRouter("192.0.2.80", "rd-test", Access.ApiSsl, comment = "CHR"),
                ),
                saved.routers.value.toSet(),
            )
            val key = sshKeyKey("192.0.2.50:2222", "rd-test")
            assertEquals("id_rd_test:" + Base64.encode("rd-test key".encodeToByteArray()), runBlocking { secrets.get(key) })
            picture("connect-ssh-import")

            File(ssh, "config.d/20-more").writeText("Host extra\n  HostName 192.0.2.90\n")
            val chosen = "id_mine:" + Base64.encode("mine".encodeToByteArray())
            runBlocking { secrets.put(key, chosen) }
            importedAs("Imported: 6, skipped: 0")
            assertEquals(6, saved.routers.value.size)
            assertEquals(SavedRouter("192.0.2.90", "rd-test", Access.Ssh, comment = "extra"), saved.routers.value.single { it.address == "192.0.2.90" })
            assertEquals(chosen, runBlocking { secrets.get(key) })
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun aPickedConfigComesInWithoutTheFilesItNames() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        val services = Services(storage, MemoryTrustStore(), null, secrets)
        val config = "Include more\nHost db\n  HostName 192.0.2.9\n  User rd-test\n  IdentityFile ~/.ssh/id_rd_test\nHost web\n  HostName 192.0.2.10\n"
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile("config") { config.encodeToByteArray() })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        show(services, saved, exchange)
        importedAs("Imported: 2, skipped: 0")
        // the account of this computer is not known here, the user types it at the login
        assertEquals(setOf(SavedRouter("192.0.2.9", "rd-test", Access.Ssh, comment = "db"), SavedRouter("192.0.2.10", "", Access.Ssh, comment = "web")), saved.routers.value.toSet())
        assertNull(runBlocking { secrets.get(sshKeyKey("192.0.2.9", "rd-test")) })
    }
}
