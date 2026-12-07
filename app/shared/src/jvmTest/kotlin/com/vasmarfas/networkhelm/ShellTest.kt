package com.vasmarfas.networkhelm

import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.Launch
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.routeros.RouterOsProtocol
import com.vasmarfas.networkhelm.session.SafeMode
import com.vasmarfas.networkhelm.session.SshHostSession
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.theme.BundledThemes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ShellTest {

    private val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), TestScope(), canDetach = true)

    // the session of a tab is wrapped in the journal, so the terminals of a Linux host take the password of sudo from the tab
    @Test
    fun aLinuxHostKeepsThePasswordOfSudoForTheTerminalsOfItsTab() {
        val ssh = object : SshSession {
            override suspend fun exec(command: String): ExecResult = error("no exec")
            override suspend fun process(command: String): ByteStream = error("no process")
            override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = error("no shell")
            override suspend fun sftp(): SftpClient = error("no sftp")
            override suspend fun forward(host: String, port: Int): ByteStream = error("no forward")
            override fun close() = Unit
        }
        val device = DeviceInfo(Platform.Ssh, "rd-test-host", "Linux 6.6.86", "x86_64", "", emptySet(), emptySet())
        shell.add(SshHostSession(ssh, device, linux = true, password = "rd-test-sudo"), "192.0.2.50")
        assertEquals("rd-test-sudo", shell.routers.last().sudo)
    }

    @Test
    fun aRouterPreparedOverThePlainApiOpensAgainOverApiSsl() = runBlocking {
        val logins = mutableListOf<RouterOsLogin>()
        val secured = FakeRouter(id = "rd-test-ssl")
        val services = Services(MemoryStorage(), MemoryTrustStore(), null) { login, _, _ ->
            logins += login
            secured
        }
        val shell = Shell(services, TestScope())
        shell.saved.save(SavedRouter("192.0.2.1:8728", "admin", Access.Api, group = "lab"))
        shell.add(FakeRouter(id = "rd-test-other"), "192.0.2.9")
        shell.add(FakeRouter(encrypted = false), "192.0.2.1:8728", RouterOsLogin("192.0.2.1", "admin", "secret", RouterOsProtocol.Api, 8728))
        shell.add(FakeRouter(id = "rd-test-third"), "192.0.2.3")
        shell.secure(shell.routers[1])
        val login = logins.single()
        assertEquals(RouterOsProtocol.ApiSsl to 8729, login.protocol to login.port)
        assertEquals("secret", login.password)
        assertEquals(listOf("192.0.2.9", "192.0.2.1", "192.0.2.3"), shell.routers.map { it.address })
        assertEquals(1, shell.selected)
        assertEquals(RouterOsProtocol.ApiSsl, shell.routers[1].login?.protocol)
        assertEquals(listOf(SavedRouter("192.0.2.1", "admin", Access.ApiSsl, group = "lab")), shell.saved.routers.value)
    }

    @Test
    fun overTheLimitTheTabLeftLongestAgoIsDroppedOneARound() {
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), TestScope())
        shell.add(FakeRouter(id = "rd-test-first"), "192.0.2.1")
        shell.add(FakeRouter(id = "rd-test-second"), "192.0.2.2")
        shell.add(FakeRouter(id = "rd-test-third"), "192.0.2.3")
        shell.selected = 0
        assertEquals(listOf("192.0.2.1", "192.0.2.3", "192.0.2.2"), shell.live.map { it.address })
        shell.trim(used = 100, limit = 200)
        assertEquals(3, shell.live.size, "under the limit every tab stays")
        shell.trim(used = 300, limit = 200)
        assertEquals(listOf("192.0.2.1", "192.0.2.3"), shell.live.map { it.address })
        shell.trim(used = 300, limit = 200)
        shell.trim(used = 300, limit = 200)
        assertEquals(listOf("192.0.2.1"), shell.live.map { it.address }, "the front tab stays")
        shell.disconnect(shell.routers[0])
        assertEquals(listOf("192.0.2.2"), shell.live.map { it.address }, "the tab that comes to the front is live, the one disconnected is gone")
    }

    private class Held : SafeMode {
        override val active = MutableStateFlow(true)
        override val actions = flowOf(0)

        override suspend fun enter() = true

        override suspend fun commit() = Unit

        override suspend fun rollback() = Unit
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theAppClosesOnlyAfterEveryRouterThatHoldsSafeModeIsLeft() {
        val scope = TestScope()
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), scope)
        var closed = false
        shell.add(FakeRouter(id = "rd-test-plain"), "192.0.2.1")
        shell.add(FakeRouter(id = "rd-test-safe", safeMode = Held()), "192.0.2.2")
        shell.add(FakeRouter(id = "rd-test-safe-too", safeMode = Held()), "192.0.2.3")
        shell.selected = 0
        shell.quit { closed = true }
        scope.runCurrent()
        assertSame(shell.routers[1], shell.leaving)
        assertEquals(1, shell.selected)
        shell.stay()
        scope.runCurrent()
        assertFalse(closed, "a close that was given up closes nothing later")

        shell.quit { closed = true }
        scope.runCurrent()
        shell.disconnect(shell.routers[1])
        scope.runCurrent()
        assertFalse(closed)
        assertEquals("192.0.2.3", shell.leaving?.address)
        shell.disconnect(shell.routers[1])
        scope.runCurrent()
        assertTrue(closed)
    }

    @Test
    fun aNewerReleaseOnGitHubIsKeptAndAFailedCheckLeavesNothing() = runBlocking {
        val listing = """[{"tag_name":"v99.0.0","html_url":"https://github.com/example/app/releases/tag/v99.0.0","draft":false,"prerelease":false}]"""
        val found = Shell(Services(MemoryStorage(), MemoryTrustStore(), null, releases = { listing }), TestScope())
        found.checkRelease()
        assertEquals("99.0.0", found.release?.version)
        assertEquals("https://github.com/example/app/releases/tag/v99.0.0", found.release?.url)

        val offline = Shell(Services(MemoryStorage(), MemoryTrustStore(), null, releases = { null }), TestScope())
        offline.checkRelease()
        assertEquals(null, offline.release)
        shell.checkRelease()
        assertEquals(null, shell.release)
    }

    @Test
    fun withTheCheckSwitchedOffTheShellAsksGitHubForNothingAndTheNoticeGoesAway() = runBlocking {
        val listing = """[{"tag_name":"v99.0.0","html_url":"https://github.com/example/app/releases/tag/v99.0.0","draft":false,"prerelease":false}]"""
        var asked = 0
        val checking = Shell(Services(MemoryStorage(), MemoryTrustStore(), null, releases = { listing.also { asked++ } }), TestScope())
        checking.settings.change { it.copy(checkUpdates = false) }
        checking.checkRelease()
        assertEquals(0, asked)
        assertEquals(null, checking.release)
        checking.settings.change { it.copy(checkUpdates = true) }
        checking.checkRelease()
        assertEquals(1, asked)
        assertEquals("99.0.0", checking.release?.version)
        checking.settings.change { it.copy(checkUpdates = false) }
        checking.checkRelease()
        assertEquals(1, asked)
        assertEquals(null, checking.release)
    }

    @Test
    fun aWindowTakenOutComesBackOnCloseAndGoesAwayWithItsRouter() {
        shell.add(FakeRouter(), "192.0.2.1")
        val tab = shell.routers.single()
        tab.open(MenuEntry("Addresses", "ip/address"))
        val window = tab.workspace.windows.single()
        val spec = tab.specs.getValue(window.id)

        shell.detach(tab, window)
        assertTrue(tab.workspace.windows.isEmpty())
        val detached = shell.detached.single()
        assertSame(spec, detached.spec)

        shell.attach(detached)
        assertTrue(shell.detached.isEmpty())
        assertSame(spec, tab.specs.getValue(tab.workspace.windows.single().id))

        shell.detach(tab, tab.workspace.windows.single())
        shell.disconnect(tab)
        assertTrue(shell.detached.isEmpty())
        assertEquals(0, shell.routers.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aTabInAWindowOfItsOwnKeepsItsSessionAndComesBackAsTheLastTab() {
        val scope = TestScope()
        val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), scope, canDetach = true)
        shell.add(FakeRouter(id = "rd-test-first"), "192.0.2.1")
        shell.add(FakeRouter(id = "rd-test-safe", safeMode = Held()), "192.0.2.2")
        shell.add(FakeRouter(id = "rd-test-third"), "192.0.2.3")
        val apart = shell.routers[1]
        val session = apart.session
        apart.open(MenuEntry("Addresses", "ip/address"))
        shell.selected = 2
        shell.separate(apart)
        assertEquals(listOf("192.0.2.1", "192.0.2.3"), shell.routers.map { it.address })
        assertEquals(listOf(apart), shell.apart.toList())
        assertEquals(1, shell.selected, "the tab in front stays there")

        shell.detach(apart, apart.workspace.windows.single())
        shell.attach(shell.detached.single())
        assertEquals(1, apart.workspace.windows.size, "a window taken out of it comes back to it")

        var closed = false
        shell.quit { closed = true }
        scope.runCurrent()
        assertSame(apart, shell.leaving, "its Safe Mode holds the close of the app")
        assertEquals(1, shell.selected)
        shell.stay()

        shell.rejoin(apart)
        assertEquals(listOf("192.0.2.1", "192.0.2.3", "192.0.2.2"), shell.routers.map { it.address })
        assertSame(session, shell.routers.last().session)
        assertEquals(2, shell.selected)
        assertTrue(shell.apart.isEmpty())

        shell.separate(apart)
        shell.disconnect(apart)
        assertTrue(shell.apart.isEmpty())
        assertFalse(closed)
    }

    @Test
    fun theCommandLineConnectsASavedRouterByItsNameAndShowsATabThatIsOpen() = runBlocking {
        shell.saved.save(SavedRouter("192.0.2.7", "admin", comment = "Office"))
        assertEquals(null, shell.open(Launch(saved = "office")))
        val saved = assertNotNull(shell.picked)
        assertEquals(Triple("192.0.2.7", true, false), Triple(saved.router.address, saved.connect, saved.typed))

        shell.open(Launch(address = "198.51.100.4", user = "ops"))
        val typed = assertNotNull(shell.picked)
        assertEquals(Triple("198.51.100.4", "ops", false), Triple(typed.router.address, typed.router.user, typed.connect))
        assertTrue(typed.typed, "an address no saved router has is only filled in")

        shell.add(FakeRouter(), "192.0.2.7", RouterOsLogin("192.0.2.7", "admin", "", RouterOsProtocol.ApiSsl, 8729))
        shell.add(FakeRouter(id = "rd-test-other"), "192.0.2.8")
        assertSame(shell.routers[0], shell.open(Launch(address = "192.0.2.7")))
        assertEquals(0, shell.selected)
    }

    @Test
    fun backClosesTheFrontWindowOfTheRouterShown() {
        assertFalse(shell.canGoBack)
        shell.add(FakeRouter(), "192.0.2.1")
        val tab = shell.routers.single()
        tab.open(MenuEntry("Addresses", "ip/address"))
        tab.open(MenuEntry("Routes", "ip/route"))
        assertTrue(shell.canGoBack)
        shell.back()
        assertEquals(listOf("Addresses"), tab.workspace.windows.map { it.title })
        shell.back()
        assertFalse(shell.canGoBack)
    }

    @Test
    fun backLeavesTheThemeEditorBeforeTheSettingsUnderIt() {
        shell.settingsShown = true
        shell.themeEditor.value = BundledThemes.first()
        shell.back()
        assertEquals(null, shell.themeEditor.value)
        assertTrue(shell.settingsShown)
    }

    @Test
    fun backClosesWhatLiesOverTheWindowsBeforeTheWindows() {
        shell.add(FakeRouter(), "192.0.2.1")
        val tab = shell.routers.single()
        tab.open(MenuEntry("Addresses", "ip/address"))
        shell.about = true
        shell.settingsShown = true
        shell.back()
        assertFalse(shell.settingsShown)
        assertTrue(shell.about)
        shell.back()
        assertFalse(shell.about)
        assertEquals(1, tab.workspace.windows.size)
        shell.back()
        assertFalse(shell.canGoBack)
    }
}
