package com.vasmarfas.networkhelm.keenetic

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class KeeneticBridgeTest {

    // a Launcher with KeeneticOS 5.1.8 and a bridge made in the CLI, shaped as the answers in KeeneticTest: interface Bridge1 with
    // its description and address, include FastEthernet0/Vlan3, include WifiMaster0/AccessPoint1 and include GigabitEthernet1, a
    // port show interface does not list
    private val interfaces = """{"Bridge0":{"id":"Bridge0","index":0,"interface-name":"Home","type":"Bridge","description":"Home network","link":"up","state":"up",""" +
        """"address":"192.168.1.1","mask":"255.255.255.0","security-level":"private"},""" +
        """"Bridge1":{"id":"Bridge1","index":1,"interface-name":"Bridge1","type":"Bridge","description":"rd-test lab","link":"up","state":"up","mtu":1500,""" +
        """"address":"192.168.3.1","mask":"255.255.255.0","security-level":"private","mac":"02:00:5e:10:00:b1"},""" +
        """"FastEthernet0/Vlan1":{"id":"FastEthernet0/Vlan1","interface-name":"FastEthernet0/Vlan1","type":"Vlan","description":"","link":"up","state":"up","group":"Bridge0"},""" +
        """"FastEthernet0/Vlan3":{"id":"FastEthernet0/Vlan3","interface-name":"FastEthernet0/Vlan3","type":"Vlan","description":"rd-test lab port","link":"up","state":"up","group":"Bridge1"},""" +
        """"WifiMaster0/AccessPoint1":{"id":"WifiMaster0/AccessPoint1","interface-name":"WifiMaster0/AccessPoint1","type":"AccessPoint","description":"","link":"up","state":"up",""" +
        """"group":"Bridge1","ssid":"rd-test-lab"}}"""

    private val device = DeviceInfo(Platform.Keenetic, "rd-test", "5.1.8", "mips", "Keenetic Launcher (KN-1221)", emptySet(), setOf("read", "write"))

    private val change = Json.parseToJsonElement("""{"interface":{"FastEthernet0/Vlan3":{"description":"rd-test uplink"}}}""") as JsonObject

    private val members = setOf("FastEthernet0/Vlan3", "WifiMaster0/AccessPoint1", "GigabitEthernet1")

    // the members of the bridges as show rc gives them. A change of an interface is answered by refuses, at first a refusal of a
    // port in a bridge. A no include the router reads without its name empties the bridge, and a request may stop at its first error
    private inner class Router : KeeneticCall {
        val bridges = linkedMapOf("Bridge0" to mutableListOf("FastEthernet0/Vlan1"), "Bridge1" to mutableListOf("FastEthernet0/Vlan3", "WifiMaster0/AccessPoint1", "GigabitEthernet1"))
        val posted = mutableListOf<String>()
        var refuses: (String) -> String? = { port -> "$port is a member of a bridge".takeIf { bridges.values.any { port in it } } }
        var forgetsName = false
        var takesBack = true
        var stops = false

        override suspend fun show(path: String): JsonElement = when (path) {
            "show/interface" -> Json.parseToJsonElement(interfaces)
            "show/rc/interface" -> config()
            else -> throw DeviceException(ErrorCategory.MissingItem, "this router has no /rci/$path")
        }

        override suspend fun post(commands: List<JsonObject>, raising: Boolean): List<JsonElement> {
            var stopped = false
            val answers = commands.map { command -> if (stopped) JsonObject(emptyMap()) else answer(command).also { stopped = stops && failure(it) != null } }
            if (raising) failure(JsonArray(answers))?.let { throw DeviceException(ErrorCategory.ArgumentValue, it) }
            return answers
        }

        override suspend fun realm() = "Keenetic Launcher"

        override suspend fun rest(method: String, path: String, body: JsonElement?): JsonElement = throw DeviceException(ErrorCategory.MissingItem, path)

        private fun config() = JsonObject(
            bridges.mapValues { (_, members) -> JsonObject(mapOf("include" to JsonArray(members.map { JsonObject(mapOf("interface" to JsonPrimitive(it))) }), "up" to JsonPrimitive(true))) },
        )

        private fun answer(command: JsonObject): JsonElement {
            (command["show"] as? JsonObject)?.let { return shown(it) }
            if (command == SAVE) return JsonObject(emptyMap())
            posted += command.toString()
            val (name, edit) = (command.getValue("interface") as JsonObject).entries.single()
            val include = (edit as JsonObject)["include"] as? JsonObject ?: return refuses(name)?.let(::refusal) ?: JsonObject(emptyMap())
            val port = (include.getValue("interface") as JsonPrimitive).content
            val members = bridges.getValue(name)
            when {
                "no" !in include && !takesBack -> return refusal("$port does not go into $name")
                "no" !in include -> members += port
                forgetsName -> members.clear()
                else -> members -= port
            }
            return JsonObject(emptyMap())
        }

        private fun shown(show: JsonObject): JsonElement {
            val path = generateSequence(show) { it.values.singleOrNull() as? JsonObject }.takeWhile { it.size == 1 }.map { it.keys.single() }.toList()
            val result = when (path.joinToString("/")) {
                "interface" -> Json.parseToJsonElement(interfaces)
                "rc/interface" -> config()
                "rc/ip/nat" -> JsonArray(emptyList())
                "ip/hotspot" -> Json.parseToJsonElement("""{"host":[]}""")
                else -> JsonObject(emptyMap())
            }
            return JsonObject(mapOf("show" to path.foldRight(result) { key, inner -> JsonObject(mapOf(key to inner)) }))
        }

        private fun refusal(message: String) = Json.parseToJsonElement("""{"status":[{"status":"error","code":"7405600","ident":"Network::Interface::Base","message":"$message."}]}""")
    }

    @Test
    fun aBridgeBuiltInTheCliIsASegmentWithItsMembers() = runTest {
        val rows = Segments(Router()).read().associateBy { it.id }
        assertEquals(listOf("Bridge0", "Bridge1"), rows.keys.toList())
        assertEquals(
            listOf("Bridge1", "rd-test lab", "192.168.3.1", "255.255.255.0", "", "false", "rd-test-lab", "rd-test lab port, WifiMaster0/AccessPoint1, GigabitEthernet1"),
            listOf("interface-name", "description", "address", "mask", "dhcp", "nat", "wifi", "members").map { rows.getValue("Bridge1")[it] },
        )
    }

    @Test
    fun aPortTheRouterRefusesInItsBridgeIsChangedOutOfItInOneRequestAndPutBack() = runTest {
        val router = Router()
        KeeneticSession(router, device).set(MenuPath.parse("interface"), "FastEthernet0/Vlan3", mapOf("description" to "rd-test uplink"))
        assertEquals(
            listOf(
                change.toString(),
                """{"interface":{"Bridge1":{"include":{"no":true,"interface":"FastEthernet0/Vlan3"}}}}""",
                change.toString(),
                """{"interface":{"Bridge1":{"include":{"interface":"FastEthernet0/Vlan3"}}}}""",
            ),
            router.posted,
        )
        assertEquals(members, router.bridges.getValue("Bridge1").toSet())
        assertEquals(listOf("FastEthernet0/Vlan1"), router.bridges.getValue("Bridge0"))
    }

    @Test
    fun aChangeTheRouterRefusesOutOfTheBridgeTooLeavesThePortInItAndIsTheError() = runTest {
        for (stops in listOf(false, true)) {
            val router = Router()
            router.refuses = { "rd-test value out of range" }
            router.stops = stops
            val error = assertFailsWith<DeviceException> { router.sendBridged("FastEthernet0/Vlan3", listOf(change)) }
            assertEquals(ErrorCategory.ArgumentValue to "rd-test value out of range.", error.category to error.message)
            assertEquals(members, router.bridges.getValue("Bridge1").toSet(), "a request that stops at its first error: $stops")
        }
    }

    @Test
    fun aBridgeTheRequestEmptiedGetsItsMembersBack() = runTest {
        val router = Router()
        router.forgetsName = true
        router.sendBridged("FastEthernet0/Vlan3", listOf(change))
        assertEquals(members, router.bridges.getValue("Bridge1").toSet())
        assertEquals(
            listOf("""{"interface":{"Bridge1":{"include":{"interface":"WifiMaster0/AccessPoint1"}}}}""", """{"interface":{"Bridge1":{"include":{"interface":"GigabitEthernet1"}}}}"""),
            router.posted.takeLast(2),
        )
    }

    @Test
    fun aPortTheRouterWillNotTakeBackIsNamedWithTheLineOfTheCliThatReturnsIt() = runTest {
        val router = Router()
        router.takesBack = false
        val error = assertFailsWith<DeviceException> { router.sendBridged("FastEthernet0/Vlan3", listOf(change)) }
        assertTrue("interface Bridge1 include FastEthernet0/Vlan3" in error.message.orEmpty(), error.message)
        assertEquals(listOf("WifiMaster0/AccessPoint1", "GigabitEthernet1"), router.bridges.getValue("Bridge1"))
    }

    @Test
    fun aRefusedChangeOfAPortInNoBridgeIsTheRefusalAlone() = runTest {
        val router = Router()
        router.refuses = { "rd-test value out of range" }
        val other = Json.parseToJsonElement("""{"interface":{"PPPoE0":{"description":"rd-test isp"}}}""") as JsonObject
        assertFailsWith<DeviceException> { router.sendBridged("PPPoE0", listOf(other)) }
        assertEquals(listOf(other.toString()), router.posted)
    }
}
