package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.app.DeviceKind
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.Storage
import com.vasmarfas.networkhelm.app.folderOf
import com.vasmarfas.networkhelm.session.filled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal enum class Widget { Status, Problems, Cpu, Memory, Disk, Time, Versions, Interfaces }
internal enum class Order { Name, Issues, Cpu, Memory, Disk, Slow }

@Serializable
internal data class FleetLayout(
    val name: String = "",
    val group: String? = null,
    val kind: DeviceKind? = null,
    val widgets: List<Widget> = listOf(Widget.Status, Widget.Problems, Widget.Cpu, Widget.Memory, Widget.Time, Widget.Versions),
    val order: Order = Order.Issues,
    val columns: Int = 0,
) {
    fun includes(router: SavedRouter): Boolean {
        if (kind != null && kind != router.protocol.kind) return false
        if (group == null) return true
        val path = folderOf(router.group)
        return path == group || group.isNotEmpty() && path.startsWith("$group/")
    }
}

internal fun folders(book: List<SavedRouter>): List<String> = buildSet {
    for (router in book) {
        var path = folderOf(router.group)
        add(path)
        while ('/' in path) {
            path = path.substringBeforeLast('/')
            add(path)
        }
    }
}.sorted()

@Serializable
private data class Panels(val items: List<FleetLayout> = listOf(FleetLayout()), val active: Int = 0)

internal class FleetLayouts(private val storage: Storage, private val scope: CoroutineScope) {
    private val file = "fleet-layouts-v1.json"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var panels by mutableStateOf(Panels())
    private var loaded = false
    var failure by mutableStateOf(false)
        private set
    val items get() = panels.items
    val index get() = panels.active
    val current get() = items[index]

    suspend fun load() = lock.withLock {
        if (loaded) return@withLock
        try {
            val text = storage.filled(file)
            if (text != null) {
                val read = json.decodeFromString<Panels>(text)
                require(read.active in read.items.indices && read.items.all { it.columns in 0..4 && it.widgets.distinct() == it.widgets })
                panels = read
            }
            loaded = true
            failure = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = true
        }
    }

    fun select(index: Int) {
        if (index in items.indices) save(panels.copy(active = index))
    }

    fun edit(layout: FleetLayout, add: Boolean = false) {
        val next = items.toMutableList()
        if (add) next.add(layout) else next[index] = layout
        save(Panels(next, if (add) next.lastIndex else index))
    }

    fun remove() {
        if (items.size < 2) return
        val next = items.toMutableList()
        next.removeAt(index)
        save(Panels(next, index.coerceAtMost(next.lastIndex)))
    }

    private fun save(next: Panels) {
        panels = next
        if (!loaded) return
        scope.launch {
            lock.withLock {
                if (panels !== next) return@withLock
                try {
                    storage.write(file, json.encodeToString(next))
                    failure = false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure = true
                }
            }
        }
    }
}
