package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.PackOpen
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.rows
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.firstOrNull

private val layered = setOf("vlan", "macvlan", "macsec", "vrrp", "pppoe-out")

private fun Item.parentName() = this["master-interface"]?.takeIf { it.isNotBlank() } ?: this["interface"]?.takeIf { it.isNotBlank() }

@Composable
internal fun interfaceParents(session: DeviceSession, rows: List<Item>, open: PackOpen, active: Boolean): Map<String, String> {
    val types = remember(rows) { rows.filter { it.parentName() == null }.mapNotNull { it["type"] }.toSet().intersect(layered) }
    val parents = mutableMapOf<String, String>()
    for (type in types) {
        val path = open.paths[type] ?: continue
        val links by key(session, path) {
            produceState(emptyList<Item>(), active) {
                if (!active) return@produceState
                try {
                    session.watch(MenuPath.parse(path), properties = listOf("name", "interface")).rows().drop(1).collect { value = it }
                } catch (e: DeviceException) {
                    value = emptyList()
                }
            }
        }
        for (link in links) {
            val name = link["name"] ?: continue
            parents[name] = link["interface"] ?: continue
        }
    }
    return remember(rows, parents) {
        val ids = rows.associate { it["name"] to it.id }
        buildMap {
            for (row in rows) {
                val parent = row.parentName() ?: parents[row["name"]] ?: continue
                if (parent.isNotEmpty()) ids[parent]?.let { put(row.id, it) }
            }
        }
    }
}

private val virtual = layered + setOf(
    "ipip-tunnel", "gre-tunnel", "eoip", "vxlan", "veth", "bond", "vpls", "mesh",
    "pptp-out", "l2tp-out", "sstp-out", "ovpn-out",
)

private fun Item.fixedInterface() = id.isBlank() || ValueType.Switch.on(this["dynamic"]) || ValueType.Switch.on(this["default"])

internal data class InterfaceRemoval(val id: String, val name: String, val type: String, val path: MenuPath)

internal fun interfaceRemoval(row: Item, open: PackOpen, commands: Map<String, List<String>>): InterfaceRemoval? {
    val type = row["type"] ?: return null
    val name = row["name"] ?: return null
    val path = open.paths[type] ?: return null
    if (row.fixedInterface() || name.isBlank() || type !in virtual || "remove" !in commands[path].orEmpty()) return null
    return InterfaceRemoval(row.id, name, type, MenuPath.parse(path))
}

internal suspend fun DeviceSession.removeInterface(target: InterfaceRemoval) {
    fun gone(): Nothing = throw DeviceException(ErrorCategory.MissingItem, "the element is gone")
    val reply = watch(target.path, Filter.Equals("name", target.name), listOf("name", "dynamic", "default"))
        .firstOrNull { it is ListEvent.Snapshot } as? ListEvent.Snapshot
    val item = reply?.items?.singleOrNull() ?: gone()
    if (item["name"] != target.name || item.fixedInterface()) gone()
    val row = get(MenuPath.parse("interface"), target.id, listOf("name", "type", "dynamic", "default")) ?: gone()
    if (row.id != target.id || row["type"] != target.type || row["name"] != target.name || row.fixedInterface()) gone()
    remove(target.path, listOf(item.id))
}
