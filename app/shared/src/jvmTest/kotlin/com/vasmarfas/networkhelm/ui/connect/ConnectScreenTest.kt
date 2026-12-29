package com.vasmarfas.networkhelm.ui.connect

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import com.vasmarfas.networkhelm.App
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.AppSettings
import com.vasmarfas.networkhelm.app.DeviceKind
import com.vasmarfas.networkhelm.app.LocalAppSettings
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.app.MemorySecrets
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.RefusingStorage
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.app.Secrets
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.passwordKey
import com.vasmarfas.networkhelm.app.snmpPrivacyKey
import com.vasmarfas.networkhelm.app.sshKeyKey
import com.vasmarfas.networkhelm.app.sshPassphraseKey
import com.vasmarfas.networkhelm.discovery.Found
import com.vasmarfas.networkhelm.discovery.MndpAnnouncement
import com.vasmarfas.networkhelm.discovery.MndpSighting
import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.SafeModeKind
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.api.ApiTrapException
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.Login
import com.vasmarfas.networkhelm.session.SafeMode
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.keep
import com.vasmarfas.networkhelm.session.stage
import com.vasmarfas.networkhelm.snmp.AuthProtocol
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.transport.TrustKind
import com.vasmarfas.networkhelm.ui.files.FileExchange
import com.vasmarfas.networkhelm.ui.files.LocalFile
import com.vasmarfas.networkhelm.ui.files.LocalFileExchange
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.LocalWindowKeys
import com.vasmarfas.networkhelm.ui.kit.WindowKeys
import com.vasmarfas.networkhelm.ui.kit.touchTarget
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import com.vasmarfas.networkhelm.ui.theme.TouchMetrics
import com.vasmarfas.networkhelm.winbox.WinBoxSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.charset.Charset
import java.util.Locale
import javax.imageio.ImageIO
import javax.net.ssl.SSLHandshakeException
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ConnectScreenTest {

    private class Router(override val device: DeviceInfo) : DeviceSession {
        override val capabilities = Capabilities(true, true, true, SafeModeKind.ApiSession, terminal = false, files = false, export = true)
        override suspend fun describe(path: MenuPath): MenuSchema = error("not used")
        override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = emptyFlow()
        override suspend fun get(path: MenuPath, id: String?, properties: List<String>?): Item? = null
        override suspend fun count(path: MenuPath, filter: Filter?) = 0
        override suspend fun add(path: MenuPath, values: Map<String, String>) = error("not used")
        override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) = Unit
        override suspend fun remove(path: MenuPath, ids: List<String>) = Unit
        override suspend fun move(path: MenuPath, ids: List<String>, before: String?) = Unit
        override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> = emptyFlow()
        override suspend fun export(path: MenuPath) = ""
        override val safeMode: SafeMode? = null
        override val ssh: SshSession? = null
        override fun close() = Unit
    }

    private val router = Router(DeviceInfo(Platform.RouterOs, "rd-test", "7.26", "x86_64", "CHR", setOf("routeros"), setOf("read", "write")))

    private fun neighbor(identity: String, mac: String, ip: String, port: String) = MndpSighting(
        ip,
        MndpAnnouncement(mac, identity, "7.26 (stable)", "MikroTik", 3600, null, "CHR", port, ip, null, emptyMap()),
    )

    private val neighbors = flowOf(
        neighbor("rd-test-a", "02:00:00:00:00:01", "192.0.2.11", "ether1"),
        neighbor("rd-test-a", "02:00:00:00:00:02", "198.51.100.11", "ether2"),
        neighbor("rd-test-b", "02:00:00:00:00:03", "192.0.2.12", "bridge1"),
    )

    private fun SkikoComposeUiTest.picture(name: String) {
        val directory = File("build/screenshots").also { it.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

    @Test
    fun headerButtonsHaveTheSameCenter() = runDesktopComposeUiTest(1300, 780) {
        val storage = MemoryStorage()
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        setContent {
            NetworkHelmTheme {
                ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage),
                    onFleet = {}, onAssistant = {}) { _, _, _ -> }
            }
        }
        val centers = listOf("assistant-open", "fleet-open", "tools", "about", "settings").map {
            onNodeWithTag(it).fetchSemanticsNode().boundsInRoot.center.y
        }
        assertTrue(centers.max() - centers.min() <= 1f, centers.toString())
        picture("login-header")
    }

    @Test
    fun thePageOnARouterOpensItsOwnUbusLogin() {
        for ((access, url) in listOf(Access.OpenWrtUbus to "http://192.0.2.1:8080", Access.OpenWrtUbusSsl to "https://[2001:db8::1]")) {
            runDesktopComposeUiTest(900, 700) {
                val storage = MemoryStorage()
                val local = SavedRouter(url.substringAfter("://"), "monitor", access)
                val services = Services(storage, MemoryTrustStore(), null, pageRouter = local)
                setContent {
                    NetworkHelmTheme {
                        ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> }
                    }
                }
                onNodeWithTag("page-router").assertTextEquals(url)
                onNodeWithText("OpenWrt").assertIsDisplayed()
                onNodeWithTag("user").assertTextContains("monitor")
                for (tag in listOf("platform", "protocol", "port", "ssh-key", "via")) onNodeWithTag(tag).assertDoesNotExist()
            }
        }
    }

    @Test
    fun thePhoneHeaderKeepsAllFiveActionsTogether() {
        for (width in listOf(320, 360, 393, 412)) runDesktopComposeUiTest(width, 800) {
            val storage = MemoryStorage()
            val services = Services(storage, MemoryTrustStore(), null, standalone = true)
            setContent {
                NetworkHelmTheme(dark = true) {
                    CompositionLocalProvider(LocalCompact provides true) {
                        TouchMetrics(touchTarget) {
                            ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage),
                                onFleet = {}, onAssistant = {}) { _, _, _ -> }
                        }
                    }
                }
            }
            picture("login-web-$width")
            val buttons = listOf("assistant-open", "fleet-open", "tools", "about", "settings").map {
                onNodeWithTag(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            }
            assertTrue(buttons.all { it.width >= 40f && it.height >= 40f }, "$width $buttons")
            assertTrue(buttons.zipWithNext().all { (left, right) -> left.right + 4f <= right.left && left.top == right.top }, "$width $buttons")
            onNodeWithTag("ssh-key").assertDoesNotExist()
            onNodeWithTag("ssh-passphrase").assertDoesNotExist()
        }
    }

    @Test
    fun aPhoneShowsConnectBeforeTheGroupAndComment() = runDesktopComposeUiTest(360, 800) {
        val locale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.ENGLISH)
            val storage = MemoryStorage()
            val services = Services(storage, MemoryTrustStore(), null, connectTcp8291 = { _, _, _, _, _, _, _ -> router })
            setContent {
                NetworkHelmTheme {
                    CompositionLocalProvider(LocalCompact provides true) {
                        ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage),
                            onFleet = {}, onAssistant = {}) { _, _, _ -> }
                    }
                }
            }
            val connect = onNodeWithText("Connect").assertIsDisplayed().fetchSemanticsNode()
            assertTrue(connect.boundsInRoot.height >= connect.size.height - 0.5f)
            picture("login-phone-actions")
            val comment = onNodeWithTag("connect-comment").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
            assertTrue(comment.boundsInRoot.top > onNodeWithText("Connect").fetchSemanticsNode().boundsInRoot.bottom)
        } finally {
            Locale.setDefault(locale)
        }
    }

    @Test
    fun aNewCertificateIsAskedAboutAndTheSessionOpens() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val trust = MemoryTrustStore()
        var opened: DeviceSession? = null
        var asked = 0
        val services = Services(MemoryStorage(), trust, neighbors) { login, policy, _ ->
            asked++
            assertEquals("192.0.2.1", login.host)
            assertEquals(8729, login.port)
            if (!policy.confirm(login.host, login.port, TrustKind.Tls, "4f".repeat(32), null)) error("declined")
            router
        }
        setContent {
            NetworkHelmTheme(dark = true) {
                ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { session, _, _ -> opened = session }
            }
        }
        onNodeWithTag("address").performTextInput("192.0.2.1")
        onNodeWithTag("password").performTextInput("secret")
        picture("connect-dark")
        onNodeWithText("Connect").performClick()
        waitUntil { onAllNodes(hasTestTag("trust")).fetchSemanticsNodes().isNotEmpty() }
        picture("connect-trust")
        onNodeWithText("Trust").performClick()
        waitUntil { opened != null }
        assertEquals(1, asked)
        assertEquals("4f".repeat(32), runBlocking { trust.get("192.0.2.1", 8729, TrustKind.Tls) })
    }

    @Test
    fun aCsvFileFillsTheSavedListAndItsPasswordsComeBack() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        val services = Services(storage, MemoryTrustStore(), null, secrets) { _, _, _ -> router }
        val csv = "address;user;password;group;comment\n192.0.2.21;rd-test;\"p;w\";Лаборатория;CHR\nnot an address;admin;;;\n"
        var picks = 0
        val exchange = object : FileExchange {
            override suspend fun pick() = if (picks++ == 0) emptyList() else listOf(LocalFile("routers.csv") { csv.encodeToByteArray() })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("import").performClick()
        waitForIdle()
        assertTrue(onAllNodes(hasText("Imported", substring = true)).fetchSemanticsNodes().isEmpty(), "a cancelled dialog reports nothing")
        onNodeWithTag("import").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Imported: 1, skipped: 1")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf(SavedRouter("192.0.2.21", "rd-test", group = "Лаборатория", comment = "CHR")), saved.routers.value)
        assertEquals("p;w", runBlocking { secrets.get(passwordKey("192.0.2.21", "rd-test")) })

        onNodeWithText("192.0.2.21").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("password") and hasText("\u2022".repeat(3))).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("p;w")).fetchSemanticsNodes().isEmpty())
        onNodeWithContentDescription("Show the value").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("password") and hasText("p;w")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aCsvOfExcelComesInWithItsCyrillic() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        val utf8 = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "address;group\n192.0.2.22;Офис\n".encodeToByteArray()
        val cp1251 = "address;group\n192.0.2.23;Склад\n".toByteArray(Charset.forName("windows-1251"))
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile("utf8.csv") { utf8 }, LocalFile("cp1251.csv") { cp1251 })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("import").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Imported: 2, skipped: 0")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(setOf("Офис", "Склад"), saved.routers.value.map { it.group }.toSet())
    }

    @Test
    fun aCsvChangesOnlyItsOwnColumnsOfARouterSavedBefore() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking { saved.save(SavedRouter("192.0.2.24", "rd-test", Access.Api, "Лаборатория", "old", ApiEncoding.Windows1251, via = "192.0.2.1")) }
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile("routers.csv") { "address,user,comment\n192.0.2.24,rd-test,new\n".encodeToByteArray() })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("import").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Imported: 1, skipped: 0")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf(SavedRouter("192.0.2.24", "rd-test", Access.Api, "Лаборатория", "new", ApiEncoding.Windows1251, via = "192.0.2.1")), saved.routers.value)
    }

    @Test
    fun anEmptyPasswordCellOfACsvLeavesTheStoredPasswordAsItIs() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        runBlocking {
            saved.save(SavedRouter("192.0.2.25", "rd-test"))
            secrets.put(passwordKey("192.0.2.25", "rd-test"), "rd-test-stored")
        }
        val services = Services(storage, MemoryTrustStore(), null, secrets) { _, _, _ -> router }
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile("routers.csv") { "address,user,password,comment\n192.0.2.25,rd-test,,new\n".encodeToByteArray() })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("import").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Imported: 1, skipped: 0")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("new", saved.routers.value.single().comment)
        assertEquals("rd-test-stored", runBlocking { secrets.get(passwordKey("192.0.2.25", "rd-test")) })
    }

    private fun SkikoComposeUiTest.pickWinBox(
        saved: SavedRouters,
        secrets: MemorySecrets,
        sessions: List<WinBoxSession>,
        compact: Boolean = false,
        button: String = "import",
        name: String = "Addresses.cdb",
    ) {
        val book = byteArrayOf(0x0D, 0xF0.toByte(), 0x1D, 0xC0.toByte())
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, secrets, readWinBoxBook = { bytes -> sessions.takeIf { bytes.contentEquals(book) } }) { _, _, _ -> router }
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile(name) { book })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange, LocalCompact provides compact) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag(button).apply { if (compact) performScrollTo() }.performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("winbox-import")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun anAddressBookOfWinBoxOpenedAsAConfigurationIsImported() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        pickWinBox(SavedRouters(MemoryStorage()), MemorySecrets(), winBoxSessions, button = "open-file", name = "addresses.WBX")
        onNodeWithTag("winbox-ok").assertTextEquals("Import (3)")
    }

    private val winBoxSessions = listOf(
        WinBoxSession("192.0.2.31:8292", "rd-test", "s3cret", "Лаборатория", "CHR", ""),
        WinBoxSession("02:00:00:00:00:09", "admin", "", "", "", "198.51.100.5"),
        WinBoxSession("02:00:00:00:00:0A", "", "", "", "", ""),
        WinBoxSession("not an address", "x", "", "", "", ""),
    )

    @Test
    fun anAddressBookOfWinBoxComesInWithItsPasswords() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val saved = SavedRouters(MemoryStorage())
        val secrets = MemorySecrets()
        pickWinBox(saved, secrets, winBoxSessions)
        picture("connect-winbox-import")
        onNodeWithTag("winbox-row-2").assertIsOn()
        onNodeWithTag("winbox-row-3").assertDoesNotExist()
        onNodeWithTag("winbox-ok").assertTextEquals("Import (3)")
        onNodeWithTag("winbox-ok").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Imported: 3, skipped: 1")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(
            listOf(
                SavedRouter("02:00:00:00:00:0A", "admin", Access.MacTelnet),
                SavedRouter("198.51.100.5", "admin", Access.Tcp8291),
                SavedRouter("192.0.2.31:8292", "rd-test", Access.Tcp8291, "Лаборатория", "CHR"),
            ),
            saved.routers.value,
        )
        assertEquals("s3cret", runBlocking { secrets.get(passwordKey("192.0.2.31:8292", "rd-test")) })
        assertEquals(null, runBlocking { secrets.get(passwordKey("198.51.100.5", "admin")) })
    }

    @Test
    fun aSessionOfWinBoxThatIsUntickedStaysOut() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val saved = SavedRouters(MemoryStorage())
        val secrets = MemorySecrets()
        pickWinBox(saved, secrets, winBoxSessions)
        onNodeWithTag("winbox-row-0").performClick()
        onNodeWithTag("winbox-row-0").assertIsOff()
        onNodeWithTag("winbox-ok").assertTextEquals("Import (2)")
        onNodeWithTag("winbox-ok").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Imported: 2, skipped: 2")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("02:00:00:00:00:0A", "198.51.100.5"), saved.routers.value.map { it.address })
        assertEquals(null, runBlocking { secrets.get(passwordKey("192.0.2.31:8292", "rd-test")) })
    }

    @Test
    fun thePasswordsOfWinBoxStayOutWhenTheirBoxIsUnticked() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val saved = SavedRouters(MemoryStorage())
        val secrets = MemorySecrets()
        pickWinBox(saved, secrets, winBoxSessions)
        onNodeWithTag("winbox-passwords").assertIsOn().performClick()
        onNodeWithTag("winbox-passwords").assertIsOff()
        onNodeWithTag("winbox-ok").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Imported: 3, skipped: 1")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(3, saved.routers.value.size)
        assertEquals(null, runBlocking { secrets.get(passwordKey("192.0.2.31:8292", "rd-test")) })
    }

    @Test
    fun aBookOfWinBoxWithoutPasswordsHasTheirBoxOff() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        pickWinBox(SavedRouters(MemoryStorage()), MemorySecrets(), listOf(WinBoxSession("192.0.2.31", "rd-test", "", "", "", "")))
        onNodeWithTag("winbox-passwords").assertIsOff().assertIsNotEnabled()
        onNodeWithText("The book keeps no passwords.").assertExists()
    }

    @Test
    fun theBoxInTheHeaderTicksAndUnticksAllSessionsOfWinBox() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        pickWinBox(SavedRouters(MemoryStorage()), MemorySecrets(), winBoxSessions)
        onNodeWithTag("winbox-all").assertIsOn().performClick()
        onNodeWithTag("winbox-all").assertIsOff()
        onNodeWithTag("winbox-row-1").assertIsOff()
        onNodeWithTag("winbox-ok").assertTextEquals("Import (0)").assertIsNotEnabled()
        onNodeWithTag("winbox-all").performClick()
        onNodeWithTag("winbox-row-1").assertIsOn()
        onNodeWithTag("winbox-ok").assertTextEquals("Import (3)").assertIsEnabled()
    }

    @Test
    fun aRouterOfTheListStartsUntickedAndTakesTheGroupAndPasswordOfWinBox() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val saved = SavedRouters(MemoryStorage())
        runBlocking { saved.save(SavedRouter("192.0.2.31:8292", "rd-test", Access.Api, "old")) }
        val secrets = MemorySecrets()
        runBlocking { secrets.put(passwordKey("192.0.2.31:8292", "rd-test"), "old-secret") }
        pickWinBox(saved, secrets, winBoxSessions.take(1))
        onNodeWithTag("winbox-row-0").assertIsOff()
        onNodeWithText("In the list").assertExists()
        onNodeWithTag("winbox-ok").assertTextEquals("Import (0)").assertIsNotEnabled()
        onNodeWithTag("winbox-row-0").performClick()
        onNodeWithTag("winbox-ok").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Imported: 1, skipped: 0")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf(SavedRouter("192.0.2.31:8292", "rd-test", Access.Api, "Лаборатория", "CHR")), saved.routers.value)
        assertEquals("s3cret", runBlocking { secrets.get(passwordKey("192.0.2.31:8292", "rd-test")) })
    }

    @Test
    fun theSessionsOfWinBoxFitAPhoneInTwoLines() = runDesktopComposeUiTest(400, 800) {
        Locale.setDefault(Locale.ENGLISH)
        pickWinBox(SavedRouters(MemoryStorage()), MemorySecrets(), winBoxSessions, compact = true)
        picture("connect-winbox-import-phone")
        onNodeWithTag("winbox-row-0").assertIsOn()
        onNodeWithText("rd-test", substring = true).assertExists()
        onNodeWithTag("winbox-ok").assertTextEquals("Import (3)")
    }

    @Test
    fun cancellingTheChoiceOfWinBoxSavesNothing() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val saved = SavedRouters(MemoryStorage())
        val secrets = MemorySecrets()
        pickWinBox(saved, secrets, winBoxSessions)
        onNodeWithTag("winbox-cancel").performClick()
        onNodeWithTag("winbox-import").assertDoesNotExist()
        assertTrue(saved.routers.value.isEmpty())
        assertEquals(null, runBlocking { secrets.get(passwordKey("192.0.2.31:8292", "rd-test")) })
    }

    @Test
    fun aFileOfWinBoxThatIsNoBookIsNamedAsTheProblem() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets(), readWinBoxBook = { null }) { _, _, _ -> router }
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile("Addresses.cdb") { byteArrayOf(1, 2, 3) })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("import").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("not an address book of WinBox", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(saved.routers.value.isEmpty())
    }

    @Test
    fun aFileTheSystemDoesNotGiveIsNamedAsTheProblemOfTheImportTheKeyAndTheConfiguration() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        var picks = 0
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile("file${++picks}") { throw IOException("Access is denied") })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } }
            }
        }
        fun told(file: String) = waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("$file could not be read: Access is denied")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("import").performClick()
        told("file1")
        onNodeWithText("Choose").performClick()
        told("file2")
        onNodeWithTag("open-file").performClick()
        told("file3")
    }

    @Test
    fun aHugeFileIsNotReadAndTheScreenSaysWhy() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        var read = false
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(
                LocalFile("disk.img", 64L * 1024 * 1024) {
                    read = true
                    ByteArray(0)
                },
            )
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("import").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("disk.img could not be read: it is larger than 32.0 MiB")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("open-file").performClick()
        waitForIdle()
        assertFalse(read, "the file is not read")
    }

    @Test
    fun savedFilterFollowsTheViewAndSearchesDisplayedValuesOnly() = runDesktopComposeUiTest(1600, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking {
            saved.save(SavedRouter("192.0.2.41:2222", "viewer", Access.Ssh, "West/Office", "Склад"))
            saved.save(SavedRouter("192.0.2.42", "hidden-key-1234", Access.Opnsense, "East"))
        }
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        val tables = TableLayouts(storage)
        setContent {
            NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), tables) { _, _, _ -> } }
        }
        onNodeWithTag("address").performClick().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
        val filter = onNodeWithTag("saved-filter")
        filter.assertIsFocused()
        for (text in listOf("2222", " VIEWER ", "west/off", "скЛАД", "linux", "ssh only")) {
            filter.performTextClearance()
            filter.performTextInput(text)
            onNodeWithText("192.0.2.41:2222").assertIsDisplayed()
            onNodeWithText("192.0.2.42").assertDoesNotExist()
            onNodeWithText("1 / 2").assertIsDisplayed()
        }
        filter.performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithTag("table").assertIsFocused()
        onNodeWithTag("saved-tree").performClick()
        onNodeWithTag("tree-filter").assertTextContains("ssh only")
        onNodeWithTag("tree-filter").performClick().performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithTag("tree-rows").assertIsFocused()
        onNodeWithTag("tree-router-192.0.2.41:2222").assertIsDisplayed()
        onNodeWithTag("tree-router-192.0.2.42").assertDoesNotExist()
        onNodeWithTag("tree-filter").performTextClearance()
        onNodeWithTag("tree-filter").performTextInput("hidden-key")
        onNodeWithText("Nothing matches the filter").assertIsDisplayed()
        onNodeWithTag("tree-filter").performKeyInput { pressKey(Key.DirectionDown) }.assertIsFocused()
        onNodeWithTag("saved-tree").performClick()
        onNodeWithTag("table-empty").assertIsDisplayed()
        filter.performClick().performKeyInput { pressKey(Key.Escape) }
        onNodeWithText("192.0.2.42").assertIsDisplayed()
        onNodeWithTag("saved-clear").assertDoesNotExist()
    }

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun ctrlFFindsASavedConnectionThoughNothingHasTheFocus() = runDesktopComposeUiTest(1200, 800) {
        val keys = WindowKeys()
        lateinit var shell: Shell
        setContent {
            val scope = rememberCoroutineScope()
            shell = remember { Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), scope) }
            CompositionLocalProvider(LocalWindowKeys provides keys) { App(shell) }
        }
        fun find() = runOnIdle { keys.dispatch(KeyEvent(Key.F, KeyEventType.KeyDown, isCtrlPressed = true)) }
        waitUntil(timeoutMillis = 5_000) { shell.guideShown }
        assertFalse(find(), "the guide of the first start is over the lists")
        onNodeWithTag("guide-skip").performClick()
        waitUntil(timeoutMillis = 5_000) { !shell.guideShown }
        onNodeWithTag("saved-filter").assertIsNotFocused()
        assertTrue(find())
        onNodeWithTag("saved-filter").assertIsFocused()
    }

    @Test
    fun aPhoneCanFilterSavedCardsAndClearTheQuery() = runDesktopComposeUiTest(360, 800) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking {
            saved.save(SavedRouter("192.0.2.41", "viewer", comment = "Printer"))
            saved.save(SavedRouter("192.0.2.42", "viewer", comment = "Server"))
        }
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        val tables = TableLayouts(storage)
        setContent {
            CompositionLocalProvider(LocalCompact provides true) {
                NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), tables) { _, _, _ -> } }
            }
        }
        onRoot().performTouchInput { swipeUp() }
        waitForIdle()
        val controls = listOf("saved-tree", "saved-groups", "import", "import-ssh", "export").map {
            onNodeWithTag(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        assertTrue(controls.zipWithNext().all { (left, right) -> left.right <= right.left && left.top == right.top })
        onNodeWithTag("saved-filter").assertIsDisplayed().performTextInput("print")
        picture("saved-filter-phone")
        onNodeWithText("Address 192.0.2.41").assertIsDisplayed()
        onNodeWithText("Address 192.0.2.42").assertDoesNotExist()
        onNodeWithTag("saved-clear").performClick()
        onNodeWithText("Address 192.0.2.42").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun savedSearchOpensFoldedGroupsWithoutChangingTheirLayout() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking {
            storage.write("tables.json", """{"connect/saved":{"categories":true,"folded":["West"]}}""")
            saved.save(SavedRouter("192.0.2.41", "viewer", group = "West", comment = "Printer"))
            saved.save(SavedRouter("192.0.2.42", "viewer", group = "East", comment = "Server"))
        }
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        val tables = TableLayouts(storage)
        setContent {
            LaunchedEffect(tables) { tables.keep() }
            NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), tables) { _, _, _ -> } }
        }
        waitUntil(timeoutMillis = 5_000) { tables["connect/saved"]?.folded == listOf("West") }
        onNodeWithText("192.0.2.41").assertDoesNotExist()
        onNodeWithText("192.0.2.42").performClick()
        onNodeWithTag("saved-filter").performTextInput("printer")
        onNodeWithText("192.0.2.41").assertIsDisplayed()
        picture("saved-filter")
        onNodeWithText("Remove").assertDoesNotExist()
        onNodeWithTag("saved-clear").performClick()
        onNodeWithText("192.0.2.41").assertDoesNotExist()
        onNode(hasText("192.0.2.42") and !hasSetTextAction()).assertIsDisplayed()
        assertEquals(listOf("West"), tables["connect/saved"]?.folded)
    }

    @Test
    fun theSavedListUpdatesBothLabelsWhenTheProtocolChanges() = runDesktopComposeUiTest(1900, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        val tables = TableLayouts(storage)
        setContent {
            NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), tables) { _, _, _ -> } }
        }
        waitForIdle()
        val host = SavedRouter("192.0.2.41", "rd-test", Access.Ssh)
        runBlocking { saved.save(host) }
        onNodeWithText("Linux / SSH host").assertIsDisplayed()
        onNodeWithText("SSH only (22)").assertIsDisplayed()
        runBlocking { saved.save(host.copy(protocol = Access.Vyos)) }
        onNodeWithText("VyOS").assertIsDisplayed()
        onNodeWithText("HTTP API with a key (443)").assertIsDisplayed()
        onNodeWithText("SSH only (22)").assertDoesNotExist()
    }

    @Test
    fun theSavedListComesBackSortedAsItWasLeftEvenWhenItsLayoutIsReadLate() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking {
            storage.write("tables.json", """{"connect/saved":{"sort":[{"column":"comment","ascending":true}]}}""")
            saved.save(SavedRouter("192.0.2.41", "rd-test", comment = "b-office"))
            saved.save(SavedRouter("192.0.2.42", "rd-test", comment = "a-home"))
        }
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        val tables = TableLayouts(storage)
        setContent {
            LaunchedEffect(tables) { tables.keep() }
            NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), tables) { _, _, _ -> } }
        }
        fun top(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
        waitUntil(timeoutMillis = 5_000) { (top("a-home") ?: Float.MAX_VALUE) < (top("b-office") ?: -1f) }
    }

    @Test
    fun aSortPickedInTheSavedListStaysForTheNextStart() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking {
            saved.save(SavedRouter("192.0.2.41", "rd-test", comment = "b-office"))
            saved.save(SavedRouter("192.0.2.42", "rd-test", comment = "a-home"))
        }
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        var start by mutableIntStateOf(0)
        setContent {
            key(start) {
                val tables = remember { TableLayouts(storage) }
                LaunchedEffect(tables) { tables.keep() }
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), tables) { _, _, _ -> } }
            }
        }
        fun top(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
        fun homeFirst() = (top("a-home") ?: Float.MAX_VALUE) < (top("b-office") ?: -1f)
        waitUntil(timeoutMillis = 5_000) { top("a-home") != null && !homeFirst() }
        onNode(hasText("Comment") and hasAnyAncestor(hasTestTag("table"))).performClick()
        waitUntil(timeoutMillis = 5_000) { homeFirst() }
        waitUntil(timeoutMillis = 5_000) { runBlocking { storage.read("tables.json") }.orEmpty().contains("comment") }
        runOnIdle { start++ }
        waitForIdle()
        waitUntil(timeoutMillis = 5_000) { homeFirst() }
    }

    @Test
    fun anSshKeyIsRememberedWithThePasswordAndGoesToTheLogin() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        var login: RouterOsLogin? = null
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile("id_ed25519") { "rd-test key".encodeToByteArray() })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        val services = Services(storage, MemoryTrustStore(), null, secrets) { given, _, _ ->
            login = given
            router
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("address").performTextInput("192.0.2.41")
        onNodeWithTag("password").performTextInput("rd-test")
        onNodeWithText("Choose").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("id_ed25519")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Remember the password").performClick()
        onNodeWithTag("encoding").performClick()
        onAllNodes(hasText("Windows-1251")).onLast().performClick()
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        assertEquals("rd-test key", login?.sshKey?.decodeToString())
        assertEquals(ApiEncoding.Windows1251, login?.encoding)
        waitUntil(timeoutMillis = 5_000) { runBlocking { secrets.get(sshKeyKey("192.0.2.41", "admin")) } != null }
        assertEquals("id_ed25519:" + Base64.encode("rd-test key".encodeToByteArray()), runBlocking { secrets.get(sshKeyKey("192.0.2.41", "admin")) })
        assertTrue(onAllNodes(hasTestTag("ssh-passphrase")).fetchSemanticsNodes().isEmpty(), "a key in the clear has no passphrase")
    }

    @Test
    fun anOpenedSavedRouterWaitsForItsStoredPassword() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        runBlocking {
            saved.save(SavedRouter("192.0.2.45", "rd-test", Access.ApiSsl))
            secrets.put(passwordKey("192.0.2.45", "rd-test"), "rd-test-stored")
        }
        var login: RouterOsLogin? = null
        val services = Services(storage, MemoryTrustStore(), null, secrets) { given, _, _ ->
            login = given
            router
        }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.45")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("192.0.2.45").performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { login != null }
        assertEquals("rd-test-stored", login?.password)
    }

    @Test
    fun aStoredPasswordTheStoreDidNotGiveStaysInItAfterALoginWithATypedOne() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val kept = MemorySecrets()
        val secrets = object : Secrets by kept {
            override suspend fun get(key: String): String? = throw IllegalStateException("the keyring is locked")
        }
        runBlocking {
            saved.save(SavedRouter("192.0.2.49", "rd-test", Access.ApiSsl))
            kept.put(passwordKey("192.0.2.49", "rd-test"), "rd-test-stored")
        }
        var login: RouterOsLogin? = null
        val services = Services(storage, MemoryTrustStore(), null, secrets) { given, _, _ ->
            login = given
            router
        }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.49")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("192.0.2.49").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("The password store did not answer: the keyring is locked")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("password").performTextInput("rd-test-typed")
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        waitForIdle()
        assertEquals("rd-test-typed", login?.password)
        assertEquals("rd-test-stored", runBlocking { kept.get(passwordKey("192.0.2.49", "rd-test")) })
    }

    @Test
    fun aStoredPasswordThatWasReadLeavesTheStoreOnceItsBoxIsUnticked() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        runBlocking {
            saved.save(SavedRouter("192.0.2.50", "rd-test", Access.ApiSsl))
            secrets.put(passwordKey("192.0.2.50", "rd-test"), "rd-test-stored")
        }
        var login: RouterOsLogin? = null
        val services = Services(storage, MemoryTrustStore(), null, secrets) { given, _, _ ->
            login = given
            router
        }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.50")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("192.0.2.50").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("password") and hasText("\u2022".repeat("rd-test-stored".length))).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Remember the password").performClick()
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        waitForIdle()
        assertEquals("rd-test-stored", login?.password)
        assertNull(runBlocking { secrets.get(passwordKey("192.0.2.50", "rd-test")) })
    }

    @Test
    fun theListsStandBesideAWideFormAndUnderItKeepTheirPlaceAsTheFormGrows() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val settings = AppSettings(storage)
        runBlocking {
            saved.save(SavedRouter("192.0.2.47", "rd-test", Access.ApiSsl))
            saved.save(SavedRouter("192.0.2.48", "rd-test", Access.Api))
        }
        var reached: String? = null
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        setContent {
            CompositionLocalProvider(LocalSettings provides settings.current, LocalAppSettings provides settings) {
                NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, address, _ -> reached = address } }
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.48")).fetchSemanticsNodes().isNotEmpty() }
        fun field() = onNodeWithTag("address").fetchSemanticsNode().boundsInRoot
        // the filled address field holds the same text, the row of the list does not take input
        val cell = hasText("192.0.2.48") and !hasSetTextAction()
        fun row() = onNode(cell).fetchSemanticsNode().boundsInRoot
        assertTrue(row().left > field().right, "beside the form: ${row()} and ${field()}")

        onNodeWithTag("lists-place").performClick()
        waitUntil(timeoutMillis = 5_000) { settings.current.listsBelow }
        waitForIdle()
        assertTrue(row().top > field().bottom, "under the form: ${row()} and ${field()}")

        // the plain API adds the encoding and a warning to the form, which scrolls in its own part
        val before = row()
        onNode(cell).performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("encoding")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(before.top, row().top)

        onNode(cell).performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 5_000) { reached != null }
        assertEquals("192.0.2.48", reached)
    }

    @Test
    fun theBarUnderTheFormTakesItsPlaceFromTheSettingsThatAreReadAfterTheFirstFrame() = runDesktopComposeUiTest(900, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        runBlocking { AppSettings(storage).change { it.copy(connectSplit = 140f) } }
        val settings = AppSettings(storage)
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        var screen by mutableIntStateOf(0)
        setContent {
            CompositionLocalProvider(LocalSettings provides settings.current, LocalAppSettings provides settings) {
                NetworkHelmTheme { key(screen) { ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } } }
            }
        }
        fun bar() = onNodeWithTag("split-bar").fetchSemanticsNode().boundsInRoot.top
        val before = bar()
        runBlocking { settings.load() }
        waitUntil(timeoutMillis = 5_000) { bar() != before }
        waitForIdle()
        val after = bar()
        // a screen that opens once the settings are read stands as the one that waited for them
        runOnIdle { screen++ }
        waitForIdle()
        assertEquals(after, bar())
    }

    @Test
    fun savingOverAConnectionWaitsForConfirmationBeforeChangingItsPassword() = runDesktopComposeUiTest(1600, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        val old = SavedRouter("192.0.2.46", "admin", Access.Ssh, comment = "direct")
        val key = passwordKey(old.address, old.user)
        runBlocking {
            saved.save(old)
            secrets.put(key, "old")
        }
        val services = Services(storage, MemoryTrustStore(), null, secrets) { _, _, _ -> router }
        setContent { NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } } }
        onNodeWithText(old.address).performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("password") and hasText("\u2022".repeat(3))).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("password").performTextClearance()
        onNodeWithTag("password").performTextInput("changed")
        onNodeWithTag("connect-comment").performTextInput(" 2")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("replace-saved")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Cancel").performClick()
        assertEquals(old, saved.routers.value.single())
        assertEquals("old", runBlocking { secrets.get(key) })
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("replace-saved")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("replace-saved").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { secrets.get(key) } == "changed" }
        assertEquals("direct 2", saved.routers.value.single().comment)
    }

    @Test
    fun draggingTheSavedCommentToTheFrontKeepsTheGroupLayout() = runDesktopComposeUiTest(1600, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val tables = TableLayouts(storage)
        runBlocking { saved.save(SavedRouter("192.0.2.46", "viewer", group = "West", comment = "direct")) }
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        setContent { NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), tables) { _, _, _ -> } } }
        onNodeWithTag("saved-groups").performClick()
        onNode(hasText("Comment") and hasAnyAncestor(hasTestTag("table"))).performMouseInput {
            moveTo(center)
            press()
            repeat(8) { moveBy(Offset(-40f, 0f)) }
            release()
        }
        waitUntil(timeoutMillis = 5_000) { tables["connect/saved"]?.columns?.firstOrNull() == "comment" }
        assertTrue(tables["connect/saved"]?.categories == true)
        assertTrue(tables["connect/saved"]?.sort.isNullOrEmpty())
        onNodeWithTag("new-connection").performClick()
        assertTrue(onNodeWithText("direct").fetchSemanticsNode().positionInRoot.x < onNodeWithText("192.0.2.46").fetchSemanticsNode().positionInRoot.x)
    }

    @Test
    fun newClearsTheSelectedConnectionAndGroupChoicesIncludeParentFolders() = runDesktopComposeUiTest(1600, 900) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val old = SavedRouter("192.0.2.46", "viewer", Access.Ssh, "West/Office", "direct")
        runBlocking { saved.save(old) }
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        setContent { NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } } }
        onNodeWithText(old.address).performClick()
        onNodeWithTag("address").assertTextContains(old.address)
        onNodeWithTag("new-connection").performClick()
        onNodeWithTag("address").assertTextContains("")
        onNodeWithTag("user").assertTextContains("admin")
        onNodeWithTag("connect-comment").assertTextContains("")
        onNodeWithText("Remove").assertDoesNotExist()
        onNodeWithTag("address").performTextInput("192.0.2.47")
        onNodeWithContentDescription("Variants").performClick()
        onNodeWithText("West").performClick()
        onNodeWithTag("connect-group").assertTextContains("West")
        onNodeWithContentDescription("Variants").performClick()
        onNodeWithText("No group").performClick()
        onNodeWithTag("connect-group").assertTextContains("")
        onNodeWithContentDescription("Variants").performClick()
        onNodeWithText("West").performClick()
        onNodeWithTag("connect-group").performTextInput("/New")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.size == 2 }
        assertEquals("West/New", saved.routers.value.single { it.address == "192.0.2.47" }.group)
        assertTrue(old in saved.routers.value)
    }

    @Test
    fun aRemovedRouterTakesItsButtonAndPasswordWithIt() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        runBlocking {
            saved.save(SavedRouter("192.0.2.46", "rd-test", Access.ApiSsl))
            secrets.put(passwordKey("192.0.2.46", "rd-test"), "rd-test-stored")
        }
        val services = Services(storage, MemoryTrustStore(), null, secrets) { _, _, _ -> router }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.46")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("192.0.2.46").performClick()
        onNodeWithText("Remove").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.isEmpty() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Remove")).fetchSemanticsNodes().isEmpty() }
        waitUntil(timeoutMillis = 5_000) { runBlocking { secrets.get(passwordKey("192.0.2.46", "rd-test")) } == null }
    }

    @Test
    fun aSavedListThatCannotBeWrittenIsToldAsTheProblemAndStaysAsItWas() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = RefusingStorage(SavedRouters.FILE)
        val saved = SavedRouters(storage)
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("192.0.2.51")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("routers.json is used by another process", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(saved.routers.value.isEmpty())
    }

    @Test
    fun theListsMoveUnderTheFormThoughTheSettingsCannotBeWritten() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = RefusingStorage("settings.json")
        val settings = AppSettings(storage)
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ -> router }
        setContent {
            CompositionLocalProvider(LocalSettings provides settings.current, LocalAppSettings provides settings) {
                NetworkHelmTheme { ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("lists-place").performClick()
        waitUntil(timeoutMillis = 5_000) { storage.refusals == 1 }
        waitForIdle()
        assertTrue(settings.current.listsBelow)
        onNodeWithTag("split-bar").assertExists()
    }

    @Test
    fun anEncryptedKeyAsksForItsPassphrase() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val secrets = MemorySecrets()
        var login: RouterOsLogin? = null
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile("id_rsa") { "-----BEGIN ENCRYPTED PRIVATE KEY-----\nrd-test\n-----END ENCRYPTED PRIVATE KEY-----\n".encodeToByteArray() })
            override suspend fun save(name: String, bytes: ByteArray) = false
        }
        val services = Services(storage, MemoryTrustStore(), null, secrets) { given, _, _ ->
            login = given
            router
        }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("address").performTextInput("192.0.2.42")
        assertTrue(onAllNodes(hasTestTag("ssh-passphrase")).fetchSemanticsNodes().isEmpty(), "no key, no passphrase")
        onNodeWithText("Choose").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("ssh-passphrase")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("ssh-passphrase").performTextInput("rd-test phrase")
        onNodeWithText("Remember the password").performClick()
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        assertEquals("rd-test phrase", login?.sshPassphrase)
        waitUntil(timeoutMillis = 5_000) { runBlocking { secrets.get(sshPassphraseKey("192.0.2.42", "admin")) } == "rd-test phrase" }
    }

    @Test
    fun theSshAgentGoesToTheLoginAndStaysWithTheSavedRouter() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        var login: RouterOsLogin? = null
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets(), sshAgent = true) { given, _, _ ->
            login = given
            router
        }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("192.0.2.42")
        onNodeWithTag("ssh-agent").performClick()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.isNotEmpty() }
        assertTrue(saved.routers.value.single().agent)
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        assertEquals(true, login?.sshAgent)
    }

    @Test
    fun opnsenseUsesTheKeyAndSecretFromTheApiFile() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        var login: Login? = null
        val services = Services(storage, MemoryTrustStore(), null, secrets, connectLogin = { given, _ ->
            login = given
            router
        })
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("platform").performClick()
        onAllNodes(hasText("OPNsense")).onLast().performClick()
        onNodeWithText("REST with an API key (443)").assertExists()
        onNodeWithText("API key").assertExists()
        onNodeWithText("API secret").assertExists()
        onNodeWithText("key= and secret=", substring = true).assertExists()
        onNodeWithTag("address").performTextInput("192.0.2.43")
        onNodeWithTag("user").performTextInput("rd-test-key")
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Enter both the API key and API secret", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertNull(login)
        onNodeWithTag("password").performTextInput("rd-test-secret")
        onNodeWithText("Remember the API secret").performClick()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { secrets.get(passwordKey("192.0.2.43", "rd-test-key")) } == "rd-test-secret" }
        assertEquals(Access.Opnsense, saved.routers.value.single().protocol)
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        val auth = login as Login.Opnsense
        assertEquals("rd-test-key", auth.key)
        assertEquals("rd-test-secret", auth.secret)
        picture("connect-opnsense")
    }

    @Test
    fun pfsenseOffersAnApiKeyWithoutAUserAndAnExplicitLocalLogin() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        val logins = mutableListOf<Login.Pfsense>()
        val services = Services(storage, MemoryTrustStore(), null, secrets, connectLogin = { given, _ ->
            logins += given as Login.Pfsense
            router
        })
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("192.0.2.44")
        onNodeWithTag("password").performTextInput("rd-other-password")
        onNodeWithTag("platform").performClick()
        onAllNodes(hasText("pfSense")).onLast().performClick()
        onNodeWithTag("user").assertDoesNotExist()
        onNodeWithText("API key").assertExists()
        onNodeWithText("System / REST API / Keys", substring = true).assertExists()
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Enter the pfSense API key", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("password").performTextInput("rd-test-api")
        onNodeWithText("Remember the API key").performClick()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { secrets.get(passwordKey("192.0.2.44", "")) } == "rd-test-api" }
        assertEquals("", saved.routers.value.single().user)
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { logins.isNotEmpty() }
        assertEquals("", logins.single().user)
        assertEquals("rd-test-api", logins.single().secret)
        picture("connect-pfsense-key")

        onNodeWithText("Local account").performClick()
        onNodeWithText("Password").assertExists()
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Enter a local username", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("user").performTextInput("operator")
        onNodeWithTag("password").performTextInput("rd-local-password")
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { logins.size == 2 }
        assertEquals("operator", logins.last().user)
        assertEquals("rd-local-password", logins.last().secret)
        picture("connect-pfsense-local")
    }

    @Test
    fun savedFirewallProfilesKeepTheirLoginMethodsAndNeverReuseAKeyAsAPassword() = runBlocking {
        val storage = MemoryStorage()
        val secrets = MemorySecrets()
        val services = Services(storage, MemoryTrustStore(), null, secrets)
        val state = ConnectState(services, SavedRouters(storage), this, TrustQuestions())
        val host = "192.0.2.45"
        secrets.put(passwordKey(host, ""), "rd-api-key")
        secrets.put(passwordKey(host, "operator"), "rd-local-password")
        secrets.put(passwordKey(host, "rd-key-id"), "rd-api-secret")
        state.fill(SavedRouter(host, "", Access.Pfsense)).join()
        assertTrue(state.pfsenseKey)
        assertEquals("rd-api-key", state.password.text.toString())
        state.fill(SavedRouter(host, "operator", Access.Pfsense)).join()
        assertFalse(state.pfsenseKey)
        assertEquals("rd-local-password", state.password.text.toString())
        state.fill(SavedRouter(host, "rd-key-id", Access.Opnsense)).join()
        assertEquals("rd-key-id", state.user.text.toString())
        assertEquals("rd-api-secret", state.password.text.toString())
        state.pick(Access.ApiSsl)
        assertEquals("admin", state.user.text.toString())
        assertTrue(state.password.text.isEmpty())
        assertFalse(state.remember)
    }

    @Test
    fun switchingAuthWhileUnlockingAPfsenseKeyIgnoresTheOldResult() = runBlocking {
        val storage = MemoryStorage()
        val started = CompletableDeferred<Unit>()
        val unlocked = CompletableDeferred<String>()
        val secrets = object : Secrets by MemorySecrets() {
            override suspend fun get(key: String): String? {
                if (!key.startsWith("password/")) return null
                started.complete(Unit)
                return unlocked.await()
            }
        }
        val services = Services(storage, MemoryTrustStore(), null, secrets)
        val state = ConnectState(services, SavedRouters(storage), this, TrustQuestions())
        val reading = state.fill(SavedRouter("192.0.2.46", "", Access.Pfsense))
        started.await()
        state.usePfsenseKey(false)
        state.usePfsenseKey(true)
        unlocked.complete("rd-old-api")
        reading.join()
        assertTrue(state.password.text.isEmpty())
        assertFalse(state.remember)
        state.password.setTextAndPlaceCursorAtEnd("rd-first\nrd-second")
        state.save()
        assertEquals<Problem?>(Problem.Firewall.ApiKey, state.problem)
    }

    @Test
    fun aNewRouterHasADefaultAddressAndSnmpKeepsTheSshHop() = runBlocking {
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets())
        val state = ConnectState(services, saved, this, TrustQuestions())
        assertEquals("192.168.88.1", state.fullAddress())
        assertTrue(state.address.text.isEmpty())
        state.port.setTextAndPlaceCursorAtEnd("8335")
        assertEquals("192.168.88.1:8335", state.fullAddress())
        state.pick(Access.MacTelnet)
        assertEquals("", state.fullAddress())
        state.pick(Access.Snmp)
        assertEquals("", state.fullAddress())
        val hop = "192.0.2.12:2202"
        saved.save(SavedRouter(hop, "operator", Access.Ssh))
        state.pickVia(hop, false)
        for (access in listOf(Access.Snmp, Access.Snmp3, Access.SwOs, Access.Tcp8291, Access.ApiSsl)) {
            state.pick(access)
            assertEquals(hop, state.via)
            assertEquals("", state.fullAddress())
        }
        state.pick(Access.Snmp3)
        state.fillAddress("192.0.2.44:1161")
        state.save()
        val profile = saved.routers.value.single { it.protocol == Access.Snmp3 }
        assertEquals(hop, profile.via)
        state.pickVia("", false)
        state.fill(profile).join()
        assertEquals(hop, state.via)
        assertEquals("192.0.2.44:1161", state.fullAddress())
        assertFalse(profile.canJump)
        state.password.setTextAndPlaceCursorAtEnd("test-auth")
        state.privacy.setTextAndPlaceCursorAtEnd("test-privacy")
        state.pick(Access.ApiSsl)
        assertTrue(state.password.text.isEmpty())
        assertTrue(state.privacy.text.isEmpty())
        assertEquals(hop, state.via)
    }

    @Test
    fun missingSnmpReplyNamesThePortOfTheAgent() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets(), connectLogin = { _, _ ->
            throw DeviceException(ErrorCategory.ConnectionLost, "timeout")
        })
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } } }
        onNodeWithTag("platform").performClick()
        onAllNodes(hasText("Other device: SNMP, UPnP")).onLast().performClick()
        onNodeWithTag("address").performTextInput("192.0.2.44:1161")
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("problem")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("problem").assertTextContains("UDP port 1161", substring = true)
    }

    @Test
    fun aUserOfSnmpV3GoesWithItsProtocolsAndPrivacyPassword() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        var login: Login? = null
        val services = Services(storage, MemoryTrustStore(), null, secrets, connectLogin = { given, _ ->
            login = given
            router
        })
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("platform").performClick()
        onAllNodes(hasText("Other device: SNMP, UPnP")).onLast().performClick()
        onNodeWithTag("protocol").performClick()
        onAllNodes(hasText("SNMP v3 (UDP 161)")).onLast().performClick()
        onNodeWithTag("address").performTextInput("192.0.2.44")
        onNodeWithTag("user").performTextClearance()
        onNodeWithTag("user").performTextInput("rd-test")
        onNodeWithTag("snmp-privacy").assertDoesNotExist()
        onNodeWithTag("password").performTextInput("rd-test-auth")
        onNodeWithTag("snmp-auth").performClick()
        onAllNodes(hasText("MD5")).onLast().performClick()
        onNodeWithText("Without a privacy password", substring = true).assertExists()
        onNodeWithTag("snmp-privacy").performTextInput("rd-test-privacy")
        onNodeWithText("Without a privacy password", substring = true).assertDoesNotExist()
        onNodeWithText("Remember the password").performClick()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { secrets.get(snmpPrivacyKey("192.0.2.44", "rd-test")) } == "rd-test-privacy" }
        assertEquals(AuthProtocol.Md5, saved.routers.value.single().snmpAuth)
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        val user = (login as Login.Snmp).user
        assertEquals(listOf("rd-test", "Md5", "rd-test-auth", "Aes", "rd-test-privacy"), listOf(user?.name, "${user?.auth}", user?.authPassword, "${user?.priv}", user?.privPassword))
        picture("connect-snmp3")
    }

    @Test
    fun aRouterIsReachedThroughASavedOne() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking {
            saved.save(SavedRouter("192.0.2.1", "rd-test", Access.Ssh))
            saved.save(SavedRouter("192.0.2.70", "rd-test", via = "192.0.2.99"))
        }
        var connected = false
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { _, _, _ ->
            connected = true
            router
        }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("192.0.2.60")
        onNodeWithTag("via").performClick()
        onNodeWithText("192.0.2.1, ProxyJump (ssh -J)").performClick()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.any { it.address == "192.0.2.60" } }
        assertEquals("192.0.2.1", saved.routers.value.single { it.address == "192.0.2.60" }.via)

        onNodeWithText("192.0.2.70").performClick()
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("192.0.2.99, the router to go through, is not in the saved list")).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(connected)
    }

    @Test
    fun theBookGoesOutSealedAndComesBackWithItsPasswords() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        val secrets = MemorySecrets()
        val key = passwordKey("192.0.2.31", "rd-test")
        runBlocking {
            saved.save(SavedRouter("192.0.2.31", "rd-test", comment = "CHR"))
            secrets.put(key, "rd-test-password")
        }
        val files = mutableListOf<ByteArray>()
        val exchange = object : FileExchange {
            override suspend fun pick() = listOf(LocalFile("networkhelm-routers.json") { files.single() })
            override suspend fun save(name: String, bytes: ByteArray): Boolean {
                files += bytes
                return true
            }
        }
        val services = Services(storage, MemoryTrustStore(), null, secrets) { _, _, _ -> router }
        setContent {
            CompositionLocalProvider(LocalFileExchange provides exchange) {
                NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } }
            }
        }
        onNodeWithTag("export").performClick()
        onNodeWithTag("master").performTextInput("rd-test-master")
        onNodeWithTag("master-repeat").performTextInput("rd-test-master")
        picture("connect-book-export")
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 10_000) { files.isNotEmpty() }
        val text = files.single().decodeToString()
        assertTrue("networkhelm-book-1" in text && "rd-test-password" !in text && "192.0.2.31" !in text, "the file is sealed")

        runBlocking {
            saved.remove(saved.routers.value.single())
            secrets.delete(key)
        }
        onNodeWithTag("import").performClick()
        onNodeWithTag("master").performTextInput("wrong")
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("The master password does not open this file")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("import").performClick()
        onNodeWithTag("master").performTextInput("rd-test-master")
        onNodeWithText("OK").performClick()
        waitUntil(timeoutMillis = 10_000) { saved.routers.value.isNotEmpty() }
        assertEquals(listOf(SavedRouter("192.0.2.31", "rd-test", comment = "CHR")), saved.routers.value)
        assertEquals("rd-test-password", runBlocking { secrets.get(key) })
    }

    @Test
    fun neighboursAreGroupedByIdentityAndFillTheAddress() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.forLanguageTag("ru"))
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking {
            saved.save(SavedRouter("192.0.2.1", "admin", group = "Лаборатория", comment = "CHR"))
            saved.save(SavedRouter("192.0.2.2", "admin"))
        }
        val services = Services(storage, MemoryTrustStore(), neighbors) { _, _, _ -> router }
        setContent {
            NetworkHelmTheme(dark = false) {
                ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> }
            }
        }
        picture("connect-light-saved-ru")
        onNodeWithText("Соседи").performClick()
        waitForIdle()
        picture("connect-light-neighbors-ru")
        assertTrue(onAllNodes(hasTextExactly("rd-test-a")).fetchSemanticsNodes().size == 1)
    }

    @Test
    fun aPortOfNeighborsThatCannotBeHeardSaysSo() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val services = Services(storage, MemoryTrustStore(), flow { throw IOException("Address already in use") }, refreshNeighbors = {}) { _, _, _ -> router }
        setContent { NetworkHelmTheme { ConnectScreen(services, SavedRouters(storage), rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } } }
        onNodeWithText("Neighbors").performClick()
        waitForIdle()
        onNodeWithTag("neighbors-status").assertTextContains("5678", substring = true)
    }

    @Test
    fun anEmptyListOfSavedRoutersTellsWhatImportTakesInWholeWords() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.forLanguageTag("ru"))
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ -> router }
        val saved = SavedRouters(services.storage)
        setContent { NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        val _ = onNodeWithTag("import-hint").fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertFalse(layouts.single().hasVisualOverflow)
        runBlocking { saved.save(SavedRouter("192.0.2.1", "admin", Access.Api)) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("import-hint")).fetchSemanticsNodes().isEmpty() }
        Locale.setDefault(Locale.ENGLISH)
    }

    @Test
    fun enterInThePasswordConnects() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        var opened: DeviceSession? = null
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ -> router }
        setContent { NetworkHelmTheme { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { session, _, _ -> opened = session } } }
        onNodeWithTag("address").performTextInput("192.0.2.1")
        onNodeWithTag("password").performTextInput("rd-test")
        onNodeWithTag("password").performImeAction()
        waitUntil { opened != null }
    }

    @Test
    fun enterInTheAddressConnectsToo() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        var opened: DeviceSession? = null
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { _, _, _ -> router }
        setContent { NetworkHelmTheme { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { session, _, _ -> opened = session } } }
        onNodeWithTag("address").performTextInput("192.0.2.1")
        onNodeWithTag("address").performKeyInput { pressKey(Key.Enter) }
        waitUntil { opened != null }
    }

    @Test
    fun refreshAsksTheNeighboursAndSaysWhenNoInterfaceTookTheRequest() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val heard = MutableSharedFlow<MndpSighting>(replay = 4)
        var requests = 0
        var refused = false
        val refresh: suspend () -> Unit = {
            requests++
            if (refused) throw DeviceException(ErrorCategory.General, "no network interface took the MNDP request")
            heard.emit(neighbor("rd-test-c", "02:00:00:00:00:04", "192.0.2.13", "ether1"))
        }
        val services = Services(MemoryStorage(), MemoryTrustStore(), heard, refreshNeighbors = refresh) { _, _, _ -> router }
        setContent { NetworkHelmTheme { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithText("Neighbors").performClick()
        waitUntil { onAllNodes(hasTextExactly("rd-test-c")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, requests)
        refused = true
        onNodeWithTag("neighbors-refresh").performClick()
        waitUntil { onAllNodes(hasText("The request did not go out", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(2, requests)
    }

    @Test
    fun restOnRouterOs6SaysWhereRestBegins() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), neighbors) { login, _, _ ->
            assertEquals(80, login.port)
            throw ApiTrapException(null, "<html><head><title>Error 501: Not Implemented</title></head></html>")
        }
        setContent {
            NetworkHelmTheme(dark = true) {
                ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> }
            }
        }
        onNodeWithText("API-SSL (8729)").performClick()
        onNodeWithText("REST over HTTP (80)").performClick()
        onNodeWithTag("address").performTextInput("192.0.2.1")
        onNodeWithTag("password").performTextInput("secret")
        onNodeWithText("Connect").performClick()
        waitUntil { onAllNodes(hasTestTag("problem")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("problem").assertTextEquals("The router has no REST: it came with RouterOS 7.1. Connect over API-SSL or API.")
    }

    @Test
    fun portsThatGiveNoAnswerAreGreyedOut() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), null)
        setContent { NetworkHelmTheme { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage), probe = true) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("127.0.0.1")
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Grey: the port gave no answer")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("address").performTextInput(":8728")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Grey: the port gave no answer")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun anAddressThatAnswersOnNoPortIsNotSwitchedToMacTelnet() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), null)
        setContent { NetworkHelmTheme { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage), probe = true) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("127.0.0.1")
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Grey: the port gave no answer")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theLocalNetworkAndTlsWithoutACertificateAreToldApart() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        var allowed = false
        val services = Services(MemoryStorage(), MemoryTrustStore(), neighbors, connect = { _, _, _ ->
            if (allowed) throw IOException("handshake", SSLHandshakeException("no cipher suites in common")) else throw SocketTimeoutException()
        }, localNetwork = { allowed })
        setContent {
            NetworkHelmTheme(dark = true) {
                ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> }
            }
        }
        onNodeWithTag("address").performTextInput("192.0.2.1")
        onNodeWithTag("password").performTextInput("secret")
        onNodeWithText("Connect").performClick()
        waitUntil { onAllNodes(hasTestTag("problem")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("problem").assertTextEquals("Android does not let NetworkHelm reach the local network. Allow Nearby devices for NetworkHelm in the settings of the app.")
        allowed = true
        onNodeWithText("Connect").performClick()
        waitUntil { onAllNodes(hasText("could not agree on TLS", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aScanOfANetworkListsWhatAnswersAndFillsTheForm() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val asked = mutableListOf<List<String>>()
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, scan = { addresses ->
            asked += addresses
            flowOf(Found("192.168.88.10", listOf(22, 8728)), Found("192.168.88.1", listOf(80, 443, 8729)), Found("192.168.88.20", listOf(80, 8291)))
        })
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithText("Scan").performClick()
        onNodeWithTag("scan-network").performTextInput("192.168.88.0/33")
        onNodeWithTag("scan").assertIsNotEnabled()
        onNodeWithTag("scan-network").performTextClearance()
        onNodeWithTag("scan-network").performTextInput("192.168.88.0/24")
        onNodeWithTag("scan").performClick()
        waitUntil { onAllNodes(hasText("Answered: 3 of 254")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(254, asked.single().size)
        picture("connect-scan")
        onNodeWithText("192.168.88.1").performMouseInput { doubleClick() }
        onNodeWithTag("address").assertTextEquals("192.168.88.1")
        onNodeWithText("API-SSL (8729)").assertExists()
        onNodeWithText("192.168.88.20").performMouseInput { doubleClick() }
        onNodeWithTag("address").assertTextEquals("192.168.88.20")
        onNodeWithText("TCP 8291 (WinBox port)").assertExists()
    }

    @Test
    fun aMacTypedInPartsUsesNoPortOrSshHop() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        runBlocking { saved.save(SavedRouter("192.0.2.1", "rd-test", Access.Ssh)) }
        val services = Services(storage, MemoryTrustStore(), null, connectMacTelnet = { _, _, _, _, _, _, _ -> router })
        setContent { NetworkHelmTheme { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(storage)) { _, _, _ -> } } }
        onNodeWithTag("via").performClick()
        onNodeWithText("192.0.2.1, ProxyJump (ssh -J)").performClick()
        onNodeWithTag("protocol").performClick()
        onNodeWithText("MAC-Telnet (UDP 20561)").performClick()
        onNodeWithTag("via").assertDoesNotExist()
        onNodeWithTag("address").performTextInput("02:00:")
        waitForIdle()
        onNodeWithTag("port").assertDoesNotExist()
        onNodeWithTag("address").performTextInput("00:00:00:42")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.any { it.protocol == Access.MacTelnet } }
        val mac = saved.routers.value.single { it.protocol == Access.MacTelnet }
        assertEquals("02:00:00:00:00:42", mac.address)
        assertEquals("", mac.via)
    }

    @Test
    fun typingMacAddressSwitchesProtocolToMacTelnetWhenServicePresent() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, connectMacTelnet = { _, _, _, _, _, _, _ -> router })
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("00:11:22:33:44:55")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("MAC-Telnet (UDP 20561)").assertExists()
    }

    @Test
    fun typingMacWithoutServiceDoesNotSwitchToMacTelnet() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), null)
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("00:11:22:33:44:55")
        waitForIdle()
        onNodeWithText("API-SSL (8729)").assertExists()
    }

    @Test
    fun connectingOverMacTelnetCallsService() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        var connectedMac = ""
        val services = Services(
            MemoryStorage(),
            MemoryTrustStore(),
            null,
            networkInterfaces = { listOf("eth0 (00:AA:BB:CC:DD:EE)") },
            connectMacTelnet = { mac, _, _, _, _, _, _ ->
                connectedMac = mac
                router
            },
        )
        var opened = false
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> opened = true } } }
        onNodeWithTag("address").performTextInput("48:8F:5A:11:22:33")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Connect").performClick()
        waitUntil { opened }
        assertEquals("48:8F:5A:11:22:33", connectedMac)
    }

    @Test
    fun macTelnetOffersTheCardsOfTheComputerFirstAndKeepsTheCardChosen() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val links = listOf(
            "docker0, 172.17.0.1 (02:42:AC:11:00:01)",
            "enp3s0, 192.168.88.10 (00:AA:BB:CC:DD:EE)",
            "br-4f2a1c, 172.18.0.1 (02:42:AC:12:00:01)",
            "wlp2s0, 10.0.0.5 (00:AA:BB:CC:DD:EF)",
            "Hyper-V Virtual Ethernet Adapter, 172.29.0.1 (00:15:5D:00:00:01)",
        )
        assertEquals(listOf(links[1], links[3], links[0], links[2], links[4]), orderedLinks(links))
        assertEquals(links[3], keptLink(links, "wlp2s0, 10.0.0.9 (00:AA:BB:CC:DD:EF)"))
        assertNull(keptLink(links, "eth1, 10.0.0.9 (00:AA:BB:CC:DD:00)"))

        val storage = MemoryStorage()
        runBlocking { storage.keep("mac-telnet-link", "wlp2s0, 10.0.0.9 (00:AA:BB:CC:DD:EF)") }
        var link: String? = null
        val services = Services(
            storage,
            MemoryTrustStore(),
            null,
            networkInterfaces = { links },
            connectMacTelnet = { _, _, _, through, _, _, _ ->
                link = through
                router
            },
        )
        var opened = false
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> opened = true } } }
        onNodeWithTag("address").performTextInput("48:8F:5A:11:22:33")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Connect").performClick()
        waitUntil { opened }
        assertEquals(links[3], link)
        assertEquals(links[3], runBlocking { storage.read("mac-telnet-link") })
    }

    @Test
    fun connectingOverMacTelnetWithoutAnInterfaceShowsTheProblem() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        var called = false
        val services = Services(
            MemoryStorage(),
            MemoryTrustStore(),
            null,
            networkInterfaces = { emptyList() },
            connectMacTelnet = { _, _, _, _, _, _, _ ->
                called = true
                router
            },
        )
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("48:8F:5A:11:22:33")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Connect").performClick()
        waitUntil { onAllNodes(hasText("No network interface", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(called)
    }

    @Test
    fun aSystemThatHidesItsMacAsksForItAndKeepsIt() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        var link: String? = null
        val services = Services(
            MemoryStorage(),
            MemoryTrustStore(),
            null,
            connectMacTelnet = { _, _, _, own, _, _, _ ->
                link = own
                router
            },
            typedMac = true,
        )
        var opened = false
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> opened = true } } }
        onNodeWithTag("address").performTextInput("48:8F:5A:11:22:33")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Connect").performClick()
        waitUntil { onAllNodes(hasText("Type the MAC address of this device", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertNull(link)
        onNodeWithTag("own-mac").performTextInput("A6:1F:00:12:34:56")
        onNodeWithText("Connect").performClick()
        waitUntil { opened }
        assertEquals("A6:1F:00:12:34:56", link)
        assertEquals("A6:1F:00:12:34:56", runBlocking { services.storage.read("own-mac") })
    }

    @Test
    fun doubleClickingNeighborWithoutIpSelectsMacTelnet() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val neighbor = neighbor("CCR", "00:0C:42:AA:BB:CC", "0.0.0.0", "ether1")
        val services = Services(MemoryStorage(), MemoryTrustStore(), flowOf(neighbor), connectMacTelnet = { _, _, _, _, _, _, _ -> router })
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithText("Neighbors").performClick()
        waitUntil { onAllNodes(hasText("00:0C:42:AA:BB:CC")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("00:0C:42:AA:BB:CC").performMouseInput { doubleClick() }
        onNodeWithTag("address").assertTextEquals("00:0C:42:AA:BB:CC")
        onNodeWithText("MAC-Telnet (UDP 20561)").assertExists()
    }

    @Test
    fun aNeighborGivesItsMacOnTheMacCellAndItsAddressElsewhere() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val sighting = neighbor("rd-test-d", "02:00:00:00:00:05", "192.0.2.14", "ether1")
        val services = Services(MemoryStorage(), MemoryTrustStore(), flowOf(sighting), connectMacTelnet = { _, _, _, _, _, _, _ -> router })
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithText("Neighbors").performClick()
        fun cell(text: String) = onNode(hasText(text) and hasAnyAncestor(hasTestTag("table")))
        waitUntil { onAllNodes(hasText("02:00:00:00:00:05") and hasAnyAncestor(hasTestTag("table"))).fetchSemanticsNodes().isNotEmpty() }
        cell("02:00:00:00:00:05").performMouseInput { doubleClick() }
        onNodeWithTag("address").assertTextEquals("02:00:00:00:00:05")
        onNodeWithText("MAC-Telnet (UDP 20561)").assertExists()
        cell("rd-test-d").performMouseInput { doubleClick() }
        onNodeWithTag("address").assertTextEquals("192.0.2.14")
        cell("02:00:00:00:00:05").performMouseInput { doubleClick() }
        onNodeWithTag("address").assertTextEquals("02:00:00:00:00:05")
        cell("192.0.2.14").performMouseInput { doubleClick() }
        onNodeWithTag("address").assertTextEquals("192.0.2.14")
    }

    @Test
    fun connectingOverTcp8291CallsServiceWithTheAddressAndThePort() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val asked = mutableListOf<String>()
        val services = Services(
            MemoryStorage(),
            MemoryTrustStore(),
            null,
            connectTcp8291 = { host, port, user, pass, _, radius, _ ->
                asked += listOf(host, "$port", user, pass, "$radius")
                router
            },
        )
        var opened = false
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> opened = true } } }
        onNodeWithTag("protocol").performClick()
        onAllNodes(hasText("TCP 8291 (WinBox port)")).onLast().performClick()
        onNodeWithTag("address").performTextInput("192.0.2.45")
        onNodeWithTag("user").performTextClearance()
        onNodeWithTag("user").performTextInput("rd-test")
        onNodeWithTag("password").performTextInput("secret")
        onNodeWithText("Connect").performClick()
        waitUntil { opened }
        assertEquals(listOf("192.0.2.45", "8291", "rd-test", "secret", "false"), asked)
    }

    @Test
    fun anAccountOfRadiusIsTickedForTheConnectionAndKeptWithTheRouter() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val asked = mutableListOf<Boolean>()
        val services = Services(
            MemoryStorage(),
            MemoryTrustStore(),
            null,
            connectTcp8291 = { _, _, _, _, _, radius, _ ->
                asked += radius
                router
            },
        )
        val saved = SavedRouters(services.storage)
        var opened = false
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> opened = true } } }
        onNodeWithTag("protocol").performClick()
        onAllNodes(hasText("TCP 8291 (WinBox port)")).onLast().performClick()
        onNodeWithTag("address").performTextInput("192.0.2.46")
        onNodeWithTag("password").performTextInput("secret")
        onNodeWithText("RADIUS account").performClick()
        onNodeWithText("Connect").performClick()
        waitUntil { opened }
        assertEquals(listOf(true), asked)
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.isNotEmpty() }
        assertTrue(saved.routers.value.single().radius)
    }

    @Test
    fun anAccountOfRadiusOverMacTelnetIsTickedAsOverTcp8291() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val asked = mutableListOf<Boolean>()
        val services = Services(
            MemoryStorage(),
            MemoryTrustStore(),
            null,
            networkInterfaces = { listOf("eth0 (00:AA:BB:CC:DD:EE)") },
            connectMacTelnet = { _, _, _, _, _, radius, _ ->
                asked += radius
                router
            },
        )
        var opened = false
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> opened = true } } }
        onNodeWithTag("address").performTextInput("48:8F:5A:11:22:34")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("RADIUS account").performClick()
        onNodeWithText("Connect").performClick()
        waitUntil { opened }
        assertEquals(listOf(true), asked)
    }

    @Test
    fun theStatusListsTheStagesDoneWithTheirTimesAndTheOneGoingOn() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val release = CompletableDeferred<Unit>()
        val services = Services(
            MemoryStorage(),
            MemoryTrustStore(),
            null,
            connectTcp8291 = { _, _, _, _, _, _, _ ->
                stage(Stage.LoggingIn)
                stage(Stage.Console)
                stage(Stage.Device)
                release.await()
                router
            },
        )
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("protocol").performClick()
        onAllNodes(hasText("TCP 8291 (WinBox port)")).onLast().performClick()
        onNodeWithTag("address").performTextInput("192.0.2.47")
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("reading the device...", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        for (done in listOf("opening the connection ", " ms, logging in ", " ms, opening the console ", " ms, reading the device...")) {
            assertTrue(onAllNodes(hasText(done, substring = true)).fetchSemanticsNodes().isNotEmpty(), done)
        }
        release.complete(Unit)
    }

    @Test
    fun withTheServiceAtHandTheScreenStartsOnTcp8291AndListsItFirst() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        assertEquals(Access.Tcp8291, DeviceKind.RouterOs.protocols.first())
        val asked = mutableListOf<String>()
        val services = Services(
            MemoryStorage(),
            MemoryTrustStore(),
            null,
            connectTcp8291 = { host, port, _, _, _, _, _ ->
                asked += "$host:$port"
                router
            },
        )
        var opened = false
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> opened = true } } }
        onNodeWithTag("address").performTextInput("192.0.2.45")
        onNodeWithTag("password").performTextInput("secret")
        onNodeWithText("Connect").performClick()
        waitUntil { opened }
        assertEquals(listOf("192.0.2.45:8291"), asked)
    }

    @Test
    fun theEncodingOfTheRouterGoesToTheConsolesOf8291AndOfMacTelnet() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val given = mutableListOf<ApiEncoding>()
        val services = Services(
            MemoryStorage(),
            MemoryTrustStore(),
            null,
            networkInterfaces = { listOf("eth0 (00:AA:BB:CC:DD:EE)") },
            connectMacTelnet = { _, _, _, _, encoding, _, _ ->
                given += encoding
                router
            },
            connectTcp8291 = { _, _, _, _, encoding, _, _ ->
                given += encoding
                router
            },
        )
        var opened = 0
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> opened++ } } }
        onNodeWithTag("protocol").performClick()
        onAllNodes(hasText("TCP 8291 (WinBox port)")).onLast().performClick()
        onNodeWithTag("address").performTextInput("192.0.2.45")
        onNodeWithTag("encoding").performClick()
        onAllNodes(hasText("Windows-1251")).onLast().performClick()
        onNodeWithText("Connect").performClick()
        waitUntil { opened == 1 }
        onNodeWithTag("address").performTextClearance()
        onNodeWithTag("address").performTextInput("48:8F:5A:11:22:33")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Connect").performClick()
        waitUntil { opened == 2 }
        assertEquals(listOf(ApiEncoding.Windows1251, ApiEncoding.Windows1251), given)
    }

    @Test
    fun connectingOverTcp8291WithoutServiceShowsTheProblem() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), null)
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("protocol").performClick()
        onAllNodes(hasText("TCP 8291 (WinBox port)")).onLast().performClick()
        onNodeWithTag("address").performTextInput("192.0.2.45")
        onNodeWithText("Connect").performClick()
        waitUntil { onAllNodes(hasTestTag("problem")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("problem").assertTextEquals("TCP 8291 is not supported on this platform.")
    }

    @Test
    fun theChannelOfPort8291LogsInWithThePasswordAndAsksForNoSshKey() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), null)
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        assertTrue(onAllNodes(hasTestTag("ssh-key")).fetchSemanticsNodes().isNotEmpty())
        onNodeWithTag("protocol").performClick()
        onAllNodes(hasText("TCP 8291 (WinBox port)")).onLast().performClick()
        assertTrue(onAllNodes(hasTestTag("ssh-key")).fetchSemanticsNodes().isEmpty())
        onNodeWithTag("protocol").performClick()
        onAllNodes(hasText("API-SSL (8729)")).onLast().performClick()
        assertTrue(onAllNodes(hasTestTag("ssh-key")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aPortOfItsOwnGoesToTheLoginAndIntoTheSavedAddress() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val storage = MemoryStorage()
        val saved = SavedRouters(storage)
        var login: RouterOsLogin? = null
        val services = Services(storage, MemoryTrustStore(), null, MemorySecrets()) { given, _, _ ->
            login = given
            router
        }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, saved, rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("192.0.2.42")
        onNodeWithTag("port").performTextInput("9729")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.routers.value.isNotEmpty() }
        assertEquals("192.0.2.42:9729", saved.routers.value.single().address)
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        assertEquals(9729, login?.port)
    }

    @Test
    fun aSshHostIsReachedOnThePortOfItsOwn() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        var login: Login? = null
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, connectLogin = { given, _ ->
            login = given
            router
        })
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("platform").performClick()
        onAllNodes(hasText("Linux / SSH host")).onLast().performClick()
        onNodeWithTag("address").performTextInput("192.0.2.60")
        onNodeWithTag("port").performTextInput("20x22")
        onNodeWithTag("port").performTextInput("2022")
        onNodeWithTag("password").performTextInput("secret")
        picture("connect-port")
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        val ssh = login as Login.Ssh
        assertEquals(listOf("192.0.2.60", 2022), listOf(ssh.host, ssh.port))
    }

    @Test
    fun anotherProtocolDropsThePortOfTheFormer() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        var login: RouterOsLogin? = null
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, MemorySecrets()) { given, _, _ ->
            login = given
            router
        }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("192.0.2.42")
        onNodeWithTag("port").performTextInput("9729")
        onNodeWithTag("protocol").performClick()
        onAllNodes(hasText("API (8728)")).onLast().performClick()
        onNodeWithText("Connect").performClick()
        waitUntil(timeoutMillis = 5_000) { login != null }
        assertEquals(8728, login?.port)
    }

    @Test
    fun aPortOutOfRangeIsRefusedBeforeAnythingIsTried() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        var tried = false
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, MemorySecrets()) { _, _, _ ->
            tried = true
            router
        }
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithTag("address").performTextInput("192.0.2.42")
        onNodeWithTag("port").performTextInput("70000")
        onNodeWithText("Connect").performClick()
        waitUntil { onAllNodes(hasTestTag("problem")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("problem").assertTextEquals("The port is a number from 1 to 65535.")
        assertFalse(tried)
    }

    @Test
    fun theSavedListIsReachedByScrollingInAWindowTooShortForTheFormAndTheList() = runDesktopComposeUiTest(1100, 420) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), null)
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onRoot().performTouchInput { swipeUp() }
        waitForIdle()
        onNodeWithText("Saved").assertIsDisplayed()
        picture("connect-short-window")
    }

    @Test
    fun theFormAndTheListsBothShowInATallWindow() = runDesktopComposeUiTest(1100, 1300) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), null)
        setContent { NetworkHelmTheme(dark = true) { ConnectScreen(services, SavedRouters(services.storage), rememberCoroutineScope(), TableLayouts(services.storage)) { _, _, _ -> } } }
        onNodeWithText("Connect").assertIsDisplayed()
        onNodeWithText("Saved").assertIsDisplayed()
        picture("connect-tall-window")
    }

    @Test
    fun aScreenThatIsLeftLeavesNothingRunningInTheScopeItWasGiven() = runDesktopComposeUiTest(1100, 760) {
        Locale.setDefault(Locale.ENGLISH)
        val services = Services(MemoryStorage(), MemoryTrustStore(), null, connectMacTelnet = { _, _, _, _, _, _, _ -> router })
        var shown by mutableStateOf(true)
        var given: CoroutineScope? = null
        setContent {
            val scope = rememberCoroutineScope().also { given = it }
            NetworkHelmTheme { if (shown) ConnectScreen(services, SavedRouters(services.storage), scope, TableLayouts(services.storage)) { _, _, _ -> } }
        }
        onNodeWithTag("address").performTextInput("00:11:22:33:44:55")
        waitUntil { onAllNodes(hasText("MAC-Telnet (UDP 20561)")).fetchSemanticsNodes().isNotEmpty() }
        runOnIdle { shown = false }
        waitForIdle()
        assertEquals(0, checkNotNull(given).coroutineContext.job.children.count())
    }
}
