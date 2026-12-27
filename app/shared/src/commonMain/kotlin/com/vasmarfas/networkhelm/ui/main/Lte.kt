package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.routeros.RouterOsVersion
import com.vasmarfas.networkhelm.session.DeviceSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull

internal const val LTE_MONITOR = "interface/lte/monitor"
internal val LTE = MenuPath.parse("interface/lte")
internal val lteSamples = mapOf(
    "status" to "disconnected", "current-operator" to "Mobile operator", "primary-band" to "B20@10MHz",
    "rsrp" to "-110dBm", "rsrq" to "-12.5dB", "rssi" to "-101dBm", "current-cellid" to "123456789",
)

private val units = mapOf("rsrp" to "dBm", "rssi" to "dBm", "rsrq" to "dB", "sinr" to "dB")

internal suspend fun lteReading(session: DeviceSession, name: String): Map<String, String> {
    val classic = RouterOsVersion.parse(session.device.version)?.major == 6
    val target = if (classic) "number" else "numbers"
    val reply = session.run(LTE, if (classic) "info" else "monitor", mapOf(target to name, "once" to "")).firstOrNull()
    val values = reply?.values.orEmpty().toMutableMap()
    if ("status" !in values) values["registration-status"]?.let { values["status"] = it }
    if ("data-class" !in values) values["access-technology"]?.let { values["data-class"] = it }
    for ((field, unit) in units) {
        val raw = values[field] ?: continue
        if (raw.toDoubleOrNull() != null) values[field] = raw + unit
    }
    return values
}

@Composable
internal fun lteRows(session: DeviceSession, names: List<String>, active: Boolean, fields: List<String>? = null): Map<String, Map<String, String>> =
    key(session, names, fields) {
        produceState(emptyMap<String, Map<String, String>>(), active) {
            if (!active || names.isEmpty()) return@produceState
            while (true) {
                val next = mutableMapOf<String, Map<String, String>>()
                for (name in names) {
                    try {
                        val data = lteReading(session, name)
                        next[name] = if (fields == null) data else data.filterKeys { it in fields }
                    } catch (e: DeviceException) {
                        next[name] = mapOf("status" to e.message.orEmpty())
                    }
                }
                value = next
                delay(5_000)
            }
        }.value
    }
