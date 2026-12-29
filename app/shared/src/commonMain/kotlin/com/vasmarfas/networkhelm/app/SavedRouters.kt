package com.vasmarfas.networkhelm.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.session.failureOf
import com.vasmarfas.networkhelm.session.filled
import com.vasmarfas.networkhelm.session.keep
import com.vasmarfas.networkhelm.snmp.AuthProtocol
import com.vasmarfas.networkhelm.snmp.PrivProtocol
import com.vasmarfas.networkhelm.sync.FileRecords
import com.vasmarfas.networkhelm.sync.HlcClock
import com.vasmarfas.networkhelm.sync.Record
import com.vasmarfas.networkhelm.sync.recordId
import com.vasmarfas.networkhelm.sync.recordJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SavedRouter(
    val address: String,
    val user: String,
    val protocol: Access = Access.ApiSsl,
    val group: String = "",
    val comment: String = "",
    val encoding: ApiEncoding = ApiEncoding.Utf8,
    val agent: Boolean = false,
    val via: String = "",
    // via is the RoMON agent, and the address is the RoMON id of the router behind it. Left out while off, as radius
    @EncodeDefault(EncodeDefault.Mode.NEVER) val romon: Boolean = false,
    val snmpAuth: AuthProtocol = AuthProtocol.Sha1,
    val snmpPriv: PrivProtocol = PrivProtocol.Aes,
    // the address and port of SSH of a Keenetic, for its command line
    val ssh: String = "",
    // an account of RADIUS logs in over 8291 with MS-CHAPv2, which the login gives only where it is asked to. Left out while off:
    // the records and the file of a router stay as versions up to 1.4 read them
    @EncodeDefault(EncodeDefault.Mode.NEVER) val radius: Boolean = false,
)

// a group is a path of folders, Moscow/Center/Office 3: the names are trimmed and the empty ones left out, and a group without a slash is
// a folder at the top
fun folderOf(group: String): String = group.split('/').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("/")

class SavedRouters(private val storage: Storage, clock: HlcClock = HlcClock()) {
    private val list = MutableStateFlow<List<SavedRouter>>(emptyList())
    val routers: StateFlow<List<SavedRouter>> = list.asStateFlow()
    // older clients saw a tombstone in place of a switch. Its replacement needs a fresh stamp on every field.
    val records = FileRecords(storage, FILE, "router", clock) { before, after ->
        before["protocol"] == JsonPrimitive(Access.SwOs.name) && before["protocol"] != after["protocol"]
    }

    // an edit of the user and the routers of other devices go into the file one after the other
    private val lock = Mutex()

    var failure by mutableStateOf<Exception?>(null)
        private set

    // a file the system does not give is told as a damaged one
    suspend fun load() = lock.withLock { failureOf { read() }?.let { failure = it } }

    suspend fun save(router: SavedRouter, replace: (SavedRouter) -> Boolean = { true }): Boolean {
        update { routers ->
            routers.filterNot {
                if (it.address != router.address || it.user != router.user) return@filterNot false
                if (!replace(it)) return false
                true
            } + router
        }
        return true
    }

    suspend fun remove(router: SavedRouter) = update { routers -> routers - router }

    suspend fun regroup(selected: Set<SavedRouter>, path: String) = update { routers ->
        require(routers.containsAll(selected))
        val group = folderOf(path)
        routers.map { if (it in selected) it.copy(group = group) else it }
    }

    // a folder takes its routers and the folders under it to the new path
    suspend fun rename(folder: String, path: String) = update { routers ->
        routers.map { router ->
            val group = folderOf(router.group)
            if (group == folder || group.startsWith("$folder/")) router.copy(group = path + group.removePrefix(folder)) else router
        }
    }

    // the routers merged with those of the other devices of the vault
    suspend fun apply(merged: List<Record>) = lock.withLock {
        read()
        failure?.let { throw IllegalStateException("the saved list could not be read, not overwriting it", it) }
        records.put(merged, SavedRouter.serializer(), ::write)
        read()
    }

    private suspend fun read() = records.match {
        val text = storage.filled(FILE)
        try {
            text?.let { list.value = json.decodeFromString(serializer, it) }
            failure = null
        } catch (e: IllegalArgumentException) {
            failure = e
            return@match null
        }
        val beside = records.beside(SavedRouter.serializer(), text?.let { entries(list.value).keys })
        if (beside.entries.isNotEmpty()) {
            list.value = sorted(if (text == null) beside.entries else list.value + beside.entries)
            if (!storage.keep(FILE, json.encodeToString(serializer, list.value))) return@match null
        }
        beside.unread + entries(list.value)
    }

    private suspend inline fun update(change: (List<SavedRouter>) -> List<SavedRouter>) = lock.withLock {
        // a browser may have changed the list through the gateway of the desktop app since it was read
        read()
        failure?.let { throw IllegalStateException("the saved list could not be read, not overwriting it", it) }
        write(change(list.value))
        // the records take the change from the file, as they take the change of any other copy
        read()
    }

    private suspend fun write(routers: List<SavedRouter>) {
        val sorted = sorted(routers)
        storage.write(FILE, json.encodeToString(serializer, sorted))
        list.value = sorted
    }

    private fun sorted(routers: List<SavedRouter>) = routers.sortedWith(compareBy({ it.group }, { it.address }))

    companion object {
        const val FILE = "routers.json"
        private val serializer = ListSerializer(SavedRouter.serializer())
        // a field this version does not know, as the box of the console of the builds before 1.5.0, stays out of the read
        private val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

        // a router is its address and user, as the list and the passwords key it
        private fun entries(routers: List<SavedRouter>) =
            routers.distinctBy { it.address to it.user }.associate { recordId(it.address, it.user) to recordJson.encodeToJsonElement(SavedRouter.serializer(), it).jsonObject }
    }
}
