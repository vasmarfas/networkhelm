package com.vasmarfas.networkhelm.ui.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.app.LockingStorage
import com.vasmarfas.networkhelm.app.Storage
import com.vasmarfas.networkhelm.session.filled
import com.vasmarfas.networkhelm.session.peek
import com.vasmarfas.networkhelm.ui.log.LogLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

enum class CommentMode { Above, InColumn, Hidden }

@Serializable
data class TableLayout(
    val columns: List<String> = emptyList(),
    val widths: Map<String, Float> = emptyMap(),
    val sort: List<SavedSort> = emptyList(),
    val detail: Boolean = false,
    val categories: Boolean = false,
    // a table without a mode of its own shows comments as the settings say
    val comments: CommentMode? = null,
    val log: LogLayout? = null,
    val expanded: List<String> = emptyList(),
    // the categories folded by their headers, by name
    val folded: List<String> = emptyList(),
    // the saved routers of the connection screen as the tree of their folders, not the table
    val tree: Boolean = false,
    val views: Map<String, SavedView> = emptyMap(),
    val categoryField: String? = null,
)

@Serializable
data class SavedView(
    val columns: List<String>,
    val widths: Map<String, Float>,
    val sort: List<SavedSort>,
    val detail: Boolean,
    val categories: Boolean,
    val comments: CommentMode?,
    val query: String,
    val conditions: List<Condition>,
    val quick: String?,
    val choice: String?,
    val categoryField: String? = null,
)

@Serializable
class SavedSort(val column: String, val ascending: Boolean)

class TableLayouts(private val storage: Storage) {
    private val layouts = mutableStateMapOf<String, TableLayout>()
    internal var loaded by mutableStateOf(false)
        private set

    // the tables this copy of the app changed since it last wrote the file: another copy keeps the layouts of its own tables there too
    private val touched = HashSet<String>()

    operator fun get(path: String): TableLayout? = layouts[path]

    operator fun set(path: String, layout: TableLayout) {
        layouts[path] = layout
        touched += path
    }

    // a mode picked in the settings is meant for every table, the ones that kept a mode of their own too
    fun followComments() {
        for ((path, layout) in layouts.toMap()) {
            if (layout.comments != null) set(path, layout.copy(comments = null))
        }
    }

    suspend fun keep() {
        val previous = mutableMapOf<String, TableLayout>()
        for ((path, value) in stored(storage.peek(FILE)).orEmpty()) {
            previous[path] = try {
                json.decodeFromJsonElement(TableLayout.serializer(), value)
            } catch (e: IllegalArgumentException) {
                continue
            }
        }
        layouts.putAll(previous.filterKeys { it !in touched })
        loaded = true
        snapshotFlow { layouts.toMap() }.collectLatest { current ->
            if (touched.isEmpty()) return@collectLatest
            delay(500)
            val mine = current.filterKeys { it in touched }
            if (save(mine, previous)) {
                previous.putAll(mine)
                for ((path, layout) in mine) if (layouts[path] == layout) touched -= path
            }
        }
    }

    private suspend fun save(mine: Map<String, TableLayout>, previous: Map<String, TableLayout>): Boolean {
        val write: suspend () -> Boolean = write@{
            val file = stored(storage.filled(FILE))?.toMutableMap() ?: return@write false
            for ((path, layout) in mine) {
                val before = previous[path]?.let { json.encodeToJsonElement(TableLayout.serializer(), it).jsonObject }.orEmpty()
                val next = json.encodeToJsonElement(TableLayout.serializer(), layout).jsonObject
                val current = (file[path] as? JsonObject).orEmpty()
                // keep fields written by another copy, including ones this version doesn't know
                file[path] = JsonObject((current - (before.keys - next.keys)) + next.filter { (key, value) -> before[key] != value })
            }
            storage.write(FILE, JsonObject(file).toString())
            true
        }
        return try {
            if (storage is LockingStorage) storage.exclusive(FILE, write) else lock.withLock { write() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private fun stored(text: String?): JsonObject? {
        if (text == null) return JsonObject(emptyMap())
        return try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        const val FILE = "tables.json"
        val lock = Mutex()
        val json = Json { ignoreUnknownKeys = true }
    }
}

// a table whose sort and widths outlive it, kept under its name; the layouts are read from storage after the first frame,
// so a table shown at the start, as on the connect screen, takes its layout when it comes
@Composable
fun <K> rememberKeptTable(tables: TableLayouts, name: String): TableState<K> {
    val state = remember(name) { TableState<K>() }
    val saved = tables[name]
    var taken by remember(name) { mutableStateOf(false) }
    LaunchedEffect(name, saved != null) {
        if (saved == null || taken) return@LaunchedEffect
        taken = true
        state.sort = saved.sort.map { SortKey(it.column, it.ascending) }
        saved.widths.forEach { (column, width) -> state.widths[column] = width.dp }
    }
    LaunchedEffect(name) {
        // the widths and the sort of the table, the rest of its layout as the window that keeps it left it
        snapshotFlow { state.widths.mapValues { it.value.value } to state.sort.map { SavedSort(it.column, it.ascending) } }
            .drop(1).collect { (widths, sort) -> tables[name] = (tables[name] ?: TableLayout()).copy(widths = widths, sort = sort) }
    }
    return state
}
