package com.vasmarfas.networkhelm.journal

import com.vasmarfas.networkhelm.keenetic.keeneticCommand
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.offline.addsOf
import com.vasmarfas.networkhelm.opnsense.opnsenseCurl
import com.vasmarfas.networkhelm.pfsense.pfsenseCurl
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class RowCopyTest {

    private val filter = MenuPath.parse("ip/firewall/filter")

    private val schema = MenuSchema(
        filter, NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"),
        listOf(
            Argument("chain", ValueType.Text()), Argument("action", ValueType.Enumeration()), Argument("protocol", ValueType.Text()),
            Argument("dst-port", ValueType.PortList), Argument("comment", ValueType.Text()), Argument("disabled", ValueType.YesNo),
            Argument("log-prefix", ValueType.Text()), Argument("bytes", ValueType.Integer(), readOnly = true),
        ),
    )

    private val accept = Item("*1", mapOf("chain" to "forward", "action" to "accept", "protocol" to "tcp", "dst-port" to "443", "comment" to "web"))

    @Test
    fun aRowBecomesTheAddThatMakesItInTheOrderOfThePrint() {
        assertEquals("/ip firewall filter add chain=forward action=accept protocol=tcp dst-port=443 comment=web", addCommands(Platform.RouterOs, filter, schema, listOf(accept)))
    }

    @Test
    fun whatTheRouterFillsInByItselfStaysOut() {
        val row = Item(
            "*2",
            mapOf(
                ".id" to "*2", "chain" to "input", "action" to "drop", "disabled" to "false", "log-prefix" to "", "bytes" to "1200", "packets" to "7",
                "dynamic" to "false", "invalid" to "false",
            ),
        )
        assertEquals("/ip firewall filter add chain=input action=drop", addCommands(Platform.RouterOs, filter, schema, listOf(row)))
        assertEquals("/ip firewall filter add chain=input action=drop disabled=yes", addCommands(Platform.RouterOs, filter, schema, listOf(row.copy(values = row.values + ("disabled" to "true")))))
    }

    @Test
    fun aRowTheRouterMakesSwitchedOffSaysThatItIsOn() {
        val clients = MenuPath.parse("interface/pppoe-client")
        val named = MenuSchema(clients, NodeKind.List, emptyList(), listOf("add"), listOf(Argument("name", ValueType.Text()), Argument("disabled", ValueType.YesNo)))
        assertEquals("/interface pppoe-client add name=wan disabled=no", addCommands(Platform.RouterOs, clients, named, listOf(Item("*1", mapOf("name" to "wan", "disabled" to "false")))))
    }

    @Test
    fun aValueEqualToTheDefaultOfTheSchemaIsLeftOut() {
        val withDefault = MenuSchema(filter, NodeKind.List, emptyList(), listOf("add"), listOf(Argument("chain", ValueType.Text()), Argument("log", ValueType.YesNo, default = "no")))
        val rows = listOf(Item("*1", mapOf("chain" to "forward", "log" to "no")), Item("*2", mapOf("chain" to "input", "log" to "yes")))
        assertEquals("/ip firewall filter add chain=forward\n/ip firewall filter add chain=input log=yes", addCommands(Platform.RouterOs, filter, withDefault, rows))
    }

    @Test
    fun valuesWithSpacesAndSpecialCharactersAreQuoted() {
        val row = Item("*1", mapOf("chain" to "forward", "comment" to "core \"rack\" 2; \$x", "dst-port" to "80,443", "protocol" to "line one\nline two"))
        assertEquals(
            "/ip firewall filter add chain=forward comment=\"core \\\"rack\\\" 2; \\\$x\" dst-port=80,443 protocol=\"line one\\nline two\"",
            addCommands(Platform.RouterOs, filter, schema, listOf(row)),
        )
    }

    @Test
    fun aDynamicRowIsNotAddedAndAListWithoutAddHasNoCommands() {
        val dynamic = Item("*3", mapOf("chain" to "forward", "action" to "reject", "dynamic" to "true"))
        assertEquals("/ip firewall filter add chain=forward action=accept protocol=tcp dst-port=443 comment=web", addCommands(Platform.RouterOs, filter, schema, listOf(accept, dynamic)))
        assertEquals("", addCommands(Platform.RouterOs, filter, schema, listOf(dynamic)))
        val readOnly = MenuSchema(filter, NodeKind.List, emptyList(), listOf("print"), schema.arguments)
        assertEquals("", addCommands(Platform.RouterOs, filter, readOnly, listOf(accept)))
    }

    @Test
    fun aScriptHasTheMenuOnALineOfItsOwn() {
        val drop = Item("*2", mapOf("chain" to "input", "action" to "drop"))
        assertEquals(
            "/ip firewall filter\nadd chain=forward action=accept protocol=tcp dst-port=443 comment=web\nadd chain=input action=drop",
            addScript(Platform.RouterOs, filter, schema, listOf(accept, drop)),
        )
        assertEquals("", addScript(Platform.RouterOs, filter, schema, emptyList()))
    }

    @Test
    fun whatIsCopiedReadsBackAsTheSameAdds() {
        val tricky = Item("*2", mapOf("chain" to "input", "action" to "drop", "comment" to "say \"hi\"; \$x\nnext\tline \\ end"))
        val rows = listOf(accept, tricky)
        val expected = rows.map { filter to addValues(schema, it) }
        assertEquals(expected, addsOf(addCommands(Platform.RouterOs, filter, schema, rows)))
        assertEquals(expected, addsOf(addScript(Platform.RouterOs, filter, schema, rows)))
    }

    @Test
    fun aRouteThatDropsItsPacketsIsCopiedWithTheWordForIt() {
        val routes = MenuPath.parse("ip/route")
        val arguments = listOf(Argument("dst-address", ValueType.Ip4Prefix), Argument("gateway", ValueType.Text()), Argument("blackhole", ValueType.Switch))
        val named = MenuSchema(routes, NodeKind.List, emptyList(), listOf("add"), arguments)
        // the API gives the word empty, the console as true
        for (on in listOf("", "true")) {
            val copied = addCommands(Platform.RouterOs, routes, named, listOf(Item("*1", mapOf("dst-address" to "203.0.113.0/24", "gateway" to "", "blackhole" to on))))
            assertEquals("/ip route add dst-address=203.0.113.0/24 blackhole", copied)
            assertEquals(listOf(routes to mapOf("dst-address" to "203.0.113.0/24", "blackhole" to "yes")), addsOf(copied))
        }
    }

    @Test
    fun aRowOfUciIsTheUciCommandsThatAddItAndThenCommitThem() {
        val rules = MenuPath.parse("firewall/rule")
        val uci = MenuSchema(
            rules, NodeKind.List, emptyList(), listOf("add", "print"),
            listOf(Argument("name", ValueType.Text()), Argument("target", ValueType.Text()), Argument("enabled", ValueType.Flag, default = "1"), Argument("dest_port", ValueType.PortList)),
        )
        val row = Item("cfg0a", mapOf(".name" to "cfg0a", ".type" to "rule", "name" to "Allow-SSH", "target" to "ACCEPT", "enabled" to "1", "dest_port" to "22"))
        assertEquals(
            "uci add firewall rule\nuci set firewall.@rule[-1].name='Allow-SSH'\nuci set firewall.@rule[-1].target='ACCEPT'\nuci set firewall.@rule[-1].dest_port='22'\nuci commit firewall",
            addCommands(Platform.OpenWrt, rules, uci, listOf(row)),
        )
        assertEquals("#!/bin/sh\n" + addCommands(Platform.OpenWrt, rules, uci, listOf(row)) + "\nreload_config", addScript(Platform.OpenWrt, rules, uci, listOf(row)))
    }

    @Test
    fun aNamedSectionOfUciKeepsItsName() {
        val interfaces = MenuPath.parse("network/interface")
        val named = MenuSchema(
            interfaces, NodeKind.List, emptyList(), listOf("add", "print"),
            listOf(Argument(".name", ValueType.Text(), fixed = true), Argument("proto", ValueType.Text()), Argument("dns", ValueType.Many(ValueType.Ip4, "\n"))),
        )
        val row = Item("guest", mapOf(".name" to "guest", "proto" to "static", "dns" to "192.0.2.1\n192.0.2.2"))
        assertEquals(
            "uci set network.guest=interface\nuci set network.guest.proto='static'\nuci -q delete network.guest.dns\n" +
                "uci add_list network.guest.dns='192.0.2.1'\nuci add_list network.guest.dns='192.0.2.2'\nuci commit network",
            addCommands(Platform.OpenWrt, interfaces, named, listOf(row)),
        )
    }

    @Test
    fun nonRouterOsPlatformsCopyOnlyTheirOwnApplyCommandAndNeverRouterOsSyntax() {
        val packages = MenuPath.parse("system/package")
        val packageSchema = MenuSchema(packages, NodeKind.List, emptyList(), listOf("add", "print"), listOf(Argument("name", ValueType.Text())))
        val pkg = Item("wireguard-tools", mapOf("name" to "wireguard-tools"))
        val pacman: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { p, kind, _, values ->
            if (p == packages && kind == EditKind.Add) values["name"]?.let { "pacman --noconfirm -S '$it'" } else null
        }
        assertEquals("pacman --noconfirm -S 'wireguard-tools'", addCommands(Platform.Ssh, packages, packageSchema, listOf(pkg), pacman))
        assertEquals("#!/bin/sh\nset -e\npacman --noconfirm -S 'wireguard-tools'", addScript(Platform.Ssh, packages, packageSchema, listOf(pkg), pacman))
        assertEquals("", addCommands(Platform.Ssh, packages, packageSchema, listOf(pkg)))
        assertEquals("", addScript(Platform.Ssh, packages, packageSchema, listOf(pkg)))

        val openwrtStatus = MenuPath.parse("status/lease")
        val statusSchema = MenuSchema(openwrtStatus, NodeKind.List, emptyList(), listOf("add", "print"), listOf(Argument("name", ValueType.Text())))
        assertEquals("", addCommands(Platform.OpenWrt, openwrtStatus, statusSchema, listOf(Item("1", mapOf("name" to "host")))))
        assertEquals("", addCommands(Platform.OpenWrt, filter, schema, listOf(accept)))

        val vyosNat = MenuPath.parse("nat/source/rule")
        val vyosSchema = MenuSchema(vyosNat, NodeKind.List, emptyList(), listOf("add", "print"), listOf(Argument(".name", ValueType.Text()), Argument("description", ValueType.Text())))
        val vyosRow = Item("100", mapOf(".name" to "100", "description" to "wan"))
        assertEquals("set nat source rule 100 description 'wan'", addCommands(Platform.Vyos, vyosNat, vyosSchema, listOf(vyosRow)))
        assertEquals("configure\nset nat source rule 100 description 'wan'\ncommit\nsave\nexit", addScript(Platform.Vyos, vyosNat, vyosSchema, listOf(vyosRow)))
        val vyosStatus = MenuPath.parse("status/interfaces")
        assertEquals("", addCommands(Platform.Vyos, vyosStatus, MenuSchema(vyosStatus, NodeKind.List, emptyList(), listOf("add", "print"), listOf(Argument("name", ValueType.Text()))), listOf(Item("eth0", mapOf("name" to "eth0")))))

        val opnAlias = MenuPath.parse("firewall/alias")
        val aliasSchema = MenuSchema(opnAlias, NodeKind.List, emptyList(), listOf("add", "print"), listOf(Argument("name", ValueType.Text()), Argument("type", ValueType.Text())))
        val alias = Item("u1", mapOf("name" to "lan_hosts", "type" to "host"))
        assertEquals("", addCommands(Platform.Opnsense, opnAlias, aliasSchema, listOf(alias)), "the address of the API is known to the session alone")
        val opnsense: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { p, kind, ids, values -> opnsenseCurl("https://192.0.2.1", p, kind, ids, values) }
        assertEquals(
            "curl -sS -u \"\$OPNSENSE_KEY:\$OPNSENSE_SECRET\" -H 'Content-Type: application/json' -d '{\"alias\":{\"name\":\"lan_hosts\",\"type\":\"host\"}}' " +
                "'https://192.0.2.1/api/firewall/alias/add_item'",
            addCommands(Platform.Opnsense, opnAlias, aliasSchema, listOf(alias), opnsense),
        )
        assertEquals("", addCommands(Platform.Opnsense, MenuPath.parse("interfaces/overview"), aliasSchema, listOf(alias), opnsense))

        val pfsense: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { p, kind, ids, values -> pfsenseCurl("https://192.0.2.1", p, kind, ids, values) }
        assertEquals(
            "curl -sS -X POST -H \"X-API-Key: \$PFSENSE_API_KEY\" -H 'Content-Type: application/json' -d '{\"name\":\"lan_hosts\",\"type\":\"host\"}' 'https://192.0.2.1/api/v2/firewall/alias'",
            addCommands(Platform.Pfsense, opnAlias, aliasSchema, listOf(alias), pfsense),
        )
        assertEquals("", addCommands(Platform.Pfsense, MenuPath.parse("status/interfaces"), aliasSchema, listOf(alias), pfsense))

        val keeneticRoute = MenuPath.parse("ip/route")
        val routeSchema = MenuSchema(keeneticRoute, NodeKind.List, emptyList(), listOf("add", "print"), listOf(Argument("network", ValueType.Text()), Argument("comment", ValueType.Text())))
        val route = Item("1", mapOf("network" to "192.0.2.0", "comment" to "lab"))
        assertEquals("", addCommands(Platform.Keenetic, keeneticRoute, routeSchema, listOf(route)))
        val rci: (MenuPath, EditKind, List<String>, Map<String, String?>) -> String? = { _, _, _, values ->
            keeneticCommand("http://192.0.2.1", listOf(JsonObject(mapOf("ip" to JsonObject(mapOf("route" to JsonObject(values.mapValues { JsonPrimitive(it.value) })))))), null)
        }
        assertEquals(
            "#!/bin/sh\nset -e\ncurl -sS -H \"X-Ndma-Tkn: \$KEENETIC_TOKEN\" -H 'Content-Type: application/json' " +
                "-d '[{\"ip\":{\"route\":{\"network\":\"192.0.2.0\",\"comment\":\"lab\"}}},{\"system\":{\"configuration\":{\"save\":{}}}}]' 'http://192.0.2.1/rci/'",
            addScript(Platform.Keenetic, keeneticRoute, routeSchema, listOf(route), rci),
        )

        assertEquals("", addCommands(Platform.Snmp, filter, schema, listOf(accept)))
        assertEquals("", addScript(Platform.Snmp, filter, schema, listOf(accept)))
        assertNull(applyCommand(Platform.Snmp, filter, EditKind.Set, listOf("*1"), mapOf("comment" to "x")))

        assertEquals("", addCommands(Platform.Upnp, filter, schema, listOf(accept)))
        assertEquals("", addScript(Platform.Upnp, filter, schema, listOf(accept)))
        assertNull(applyCommand(Platform.Upnp, filter, EditKind.Add, emptyList(), mapOf("comment" to "x")))

        for (platform in Platform.entries) {
            if (platform == Platform.RouterOs) continue
            val cmd = addCommands(platform, filter, schema, listOf(accept))
            val script = addScript(platform, filter, schema, listOf(accept))
            assertFalse(cmd.startsWith("/ip firewall"), "$platform emitted RouterOS command: $cmd")
            assertFalse(script.startsWith("/ip firewall"), "$platform emitted RouterOS script: $script")
        }
    }

    @Test
    fun theAddressOfAnApiIsWrittenAsCurlTakesIt() {
        assertEquals("https://192.0.2.1", apiAddress(true, "192.0.2.1", 443))
        assertEquals("http://192.0.2.1:8080", apiAddress(false, "192.0.2.1", 8080))
        assertEquals("https://[2001:db8::1]:8443", apiAddress(true, "2001:db8::1", 8443))
    }
}
