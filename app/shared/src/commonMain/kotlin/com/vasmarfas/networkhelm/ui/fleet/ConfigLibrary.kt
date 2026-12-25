package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.app.LockingStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.offline.configOf
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.filled
import com.vasmarfas.networkhelm.sync.recordId
import com.vasmarfas.networkhelm.ui.main.RouterTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

@Serializable
internal data class CopyInfo(
    val key: String,
    val address: String,
    val identity: String,
    val version: String,
    val platform: Platform,
    val instant: Long,
    val bytes: Int,
)

private val copiesLock = Mutex()

internal class ConfigLibrary(private val services: Services) {
    private val index = "config-copies-v1.json"
    private val format = Json { ignoreUnknownKeys = true }
    var entries by mutableStateOf<List<CopyInfo>>(emptyList())
        private set

    private suspend fun <T> access(action: suspend (String?) -> T): T = copiesLock.withLock {
        val storage = services.storage
        val current: suspend () -> T = {
            val source = storage.filled(index)
            entries = source?.let { format.decodeFromString<List<CopyInfo>>(it) }.orEmpty()
            action(source)
        }
        if (storage is LockingStorage) storage.exclusive(index, current) else current()
    }

    suspend fun load() = access { }

    private suspend fun writeIndex(source: String?, next: List<CopyInfo>) {
        val storage = services.storage
        try {
            storage.write(index, format.encodeToString(next))
        } catch (e: Exception) {
            try {
                if (storage.read(index) != source) storage.write(index, source ?: "[]")
            } catch (rollback: Exception) {
                e.addSuppressed(rollback)
            }
            throw e
        }
    }

    suspend fun save(tab: RouterTab): Result = save(tab.address, tab.session) { tab.session === it }

    suspend fun save(address: String, session: DeviceSession, current: (DeviceSession) -> Boolean): Result {
        val device = session.device
        if (!session.capabilities.export || session.capabilities.offline) return Result.Unsupported
        val text = session.export()
        val size = withContext(Dispatchers.Default) {
            if (text.isBlank() || configOf(device.platform, text).menus.isEmpty()) return@withContext 0
            text.encodeToByteArray().size
        }
        if (size == 0) return Result.Unsupported
        return access { source ->
            if (!current(session)) return@access Result.Missing
            val now = Clock.System.now()
            val key = recordId(address, device.identity, device.platform.name, now.toString(), entries.size.toString())
            val entry = CopyInfo(key, address, device.identity, device.version, device.platform, now.toEpochMilliseconds(), size)
            val next = listOf(entry) + entries
            withContext(NonCancellable) {
                services.secrets.put("config-copy/$key", text)
                try {
                    writeIndex(source, next)
                } catch (e: Exception) {
                    try {
                        services.secrets.delete("config-copy/$key")
                    } catch (cleanup: Exception) {
                        e.addSuppressed(cleanup)
                    }
                    throw e
                }
                entries = next
            }
            Result.Saved
        }
    }

    suspend fun read(entry: CopyInfo) = access {
        if (entry in entries) services.secrets.get("config-copy/" + entry.key) else null
    }

    suspend fun remove(entry: CopyInfo) = access { source ->
        if (source == null || entry !in entries) return@access
        val next = entries - entry
        withContext(NonCancellable) {
            writeIndex(source, next)
            try {
                services.secrets.delete("config-copy/" + entry.key)
            } catch (e: Exception) {
                try {
                    services.storage.write(index, source)
                } catch (rollback: Exception) {
                    entries = next
                    e.addSuppressed(rollback)
                }
                throw e
            }
            entries = next
        }
    }
}
