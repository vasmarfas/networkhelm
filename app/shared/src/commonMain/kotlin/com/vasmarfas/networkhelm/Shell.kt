package com.vasmarfas.networkhelm

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.AppSettings
import com.vasmarfas.networkhelm.app.AppUpdates
import com.vasmarfas.networkhelm.app.Launch
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.Snippets
import com.vasmarfas.networkhelm.app.parseAddress
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.journal.EditJournal
import com.vasmarfas.networkhelm.journal.JournalingSession
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.routeros.RouterOsProtocol
import com.vasmarfas.networkhelm.search.Finding
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.SshHostSession
import com.vasmarfas.networkhelm.transport.TrustPolicy
import com.vasmarfas.networkhelm.ui.connect.Picked
import com.vasmarfas.networkhelm.ui.connect.RouterVersions
import com.vasmarfas.networkhelm.ui.assistant.Assistant
import com.vasmarfas.networkhelm.ui.fleet.Fleet
import com.vasmarfas.networkhelm.ui.connect.TrustQuestions
import com.vasmarfas.networkhelm.ui.main.DockerRegistries
import com.vasmarfas.networkhelm.ui.main.DockerTemplates
import com.vasmarfas.networkhelm.ui.main.RegistryLogins
import com.vasmarfas.networkhelm.ui.main.RouterSearch
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.main.WindowSpec
import com.vasmarfas.networkhelm.ui.sync.RouterFiles
import com.vasmarfas.networkhelm.ui.sync.SyncAccess
import com.vasmarfas.networkhelm.ui.sync.Synchronisation
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.ThemeFile
import com.vasmarfas.networkhelm.ui.workspace.WindowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

class Detached(val tab: RouterTab, val spec: WindowSpec, val size: DpSize)

@Stable
class Shell(val services: Services, val scope: CoroutineScope, val canDetach: Boolean = false) {
    val saved = SavedRouters(services.storage)
    val routers = mutableStateListOf<RouterTab>()

    // the tabs composed behind the front one, whose windows read on, the one used last first
    val live = mutableStateListOf<RouterTab>()
    val detached = mutableStateListOf<Detached>()

    // the routers a desktop shows each in a window of its own, out of the tabs of the main window
    val apart = mutableStateListOf<RouterTab>()

    // the tab a mouse drags off a strip, while the button is held
    var pulled by mutableStateOf<RouterTab?>(null)

    // the tab of a window of its own is dragged over the main window, whose strip shows where it goes
    var homing by mutableStateOf(false)
    private var front by mutableIntStateOf(0)
    var selected: Int
        get() = front
        set(value) {
            front = value
            if (conversation.isInitialized()) assistant.followSelection()
            routers.getOrNull(value)?.takeIf { live.firstOrNull() !== it }?.let { tab ->
                live.remove(tab)
                live.add(0, tab)
            }
        }
    val tables = TableLayouts(services.storage)
    val questions = TrustQuestions()

    // the certificate of a service of synchronisation is asked about above every window, the window of synchronisation among them
    val syncQuestions = TrustQuestions()
    val settings = AppSettings(services.storage)
    internal var guideStep by mutableStateOf<Int?>(null)
    private var directed = false
    val guideShown get() = guideStep != null
    var about by mutableStateOf(false)
    var settingsShown by mutableStateOf(false)
    val themeEditor = mutableStateOf<ThemeFile?>(null)
    var toolsShown by mutableStateOf(false)
    var accessShown by mutableStateOf(false)
    var syncShown by mutableStateOf(false)
    val search = RouterSearch(scope)
    internal var searchScope by mutableStateOf<List<RouterTab>?>(null)
    val snippets = Snippets(services.storage)
    internal val dockerTemplates = DockerTemplates(services.storage)
    internal val dockerRegistries = DockerRegistries(services.secrets)
    private val routerFiles = RouterFiles(services.storage)
    internal val synchronisation = Synchronisation(services, saved, snippets, settings, dockerTemplates, routerFiles, syncQuestions::ask)
    internal val syncAccess = SyncAccess(synchronisation) { syncShown = true }
    var searchShown by mutableStateOf(false)
    var searchTarget by mutableStateOf<RouterTab?>(null)
    val versions = RouterVersions(services, scope)
    private val devices = lazy { Fleet(this) }
    internal val fleet by devices
    internal val fleetAlerts: Int
        get() = if (devices.isInitialized()) {
            fleet.watching.count { fleet.samples[it]?.alarms(fleet.limit)?.isNotEmpty() == true } + fleet.profiles.alerts
        } else 0
    var fleetShown by mutableStateOf(false)
    private val conversation = lazy { Assistant(this) }
    internal val assistant by conversation
    internal var assistantShown by mutableStateOf(false)
    internal var toolHost by mutableStateOf<RouterTab?>(null)
        private set
    internal val toolTab get() = toolHost ?: routers.getOrNull(selected)
    private var minimizedOnConnect by mutableStateOf(false)
    internal var toolMinimized: Boolean
        get() = toolTab?.workspace?.tool?.minimized ?: minimizedOnConnect
        set(value) {
            minimizedOnConnect = value
            val workspace = toolTab?.workspace ?: return
            val window = workspace.tool ?: return
            if (value) workspace.minimize(window) else workspace.bringToFront(window)
        }
    private var chatSelected by mutableStateOf(false)
    internal val chatInFront get() = assistantShown && (chatSelected || !fleetShown)
    var toolRequest by mutableIntStateOf(0)
        private set
    var versionsShown by mutableStateOf(false)
    val updates = AppUpdates(services, settings)
    val release get() = updates.newer?.takeIf { settings.current.checkUpdates }
    val updateLabel get() = release?.version ?: updates.store?.label?.takeIf { settings.current.checkUpdates && updates.playAvailable }
    var updatesShown by mutableStateOf(false)

    // a saved router picked in the panel beside the windows goes to the connection screen, as if it were picked there
    var picked by mutableStateOf<Picked?>(null)

    // the panel of the saved routers over the window of a phone, which Back closes before the windows under it
    var connectionsShown by mutableStateOf(false)
    var snippetsShown by mutableStateOf(false)

    // the router that is asked about its Safe Mode before the app closes, and what closes the app
    var leaving by mutableStateOf<RouterTab?>(null)
        private set
    private var exit: (() -> Unit)? = null
    private val packs get() = bundledPacks().values

    suspend fun checkRelease() = updates.check()

    internal fun showFleet(host: RouterTab? = null) {
        if (host != null && host !in apart) return
        chatSelected = false
        fleetShown = true
        showTool(host)
    }

    internal fun showAssistant(host: RouterTab? = null) {
        if (host != null && host !in apart) return
        chatSelected = true
        assistantShown = true
        showTool(host)
    }

    private fun showTool(host: RouterTab?) {
        toolHost = host
        if (conversation.isInitialized()) assistant.followSelection()
        toolMinimized = false
        if (host == null) toolRequest++
    }

    internal suspend fun loadSettings() {
        if (settings.load() && !directed && !canGoBack && routers.isEmpty() && picked == null) guideStep = 0
    }

    internal fun openDemo(host: String) {
        fleetShown = false
        add(checkNotNull(demoRouter(host)), host)
    }

    fun add(session: DeviceSession, address: String, login: RouterOsLogin? = null) {
        guideStep = null
        val journal = EditJournal()
        val host = if (session.device.platform == Platform.Ssh) RegistryLogins(session, dockerRegistries) else session
        routers += RouterTab(JournalingSession(host, journal, address), address, packs, services.storage, tables, journal, login, routerFiles, (session as? SshHostSession)?.password) { settings.current.tablesAsTabs }
        selected = routers.size - 1
    }

    fun pick(router: SavedRouter, connect: Boolean, typed: Boolean = false) {
        guideStep = null
        picked = Picked(router, connect, typed)
        connectionsShown = false
        selected = routers.size
    }

    // a router the command line names: a router whose tab is open shows that tab, which is returned, a saved one connects with its
    // login, and an address no saved router has fills the connection screen as if it were typed there
    suspend fun open(launch: Launch): RouterTab? {
        val target = launch.saved ?: launch.address ?: return null
        directed = true
        guideStep = null
        saved.load()
        val known = saved.routers.value.firstOrNull { router ->
            (router.address.equals(target, ignoreCase = true) || launch.saved != null && router.comment.equals(target, ignoreCase = true)) &&
                (launch.user == null || router.user == launch.user)
        }
        val address = known?.address ?: target
        val user = launch.user ?: known?.user
        val open = (routers + apart).firstOrNull { it.address.equals(address, ignoreCase = true) && (user == null || (it.login?.user ?: user) == user) }
        if (open != null) {
            routers.indexOf(open).takeIf { it >= 0 }?.let { selected = it }
            return open
        }
        if (known != null) pick(known, connect = true) else pick(SavedRouter(target, launch.user.orEmpty()), connect = false, typed = true)
        return null
    }

    suspend fun secure(tab: RouterTab) {
        val login = tab.login ?: return
        val secured = RouterOsLogin(
            login.host, login.user, login.password, RouterOsProtocol.ApiSsl, RouterOsProtocol.ApiSsl.defaultPort, login.encoding, login.sshKey, login.sshAgent,
            sshPassphrase = login.sshPassphrase,
        )
        val session = services.connect(secured, TrustPolicy(services.trust, questions::ask), scope + Dispatchers.Default)
        val address = tab.address.takeIf { parseAddress(it)?.port == null } ?: login.host
        val place = routers.indexOf(tab)
        disconnect(tab)
        val journal = EditJournal()
        routers.add(place.coerceIn(0, routers.size), RouterTab(JournalingSession(session, journal, address), address, packs, services.storage, tables, journal, secured, routerFiles) { settings.current.tablesAsTabs })
        selected = place.coerceIn(0, routers.size - 1)
        saved.routers.value.firstOrNull { it.address == tab.address && it.user == login.user && it.protocol == Access.Api }?.let { entry ->
            saved.remove(entry)
            saved.save(entry.copy(address = address, protocol = Access.ApiSsl))
        }
    }

    fun disconnect(tab: RouterTab) {
        if (conversation.isInitialized() && assistant.target === tab) assistant.reset()
        if (devices.isInitialized()) fleet.forget(tab)
        detached.removeAll { it.tab === tab }
        if (toolHost === tab) toolHost = null
        apart.remove(tab)
        tab.tunnels.closeAll()
        tab.consoles.closeAll()
        tab.charts.closeAll()
        tab.closeKept()
        tab.transfers.close()
        tab.session.close()
        routers.remove(tab)
        live.remove(tab)
        selected = selected.coerceAtMost(routers.size)
        if (leaving === tab) exit?.let(::quit)
    }

    // a router rolls back what was changed in Safe Mode when its session ends, so the app closes only after every router
    // that holds the mode was asked what to do with it, as Disconnect asks
    fun quit(exit: () -> Unit) {
        stay()
        scope.launch {
            val held = (routers + apart).firstOrNull { tab -> tab.session.safeMode?.active?.catch { emit(false) }?.first() == true }
            if (held == null) {
                if (devices.isInitialized()) fleet.stopAll()
                exit()
            } else {
                this@Shell.exit = exit
                routers.indexOf(held).takeIf { it >= 0 }?.let { selected = it }
                leaving = held
            }
        }
    }

    fun stay() {
        leaving = null
        exit = null
    }

    // while the app holds more memory than the limit, the tab left longest ago is dropped, one a round: a dropped tab gives its memory
    // back only with a later collection
    fun trim(used: Long?, limit: Long) {
        if (used == null || used <= limit) return
        val shown = routers.getOrNull(selected)
        live.lastOrNull { it !== shown }?.let(live::remove)
    }

    fun open(tab: RouterTab, hit: Finding.Hit) {
        if (tab in apart) searchTarget = tab else selected = routers.indexOf(tab).takeIf { it >= 0 } ?: return
        tab.openItem(tab.placeOf(hit.place.path).last(), hit.place.path, hit.item.id)
        fleetShown = false
        searchScope = null
        searchShown = false
    }

    fun detach(tab: RouterTab, window: WindowState) {
        val spec = tab.specs[window.id] ?: return
        tab.workspace.close(window)
        detached += Detached(tab, spec, window.size)
    }

    // the tab of a router leaves the main window for a window of its own with the same session, as a tab leaves the window of a browser
    fun separate(tab: RouterTab) {
        val place = routers.indexOf(tab).takeIf { it >= 0 } ?: return
        if (toolTab === tab && (assistantShown || fleetShown)) toolHost = tab
        routers.removeAt(place)
        live.remove(tab)
        apart += tab
        selected = if (selected > place) selected - 1 else selected.coerceAtMost(maxOf(routers.size - 1, 0))
    }

    // the front tab stays in front
    fun move(from: Int, to: Int) {
        if (from !in routers.indices || to !in routers.indices || from == to) return
        val shown = routers.getOrNull(selected)
        routers.add(to, routers.removeAt(from))
        shown?.let { front = routers.indexOf(it) }
    }

    fun rejoin(tab: RouterTab) {
        if (!apart.remove(tab)) return
        if (toolHost === tab) toolHost = null
        routers += tab
        selected = routers.size - 1
    }

    val canGoBack: Boolean
        get() = guideShown || about || updatesShown || settingsShown || toolsShown || accessShown || syncShown || searchShown || versionsShown ||
            (toolHost == null && !toolMinimized && (fleetShown || assistantShown)) || connectionsShown || snippetsShown ||
            routers.getOrNull(selected)?.workspace?.windows?.any { !it.minimized } == true

    fun back() {
        val workspace = routers.getOrNull(selected)?.workspace
        when {
            guideShown -> guideStep = guideStep?.takeIf { it > 0 }?.minus(1)
            searchShown -> {
                searchScope = null
                searchShown = false
            }
            versionsShown -> versionsShown = false
            snippetsShown -> snippetsShown = false
            accessShown -> accessShown = false
            syncShown -> syncShown = false
            toolsShown -> toolsShown = false
            themeEditor.value != null -> themeEditor.value = null
            settingsShown -> settingsShown = false
            updatesShown -> updatesShown = false
            about -> about = false
            connectionsShown -> connectionsShown = false
            workspace?.tool != null && workspace.active !== workspace.tool -> workspace.active?.let(workspace::close)
            toolHost == null && !toolMinimized && chatInFront -> assistant.back()
            toolHost == null && !toolMinimized && fleetShown && fleet.sectionsShown -> fleet.sectionsShown = false
            toolHost == null && !toolMinimized && fleetShown -> fleetShown = false
            else -> workspace?.active?.let { workspace.close(it) }
        }
    }

    fun attach(window: Detached) {
        detached.remove(window)
        if (window.tab in routers || window.tab in apart) window.tab.place(window.spec, DpOffset(24.dp, 24.dp), window.size)
    }
}
