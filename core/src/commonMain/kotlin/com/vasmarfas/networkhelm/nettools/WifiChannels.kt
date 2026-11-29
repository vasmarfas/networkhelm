package com.vasmarfas.networkhelm.nettools

enum class WifiBand { Ghz2, Ghz5, Ghz6 }

data class WifiChannel(val band: WifiBand, val number: Int, val mhz: Int) {
    val low: Int get() = mhz - 10
    val high: Int get() = mhz + 10
}

// Dfs and Weather: the radio listens for radars before it sends, a minute or ten in Europe. Apart: 1, 6 and 11 of 2.4 GHz
// do not overlap. Preferred: the 6 GHz channels clients look for an access point on without a scan of the whole band
enum class WifiNote { Dfs, Weather, Apart, Japan, Preferred }

// a width as RouterOS names it, the place of the control channel in its block or null where the router picks it
class ChannelWidth(val mhz: Int, val control: Int?)

object WifiChannels {
    val all: List<WifiChannel> = buildList {
        for (number in 1..13) add(WifiChannel(WifiBand.Ghz2, number, 2407 + 5 * number))
        add(WifiChannel(WifiBand.Ghz2, 14, 2484))
        for (number in (36..64 step 4) + (100..144 step 4) + (149..177 step 4)) add(WifiChannel(WifiBand.Ghz5, number, 5000 + 5 * number))
        add(WifiChannel(WifiBand.Ghz6, 2, 5935))
        for (number in 1..233 step 4) add(WifiChannel(WifiBand.Ghz6, number, 5950 + 5 * number))
    }

    fun of(band: WifiBand): List<WifiChannel> = all.filter { it.band == band }

    private fun numbered(band: WifiBand, number: Int) = all.firstOrNull { it.band == band && it.number == number }

    fun notes(channel: WifiChannel): List<WifiNote> = when (channel.band) {
        WifiBand.Ghz2 -> listOfNotNull(WifiNote.Apart.takeIf { channel.number in setOf(1, 6, 11) }, WifiNote.Japan.takeIf { channel.number == 14 })
        WifiBand.Ghz5 -> when (channel.number) {
            in 120..128 -> listOf(WifiNote.Weather)
            in 52..144 -> listOf(WifiNote.Dfs)
            else -> emptyList()
        }
        WifiBand.Ghz6 -> listOfNotNull(WifiNote.Preferred.takeIf { channel.number != 2 && (channel.number - 5) % 16 == 0 })
    }

    // the block of a width that holds the channel, where the band fixes the blocks: 5 GHz from 36 and from 149, 6 GHz from 1.
    // 2.4 GHz has none wider than 20 MHz, the second half goes either way
    fun block(channel: WifiChannel, width: Int): List<WifiChannel>? {
        val parts = width / 20
        if (parts <= 1) return listOf(channel)
        if (channel.band == WifiBand.Ghz2 || channel.number == 2 && channel.band == WifiBand.Ghz6) return null
        val base = if (channel.band == WifiBand.Ghz6) 1 else if (channel.number >= 149) 149 else 36
        val start = base + (channel.number - base) / (4 * parts) * (4 * parts)
        return members(channel.band, start, parts)
    }

    // the channels a width takes with the control channel at [control] of its block, as Ce or eeCe of RouterOS place it
    fun bonded(channel: WifiChannel, width: Int, control: Int): List<WifiChannel>? {
        val parts = width / 20
        if (parts <= 1) return listOf(channel)
        if (control !in 0 until parts) return null
        val taken = members(channel.band, channel.number - 4 * control, parts) ?: return null
        return taken.takeIf { channel.band == WifiBand.Ghz2 || it == block(channel, width) }
    }

    // the 20 MHz channels of the band a range of frequencies runs into
    fun touched(band: WifiBand, low: Int, high: Int): List<WifiChannel> = of(band).filter { it.low < high && it.high > low }

    private fun members(band: WifiBand, start: Int, parts: Int): List<WifiChannel>? =
        (0 until parts).map { numbered(band, start + 4 * it) ?: return null }
}

// channels as runs of their band, as 1-13 or 36-64, 100-144
fun runsOf(channels: List<WifiChannel>): String {
    val runs = mutableListOf<MutableList<WifiChannel>>()
    for (channel in channels) {
        val last = runs.lastOrNull()?.last()
        if (last != null && last.band == channel.band && channel.number > last.number && channel.mhz - last.mhz <= 20) runs.last() += channel else runs += mutableListOf(channel)
    }
    return runs.joinToString(", ") { run -> if (run.size == 1) "${run.first().number}" else "${run.first().number}-${run.last().number}" }
}

fun wifiBand(value: String?): WifiBand? = when {
    value == null -> null
    value.startsWith("2ghz") -> WifiBand.Ghz2
    value.startsWith("5ghz") -> WifiBand.Ghz5
    value.startsWith("6ghz") -> WifiBand.Ghz6
    else -> null
}

// 20/40mhz-Ce and 20/40/80mhz-XXXX of wireless, 20/40/80mhz of wifi, or 20 with the extension channel eCee of CAPsMAN
fun channelWidth(width: String?, extension: String? = null): ChannelWidth? {
    val parts = extension?.takeIf { it.isNotEmpty() && it.all { letter -> letter in "CeX" } }
    if (parts != null) return ChannelWidth(20 * parts.length, parts.indexOf('C').takeIf { it >= 0 })
    if (width == null) return null
    val mhz = Regex("\\d+").findAll(width.substringBefore("mhz")).mapNotNull { it.value.toIntOrNull() }.maxOrNull() ?: return null
    val suffix = width.substringAfter("mhz-", "")
    return ChannelWidth(mhz, if (mhz <= 20) 0 else suffix.indexOf('C').takeIf { it >= 0 })
}
