package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.rows
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

// what the radios of the wifi package cannot do: fields that go read only and hide while unset, and values taken off their choices
class WifiLimits(val fields: Set<String>, val values: Map<String, Set<String>>) {
    val none: Boolean get() = fields.isEmpty() && values.isEmpty()
}

private val NoLimits = WifiLimits(emptySet(), emptyMap())

private val wifiForms = setOf("interface/wifi", "interface/wifi/configuration", "interface/wifi/channel")
private val RADIO = MenuPath.parse("interface/wifi/radio")

// the radios tell their abilities in hw-caps and bands, and the wifi-qcom-ac driver lacks some the menu offers: RTS and CTS without
// hw-protection-mode, the DSCP classifier without qos-classifier-dscp, preamble puncturing without a band of 802.11be. Superchannel
// and distance do not work on wifi-qcom-ac by the manual of MikroTik. A radio of the interface counts alone, other windows count
// every radio the router knows, those of the CAPs of its CAPsMAN among them
fun wifiLimits(radios: List<Item>, packages: Set<String>): WifiLimits {
    if (radios.isEmpty()) return NoLimits
    // a radio that does not report hw-caps or bands tells nothing, and bands carry their widths: 5ghz-ax:20mhz,20/40mhz,5ghz-be:20mhz
    val caps = radios.flatMap { it["hw-caps"].orEmpty().split(',') }.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val bands = radios.flatMap { it["bands"].orEmpty().split(',') }.map { it.substringBefore(':').trim() }.filter { "ghz-" in it }
    fun lacks(cap: String) = caps.isNotEmpty() && cap !in caps
    // a controller on wifi-qcom-ac may hand configurations to CAPs whose radios are of 802.11ax
    val acOnly = "wifi-qcom-ac" in packages && bands.isNotEmpty() && bands.none { it.endsWith("-ax") || it.endsWith("-be") }
    return WifiLimits(
        setOfNotNull(
            "hw-protection-mode".takeIf { lacks(it) },
            "preamble-puncturing".takeIf { bands.isNotEmpty() && bands.none { band -> band.endsWith("-be") } },
            "distance".takeIf { acOnly },
        ),
        listOfNotNull(("qos-classifier" to setOf("dscp-high-3-bits")).takeIf { lacks("qos-classifier-dscp") }, ("country" to setOf("Superchannel")).takeIf { acOnly }).toMap(),
    )
}

private fun bare(name: String) = name.removePrefix("configuration.").removePrefix("channel.")

fun MenuSchema.sealed(limits: WifiLimits): MenuSchema = if (limits.none) this else MenuSchema(
    path, kind, children, commands,
    arguments.map { argument ->
        val name = bare(argument.name)
        val dropped = limits.values[name].orEmpty()
        when {
            name in limits.fields -> argument.copy(readOnly = true)
            dropped.isNotEmpty() -> argument.copy(choices = argument.choices.filterNot { choice -> dropped.any { it.equals(choice, ignoreCase = true) } })
            else -> argument
        }
    },
    listens, prefill, lacks,
)

// read once as the window opens; a router without the wifi package or without a radio limits nothing
@Composable
internal fun rememberWifiLimits(session: DeviceSession, path: MenuPath, interfaceName: String?, master: String?): WifiLimits {
    val limits by produceState(NoLimits, session, path, interfaceName, master) {
        if (path.toString() !in wifiForms || session.device.packages.none { it.startsWith("wifi") }) return@produceState
        val radios = try {
            withTimeoutOrNull(10.seconds) { session.watch(RADIO).rows().firstOrNull { it.isNotEmpty() } }.orEmpty()
        } catch (e: DeviceException) {
            emptyList()
        }
        val own = (master ?: interfaceName)?.takeIf { path.toString() == "interface/wifi" }?.let { name -> radios.filter { it["interface"] == name } }
        value = wifiLimits(own?.takeIf { it.isNotEmpty() } ?: radios, session.device.packages)
    }
    return limits
}
