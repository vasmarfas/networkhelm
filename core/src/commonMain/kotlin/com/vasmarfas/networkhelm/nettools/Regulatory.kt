package com.vasmarfas.networkhelm.nettools

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

// Indoor: NO-OUTDOOR of Linux, indoor of RouterOS. Passive: NO-IR and passive, the radio may not start a network there itself
enum class RegFlag { Dfs, Indoor, Outdoor, Passive, NoOfdm, AutoBw }

// a band a country allows: from low to high MHz, channels as wide as width at most, power at most dbm, EIRP
class RegRule(val low: Double, val high: Double, val width: Int, val dbm: Double, val flags: Set<RegFlag>)

class RegDomain(val code: String, val rules: List<RegRule>)

// what a country allows over a range of frequencies: the power is the least of the rules it takes
class RegAllowance(val dbm: Double, val width: Int, val flags: Set<RegFlag>)

fun milliwatts(dbm: Double): Int = 10.0.pow(dbm / 10).roundToInt()

private val linuxFlags = mapOf(
    "DFS" to RegFlag.Dfs, "NO-OUTDOOR" to RegFlag.Indoor, "NO-INDOOR" to RegFlag.Outdoor, "NO-IR" to RegFlag.Passive,
    "NO-OFDM" to RegFlag.NoOfdm, "AUTO-BW" to RegFlag.AutoBw,
)

private val linuxRule = Regex("""^\(\s*([\d.]+)\s*-\s*([\d.]+)\s*@\s*([\d.]+)\s*\)\s*,\s*\(\s*([\d.]+)\s*(mW)?\s*\)(.*)$""")
private val linuxCountry = Regex("""^country\s+(\w{2}):""")

// db.txt of wireless-regdb, the rules the kernel of Linux and OpenWrt follow; 00 is the world, what holds everywhere
fun parseRegdb(text: String): List<RegDomain> {
    val domains = mutableListOf<RegDomain>()
    var code: String? = null
    var rules = mutableListOf<RegRule>()
    fun close() {
        code?.let { domains += RegDomain(it, rules) }
        code = null
        rules = mutableListOf()
    }
    for (raw in text.lineSequence()) {
        val line = raw.substringBefore('#').trim()
        if (line.isEmpty()) continue
        val country = linuxCountry.find(line)
        if (country != null) {
            close()
            code = country.groupValues[1]
            continue
        }
        if (!raw.first().isWhitespace()) {
            close()
            continue
        }
        val match = linuxRule.matchEntire(line) ?: continue
        if (code == null) continue
        val (low, high, width, power, unit, rest) = match.destructured
        val dbm = if (unit.isEmpty()) power.toDouble() else 10 * log10(power.toDouble())
        val flags = rest.split(',').mapNotNullTo(HashSet()) { linuxFlags[it.trim()] }
        rules += RegRule(low.toDouble(), high.toDouble(), width.toDouble().toInt(), dbm, flags)
    }
    close()
    return domains
}

private val routerRange = Regex("""(\d+)-(\d+)/([^()]*)\((-?\d+)dBm\)(?:/([a-z,-]+?))?(?=,\d+-\d+/|$)""")
private val routerFlags = mapOf("dfs" to RegFlag.Dfs, "indoor" to RegFlag.Indoor, "outdoor" to RegFlag.Outdoor, "passive" to RegFlag.Passive)

// the ranges country-info of the wireless package of RouterOS gives: 5170-5250/a,an20,an40,ac80(20dBm)/passive,indoor,...
// A range of a-turbo or g-turbo alone is for the old modes of MikroTik itself, no channel of the standards
fun parseRouterOsRanges(text: String): List<RegRule> = routerRange.findAll(text).filterNot { match -> match.groupValues[3].split(',').all { it.endsWith("-turbo") } }.map { match ->
    val (low, high, modes, power, flags) = match.destructured
    val width = modes.split(',').maxOfOrNull { mode ->
        if (mode.endsWith("80+80")) 160 else Regex("\\d+$").find(mode)?.value?.toIntOrNull() ?: 20
    } ?: 20
    RegRule(low.toDouble(), high.toDouble(), width, power.toDouble(), flags.split(',').mapNotNullTo(HashSet()) { routerFlags[it] })
}.toList()

private val wifiRange = Regex("""(\d+)-(\d+)/(-?\d+)dBm/(\d+)MHz((?:/[a-z-]+)*)""")

// the ranges reg-info of a radio of the wifi package gives: 2402-2482/20dBm/40MHz, 5250-5330/23dBm/160MHz/indoor/dfs, a range a line
// in the console and a value of a list over the API
fun parseWifiRanges(text: String): List<RegRule> = wifiRange.findAll(text).map { match ->
    val (low, high, power, width, flags) = match.destructured
    RegRule(low.toDouble(), high.toDouble(), width.toInt(), power.toDouble(), flags.split('/').mapNotNullTo(HashSet()) { routerFlags[it] })
}.toList()

// the rules that take the range: one that holds it whole with the most power, or rules that join without a gap. Joined
// rules allow the whole range only where each of them has AUTO-BW, otherwise their narrowest width
fun RegDomain.allows(low: Double, high: Double): RegAllowance? {
    rules.filter { it.low <= low && it.high >= high }.maxByOrNull { it.dbm }?.let { return RegAllowance(it.dbm, it.width, it.flags) }
    val chain = mutableListOf<RegRule>()
    var reached = low
    while (reached < high) {
        val next = rules.filter { it.low <= reached && it.high > reached }.maxByOrNull { it.high } ?: return null
        chain += next
        reached = next.high
    }
    val width = if (chain.all { RegFlag.AutoBw in it.flags }) (high - low).roundToInt() else chain.minOf { it.width }
    return RegAllowance(chain.minOf { it.dbm }, width, chain.flatMapTo(HashSet()) { it.flags })
}

// a channel of a width as a country allows it: its block, in 2.4 GHz the first of the second half above or below it that fits
fun RegDomain.allows(channel: WifiChannel, width: Int): RegAllowance? {
    val placements = WifiChannels.block(channel, width)?.let(::listOf) ?: (0 until width / 20).mapNotNull { WifiChannels.bonded(channel, width, it) }
    return placements.firstNotNullOfOrNull { taken -> allows(taken.first().low.toDouble(), taken.last().high.toDouble())?.takeIf { it.width >= width } }
}

// the 20 MHz channels inside a rule, as 1-13 or 36-64, 100-144
fun channelsOf(rule: RegRule): String = runsOf(WifiChannels.all.filter { it.low >= rule.low && it.high <= rule.high })
