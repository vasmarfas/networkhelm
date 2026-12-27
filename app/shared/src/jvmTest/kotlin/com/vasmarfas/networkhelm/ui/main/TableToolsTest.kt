package com.vasmarfas.networkhelm.ui.main

import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class TableToolsTest {

    @Test
    fun duplicateIdsAreMatchedByValueBeforePairingEdits() {
        val one = Item("*1", mapOf("name" to "a"))
        val two = Item("*1", mapOf("name" to "b"))
        val three = Item("*1", mapOf("name" to "c"))
        val delta = changes(listOf(one, two, one), listOf(two, three))
        assertEquals(listOf(one, one), delta.map { it.before })
        assertEquals(listOf(three, null), delta.map { it.after })
        assertEquals(0, changes(listOf(one, two), listOf(two, one)).size)
    }

    @Test
    fun frozenRowsDoNotKeepCredentialsAndCounters() {
        val schema = MenuSchema(MenuPath.parse("ip/arp"), NodeKind.List, emptyList(), emptyList(), emptyList())
        val row = Item("*1", mapOf("address" to "10.0.0.2", "password" to "hidden", "private-key" to "key", "expires-after" to "3s", "bytes" to "4"))
        assertEquals(mapOf("address" to "10.0.0.2"), snapshotRows(listOf(row), schema).single().values)
    }

    @Test
    fun connectionSnapshotsCompareReplyPortsFlagsAndLabelsOnlyOnConnectionTables() {
        val values = mapOf(
            "reply-src-port" to "443", "reply-dst-port" to "1001", "srcnat" to "true", "dstnat" to "false",
            "hw-offload" to "true", "confirmed" to "true", "labels" to "Office users", "zone" to "5", "connection-type" to "ftp",
        )
        val row = Item("*1", values + mapOf("repl-bytes" to "200", "timeout" to "30s"))
        fun snapshot(path: String): List<Item> {
            val schema = MenuSchema(MenuPath.parse(path), NodeKind.List, emptyList(), emptyList(), emptyList())
            return snapshotRows(listOf(row), schema)
        }
        for (path in listOf("firewall/connection", "ip/firewall/connection", "ipv6/firewall/connection")) {
            val frozen = snapshot(path)
            assertEquals(values, frozen.single().values)
            val updated = Item("*1", values + ("reply-dst-port" to "1002"))
            assertEquals(updated, changes(frozen, listOf(updated)).single().after)
        }
        assertTrue(snapshot("container").single().values.isEmpty())
    }

    @Test
    fun aClientCanBeSeenOnSeveralVlansAtOnce() = runBlocking {
        val mac = "01:02:03:04:05:06"
        val lookup = clientLookups(Item("*1", mapOf("mac-address" to mac))).first { it.path == "interface/bridge/host" }
        val rows = listOf("10", "20").map { Item(it, mapOf("mac-address" to mac, "vid" to it)) }
        val cached = lookup.read(FakeRouter(), rows, 1000)
        assertEquals(2, cached.rows.size)
        assertEquals(1000L, cached.age)
        val remote = lookup.read(FakeRouter(mapOf(lookup.path to rows)), null, null)
        assertEquals(cached.rows.map { it.text }, remote.rows.map { it.text })
        assertEquals(mapOf("mac-address" to mac), remote.rows.first().arguments)
    }

    @Test
    fun clientRadioUsesTheRegistrationAndTheCurrentChannelOfItsOwnInterface() = runBlocking {
        val mac = "02:22:33:44:55:66"
        val client = Item("", mapOf("mac-address" to mac))
        val lease = Item("*1", client.values + mapOf("host-name" to "", "active-host-name" to "phone", "comment" to "Desk"))
        for ((version, menu) in listOf("7.12.1" to "interface/wifiwave2", "7.13" to "interface/wifi", "6.49" to "interface/wireless", "7.22" to "caps-man")) {
            val registration = "$menu/registration-table"
            val radio = Item("*2", client.values + mapOf("interface" to "ap2", "rx-signal" to "-58", "tx-rate" to "54Mbps", "rx-rate" to "24Mbps"))
            val channel = "5220/ax/Ceee"
            val session = FakeRouter(
                mapOf(
                    registration to listOf(radio),
                    "ip/dhcp-server/lease" to listOf(lease),
                    "caps-man/interface" to listOf(Item("*4", mapOf("name" to "ap2", "current-channel" to channel))),
                    "$menu/access-list" to listOf(Item("*5", client.values + ("comment" to "Office"))),
                ),
                output = mapOf("$menu/monitor" to listOf(Item("", mapOf("channel" to channel)))),
                version = version,
            )
            val read = RelatedRead(clientLookups(client, version = version))
            read.load(session, null, cached = false)
            val live = read.results.getValue(registration).rows.single().values
            assertEquals(channel, live["channel"])
            assertEquals("-58", live["rx-signal"])
            assertEquals("54Mbps", live["tx-rate"])
            assertEquals("24Mbps", live["rx-rate"])
            val dhcp = read.results.getValue("ip/dhcp-server/lease").rows.single().values
            assertEquals("phone", clientHost(dhcp))
            assertEquals("Desk", clientComment(dhcp))
            assertEquals("Office", read.results.getValue("$menu/access-list").rows.single().values["comment"])
            if (menu == "caps-man") assertTrue(session.ran.isEmpty())
            else assertEquals("$menu/monitor" to mapOf("numbers" to "ap2", "once" to ""), session.ran.single())
        }
    }

    @Test
    fun aClientLinkDoesNotCarryOtherFieldsOfTheRow() {
        val raw = mapOf("active-mac-address" to "02-00-ab-44-55-cd", "address" to "192.0.2.9/32", "password" to "unused")
        val target = clientEntries("Client", "ip/dhcp-server/lease", raw).single()
        assertEquals(mapOf("mac-address" to "02:00:AB:44:55:CD", "address" to "192.0.2.9"), target.arguments)
        assertNull(clientEntry("Client", mapOf("mac-address" to "00:00:00:00:00:00", "address" to "192.0.2.0/24")))
        assertTrue(clientEntries("Client", "interface", raw).isEmpty())
        val endpoints = mapOf("src-address" to "192.0.2.7:8080", "dst-address" to "[2001:db8::1]:80")
        assertEquals(listOf("192.0.2.7", "2001:db8::1"), clientEntries("Client", "ip/firewall/connection", endpoints).map { it.arguments["address"] })
        val socket = mapOf("local-address" to "192.0.2.7", "remote-address" to "2001:db8::1")
        assertEquals("2001:db8::1", clientEntries("Client", "ip/socket", socket).single().arguments["address"])
        assertTrue(clientEntries("Client", "ip/socket", mapOf("remote-address" to "*")).isEmpty())
        assertTrue(clientLookups(Item("", raw)).any { it.path == "ipv6/neighbor" })
    }

    @Test
    fun endpointAddressesKeepTheHostAndRejectNetworksAndMalformedPorts() {
        fun host(endpoint: String) = clientEntry("Client", mapOf("address" to endpoint))?.arguments?.get("address")
        assertEquals("192.0.2.5", host("192.0.2.5:443"))
        assertEquals("192.0.2.5", host("[::ffff:192.0.2.5]:443"))
        assertEquals("2001:db8::5", host("[2001:0DB8:0000:0000:0000:0000:0000:0005]:443"))
        assertEquals("2001:db8::5:443", host("2001:db8::5:443"))
        assertEquals("fe80::a%eth1", host("[fe80::a%eth1]:8443"))
        assertEquals("2001:db8::5", host("2001:DB8::5/128"))
        for (invalid in listOf("192.0.2.5:0", "[2001:db8::1]:65536", "192.0.2.5:80/32", "2001:db8::5/64", "ff02::1", "::", "fe80::a%", "a:-1::f", "00:01:02:03:04:05")) {
            assertNull(host(invalid), invalid)
        }
        assertEquals("02:00:AB:44:55:CD", clientMac(mapOf("mac" to "0200.ab44.55cd")))
        assertNull(clientMac(mapOf("mac" to "fe80::ab:ff00:1")))
    }

    @Test
    fun scopedIpv6AndDifferentMacSpellingsMatchOnlyTheRequestedClient() = runBlocking {
        val path = "ipv6/neighbor"
        val rows = listOf(
            Item("one", mapOf("interface" to "eth0", "address" to "FE80:0000:0000:0000:0000:0000:0000:000A", "mac-address" to "02-00-ab-44-55-cd")),
            Item("two", mapOf("interface" to "eth1", "address" to "fe80::a", "mac-address" to "0200.ab44.55ce")),
        )
        val session = FakeRouter(mapOf(path to rows), platform = Platform.Ssh)
        suspend fun lookup(key: String, value: String): Match {
            val source = clientLookups(Item("", mapOf(key to value)), Platform.Ssh).single { it.path == path }
            return source.read(session, null, null).rows.single()
        }
        assertEquals(mapOf("address" to rows[0]["address"], "interface" to "eth0"), lookup("address", "[fe80::a%eth0]:443").arguments)
        assertEquals("eth1", lookup("mac-address", "02:00:ab:44:55:ce").values["interface"])
        val address = clientEntry("Client", mapOf("address" to "FE80::A", "interface" to "eth1"))
        assertEquals("fe80::a%eth1", address?.arguments?.get("address"))
    }

    @Test
    fun theConfiguredAddressOfALeaseDoesNotOverrideItsActiveClient() = runBlocking {
        val path = "ip/dhcp-server/lease"
        val lease = Item("*1", mapOf(
            "address" to "192.0.2.1", "active-address" to "192.0.2.2",
            "mac-address" to "02:00:AB:44:55:01", "active-mac-address" to "02:00:AB:44:55:02",
        ))
        val session = FakeRouter(mapOf(path to listOf(lease)))
        for (key in listOf("address", "mac-address")) {
            val configured = clientLookups(Item("", mapOf(key to lease.values.getValue(key)))).single { it.path == path }
            val active = clientLookups(Item("", mapOf(key to lease.values.getValue("active-$key")))).single { it.path == path }
            assertTrue(configured.read(session, null, null).rows.isEmpty())
            assertEquals(mapOf("active-$key" to lease["active-$key"]), active.read(session, null, null).rows.single().arguments)
        }
    }

    @Test
    fun onlyAUniqueMacCanExtendAnAddressLookup() = runBlocking {
        val ip = "192.0.2.4"
        val row = Item("*1", mapOf("address" to ip, "mac-address" to "02:00:AB:44:55:CD"))
        val other = Item("*2", mapOf("address" to ip, "mac-address" to "02:00:AB:44:55:CE"))
        val bridge = "interface/bridge/host"
        val read = RelatedRead(clientLookups(Item("", mapOf("address" to ip))))
        read.load(FakeRouter(mapOf("ip/arp" to listOf(row), bridge to listOf(row))), null, cached = false, discover = true)
        assertEquals("02:00:AB:44:55:CD", read.results[bridge]?.rows?.single()?.values?.get("mac-address"))
        read.load(FakeRouter(mapOf("ip/arp" to listOf(row, other))), null, cached = false, discover = true)
        assertTrue(read.multiple)
        assertTrue(read.lookups.none { it.path == bridge })
    }

    @Test
    fun clientLookupsUseTheFieldNamesOfTheSelectedPlatform() = runBlocking {
        val sources = mapOf(
            Platform.Keenetic to ("clients" to "mac"),
            Platform.OpenWrt to ("status/wireless-clients" to "mac-address"),
            Platform.Ssh to ("ip/arp" to "mac-address"),
            Platform.Snmp to ("ipv6/neighbor" to "mac-address"),
            Platform.Vyos to ("status/arp" to "link-layer-address"),
            Platform.Pfsense to ("diagnostics/arp" to "mac_address"),
            Platform.Opnsense to ("kea/reservation" to "hw_address"),
            Platform.Upnp to ("ip/dhcp-server/lease" to "mac-address"),
        )
        for ((platform, source) in sources) {
            val (path, field) = source
            val row = Item("*1", mapOf(field to "02:00:ab:44:55:cd"))
            val link = clientEntries("Client", path, row.values).single()
            val lookup = clientLookups(Item("", link.arguments), platform).single { it.path == path }
            val device = FakeRouter(mapOf(path to listOf(row)), platform = platform)
            assertEquals(row.values, lookup.read(device, null, null).rows.single().arguments)
        }
    }

    @Test
    fun interfaceReferencesUseExactNames() = runBlocking {
        val lookup = interfaceLookups("ether1").first { it.path == "ip/address" }
        val rows = listOf("ether1", "ether10").map { Item(it, mapOf("interface" to it)) }
        val remote = lookup.read(FakeRouter(mapOf(lookup.path to rows)), null, null)
        assertEquals(mapOf("interface" to "ether1"), remote.rows.single().arguments)
    }

    @Test
    fun nativeMenusUseThePropertiesFromTheirOwnDescriptions() = runBlocking {
        assertEquals("ip/arp", relatedPath("native/20/8/arp/arp-list"))
        assertEquals("interface/vlan", relatedPath("native/20/0/interfaces/vlan"))
        val rows = listOf(Item("*9", mapOf("ip-address" to "192.0.2.5")))
        val lookup = clientLookups(rows.single()).first { it.path == "ip/arp" }
        assertEquals("address=192.0.2.5", lookup.read(FakeRouter(), rows, 0).rows.single().text)
    }

    @Test
    fun aNewReadStartsItsOwnClock() {
        val clock = TestTimeSource()
        val timer = TableTimer(null, clock)
        val rows = listOf(Item("*1", emptyMap()))
        clock += 21.milliseconds
        timer.record(ListEvent.Progress(1, 2, rows))
        clock += 34.milliseconds
        timer.record(ListEvent.Snapshot(rows))
        clock += 500.milliseconds
        timer.record(ListEvent.Snapshot(emptyList()))
        assertEquals(ReadTimes(21, 55, 1, 0), timer.times.value)
        timer.record(ListEvent.Progress(0, 0))
        clock += 60.milliseconds
        timer.record(ListEvent.Snapshot(emptyList()))
        assertEquals(ReadTimes(null, 60, 0, 1), timer.times.value)
    }
}
