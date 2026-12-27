package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import com.vasmarfas.networkhelm.transport.RequestOutcomeUnknownException
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OpenWrtSessionTest {

    private class Router(private val answer: (String) -> String) : Ubus {
        override suspend fun call(obj: String, method: String, args: JsonObject): JsonObject = Json.parseToJsonElement(answer("$obj $method")).jsonObject

        override suspend fun objects() = setOf("uci")

        override fun listen(vararg events: String): Flow<JsonObject> = emptyFlow()

        override fun subscribe(obj: String): Flow<JsonObject> = emptyFlow()
    }

    private val empty = JsonObject(emptyMap())

    private fun session(router: Router) = OpenWrtSession(router, RpcdUci(router), OpenWrtFacts(empty, empty, empty, setOf("uci"), emptySet(), emptySet(), true), null, encrypted = true)

    @Test
    fun theCountOfEditsThatWaitOutlivesAPollThatFailed() = runTest {
        var polls = 0
        val session = session(
            Router {
                if (++polls == 1) throw UbusException(UbusStatus.TIMEOUT)
                """{"changes":{"network":[["set","lan","ipaddr","192.0.2.1"]]}}"""
            },
        )
        assertEquals(1, session.safeMode.actions.first())
        assertEquals(2, polls)
    }

    @Test
    fun theMenuAsksOnlyWhetherAConfigIsThere() = runTest {
        val asked = mutableListOf<String>()
        val session = session(
            Router { call ->
                asked += call
                """{"configs":["network","firewall"]}"""
            },
        )
        assertTrue(session.has(MenuPath.parse("network/interface")))
        assertTrue(session.has(MenuPath.parse("firewall/rule")))
        for (missing in listOf("ddns", "mixomo", "sqm", "luci_statistics", "ip")) assertFalse(session.has(MenuPath.parse(missing)))
        assertEquals(listOf("uci configs"), asked)
        assertFalse(session.has(MenuPath.parse("network/interface/lan")))
        assertFalse(session(Router { throw UbusException(UbusStatus.NOT_FOUND) }).has(MenuPath.parse("mwan3/rule")))
    }

    @Test
    fun unsupportedRadioValidationStillGivesEditableWifiProperties() = runTest {
        val session = session(Router { call ->
            when (call) {
                "network.wireless get_validate" -> throw UbusException(UbusStatus.INVALID_ARGUMENT)
                "uci get" -> """{"values":{
                    "radio0":{".type":"wifi-device",".name":"radio0","channel":"36"},
                    "ap":{".type":"wifi-iface",".name":"ap","device":"radio0","ssid":"test","key":"test"}}}"""
                else -> "{}"
            }
        })
        val radio = session.describe(MenuPath.parse("wireless/wifi-device")).arguments
        assertTrue(radio.any { it.name == "channel" })
        val ap = session.describe(MenuPath.parse("wireless/wifi-iface")).arguments
        assertEquals(listOf("radio0"), ap.single { it.name == "device" }.choices)
        assertEquals(ValueType.Secret, ap.single { it.name == "key" }.type)
    }

    @Test
    fun aLoginWithoutTheConfigListCanStillOpenKnownMenus() = runTest {
        val session = session(Router { call ->
            if (call == "uci configs") throw UbusException(UbusStatus.PERMISSION_DENIED)
            """{"values":{}}"""
        })
        assertTrue(session.has(MenuPath.parse("network/interface")))
    }

    @Test
    fun anAnswerTheSessionCannotReadIsAnErrorOfTheDevice() = runTest {
        val session = session(Router { """{"values":{"lan":"not a section"}}""" })
        val failure = assertFailsWith<DeviceException> { session.get(MenuPath.parse("network/interface"), null) }
        assertEquals(ErrorCategory.Api, failure.category)
    }

    @Test
    fun aListRecoversAfterATimeoutOrACutReplyButAnEditIsSentOnce() = runTest {
        var reads = 0
        var writes = 0
        val router = Router { call ->
            if (call == "uci add") {
                writes++
                throw DeviceException(ErrorCategory.ConnectionLost, "lost")
            }
            when (++reads) {
                1 -> throw UbusException(UbusStatus.TIMEOUT)
                2 -> throw DeviceException(ErrorCategory.ConnectionLost, "cut")
            }
            """{"values":{"lan":{".anonymous":false,".type":"interface",".name":"lan"}}}"""
        }
        val session = session(router)
        val interfaces = MenuPath.parse("network/interface")
        val snapshot = session.watch(interfaces).first() as ListEvent.Snapshot
        assertEquals("lan", snapshot.items.single().id)
        assertEquals(3, reads)
        assertFailsWith<DeviceException> { session.add(interfaces, mapOf("proto" to "none")) }
        assertEquals(1, writes)
    }

    private class Ssh(override val status: Flow<LinkState>) : SshSession {
        override suspend fun exec(command: String): ExecResult = error("no exec")
        override suspend fun process(command: String): ByteStream = error("no process")
        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = error("no shell")
        override suspend fun sftp(): SftpClient = error("no sftp")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forward")
        override fun close() = Unit
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun overSshAListOutlivesTheConnectionAndAnEditCutOffHasNoKnownOutcome() = runTest {
        val link = MutableStateFlow(LinkState.Up)
        var reads = 0
        val router = Router { call ->
            if (call == "uci add" || call == "uci get" && ++reads == 2) {
                link.value = LinkState.Reconnecting
                throw DeviceException(ErrorCategory.ConnectionLost, LINK_LOST)
            }
            """{"values":{"lan$reads":{".anonymous":false,".type":"interface",".name":"lan$reads"}}}"""
        }
        val session = OpenWrtSession(router, RpcdUci(router), OpenWrtFacts(empty, empty, empty, setOf("uci"), emptySet(), emptySet(), true), Ssh(link), encrypted = true)
        val interfaces = MenuPath.parse("network/interface")
        val names = mutableListOf<String>()
        val watch = backgroundScope.launch { session.watch(interfaces).collect { names += (it as ListEvent.Snapshot).items.single().id } }
        advanceTimeBy(60_000)
        assertEquals(listOf("lan1"), names)
        assertEquals(LinkState.Reconnecting, session.link.first())
        link.value = LinkState.Up
        advanceTimeBy(1_000)
        assertEquals(listOf("lan1", "lan3"), names)
        watch.cancel()

        assertFailsWith<RequestOutcomeUnknownException> { session.add(interfaces, mapOf("proto" to "none")) }
    }

    @Test
    fun wireguardPeersCanBeManagedThroughNetworkWireguardWildcard() = runTest {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        val router = object : Ubus {
            override suspend fun call(obj: String, method: String, args: JsonObject): JsonObject {
                calls += "$obj $method" to args
                val body = when ("$obj $method") {
                    "uci get" -> """{"values":{""" +
                        """"lan":{".anonymous":false,".type":"interface",".name":"lan","proto":"static"},""" +
                        """"vpn18":{".anonymous":false,".type":"interface",".name":"vpn18","proto":"wireguard","listen_port":"51820"},""" +
                        """"cfg01":{".anonymous":true,".type":"wireguard_vpn18",".name":"cfg01","description":"phone","public_key":"phonekey","allowed_ips":["0.0.0.0/0"],"route_allowed_ips":"1","disabled":"0"}}}"""
                    "uci add" -> """{"section":"cfg02"}"""
                    "luci.wireguard getWgInstances" -> """{"vpn18":{"name":"vpn18","public_key":"own","peers":[{"name":"phone","public_key":"phonekey","endpoint":"198.51.100.10:51820","allowed_ips":["0.0.0.0/0"],"latest_handshake":"1792675200","transfer_rx":"1000","transfer_tx":"2000"}]}}"""
                    "luci getUnixtime" -> """{"result":1792675260}"""
                    "system info" -> """{"localtime":1792675260}"""
                    else -> "{}"
                }
                return Json.parseToJsonElement(body).jsonObject
            }

            override suspend fun objects() = setOf("uci", "luci", "luci.wireguard")
            override fun listen(vararg events: String): Flow<JsonObject> = emptyFlow()
            override fun subscribe(obj: String): Flow<JsonObject> = emptyFlow()
        }
        val session = OpenWrtSession(
            router, RpcdUci(router),
            OpenWrtFacts(empty, empty, empty, setOf("uci", "luci", "luci.wireguard"), emptySet(), emptySet(), true),
            null, encrypted = true,
        )
        val peers = MenuPath.parse("network/wireguard_*")
        assertTrue(session.has(peers))

        val bare = session(Router { """{"values":{"lan":{".anonymous":false,".type":"interface",".name":"lan","proto":"static"}}}""" })
        assertFalse(bare.has(peers))
        val uciOnly = session(Router { """{"values":{"vpn18":{".anonymous":false,".type":"interface",".name":"vpn18","proto":"wireguard"}}}""" })
        assertTrue(uciOnly.has(peers))

        val schema = session.describe(peers)
        assertEquals(NodeKind.List, schema.kind)
        assertEquals(listOf("print", "add", "set", "remove", "move"), schema.commands)
        assertEquals(listOf("vpn18"), schema.argument("interface")?.choices)
        assertEquals(mapOf("interface" to "vpn18"), schema.prefill)
        assertTrue(schema.argument("allowed_ips")?.type is ValueType.Many)
        assertEquals(ValueType.Flag, schema.argument("disabled")?.type)
        assertEquals(ValueType.Flag, schema.argument("route_allowed_ips")?.type)
        assertTrue(schema.argument("rx")?.readOnly == true)

        val shown = session.get(peers, "cfg01")
        assertEquals(
            listOf("vpn18", "wireguard_vpn18", "phone", "phonekey", "0.0.0.0/0", "198.51.100.10:51820", "1000", "2000"),
            listOf("interface", ".type", "description", "public_key", "allowed_ips", "endpoint", "rx", "tx").map { shown?.get(it) },
        )

        val added = session.add(
            peers,
            mapOf("interface" to "vpn18", "description" to "laptop", "public_key" to "laptopkey", "allowed_ips" to "10.200.0.3/32", "route_allowed_ips" to "1"),
        )
        assertEquals("cfg02", added)
        val addCall = calls.last { it.first == "uci add" }.second
        assertEquals("wireguard_vpn18", addCall["type"]?.jsonPrimitive?.content)
        val addValues = addCall["values"]?.jsonObject
        assertEquals("laptopkey", addValues?.get("public_key")?.jsonPrimitive?.content)
        assertEquals(null, addValues?.get("interface"))
        assertEquals(listOf("10.200.0.3/32"), addValues?.get("allowed_ips")?.jsonArray?.map { it.jsonPrimitive.content })

        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { session.add(peers, mapOf("public_key" to "k")) }.category)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { session.add(peers, mapOf("interface" to "lan", "public_key" to "k")) }.category)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { session.add(peers, mapOf("interface" to "vpn18")) }.category)

        session.set(peers, "cfg01", mapOf("disabled" to "1", "rx" to "999"))
        val setValues = calls.last { it.first == "uci set" }.second["values"]?.jsonObject
        assertEquals("1", setValues?.get("disabled")?.jsonPrimitive?.content)
        assertEquals(null, setValues?.get("rx"))
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { session.set(peers, "cfg01", mapOf("interface" to "wg0")) }.category)

        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { session.set(peers, "cfg01", mapOf("public_key" to "")) }.category)
        assertEquals(ErrorCategory.MissingItem, assertFailsWith<DeviceException> { session.remove(peers, listOf("cfg01", "lan")) }.category)
        assertTrue(calls.none { it.first == "uci delete" })
        val layer = RouterOsLayer(session)
        val mapped = MenuPath.parse("interface/wireguard/peers")
        calls.clear()
        assertEquals("1000", layer.get(mapped, "cfg01")?.get("rx"))
        assertEquals(1, calls.count { it.first == "luci.wireguard getWgInstances" })
        layer.add(mapped, mapOf("interface" to "vpn18", "public-key" to "laptopkey", "allowed-address" to "10.0.0.1/32"))
        assertEquals(listOf("10.0.0.1/32"), calls.last { it.first == "uci add" }.second["values"]?.jsonObject?.get("allowed_ips")?.jsonArray?.map { it.jsonPrimitive.content })
        layer.set(mapped, "cfg01", mapOf("disabled" to "false"))
        assertEquals("0", calls.last { it.first == "uci set" }.second["values"]?.jsonObject?.get("disabled")?.jsonPrimitive?.content)
        session.remove(peers, listOf("cfg01"))
        assertEquals("cfg01", calls.last { it.first == "uci delete" }.second["section"]?.jsonPrimitive?.content)
    }
}
