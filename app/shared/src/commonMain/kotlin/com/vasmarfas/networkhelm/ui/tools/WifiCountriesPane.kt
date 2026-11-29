package com.vasmarfas.networkhelm.ui.tools

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.nettools.RegAllowance
import com.vasmarfas.networkhelm.nettools.RegDomain
import com.vasmarfas.networkhelm.nettools.RegFlag
import com.vasmarfas.networkhelm.nettools.RegRule
import com.vasmarfas.networkhelm.nettools.WifiBand
import com.vasmarfas.networkhelm.nettools.WifiChannels
import com.vasmarfas.networkhelm.nettools.allows
import com.vasmarfas.networkhelm.nettools.channelsOf
import com.vasmarfas.networkhelm.nettools.milliwatts
import com.vasmarfas.networkhelm.nettools.parseRegdb
import com.vasmarfas.networkhelm.nettools.parseRouterOsRanges
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.kit.Labeled
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.Segments
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.table.DataTable
import com.vasmarfas.networkhelm.ui.table.TableColumn
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.reg_channels
import networkhelm.app.shared.generated.resources.reg_code
import networkhelm.app.shared.generated.resources.reg_country
import networkhelm.app.shared.generated.resources.reg_failed
import networkhelm.app.shared.generated.resources.reg_flag_dfs
import networkhelm.app.shared.generated.resources.reg_flag_indoor
import networkhelm.app.shared.generated.resources.reg_flag_ofdm
import networkhelm.app.shared.generated.resources.reg_flag_outdoor
import networkhelm.app.shared.generated.resources.reg_flag_passive
import networkhelm.app.shared.generated.resources.reg_least
import networkhelm.app.shared.generated.resources.reg_mode_country
import networkhelm.app.shared.generated.resources.reg_mode_where
import networkhelm.app.shared.generated.resources.reg_note_linux
import networkhelm.app.shared.generated.resources.reg_note_router
import networkhelm.app.shared.generated.resources.reg_power
import networkhelm.app.shared.generated.resources.reg_read
import networkhelm.app.shared.generated.resources.reg_source
import networkhelm.app.shared.generated.resources.reg_source_linux
import networkhelm.app.shared.generated.resources.reg_source_router
import networkhelm.app.shared.generated.resources.reg_width
import networkhelm.app.shared.generated.resources.reg_world
import networkhelm.app.shared.generated.resources.search_nothing
import networkhelm.app.shared.generated.resources.wifi_band
import networkhelm.app.shared.generated.resources.wifi_channel
import networkhelm.app.shared.generated.resources.wifi_note
import networkhelm.app.shared.generated.resources.wifi_range

// the rules of wireless-regdb and the names of its countries in English and Russian
class Regdb(val domains: List<RegDomain>, val names: Map<String, List<String>>)

suspend fun bundledRegdb(): Regdb = withContext(Dispatchers.Default) {
    Regdb(
        parseRegdb(Res.readBytes("files/wireless-regdb.txt").decodeToString()),
        Res.readBytes("files/wifi-countries.tsv").decodeToString().lineSequence().filter { it.isNotBlank() }.associate { line -> line.split('\t').let { it[0] to it.drop(1) } },
    )
}

private enum class RegMode { Country, Where }

// a country as its rules name it: the code of wireless-regdb, or the name the wireless package of RouterOS takes
private class RegCountry(val key: String, val code: String, val name: String)

private const val WORLD = "00"
private val INFO = MenuPath.parse("interface/wireless/info")

private val flagNames = mapOf(
    RegFlag.Dfs to Res.string.reg_flag_dfs, RegFlag.Indoor to Res.string.reg_flag_indoor, RegFlag.Outdoor to Res.string.reg_flag_outdoor,
    RegFlag.Passive to Res.string.reg_flag_passive, RegFlag.NoOfdm to Res.string.reg_flag_ofdm,
)

private fun mhz(value: Double) = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()

private fun power(dbm: Double) = "${dbm.roundToInt()} (${milliwatts(dbm)})"

// the router is the window the tools were opened from: one of RouterOS with the wireless package tells its own rules country by country
@Composable
internal fun WifiCountriesPane(router: DeviceSession? = null, regdb: suspend () -> Regdb = ::bundledRegdb) {
    val linux by produceState<Regdb?>(null) { value = regdb() }
    val scope = rememberCoroutineScope()
    var fromRouter by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(RegMode.Country) }
    var problem by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val read = remember(router) { mutableStateMapOf<String, List<RegRule>>() }
    val routerNames by produceState<List<String>?>(null, router) {
        value = router?.let { session ->
            try {
                session.run(INFO, "country-list", emptyMap()).firstOrNull()?.get("countries")?.split(',')?.filter { it.isNotEmpty() }
            } catch (e: DeviceException) {
                problem = e.message
                null
            }
        }
    }
    val failed = stringResource(Res.string.reg_failed, "%s")
    suspend fun fetch(name: String): List<RegRule>? = try {
        router?.run(INFO, "country-info", mapOf("country" to name))?.firstOrNull()?.get("ranges")?.let(::parseRouterOsRanges).orEmpty()
    } catch (e: DeviceException) {
        problem = failed.replace("%s", e.message.orEmpty())
        null
    }
    val russian = Locale.current.language == "ru"
    val world = stringResource(Res.string.reg_world)
    val domains = remember(linux) { linux?.domains.orEmpty().associateBy { it.code } }
    val countries = if (fromRouter) {
        routerNames.orEmpty().map { RegCountry(it, "", it) }
    } else {
        linux?.let { book ->
            book.domains.map { domain ->
                val names = book.names[domain.code]
                RegCountry(domain.code, domain.code, if (domain.code == WORLD) world else names?.getOrNull(if (russian) 1 else 0) ?: names?.firstOrNull() ?: domain.code)
            }.sortedWith(compareBy({ it.code != WORLD }, { it.name }))
        }.orEmpty()
    }
    fun rulesOf(country: RegCountry): List<RegRule>? = if (fromRouter) read[country.key] else domains[country.key]?.rules
    val flags = flagNames.mapValues { stringResource(it.value) }
    fun notes(of: Set<RegFlag>) = of.sortedBy { it.ordinal }.mapNotNull { flags[it] }.joinToString(", ")

    if (router != null) {
        Labeled(stringResource(Res.string.reg_source)) {
            Select(fromRouter, listOf(false, true), { if (it) stringResource(Res.string.reg_source_router, router.device.identity) else stringResource(Res.string.reg_source_linux) }, {
                fromRouter = it
                problem = null
            }, Modifier.width(FieldWidth + 100.dp).testTag("reg-source"))
        }
    }
    Text(stringResource(if (fromRouter) Res.string.reg_note_router else Res.string.reg_note_linux), color = Theme.palette.muted, style = Theme.type.small)
    Segments(mode, RegMode.entries, { stringResource(if (it == RegMode.Country) Res.string.reg_mode_country else Res.string.reg_mode_where) }, { mode = it }, Modifier.testTag("reg-mode"))
    problem?.let { Problem(it) }
    if (countries.isEmpty()) return

    when (mode) {
        RegMode.Country -> {
            var chosen by remember(fromRouter) { mutableStateOf<String?>(null) }
            val country = countries.firstOrNull { it.key == chosen } ?: countries.firstOrNull { it.code == if (russian) "RU" else "US" } ?: countries.first()
            Labeled(stringResource(Res.string.reg_country)) {
                Select(country, countries, { if (it.code.isEmpty() || it.code == WORLD) it.name else "${it.name} (${it.code})" }, { chosen = it.key }, Modifier.width(FieldWidth + 100.dp).testTag("reg-country"))
            }
            if (fromRouter && country.key !in read) {
                LaunchedEffect(country.key) { fetch(country.key)?.let { read[country.key] = it } }
            }
            val rules = rulesOf(country) ?: return
            DataTable(
                rows = rules.filter { it.high > 2000 && it.low < 8000 },
                columns = listOf(
                    TableColumn<RegRule>("range", stringResource(Res.string.wifi_range), 110.dp) { "${mhz(it.low)}-${mhz(it.high)}" },
                    TableColumn("channels", stringResource(Res.string.reg_channels), 150.dp) { channelsOf(it) },
                    TableColumn("width", stringResource(Res.string.reg_width), 110.dp) { it.width.toString() },
                    TableColumn("power", stringResource(Res.string.reg_power), 170.dp) { power(it.dbm) },
                    TableColumn("notes", stringResource(Res.string.wifi_note), 260.dp) { notes(it.flags) },
                ),
                key = { "${it.low}-${it.high}-${it.width}" },
                detail = LocalCompact.current,
                modifier = Modifier.fillMaxWidth().height(TableHeight).testTag("reg-rules"),
            )
        }
        RegMode.Where -> {
            var band by remember { mutableStateOf(WifiBand.Ghz2) }
            var number by remember(band) { mutableStateOf(WifiChannels.of(band).first().number) }
            var width by remember(band) { mutableStateOf(20) }
            val least = remember { TextFieldState() }
            Labeled(stringResource(Res.string.wifi_band)) {
                Segments(band, WifiBand.entries, { stringResource(WifiBandNames.getValue(it)) }, { band = it }, Modifier.testTag("reg-band"))
            }
            val channels = WifiChannels.of(band)
            val channel = channels.firstOrNull { it.number == number } ?: channels.first()
            Labeled(stringResource(Res.string.wifi_channel)) {
                Select(channel, channels, { "${it.number} (${it.mhz})" }, { number = it.number }, Modifier.width(FieldWidth).testTag("reg-channel"))
            }
            Labeled(stringResource(Res.string.reg_width)) {
                Segments(width, if (band == WifiBand.Ghz2) listOf(20, 40) else listOf(20, 40, 80, 160), { it.toString() }, { width = it }, Modifier.testTag("reg-width"))
            }
            Labeled(stringResource(Res.string.reg_least)) {
                TextField(least, Modifier.width(NumberWidth).testTag("reg-least"), placeholder = "20", mono = true)
            }
            val names = routerNames
            if (fromRouter && names != null) {
                Labeled("") {
                    RunButton(job, read.size < names.size) {
                        job = scope.launch {
                            try {
                                for (name in names) if (name !in read) read[name] = fetch(name) ?: break
                            } catch (e: CancellationException) {
                                throw e
                            } finally {
                                job = null
                            }
                        }
                    }
                }
                Text(stringResource(Res.string.reg_read, read.size, names.size), Modifier.testTag("reg-read"), color = Theme.palette.muted, style = Theme.type.small)
            }
            val floor = least.text.toString().trim().replace(',', '.').toDoubleOrNull()
            val found = countries.mapNotNull { country ->
                rulesOf(country)?.let { RegDomain(country.key, it).allows(channel, width) }?.takeIf { floor == null || it.dbm + 0.05 >= floor }?.let { country to it }
            }.sortedWith(compareByDescending<Pair<RegCountry, RegAllowance>> { it.second.dbm }.thenBy { it.first.name })
            if (found.isEmpty()) {
                Text(stringResource(Res.string.search_nothing), color = Theme.palette.muted, style = Theme.type.small)
                return
            }
            DataTable(
                rows = found,
                columns = listOfNotNull(
                    TableColumn<Pair<RegCountry, RegAllowance>>("code", stringResource(Res.string.reg_code), 56.dp) { it.first.code }.takeIf { !fromRouter },
                    TableColumn("country", stringResource(Res.string.reg_country), 200.dp) { it.first.name },
                    TableColumn("power", stringResource(Res.string.reg_power), 170.dp) { power(it.second.dbm) },
                    TableColumn("width", stringResource(Res.string.reg_width), 110.dp) { it.second.width.toString() },
                    TableColumn("notes", stringResource(Res.string.wifi_note), 260.dp) { notes(it.second.flags) },
                ),
                key = { it.first.key },
                detail = LocalCompact.current,
                modifier = Modifier.fillMaxWidth().height(TableHeight).testTag("reg-where"),
            )
        }
    }
}
