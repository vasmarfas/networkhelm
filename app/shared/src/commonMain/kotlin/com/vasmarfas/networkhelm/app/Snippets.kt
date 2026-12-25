package com.vasmarfas.networkhelm.app

import androidx.compose.runtime.staticCompositionLocalOf
import com.vasmarfas.networkhelm.session.failureOf
import com.vasmarfas.networkhelm.session.filled
import com.vasmarfas.networkhelm.session.keep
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
import kotlinx.serialization.json.jsonObject

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Snippet(
    val name: String,
    val text: String,
    // a path such as AAA/cao, empty at the top. Left out while empty: the file and the records stay as versions up to 1.4 read them
    @EncodeDefault(EncodeDefault.Mode.NEVER) val folder: String = "",
    // \r, \t, \p and the rest type as keys. A snippet of a version up to 1.4 keeps its backslashes as text, a script among them
    @EncodeDefault(EncodeDefault.Mode.NEVER) val keys: Boolean = false,
) {
    val title: String get() = name.ifEmpty { text.lineSequence().first() }
}

class Snippets(private val storage: Storage, clock: HlcClock = HlcClock()) {
    private val list = MutableStateFlow<List<Snippet>>(emptyList())
    val all: StateFlow<List<Snippet>> = list.asStateFlow()
    val records = FileRecords(storage, FILE, "snippet", clock)
    private val lock = Mutex()

    var failure: Exception? = null
        private set

    // a file the system does not give is told as a damaged one
    suspend fun load() = lock.withLock { failureOf { read() }?.let { failure = it } }

    // the editor changes the list it opened with; what another copy of the app added or removed since stays so
    suspend fun save(opened: List<Snippet>, edited: List<Snippet>) = lock.withLock {
        read()
        failure?.let { throw IllegalStateException("the snippets could not be read, not overwriting them", it) }
        val stored = list.value
        write(edited.filter { it in stored || it !in opened } + stored.filter { it !in opened && it !in edited })
        read()
    }

    // the snippets merged with those of the other devices: those here keep their places, those from elsewhere come after them
    suspend fun apply(merged: List<Record>) = lock.withLock {
        read()
        failure?.let { throw IllegalStateException("the snippets could not be read, not overwriting them", it) }
        records.put(merged, Snippet.serializer()) { snippets ->
            val stored = list.value
            write(stored.filter { it in snippets } + snippets.filter { it !in stored })
        }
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
        val beside = records.beside(Snippet.serializer(), text?.let { entries(list.value).keys })
        if (beside.entries.isNotEmpty()) {
            list.value = if (text == null) beside.entries else list.value + beside.entries
            if (!storage.keep(FILE, json.encodeToString(serializer, list.value))) return@match null
        }
        beside.unread + entries(list.value)
    }

    private suspend fun write(snippets: List<Snippet>) {
        storage.write(FILE, json.encodeToString(serializer, snippets))
        list.value = snippets
    }

    companion object {
        const val FILE = "snippets.json"
        private val serializer = ListSerializer(Snippet.serializer())
        private val json = Json { prettyPrint = true }

        // a snippet is its name, text and folder: an edited or moved one is another snippet, so two devices that edit one at once keep
        // both, and one command may lie in two folders. One outside folders keeps the id of 1.4, and a device of 1.4 puts the others back at the top
        private fun entries(snippets: List<Snippet>) = snippets.associate { snippet ->
            val id = if (snippet.folder.isEmpty()) recordId(snippet.name, snippet.text) else recordId(snippet.name, snippet.text, snippet.folder)
            id to recordJson.encodeToJsonElement(Snippet.serializer(), snippet).jsonObject
        }
    }
}

val LocalSnippets = staticCompositionLocalOf<Snippets?> { null }
