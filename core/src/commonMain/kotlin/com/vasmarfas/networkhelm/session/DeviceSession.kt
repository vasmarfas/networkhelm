package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.openwrt.OpenWrtPanels
import com.vasmarfas.networkhelm.packs.NativeMenu
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.routeros.RouterComments
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.ssh.TerminalSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

interface DeviceSession {
    val device: DeviceInfo

    val capabilities: Capabilities

    val routerComments: RouterComments? get() = null

    suspend fun describe(path: MenuPath): MenuSchema

    suspend fun outline(path: MenuPath): MenuSchema = describe(path)

    // the menu and the tabs of a window ask only whether a path is there, which a platform that knows its paths answers without reading them
    suspend fun has(path: MenuPath): Boolean = present { outline(path) }

    // whether the native channel serves the window of a query under a console path; a router that refused the query has given the window back to the console
    fun nativeStands(path: MenuPath): Boolean = true

    // the schemas of its menus stay in a cache of the version, so asking them right after the login makes the windows open at once
    val warmable: Boolean get() = false

    // on: the menu and the windows only from the descriptions of the router, as WinBox shows them; off: the windows of the app, whose forms take what the
    // descriptions give and ask the console the rest
    fun winBoxMode(on: Boolean) = Unit

    // the menu and every window are the router's own descriptions, read and written over the WinBox port, as WinBox shows them
    suspend fun ownWindows(): Boolean = false

    suspend fun initialInterfaces(): List<Item> = emptyList()

    suspend fun forgetStructure() {}

    // what the device offers changed, as packages put on a Linux host: the menu is read again
    val structure: Flow<Unit> get() = emptyFlow()

    fun watch(path: MenuPath, filter: Filter? = null, properties: List<String>? = null): Flow<ListEvent>

    suspend fun get(path: MenuPath, id: String?, properties: List<String>? = null): Item?

    suspend fun count(path: MenuPath, filter: Filter? = null): Int

    suspend fun add(path: MenuPath, values: Map<String, String>): String

    suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>)

    suspend fun remove(path: MenuPath, ids: List<String>)

    suspend fun move(path: MenuPath, ids: List<String>, before: String?)

    fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item>

    suspend fun export(path: MenuPath = MenuPath.Root): String

    fun counters(path: MenuPath, properties: List<String>, filter: Filter? = null): Flow<Map<String, Map<String, String>>> = emptyFlow()

    val link: Flow<LinkState> get() = flowOf(LinkState.Up)

    val writeContext: CoroutineContext? get() = EmptyCoroutineContext

    fun supportsWritePlan(path: MenuPath): Boolean = true

    suspend fun packs(store: TextStore? = null): List<Pack> = emptyList()

    suspend fun nativeMenu(): NativeMenu? = null

    suspend fun openWrtPanels(): OpenWrtPanels? = null

    // what the host itself runs for an edit where that is not the command line of the platform or needs what the session knows, as the
    // package manager of a Linux host or the address of an API. Empty where the edit has no command to copy
    fun hostCommand(path: MenuPath, kind: EditKind, ids: List<String>, values: Map<String, String?>): String? = null

    // what brings the commands of hostCommand into force at the end of a script, as the apply of a firewall of OPNsense
    fun hostApply(path: MenuPath): String? = null

    // the titles and labels of the bundled windows as the router's own interface names them, in the language of the app
    suspend fun words(store: TextStore? = null): Map<String, String> = emptyMap()

    // the router asked for a new password at login; the session works until one is given
    val passwordExpired: Boolean get() = false

    suspend fun changePassword(old: String, new: String): Unit = throw DeviceException(ErrorCategory.Unsupported, "the password of this account cannot be changed here")

    val safeMode: SafeMode?

    val ssh: SshSession?

    val terminalSession: TerminalSession? get() = ssh

    val fileChannel: SftpClient? get() = null

    fun close()
}

// a form names a field taken off with null, and a table that looks a change up takes null for a field left as it was
internal fun emptied(changes: Map<String, String?>): Map<String, String> = changes.mapValues { it.value.orEmpty() }

// false for a path the device has not, any other error goes up
suspend fun present(ask: suspend () -> Unit): Boolean = try {
    ask()
    true
} catch (e: DeviceException) {
    if (e.category != ErrorCategory.MissingItem) throw e
    false
}

interface SafeMode {
    val active: Flow<Boolean>

    // RouterOS keeps 100 actions of history; past that it leaves Safe Mode on its own and undoes nothing
    val actions: Flow<Int>

    suspend fun enter(): Boolean

    suspend fun commit()

    suspend fun rollback()

    val stranded: Flow<Boolean> get() = flowOf(false)

    suspend fun settle(keep: Boolean) {}
}
