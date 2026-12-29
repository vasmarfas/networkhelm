package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.discovery.Found
import com.vasmarfas.networkhelm.discovery.MndpSighting
import com.vasmarfas.networkhelm.discovery.scan as sweep
import com.vasmarfas.networkhelm.miknative.RomonTarget
import com.vasmarfas.networkhelm.miknative.WinBoxAddressBook
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.openwrt.OpenWrtLogin
import com.vasmarfas.networkhelm.openwrt.OpenWrtProtocol
import com.vasmarfas.networkhelm.openwrt.connectOpenWrt as connectOverUbus
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.connectRouterOs
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.Login
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.sync.Folder
import com.vasmarfas.networkhelm.transport.TrustKind
import com.vasmarfas.networkhelm.transport.TrustPolicy
import com.vasmarfas.networkhelm.transport.TrustStore
import com.vasmarfas.networkhelm.winbox.WinBoxSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface Storage : TextStore

class MemoryStorage : Storage {
    private val lock = Mutex()
    private val documents = HashMap<String, String>()

    override suspend fun read(name: String) = lock.withLock { documents[name] }

    override suspend fun write(name: String, text: String) = lock.withLock { documents[name] = text }
}

class Services(
    val storage: Storage,
    trust: TrustStore,
    val neighbors: Flow<MndpSighting>?,
    secrets: Secrets = MemorySecrets(),
    val refreshNeighbors: (suspend () -> Unit)? = null,
    val localNetwork: () -> Boolean = { true },
    val browserAccess: BrowserAccess? = null,
    val scan: ((List<String>) -> Flow<Found>)? = { sweep(it) },
    val sshAgent: Boolean = false,
    // where the import of ssh_config takes ~/.ssh/config without a dialog and follows its Include and IdentityFile
    val sshHome: SshHome? = null,
    // the app draws through the graphics card and can draw in memory from the next start instead
    val renderChoice: Boolean = false,
    val connectOpenWrt: suspend (OpenWrtLogin, TrustPolicy) -> DeviceSession = { login, trust ->
        if (login.protocol == OpenWrtProtocol.Ssh) throw DeviceException(ErrorCategory.Unsupported, "SSH is not available on this platform")
        connectOverUbus(login, trust)
    },
    val connectLogin: suspend (Login, TrustPolicy) -> DeviceSession = { login, trust -> login.connect(trust) },
    val networkInterfaces: (() -> List<String>)? = null,
    // link: the label from networkInterfaces, or the MAC of this device that the user typed where typedMac is set
    val connectMacTelnet: (suspend (mac: String, user: String, pass: String, link: String?, encoding: ApiEncoding, radius: Boolean, scope: CoroutineScope) -> DeviceSession)? = null,
    // iOS does not tell apps the MAC of the device, and the router sends its answers of MAC-Telnet to the MAC the client names
    val typedMac: Boolean = false,
    val connectTcp8291: (suspend (host: String, port: Int, user: String, pass: String, encoding: ApiEncoding, radius: Boolean, scope: CoroutineScope) -> DeviceSession)? = null,
    // the agent at host and port logs in with user and pass, the session is that of the target behind it
    val connectRomon: (suspend (host: String, port: Int, user: String, pass: String, target: RomonTarget, encoding: ApiEncoding, scope: CoroutineScope) -> DeviceSession)? = null,
    val readWinBoxBook: (ByteArray) -> List<WinBoxSession>? = WinBoxAddressBook::read,
    val releases: (suspend () -> String?)? = null,
    val store: Store? = null,
    val playUpdates: PlayUpdates? = null,
    val installer: AppInstaller? = null,
    val standardWindowsDownload: String? = null,
    val changelog: (suspend (version: String) -> String?)? = null,
    val standalone: Boolean = false,
    val pageRouter: SavedRouter? = null,
    // whether this copy of the app synchronises: of two copies on one data folder of the desktop, the one that holds its lock. Null on a
    // page a router or a gateway serves, which works with the data of that host and never synchronises
    val syncLock: (() -> Boolean)? = { true },
    // the folder of synchronisation the user picked, by the place the platform names it with, where the platform has folders
    val syncFolder: (String) -> Folder? = { null },
    val connect: suspend (RouterOsLogin, TrustPolicy, CoroutineScope) -> DeviceSession = { login, trust, scope -> connectRouterOs(login, trust, scope) },
) {
    private val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    // a password, key or fingerprint kept or forgotten, for synchronisation to take with a round soon
    val edits: SharedFlow<Unit> = changed

    val trust: TrustStore = object : TrustStore by trust {
        override suspend fun put(host: String, port: Int, kind: TrustKind, fingerprint: String) {
            trust.put(host, port, kind, fingerprint)
            changed.tryEmit(Unit)
        }
    }

    val secrets: Secrets = object : Secrets by secrets {
        override suspend fun put(key: String, value: String) {
            secrets.put(key, value)
            changed.tryEmit(Unit)
        }

        override suspend fun delete(key: String) {
            secrets.delete(key)
            changed.tryEmit(Unit)
        }
    }
}
