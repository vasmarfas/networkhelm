package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.packs.NATIVE_NO_KEY
import com.vasmarfas.networkhelm.packs.NATIVE_WRITABLE_KINDS
import com.vasmarfas.networkhelm.packs.PackNativeField
import com.vasmarfas.networkhelm.packs.PackNativeRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NativeEncodeTest {

    private fun field(kind: String, letter: String, names: Map<Long, String> = emptyMap(), scale: Int? = null, postfix: String? = null, flag: Int? = null, negation: Int? = null) =
        PackNativeField("x", 0x10, kind, names, scale, postfix, letter = letter, flag = flag, negation = negation, writable = true)

    private fun value(field: PackNativeField, text: String, resolved: Map<Long, String>? = null) = encoded(field, text, resolved).single { it.first == field.key }.second

    // what the router would show for the value that goes out
    private fun shown(field: PackNativeField, text: String, resolved: Map<Long, String>? = null) = written(field, value(field, text, resolved), resolved)

    @Test
    fun aValueTypedIsWrittenInTheTypeOfTheIdOfTheFieldAndReadsBackTheSame() {
        val cases = listOf(
            Triple(field("string", "s"), "rd-test", "rd-test"),
            Triple(field("bool", "b"), "yes", "true"),
            Triple(field("bool", "u"), "off", "false"),
            Triple(field("number", "u", postfix = " MHz"), "3417 MHz", "3417 MHz"),
            Triple(field("number", "u"), "0x10", "16"),
            Triple(field("integer", "u"), "-5", "-5"),
            Triple(field("bignumber", "q"), "5368709120", "5368709120"),
            Triple(field("enm", "u", names = mapOf(0L to "Eth1", 1L to "SFP1")), "sfp1", "SFP1"),
            Triple(field("enm", "u", names = mapOf(16777215L to "255.255.255.0 (/24)")), "255.255.255.0 (/24)", "255.255.255.0 (/24)"),
            Triple(field("set", "u", names = mapOf(0L to "read", 1L to "write", 5L to "test")), "read, test", "read,test"),
            Triple(field("interval", "u"), "1d 02:03:04", "1d2h3m4s"),
            Triple(field("interval", "u"), "1w2d3h4m5s", "1w2d3h4m5s"),
            Triple(field("interval", "u", scale = 1000), "30s", "30s"),
            Triple(field("interval", "u", names = mapOf(0xFFFFFFFFL to "none")), "none", "none"),
            Triple(field("fixedpoint", "u", scale = 1000, postfix = "s"), "1.5s", "1.5s"),
            Triple(field("clocktime", "u"), "12:30", "12:30"),
            Triple(field("clocktime", "u"), "01:01:01", "01:01:01"),
            Triple(field("clockdate", "u"), "2026-07-25", "2026-07-25"),
            Triple(field("dateandtime", "u"), "2026-11-03 22:36:19", "2026-11-03 22:36:19"),
            Triple(field("timezone", "u"), "-03:30", "-03:30"),
            Triple(field("ipaddr", "u"), "192.168.88.1", "192.168.88.1"),
            Triple(field("netmask", "u"), "255.255.255.0", "255.255.255.0"),
            Triple(field("macaddr", "r"), "02:5a:3c:91:0f:e7", "02:5A:3C:91:0F:E7"),
            Triple(field("ip6addr", "a"), "fe80::1", "fe80::1"),
            Triple(field("fixedpoint", "u", scale = 100), "12.5", "12.5"),
            Triple(field("kbytes", "u"), "536870912", "536870912"),
            Triple(field("multistring", "S"), "a, b", "a,b"),
            Triple(field("multinumber", "U"), "1, 20", "1,20"),
            Triple(field("multinumber", "U", scale = 1000), "2412, 2437.5", "2412,2437.5"),
            Triple(field("multiipaddr", "U"), "10.0.0.1,10.0.0.2", "10.0.0.1,10.0.0.2"),
            Triple(field("multiip6addr", "A"), "fe80::1,2001:db8::2", "fe80::1,2001:db8::2"),
        )
        for ((field, typed, expected) in cases) assertEquals(expected, shown(field, typed), "${field.kind} $typed")
    }

    @Test
    fun theWireTypeFollowsTheLetterOfTheId() {
        assertEquals(M2Value.U32(7), value(field("number", "u"), "7"))
        assertEquals(M2Value.U64(7), value(field("number", "q"), "7"))
        assertEquals(M2Value.Bool(true), value(field("bool", "b"), "true"))
        assertEquals(M2Value.U32(1), value(field("bool", "u"), "true"))
        assertEquals(M2Value.U32(0xFFFFFFFB), value(field("integer", "u"), "-5"))
        assertEquals(M2Value.U32(1_000), value(field("interval", "u", scale = 1000), "1s"))
        assertEquals(M2Value.U32(0x0F02000A), value(field("ipaddr", "u"), "10.0.2.15"))
    }

    @Test
    fun aPartOfASecondGoesOutInTheStepsOfTheFieldAndReadsBackAsTyped() {
        val millis = field("interval", "u", scale = 1000)
        val hundredths = field("interval", "u", scale = 100)
        assertEquals(M2Value.U32(500), value(millis, "500ms"))
        assertEquals(M2Value.U32(1_500), value(millis, "1s500ms"))
        assertEquals(M2Value.U32(6_005), value(hundredths, "1m50ms"))
        for ((field, typed) in listOf(millis to "500ms", millis to "1s500ms", hundredths to "1m50ms")) assertEquals(typed, shown(field, typed))
        for ((field, typed) in listOf(field("interval", "u") to "500ms", hundredths to "5ms")) {
            assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException>(typed) { encoded(field, typed, null) }.category)
        }
    }

    @Test
    fun anOptionalFieldCarriesItsFlagAndAnEmptyValueLowersTheFlagAlone() {
        val optional = field("string", "s", flag = 0x20)
        assertEquals(listOf(0x20 to M2Value.Bool(true), 0x10 to M2Value.Text("a")), encoded(optional, "a", null))
        assertEquals(listOf(0x20 to M2Value.Bool(false)), encoded(optional, "", null))
        assertEquals(listOf(0x20 to M2Value.Bool(false)), encoded(optional, null, null))
    }

    @Test
    fun aNegatedFieldCarriesItsFlagAndTheBangComesOffTheValue() {
        val negated = field("string", "s", negation = 0x21)
        assertEquals(listOf(0x21 to M2Value.Bool(true), 0x10 to M2Value.Text("a")), encoded(negated, "!a", null))
        assertEquals(listOf(0x21 to M2Value.Bool(false), 0x10 to M2Value.Text("a")), encoded(negated, "a", null))
    }

    @Test
    fun aNameOfTheTableTheFieldRefersToStandsForItsNumber() {
        assertEquals(M2Value.U32(3), value(field("enm", "u"), "ether2", mapOf(2L to "ether1", 3L to "ether2")))
        assertEquals(M2Value.U32(9), value(field("enm", "u"), "9", null))
    }

    @Test
    fun aUnionTakesTheMemberThatTakesTheText() {
        val startup = PackNativeField("x", 0x12, "enm", mapOf(0xFFFFFFFFL to "startup"), letter = "u", writable = true)
        val clock = PackNativeField("x", 0x12, "clocktime", letter = "u", writable = true)
        val union = PackNativeField("x", 0x12, "union", members = listOf(startup, clock), writable = true)
        assertEquals(listOf(0x12 to M2Value.U32(0xFFFFFFFF)), encoded(union, "startup", null))
        assertEquals(listOf(0x12 to M2Value.U32(3_661)), encoded(union, "01:01:01", null))
        assertFailsWith<DeviceException> { encoded(union, "never", null) }
    }

    @Test
    fun aValueThatDoesNotFitItsKindIsRefusedBeforeItLeaves() {
        val refused = listOf(
            field("number", "u") to "many",
            field("number", "u") to "-1",
            field("number", "u") to "4294967296",
            field("bool", "b") to "maybe",
            field("ipaddr", "u") to "10.0.0",
            field("ipaddr", "u") to "10.0.0.256",
            field("macaddr", "r") to "02:5a:3c",
            field("ip6addr", "a") to "fe80::1::2",
            field("interval", "u") to "soon",
            field("clocktime", "u") to "25:00",
            field("clockdate", "u") to "2026-13-01",
            field("timezone", "u") to "3",
            field("set", "u") to "swim",
            field("fixedpoint", "u", scale = 100) to "1.234",
        )
        for ((field, text) in refused) {
            val failure = assertFailsWith<DeviceException>("${field.kind} $text") { encoded(field, text, null) }
            assertEquals(ErrorCategory.ArgumentValue, failure.category)
        }
    }

    private fun address(text: String, interfaces: Map<Long, String>? = null) = ((value(field("addr", "m"), text, interfaces)) as M2Value.Message).value.fields.map { it.key to it.value }

    @Test
    fun anAddressIsAMessageWithAKeyForTheShapeOfTheHostAndTheMarksOfTheConsoleBehindIt() {
        assertEquals(listOf(ADDRESS_V4 to M2Value.U32(0x0202000A)), address("10.0.2.2"))
        assertEquals(listOf(ADDRESS_V4 to M2Value.U32(0x0100007F)), address("127.0.0.1"))
        assertEquals(listOf(ADDRESS_NAME to M2Value.Text("example.com")), address("example.com"))
        assertEquals(listOf(ADDRESS_V6), address("2001:db8::1").map { it.first })
        assertEquals(listOf(ADDRESS_MAC), address("02:5a:3c:91:0f:e7").map { it.first })
        assertEquals(listOf(ADDRESS_V6, ADDRESS_INTERFACE), address("fe80::1%ether1", mapOf(2L to "ether1")).map { it.first })
        assertEquals(M2Value.U32(2), address("fe80::1%ether1", mapOf(2L to "ether1")).last().second)
        assertEquals(listOf(ADDRESS_V4, ADDRESS_LENGTH, ADDRESS_VRF), address("10.0.0.0/8@5").map { it.first })
        // an interface alone, as the gateway of a route
        assertEquals(listOf(ADDRESS_INTERFACE to M2Value.U32(2)), address("ether1", mapOf(2L to "ether1")))
        assertEquals(listOf(ADDRESS_INTERFACE to M2Value.U32(2)), address("%ether1", mapOf(2L to "ether1")))
        assertEquals(listOf(ADDRESS_NAME to M2Value.Text("example.com")), address("example.com", mapOf(2L to "ether1")))
        assertEquals(listOf(ADDRESS_DISTINGUISHER to M2Value.Text("65001:7")), address("65001:7"))
        assertEquals(listOf(ADDRESS_INTERFACE to M2Value.U32(2)), address("vlan:7", mapOf(2L to "vlan:7")))
    }

    @Test
    fun anAddressReadsBackAsItWasTyped() {
        val field = field("addr", "m")
        for (text in listOf("10.0.2.2", "example.com", "2001:db8::1", "02:5A:3C:91:0F:E7", "10.0.0.0/8", "65001:7", "192.0.2.1:7")) {
            assertEquals(text, written(field, value(field, text), null), text)
        }
    }

    @Test
    fun aHostThatIsNoAddressAtAllIsTakenForAName() {
        assertEquals(listOf(ADDRESS_NAME), address("router").map { it.first })
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { address("") }.category)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { address("10.0.0.1@x") }.category)
    }

    @Test
    fun aNumberWithAPrefixOfTheUnitStepsByAThousand() {
        val rate = PackNativeField("x", 0x10, "bigunit", postfix = "bps", letter = "q", writable = true)
        assertEquals(M2Value.U64(10_000_000), value(rate, "10M"))
        assertEquals(M2Value.U64(1_500_000_000), value(rate, "1.5G"))
        assertEquals(M2Value.U64(500_000), value(rate, "500k"))
        assertEquals(M2Value.U64(2_000_000), value(rate, "2Mbps"))
        assertEquals(M2Value.U64(1234), value(rate, "1234"))
        assertEquals("10.0 Mbps", written(rate, value(rate, "10M"), null))
        for (text in listOf("1.5", "x", "-1M", "1.2.3M")) assertFailsWith<DeviceException>(text) { value(rate, text) }
    }

    @Test
    fun aRangeOfNumbersGoesOutAsItsTwoEnds() {
        val range = PackNativeField("x", 0x29, "numberrange", letter = "u", pair = 0x2A, writable = true)
        assertEquals(listOf(0x29 to M2Value.U32(1000), 0x2A to M2Value.U32(1500)), encoded(range, "1000..1500", null))
        assertEquals(listOf(0x29 to M2Value.U32(1500), 0x2A to M2Value.U32(1500)), encoded(range, "1500", null))
        assertEquals("1000..1500", written(range, M2Value.U32(1000), null, M2Value.U32(1500)))
    }

    @Test
    fun aNetworkGoesOutAsItsAddressAndItsMaskInTheByteOrderOfTheAddress() {
        val network = PackNativeField("x", 2, "network", letter = "u", pair = 3, writable = true)
        assertEquals(listOf(2 to M2Value.U32(0x0000000A), 3 to M2Value.U32(0x000000FF)), encoded(network, "10.0.0.0/8", null))
        assertEquals(listOf(2 to M2Value.U32(0x0000A8C0), 3 to M2Value.U32(0x00FFFFFF)), encoded(network, "192.168.0.0/24", null))
        assertEquals(listOf(2 to M2Value.U32(0x0201A8C0), 3 to M2Value.U32(0xFFFFFFFF)), encoded(network, "192.168.1.2", null))
        assertEquals("192.168.0.0/24", written(network, M2Value.U32(0x0000A8C0), null, M2Value.U32(0x00FFFFFF)))
        val range = PackNativeField("x", 2, "network", letter = "u", pair = 3, range = true, writable = true)
        assertEquals(listOf(2 to M2Value.U32(0x0000000A), 3 to M2Value.U32(0xFFFFFF0A)), encoded(range, "10.0.0.0/8", null))
        assertEquals("10.0.0.0/8", written(range, M2Value.U32(0x0000000A), null, M2Value.U32(0xFFFFFF0A)))
        assertEquals(listOf(2 to M2Value.U32(0x0100000A), 3 to M2Value.U32(0x0900000A)), encoded(range, "10.0.0.1-10.0.0.9", null))
    }

    @Test
    fun aListOfFiltersGoesOutAsAnArrayOfMessagesWithTheNegationBesideTheValue() {
        val part = PackNativeField("x", 2, "network", letter = "u", pair = 3, negation = 1, writable = true)
        val list = PackNativeField("x", 0xCC, "multi", letter = "M", parts = listOf(part), writable = true)
        val sent = encoded(list, "10.0.0.0/8, !192.168.0.0/16", null).single()
        assertEquals(0xCC, sent.first)
        val elements = (sent.second as M2Value.Messages).value.map { message -> message.fields.map { it.key to it.value } }
        assertEquals(
            listOf(
                listOf(1 to M2Value.Bool(false), 2 to M2Value.U32(0x0A), 3 to M2Value.U32(0xFF)),
                listOf(1 to M2Value.Bool(true), 2 to M2Value.U32(0xA8C0), 3 to M2Value.U32(0xFFFF)),
            ),
            elements,
        )
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { encoded(list, "nothing", null) }.category)
    }

    @Test
    fun theAddressesOfAListAreTheElementsThemselves() {
        val servers = PackNativeField("x", 0xA, "multi", letter = "M", parts = listOf(PackNativeField("x", NATIVE_NO_KEY, "addr", writable = true)), writable = true)
        val sent = encoded(servers, "192.0.2.1, 2001:db8::1, ntp.example.net, 10.0.0.0/8", null).single()
        assertEquals(0xA, sent.first)
        assertEquals(
            listOf(listOf(ADDRESS_V4), listOf(ADDRESS_V6), listOf(ADDRESS_NAME), listOf(ADDRESS_V4, ADDRESS_LENGTH)),
            (sent.second as M2Value.Messages).value.map { address -> address.fields.map { it.key } },
        )
    }

    @Test
    fun theLastPartsOfATupleMayBeLeftOut() {
        val whole = PackNativeField("x", 5, "as", letter = "u", writable = true)
        val sub = PackNativeField("x", 6, "as", letter = "u", optional = true, writable = true)
        val number = PackNativeField("x", NATIVE_NO_KEY, "tuple", parts = listOf(whole, sub), writable = true)
        assertEquals(listOf(5 to M2Value.U32(65001), 6 to M2Value.U32(65010)), encoded(number, "65001 65010", null))
        assertEquals(listOf(5 to M2Value.U32(65001)), encoded(number, "65001", null))
        assertFailsWith<DeviceException> { encoded(number, "65001 x", null) }
        val both = PackNativeField("x", NATIVE_NO_KEY, "tuple", parts = listOf(whole, whole), writable = true)
        assertFailsWith<DeviceException> { encoded(both, "65001", null) }

        val relay = PackNativeField("x", 4, "ip6addr", letter = "a", writable = true)
        val port = PackNativeField("x", 3, "enm", letter = "u", refers = PackNativeRef(listOf(20, 0), listOf(0x10006)), optional = true, writable = true)
        val servers = PackNativeField("x", 7, "multi", letter = "M", parts = listOf(PackNativeField("x", NATIVE_NO_KEY, "tuple", parts = listOf(relay, port), separator = "%", writable = true)), writable = true)
        val sent = (encoded(servers, "fe80::1%ether1, 2001:db8::1", mapOf(2L to "ether1")).single().second as M2Value.Messages).value
        assertEquals(listOf(listOf(4, 3), listOf(4)), sent.map { server -> server.fields.map { it.key } })
    }

    @Test
    fun aMacAddressWithAMaskGoesOutAsTwoRawValuesAndWithoutOneAsTheWholeAddress() {
        val network = PackNativeField("x", 2, "macnetwork", letter = "r", pair = 3, writable = true)
        val bytes = encoded(network, "02:00:00:00:00:01/FF:FF:FF:00:00:00", null).map { (it.second as M2Value.Raw).value.map { b -> b.toInt() and 0xFF } }
        assertEquals(listOf(listOf(2, 0, 0, 0, 0, 1), listOf(255, 255, 255, 0, 0, 0)), bytes)
        assertEquals(List(6) { 255 }, (encoded(network, "02:00:00:00:00:01", null)[1].second as M2Value.Raw).value.map { it.toInt() and 0xFF })
    }

    @Test
    fun aNetworkOfIpv6GoesOutAsItsAddressAndTheLengthOfItsPrefix() {
        val network = PackNativeField("x", 0x12, "network6", letter = "a", pair = 0x13, writable = true)
        val sent = encoded(network, "2001:db8::/32", null)
        assertEquals(listOf(0x12, 0x13), sent.map { it.first })
        assertEquals(M2Value.U32(32), sent[1].second)
        assertEquals(M2Value.U32(128), encoded(network, "::1", null)[1].second)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { encoded(network, "::1/129", null) }.category)
    }

    @Test
    fun thePoolsOfAListGoOutAsThePairsOfTheirEndsAndReadBackAsTyped() {
        val pools = PackNativeField("x", 0xB, "multinetwork", letter = "U", range = true, writable = true)
        assertEquals(listOf(0x0100000A, 0x0900000A, 0x000200C0, 0xFF0200C0), (value(pools, "10.0.0.1-10.0.0.9, 192.0.2.0/24") as M2Value.U32s).value.toList())
        assertEquals("10.0.0.1-10.0.0.9,192.0.2.0/24", shown(pools, "10.0.0.1-10.0.0.9,192.0.2.0/24"))
        assertFailsWith<DeviceException> { value(pools, "10.0.0.1-") }
        val subnets = PackNativeField("x", 0x5, "multinetwork", letter = "U", writable = true)
        assertEquals("10.0.0.0/8,192.0.2.1/32", shown(subnets, "10.0.0.0/8,192.0.2.1"))

        // a template of the traffic generator keeps the last addresses in a list of their own
        val sources = PackNativeField("x", 0xD3, "multinetwork", letter = "U", pair = 0xDE, range = true, writable = true)
        val sent = encoded(sources, "10.1.0.0/24,10.2.0.5-10.2.0.9", null)
        assertEquals(listOf(0xD3, 0xDE), sent.map { it.first })
        assertEquals("10.1.0.0/24,10.2.0.5-10.2.0.9", written(sources, sent[0].second, null, sent[1].second))
        val six = PackNativeField("x", 0xE6, "multinetwork6", letter = "A", pair = 0xE8, writable = true)
        val networks = encoded(six, "2001:db8::/64, ::1", null)
        assertEquals("2001:db8::/64,::1/128", written(six, networks[0].second, null, networks[1].second))
        val off = cleared(six)
        assertEquals(listOf(0, 0), listOf((off[0].second as M2Value.Address6s).value.size, (off[1].second as M2Value.U32s).value.size))
        // a DHCP server without a limit holds the greatest number there, and zero is a limit
        assertEquals(listOf(0x1D to M2Value.U32(0xFFFFFFFF)), cleared(PackNativeField("x", 0x1D, "number", letter = "u", optional = true, unset = 0xFFFFFFFF, writable = true)))
    }

    @Test
    fun theTopicsOfARuleOfTheLogGoOutApartFromThoseItLeavesOut() {
        val topics = PackNativeField("x", 0x1, "multitristatearray", letter = "U", pair = 0x2, refers = PackNativeRef(listOf(3, 3), listOf(0xFE0010)), writable = true)
        val rows = mapOf(1L to "info", 5L to "debug", 8L to "firewall")
        val sent = encoded(topics, "firewall, !debug", rows)
        assertEquals(listOf(0x1 to listOf(8L), 0x2 to listOf(5L)), sent.map { (key, value) -> key to (value as M2Value.U32s).value.toList() })
        assertEquals("firewall,!debug", written(topics, sent[0].second, rows, sent[1].second))
        assertFailsWith<DeviceException> { encoded(topics, "firewalls", rows) }
    }

    @Test
    fun theHoursOfAKidGoOutAsTheSecondsOfTheirEnds() {
        val hours = PackNativeField("x", 0xB, "multiintervalrange", letter = "U", separator = "-", writable = true)
        assertEquals(listOf(28_800L, 45_000L, 50_400L, 86_400L), (value(hours, "8h-12h30m, 14:00:00-1d") as M2Value.U32s).value.toList())
        assertEquals("8h-12h30m, 14h-1d", shown(hours, "8h-12h30m,14h-1d"))
        assertFailsWith<DeviceException> { value(hours, "8h") }
    }

    @Test
    fun theLinesOfANoteAndTheBytesOfAKeyGoOutWhole() {
        assertEquals(M2Value.Text(" a\n b \n"), value(field("multilinestring", "s"), " a\n b \n"))
        assertEquals("0A1BFF", shown(field("raw", "r"), "0a1bFF"))
        assertEquals("0A,1B2C", shown(field("multiraw", "R"), "0A, 1b2c"))
        assertEquals("02:00:00:00:00:01,02:00:00:00:00:02", shown(field("multimacaddr", "R"), "02:00:00:00:00:01, 02-00-00-00-00-02"))
        for (text in listOf("0A1", "0G", "+A")) assertFailsWith<DeviceException>(text) { value(field("raw", "r"), text) }
        assertEquals(M2Value.U32(4_200_000_000), value(field("as", "u"), "4200000000"))
    }

    @Test
    fun aRowNamedInDigitsOrInAnotherCaseIsTheOneTheNameMeans() {
        val rows = mapOf(1L to "ether1", 7L to "100", 8L to "LAN", 9L to "lan")
        val interfaces = PackNativeRef(listOf(20, 0), listOf(0x10006))
        val one = PackNativeField("x", 0x10, "enm", letter = "u", refers = interfaces, writable = true)
        assertEquals(listOf(7L, 9L, 8L, 1L, 55L), listOf("100", "lan", "LAN", "Ether1", "55").map { (value(one, it, rows) as M2Value.U32).value })
        val several = PackNativeField("x", 0x10, "multinumber", letter = "U", refers = interfaces, writable = true)
        assertEquals(listOf(7L, 1L, 55L), (value(several, "100, ether1, 55", rows) as M2Value.U32s).value.toList())
        val address = PackNativeField("x", 0x10, "addr", letter = "m", refers = interfaces, writable = true)
        assertEquals(M2Value.U32(7), (value(address, "fe80::1%100", rows) as M2Value.Message).value[0xFEFF22])
        val distance = PackNativeField("x", 0x11, "number", letter = "u")
        val route = PackNativeField("x", -1, "tuple", separator = "dist.", parts = listOf(one, distance), writable = true)
        assertEquals(listOf(0x10 to M2Value.U32(7), 0x11 to M2Value.U32(100)), encoded(route, "100 dist. 100", rows))
    }

    @Test
    fun aPoolBesideAnAddressGoesOutUnderItsOwnKeyAndNotAsAnAddress() {
        val address = PackNativeField("x", 0x7, "ipaddr", letter = "u")
        val pool = PackNativeField("x", 0x8, "enm", letter = "u", refers = PackNativeRef(listOf(84, 2), listOf(10)))
        val local = PackNativeField("x", 0x7, "union", flag = 0x6B, members = listOf(address, pool), writable = true)
        val pools = mapOf(1L to "pool-lan")
        assertEquals(listOf(0x6B to M2Value.Bool(true), 0x8 to M2Value.U32(1)), encoded(local, "pool-lan", pools))
        assertEquals(listOf(0x6B to M2Value.Bool(true), 0x7 to M2Value.U32(0x0F02000A)), encoded(local, "10.0.2.15", pools))
        assertFailsWith<DeviceException> { encoded(local, "pool-wan", pools) }
    }

    @Test
    fun aPartOfATupleTakesTheWordsOfItsNameAndTheLastPartTheRest() {
        val compared = PackNativeField("x", 0x74, "enm", mapOf(0L to "equal", 3L to "greater than"), letter = "u")
        val count = PackNativeField("x", 0x73, "number", letter = "u")
        val limit = PackNativeField("x", -1, "tuple", parts = listOf(compared, count), writable = true)
        assertEquals(listOf(0x74 to M2Value.U32(3), 0x73 to M2Value.U32(5)), encoded(limit, "greater than 5", null))
        assertFailsWith<DeviceException> { encoded(limit, "greater than", null) }

        val pair = PackNativeField("x", -1, "tuple", separator = ":", parts = listOf(PackNativeField("x", 0x6, "number", letter = "u"), PackNativeField("x", 0x7, "number", letter = "u")))
        val community = PackNativeField("x", -1, "tuple", separator = ":", parts = listOf(PackNativeField("x", 0x5, "number", letter = "u"), pair), writable = true)
        assertEquals(listOf(0x5 to M2Value.U32(65001), 0x6 to M2Value.U32(1), 0x7 to M2Value.U32(2)), encoded(community, "65001:1:2", null))
        assertFailsWith<DeviceException> { encoded(community, "65001:1", null) }

        val period = PackNativeField("x", 0x11, "enm", mapOf(1L to "sec", 60L to "min"), letter = "u")
        val rate = PackNativeField("x", -1, "tuple", parts = listOf(PackNativeField("x", 0x87, "bigunit", letter = "q"), period), writable = true)
        assertEquals(listOf(0x87 to M2Value.U64(2_500), 0x11 to M2Value.U32(60)), encoded(rate, "2.5 k min", null))
    }

    @Test
    fun theSpacesOfAPasswordStayAndThoseAroundANumberGo() {
        assertEquals(M2Value.Text(" pa ss "), value(field("string", "s"), " pa ss "))
        assertEquals(M2Value.U32(7), value(field("number", "u"), " 7 "))
        assertEquals(listOf(0x21 to M2Value.Bool(true), 0x10 to M2Value.Text("a ")), encoded(field("string", "s", negation = 0x21), "!a ", null))
    }

    @Test
    fun aFieldThatCannotBeWrittenIsRefusedAndEveryKindOfTheListIsKnownToTheWriter() {
        val readOnly = PackNativeField("x", 0x10, "string", letter = "s")
        assertEquals("x is read-only", assertFailsWith<DeviceException> { encoded(readOnly, "a", null) }.message)
        val letters = mapOf("macaddr" to "r", "ip6addr" to "a", "multistring" to "S", "multinumber" to "U", "multiipaddr" to "U", "multiip6addr" to "A", "bignumber" to "q", "bigbytes" to "q", "bigbitrate" to "q", "bigdecimal" to "q",
            "multinetwork" to "U", "multinetwork6" to "A", "multiintervalrange" to "U", "multitristatearray" to "U", "bignumberrange" to "q", "multilinestring" to "s", "raw" to "r", "multiraw" to "R", "multimacaddr" to "R")
        val samples = mapOf("macaddr" to "02:00:00:00:00:01", "ip6addr" to "::1", "multiip6addr" to "::1", "multiipaddr" to "1.2.3.4", "clocktime" to "10:00", "clockdate" to "2026-01-01", "dateandtime" to "2026-01-01 10:00:00", "timezone" to "+01:00", "interval" to "1s", "ipaddr" to "1.2.3.4", "netmask" to "255.0.0.0", "bool" to "yes", "flag" to "yes", "set" to "1",
            "multinetwork" to "1.2.3.4", "multinetwork6" to "::1", "multiintervalrange" to "1h-2h", "raw" to "01", "multiraw" to "01", "multimacaddr" to "02:00:00:00:00:01")
        for (kind in NATIVE_WRITABLE_KINDS) {
            val names = mapOf(1L to "1")
            val sample = samples[kind] ?: if (kind == "string" || kind == "script" || kind == "multistring") "a" else "1"
            val shaped = when (kind) {
                "multi", "tags" -> {
                    val part = if (kind == "tags") field("string", "s") else field("number", "u")
                    PackNativeField("x", 0x10, kind, letter = "M", parts = listOf(part), writable = true)
                }
                "multinetwork6", "multitristatearray", "bignumberrange" -> PackNativeField("x", 0x10, kind, names, letter = letters[kind], pair = 0x11, writable = true)
                else -> field(kind, letters[kind] ?: "u", names = names)
            }
            assertTrue(encoded(shaped, sample, null).isNotEmpty(), kind)
        }
    }

    @Test
    fun aListOfPortsGoesOutAsThePairsOfTheEndsOfItsRanges() {
        val ports = PackNativeField("x", 0x62, "numberrangelist", letter = "U", writable = true)
        assertEquals(listOf(80L, 80L, 8000L, 8080L), (value(ports, "80, 8000-8080") as M2Value.U32s).value.toList())
        assertEquals("80, 8000..8080", shown(ports, "80,8000..8080"))
        assertFailsWith<DeviceException> { value(ports, "http") }
    }

    @Test
    fun theFlagsOfTcpGoOutAsTheFlagsThatAreUpAndTheMaskOfThoseTheTextNames() {
        val names = listOf("fin", "syn", "rst", "psh", "ack").withIndex().associate { (bit, name) -> bit.toLong() to name }
        val flags = PackNativeField("x", 0x56, "multitristate", names, letter = "u", pair = 0x57, writable = true)
        assertEquals(listOf(0x56 to M2Value.U32(2), 0x57 to M2Value.U32(18)), encoded(flags, "syn, !ack", null))
        assertEquals("syn,!ack", written(flags, M2Value.U32(2), null, M2Value.U32(18)))
        val types = PackNativeField("x", 0x49, "multibits", mapOf(1L to "unicast", 2L to "local", 3L to "broadcast"), letter = "u", writable = true)
        assertEquals("unicast,local", shown(types, "unicast,local"))
    }

    @Test
    fun aGroupIsOpenedByItsFlag() {
        val group = PackNativeField("x", 0x1A3, "group", letter = "b", writable = true)
        assertEquals(M2Value.Bool(true), value(group, "true"))
        assertEquals(M2Value.Bool(false), value(group, "no"))
    }

    @Test
    fun aTupleGoesOutAsItsPartsUnderTheirOwnKeys() {
        val every = PackNativeField("x", 0x45, "number", letter = "u")
        val packet = PackNativeField("x", 0x47, "number", letter = "u")
        val nth = PackNativeField("x", -1, "tuple", flag = 0x1A8, parts = listOf(every, packet), writable = true)
        assertEquals(listOf(0x1A8 to M2Value.Bool(true), 0x45 to M2Value.U32(3), 0x47 to M2Value.U32(1)), encoded(nth, "3 1", null))
        assertEquals(listOf(0x1A8 to M2Value.Bool(false)), encoded(nth, "", null))
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { encoded(nth, "3", null) }.category)
    }

    @Test
    fun aPairIsTakenAsTheConsoleWritesItToo() {
        fun pair(kind: String, letter: String, separator: String?, names: Map<Long, String> = emptyMap()) = PackNativeField(
            "x", NATIVE_NO_KEY, "tuple", separator = separator, parts = listOf(PackNativeField("x", 1, kind, names, letter = letter), PackNativeField("x", 2, kind, names, letter = letter)), writable = true,
        )
        val limit = pair("bigunit", "q", " ")
        assertEquals(listOf(1 to M2Value.U64(12_000_000), 2 to M2Value.U64(30_000_000)), encoded(limit, "12M/30M", null))
        assertEquals(encoded(limit, "12M 30M", null), encoded(limit, "12 M / 30 M", null))
        val types = pair("enm", "u", " ", mapOf(1L to "up/down", 2L to "default small"))
        assertEquals(listOf(1 to M2Value.U32(1), 2 to M2Value.U32(2)), encoded(types, "up/down/default small", null))
        val nth = pair("number", "u", null)
        assertEquals(listOf(1 to M2Value.U32(2), 2 to M2Value.U32(1)), encoded(nth, "2,1", null))
        // a comma may stand for a decimal point in a rate, and a range of rates has no mark to go by
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { encoded(limit, "12,5M", null) }.category)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { encoded(pair("bigunit", "q", null), "12M/30M", null) }.category)
    }

    @Test
    fun aRateTakesBothNamedAndNumericPeriodsInsideTheTuple() {
        val rate = PackNativeField("rate", 54, "unit", letter = "u")
        val names = PackNativeField("period", 57, "enm", mapOf(1L to "sec", 60L to "min"), letter = "u")
        val seconds = PackNativeField("period", 57, "number", letter = "u")
        val period = PackNativeField("period", 57, "union", members = listOf(names, seconds))
        val tuple = PackNativeField("rate", -1, "tuple", parts = listOf(rate, period), writable = true)
        assertEquals(listOf(54 to M2Value.U32(31), 57 to M2Value.U32(60)), encoded(tuple, "31 min", null))
        assertEquals(listOf(54 to M2Value.U32(31), 57 to M2Value.U32(23)), encoded(tuple, "31 23", null))
        assertEquals(listOf(54 to M2Value.U32(0), 57 to M2Value.U32(0)), encoded(tuple, null, null))
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { encoded(tuple, "31 bad", null) }.category)
    }

    @Test
    fun aUnionOfNetworksTakesTheMaskOfTheMemberThatTakesTheText() {
        val four = PackNativeField("x", 2, "network", letter = "u", pair = 3)
        val six = PackNativeField("x", 4, "network6", letter = "a", pair = 5)
        val union = PackNativeField("x", 2, "union", members = listOf(four, six), writable = true)
        assertEquals(listOf(2 to M2Value.U32(0x0000A8C0), 3 to M2Value.U32(0x00FFFFFF)), encoded(union, "192.168.0.0/24", null))
        assertEquals(listOf(4, 5), encoded(union, "2001:db8::/32", null).map { it.first })
    }

    @Test
    fun aRateReadsBackWithTheSpaceBeforeItsPrefix() {
        val rate = PackNativeField("x", 0x10, "bigunit", postfix = "bps", letter = "q", writable = true)
        assertEquals(M2Value.U64(1_500_000), value(rate, "1.5 Mbps"))
    }
}
