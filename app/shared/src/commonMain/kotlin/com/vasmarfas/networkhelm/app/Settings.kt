package com.vasmarfas.networkhelm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.vasmarfas.networkhelm.session.failureOf
import com.vasmarfas.networkhelm.session.filled
import com.vasmarfas.networkhelm.session.keep
import com.vasmarfas.networkhelm.session.peek
import com.vasmarfas.networkhelm.sync.FileRecords
import com.vasmarfas.networkhelm.sync.HlcClock
import com.vasmarfas.networkhelm.sync.Record
import com.vasmarfas.networkhelm.sync.readable
import com.vasmarfas.networkhelm.sync.recordJson
import com.vasmarfas.networkhelm.ui.kit.UiDensity
import com.vasmarfas.networkhelm.ui.table.CommentMode
import com.vasmarfas.networkhelm.ui.theme.AccentPresets
import com.vasmarfas.networkhelm.ui.theme.BundledThemes
import com.vasmarfas.networkhelm.ui.theme.DefaultAccent
import com.vasmarfas.networkhelm.ui.theme.HexColor
import com.vasmarfas.networkhelm.ui.theme.Modern
import com.vasmarfas.networkhelm.ui.theme.ThemeFile
import com.vasmarfas.networkhelm.ui.theme.accented
import com.vasmarfas.networkhelm.ui.theme.systemAccent
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

enum class BarItem { Router, Cpu, Memory, Disk, Traffic, Uptime, Clock }

// the tabs of the other routers: dropped and read again on return, kept reading, or kept while the app holds less memory than its limit
enum class BackgroundTabs { Unload, Keep, Memory }

// what the routers of a folder in the list of saved ones are sorted by, with empty values last
enum class SavedOrder { Address, Comment, User }

@Serializable
data class Settings(
    val language: String? = null,
    val theme: String = Modern.name,
    val dark: Boolean? = null,
    @Serializable(HexColor::class) val accent: Color = DefaultAccent,
    val systemColours: Boolean = true,
    val scale: Float = 1f,
    val probe: Boolean = true,
    val confirmRemoval: Boolean = true,
    val tablesAsTabs: Boolean = false,
    val rowSpacing: Int = 0,
    // null leaves it to the device: compact on a phone, normal elsewhere
    val density: UiDensity? = null,
    val columnLines: Boolean = true,
    val comments: CommentMode = CommentMode.Above,
    val listsBelow: Boolean = false,
    val menuBelow: Boolean = false,
    val connectSplit: Float? = null,
    // null until the user shows or hides it: then the panel stands in a window wide enough for it and the toolbar of a router
    val connectionPanel: Boolean? = null,
    val connectionPanelWidth: Float? = null,
    val connectionPanelCollapsed: Boolean = false,
    val menuCollapsed: Boolean = false,
    val assistantWindow: Boolean = false,
    val assistantAccess: String = "Diagnostics",
    val assistantConfig: Boolean = true,
    val assistantDocs: Boolean = true,
    val assistantMcp: Boolean = true,
    val assistantTools: Boolean = true,
    val fleetWindow: Boolean = true,
    val assistantWidth: Float? = null,
    val fleetWidth: Float? = null,
    val savedOrder: SavedOrder = SavedOrder.Address,
    val fleetCpu: Boolean = true,
    val fleetMemory: Boolean = true,
    val fleetBoard: Boolean = true,
    val fleetLimit: Int = 90,
    val fleetPeriod: Int = 30,
    val resourceBar: Boolean = true,
    val barAbove: Boolean = false,
    val barOrder: List<BarItem> = BarItem.entries,
    val barHidden: Set<BarItem> = emptySet(),
    val barInterface: String = "",
    val terminalLines: Int = 10000,
    val terminalCopyOnSelect: Boolean = false,
    val snippetPanel: Boolean = false,
    val snippetPanelLeft: Boolean = false,
    val snippetPanelWidth: Float? = null,
    val hidePasswords: Boolean = true,
    val checkUpdates: Boolean = true,
    val testingUpdates: Boolean? = null,
    val softwareRendering: Boolean = false,
    // the menu and the windows of RouterOS over TCP 8291 only from the descriptions of the router, read and written over that port, as WinBox shows them
    val winBoxMode: Boolean = false,
    val backgroundTabs: BackgroundTabs = BackgroundTabs.Memory,
    // megabytes, null leaves the limit to the app
    val backgroundMemory: Int? = null,
)

val LocalSettings = staticCompositionLocalOf { Settings() }

val LocalAppSettings = staticCompositionLocalOf<AppSettings?> { null }

const val HiddenValue = "••••••••"

class AppSettings(private val storage: Storage, clock: HlcClock = HlcClock()) {
    var current by mutableStateOf(Settings())
        private set
    val themes = mutableStateListOf<ThemeFile>()
    var failure by mutableStateOf<String?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    private var themesUnread = false
    val settingRecords = FileRecords(storage, SETTINGS, "setting", clock, lasting = true)
    val themeRecords = FileRecords(storage, THEMES, "theme", clock)

    // an edit of the user and the settings of other devices go into the files one after the other
    private val lock = Mutex()

    // a name that became bundled may already belong to a saved theme
    val all: List<ThemeFile>
        get() = if (themes.isEmpty()) BundledThemes else BundledThemes.filterNot { builtIn -> themes.any { it.name == builtIn.name } } + themes

    val theme: ThemeFile
        get() {
            val name = current.theme
            themes.firstOrNull { it.name == name }?.let { return it }
            return if (name == Modern.name) Modern else BundledThemes.firstOrNull { it.name == name } ?: Modern
        }

    // the chosen theme in the colours it is drawn with, the system's where the settings ask for them and the platform has them
    @Composable
    fun drawnTheme(): ThemeFile {
        val preset = current.accent.takeIf { seed -> AccentPresets.any { it.first == seed } }
        val accent = systemAccent().takeIf { current.systemColours } ?: preset ?: DefaultAccent
        val chosen = theme
        return remember(chosen, accent) { chosen.accented(accent) }
    }

    suspend fun load() = lock.withLock {
        failure = null
        var firstRun = false
        failureOf {
            settingRecords.match { existing ->
                var settings: Settings? = null
                failureOf {
                    settings = storage.filled(SETTINGS)?.let { json.decodeFromString(Settings.serializer(), it) }
                    firstRun = settings == null && !loaded && !existing
                }?.let { failure = "$SETTINGS: ${it.message}" }
                // a file that is lost or cannot be read has its settings in the records
                (settings ?: if (existing) current.with(settingRecords.stored()) else null)?.let(::use)
                // a file this version cannot read is written over with the next change and matched then
                if (failure == null) settingEntries(current) else null
            }
        }?.let { failure = "$SETTINGS: ${it.message}" }
        failureOf { readThemes() }?.let {
            themesUnread = true
            failure = "$THEMES: ${it.message}"
        }
        loaded = true
        firstRun && failure == null
    }

    suspend fun change(edit: (Settings) -> Settings) = lock.withLock {
        val before = current
        use(edit(before))
        storage.write(SETTINGS, json.encodeToString(Settings.serializer(), edit(stored(storage.read(SETTINGS)) ?: before)))
        settingRecords.match { stored(storage.read(SETTINGS))?.let { settingEntries(it) } }
    }

    // a part of a screen is moved at once; settings that could not be written go to the file whole with the next change that is,
    // and the records take what was moved with the next change or start
    suspend fun arrange(edit: (Settings) -> Settings) {
        lock.withLock {
            val before = current
            use(edit(before))
            storage.keep(SETTINGS, json.encodeToString(Settings.serializer(), edit(stored(storage.peek(SETTINGS)) ?: before)))
        }
    }

    // the records of the settings and themes as the files hold them now
    suspend fun records(): List<Record> = lock.withLock {
        settingRecords.match { stored(storage.read(SETTINGS))?.let { settingEntries(it) } }
        readThemes()
        settingRecords.take() + themeRecords.take()
    }

    // the settings merged with those of the other devices of the vault; those that stay on each device are left as they are here. A
    // setting changed since the round read the file waits with them for the next round
    suspend fun applySettings(merged: List<Record>) = lock.withLock {
        settingRecords.match { stored(storage.read(SETTINGS))?.let { settingEntries(it) } }
        if (settingRecords.edited) return@withLock
        val shared = merged.filterNot { it.id in DEVICE_SETTINGS }
        val settings = (stored(storage.read(SETTINGS)) ?: current).with(shared)
        use(settings)
        storage.write(SETTINGS, json.encodeToString(Settings.serializer(), settings))
        val encoded = recordJson.encodeToJsonElement(Settings.serializer(), settings).jsonObject
        val normalized = shared.map { record -> encoded[record.id]?.takeIf { !record.deleted && readable(record) }?.let { record.copy(data = JsonObject(record.data + ("value" to it))) } ?: record }
        settingRecords.keep(settingRecords.all.filter { it.id in DEVICE_SETTINGS } + normalized)
    }

    // the themes merged with those of the other devices: those here keep their places, those from elsewhere come after them
    suspend fun applyThemes(merged: List<Record>) = lock.withLock {
        readThemes()
        check(!themesUnread) { "$THEMES could not be read, not overwriting it" }
        themeRecords.put(merged, ThemeFile.serializer()) { kept ->
            val stored = themes.toList()
            write(stored.mapNotNull { theme -> kept.firstOrNull { it.name == theme.name } } + kept.filter { theme -> stored.none { it.name == theme.name } })
        }
    }

    private suspend fun readThemes() = themeRecords.match {
        val text = storage.filled(THEMES)
        val stored = try {
            text?.let { json.decodeFromString(serializer, it) } ?: themes.toList()
        } catch (e: IllegalArgumentException) {
            themesUnread = true
            failure = "$THEMES: ${e.message}"
            return@match null
        }
        themesUnread = false
        val beside = themeRecords.beside(ThemeFile.serializer(), text?.let { entries(stored).keys })
        val listed = if (text == null && beside.entries.isNotEmpty()) beside.entries else stored + beside.entries
        if (beside.entries.isNotEmpty() && !storage.keep(THEMES, json.encodeToString(serializer, listed))) return@match null
        show(listed)
        beside.unread + entries(listed)
    }

    // another copy of the app writes the same file: an edit goes onto the settings as the file has them now, and this copy shows
    // only its own edits until it starts again; a file it cannot read is written over, as before
    private fun stored(text: String?): Settings? = text?.let {
        try {
            json.decodeFromString(Settings.serializer(), it)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    // a value this version cannot read leaves the one there is
    private fun Settings.with(records: List<Record>): Settings {
        val fields = recordJson.encodeToJsonElement(Settings.serializer(), this).jsonObject
        val values = records.filter { !it.deleted && it.id in fields && readable(it) }.mapNotNull { record -> record.data["value"]?.let { record.id to it } }
        return recordJson.decodeFromJsonElement(Settings.serializer(), JsonObject(fields + values))
    }

    // every setting is an entry of its own, so that two devices changing two settings keep both; a setting or a value that a newer version
    // added stays as it came
    private suspend fun settingEntries(settings: Settings): Map<String, JsonObject> {
        val own = recordJson.encodeToJsonElement(Settings.serializer(), settings).jsonObject.mapValues { (_, value) -> JsonObject(mapOf("value" to value)) }
        return own + settingRecords.stored().filter { !it.deleted && (it.id !in own || !readable(it)) }.associate { it.id to it.data }
    }

    private fun entries(themes: List<ThemeFile>) =
        themes.distinctBy { it.name }.associate { it.name to recordJson.encodeToJsonElement(ThemeFile.serializer(), it).jsonObject }

    // the language goes to the platform before the shell reads the new settings, so that it composes in it
    private fun use(settings: Settings) {
        setLanguage(settings.language)
        current = settings
    }

    suspend fun keep(theme: ThemeFile): ThemeFile {
        val kept = if (BundledThemes.any { it.name == theme.name }) theme.copy(name = "${theme.name} *") else theme
        update { list -> list.filterNot { it.name == kept.name } + kept }
        return kept
    }

    suspend fun remove(theme: ThemeFile) = update { list -> list.filterNot { it.name == theme.name } }

    private suspend fun update(edit: (List<ThemeFile>) -> List<ThemeFile>) = lock.withLock {
        // another copy of the app may have kept or removed a theme since this one read the list
        readThemes()
        check(!themesUnread) { "$THEMES could not be read, not overwriting it" }
        write(edit(themes.toList()))
        readThemes()
    }

    private suspend fun write(themes: List<ThemeFile>) {
        storage.write(THEMES, json.encodeToString(serializer, themes))
        show(themes)
    }

    private fun show(listed: List<ThemeFile>) {
        if (themes.toList() == listed) return
        themes.clear()
        themes.addAll(listed)
    }

    companion object {
        private const val SETTINGS = "settings.json"
        private const val THEMES = "themes.json"
        private val serializer = ListSerializer(ThemeFile.serializer())

        // the settings that stay on the device, as they follow its screen and graphics card; the language, the theme and its colours, the comments of
        // tables, the confirmations, the hidden passwords and the check for updates go to the other devices, and so does a setting of a
        // newer version
        val DEVICE_SETTINGS = setOf(
            "scale", "probe", "tablesAsTabs", "rowSpacing", "density", "columnLines", "listsBelow", "menuBelow", "connectSplit", "resourceBar", "barAbove",
            "connectionPanel", "connectionPanelWidth", "connectionPanelCollapsed", "menuCollapsed",
            "assistantWindow", "fleetWindow", "assistantWidth", "fleetWidth",
            "assistantAccess", "assistantConfig", "assistantDocs", "assistantMcp", "assistantTools",
            "barOrder", "barHidden", "barInterface", "terminalLines", "terminalCopyOnSelect", "snippetPanel", "snippetPanelLeft", "snippetPanelWidth", "softwareRendering",
            "backgroundTabs", "backgroundMemory", "testingUpdates",
        )

        val json = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

        private fun readable(record: Record): Boolean = readable(Settings.serializer(), JsonObject(record.data["value"]?.let { mapOf(record.id to it) }.orEmpty()))
    }
}
