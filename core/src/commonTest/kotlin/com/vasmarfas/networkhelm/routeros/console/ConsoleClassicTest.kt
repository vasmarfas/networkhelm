package com.vasmarfas.networkhelm.routeros.console

import com.vasmarfas.networkhelm.routeros.api.ApiTrapException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ConsoleClassicTest {
    @Test
    fun lteReadsOneModemOnBothConsoleDialects() {
        assertEquals(recordLine("/interface lte info \"lte 1\" once as-value"), call("/interface/lte/info", "=number=lte 1", "=once=").line)
        assertEquals(recordLine("/interface lte monitor \"lte1\" once as-value"), call("/interface/lte/monitor", "=numbers=lte1", "=once=").line)
    }

    private fun call(vararg words: String, yesNo: Set<String> = setOf("disabled"), refused: Map<String, Set<String>> = emptyMap()) = classicCall(words.toList(), yesNo, refused)

    @Test
    fun elementsAreFoundAndEachIsGotWhole() {
        val call = call("/ip/address/print", "=.proplist=.id,address", "?disabled=false", "?interface=ether1")
        val row = recordLine("/ip address get \$i")
        assertEquals(":foreach i in=[/ip address find where disabled=no && interface=\"ether1\"] do={$row}", call.line)
        assertEquals(Reply.Records, call.reply)
        assertEquals(listOf("address"), call.proplist)
        assertEquals("/ip address", call.menu)
        assertEquals(setOf("find"), call.offered)
    }

    @Test
    fun aMenuOfSettingsIsGotAtOnce() {
        val call = call("/ip/dns/print", refused = mapOf("/ip dns" to setOf("find")))
        assertEquals(":foreach k,v in=[/ip dns get] do={:put (\"\\01\".\$k.\"\\02\".[:typeof \$v].\"\\02\".[:tostr \$v])};:put \"\\03\"", call.line)
        assertEquals(emptySet(), call.offered)
    }

    @Test
    fun aCountIsAProbeOfWhatTheMenuIs() {
        val call = call("/ip/address/print", "=count-only=", "?.id=*1A", "?>mtu=1000", "?comment=x y")
        assertEquals("/ip address print count-only where .id=*1A && mtu>1000 && comment=\"x y\"", call.line)
        assertEquals(Reply.Count, call.reply)
        assertTrue(call.probe)
    }

    @Test
    fun theChangesAreMadeInsideAPutSoThatTheConsoleDoesNotAskForWhatIsMissing() {
        assertEquals(":put [/ip firewall address-list add list=rd address=203.0.113.9 comment=\"a b\"]", call("/ip/firewall/address-list/add", "=list=rd", "=address=203.0.113.9", "=comment=a b").line)
        assertEquals(":put [/ip address set numbers=*1 disabled=yes comment=x]", call("/ip/address/set", "=.id=*1", "=disabled=true", "=comment=x").line)
        assertEquals(":put [/ip address remove numbers=*1,*2]", call("/ip/address/remove", "=.id=*1,*2").line)
        assertEquals(":put [/ip address set numbers=*1 comment=\"\"]", call("/ip/address/unset", "=.id=*1", "=value-name=comment").line)
        assertTrue(call("/ip/address/disable", "=.id=*1").changes)
    }

    @Test
    fun aPasswordIsChangedWithItsOwnCommand() {
        val call = call("/password", "=old-password=old", "=new-password=Nw 1", "=confirm-new-password=Nw 1")
        assertEquals("/password old-password=old new-password=\"Nw 1\" confirm-new-password=\"Nw 1\"", call.line)
        assertEquals(Reply.Nothing, call.reply)
    }

    @Test
    fun theRatesOfSeveralInterfacesAreAskedForOneByOne() {
        val call = call("/interface/monitor-traffic", "=interface=ether1,lo", "=once=")
        val row = recordLine("/interface monitor-traffic \$n once as-value")
        assertEquals(":foreach n in={\"ether1\";\"lo\"} do={$row}", call.line)
        assertFailsWith<ApiTrapException> { call("/interface/monitor-traffic", "=once=") }
    }

    @Test
    fun anActionIsAskedForItsRowsAndThenRunAsItIs() {
        val call = call("/ip/dhcp-server/lease/make-static", "=.id=*1")
        assertEquals(tableLine("/ip dhcp-server lease make-static numbers=*1 as-value"), call.line)
        assertEquals(":put [/ip dhcp-server lease make-static numbers=*1]", call.fallback?.line)
        assertTrue(call.changes && call.fallback?.changes == true)
        assertEquals(":put [/undo]", call("/undo").fallback?.line)
        val monitor = call("/interface/ethernet/monitor", "=numbers=ether1", "=once=")
        assertEquals(tableLine("/interface ethernet monitor numbers=ether1 once as-value"), monitor.line)
        assertEquals(null, monitor.fallback)
        assertEquals(false, monitor.changes)
        assertFailsWith<ApiTrapException> { call("/ip/dns/get", "=value-name=servers") }
    }

    @Test
    fun pingUsesTheClassicFlagsAndQuotesTheArguments() {
        val ping = call("/ping", "=address=192.0.2.1", "=interface=lan 1", "=arp-ping=true", "=do-not-fragment=yes", "=count=1")
        assertEquals("/ping address=192.0.2.1 interface=\"lan 1\" arp-ping=yes do-not-fragment count=1", ping.line)
        assertEquals(Reply.Ping, ping.reply)
        assertEquals("/ping address=\"host\\3B\\5Btest\\5D\" count=1", call("/ping", "=address=host;[test]", "=count=1").line)
        assertEquals(1, assertFailsWith<ApiTrapException> { call("/ping", "=address=") }.category)
        assertEquals(1, assertFailsWith<ApiTrapException> { call("/ping", "=address=127.0.0.1", "=bad;name=yes") }.category)
        assertEquals(0, assertFailsWith<ApiTrapException> { call("/tool/romon/ping", "=address=127.0.0.1") }.category)
    }

    @Test
    fun pingKeepsEmptyColumnsAndSkipsTheSummary() {
        val rows = pingRows(
            listOf(
                "SEQ HOST                                     SIZE TTL TIME  STATUS",
                "    0 127.0.0.1                                  56  64 0ms",
                "    1 127.0.0.1                                               timeout",
                "    2                                                         no route to host",
                "    sent=3 received=1 packet-loss=66% min-rtt=0ms avg-rtt=0ms max-rtt=0ms",
            ).joinToString("\n"),
        )
        assertEquals(
            listOf(
                mapOf("seq" to "0", "host" to "127.0.0.1", "size" to "56", "ttl" to "64", "time" to "0ms"),
                mapOf("seq" to "1", "host" to "127.0.0.1", "status" to "timeout"),
                mapOf("seq" to "2", "status" to "no route to host"),
            ),
            rows,
        )
        assertEquals("invalid value", assertFailsWith<ApiTrapException> { pingRows("invalid value") }.message)
    }

    @Test
    fun aScriptRunsAsItIs() {
        val script = call("/execute", "=script=/ip firewall export", "=as-string=")
        assertEquals("/ip firewall export", script.line)
        assertEquals(Reply.Text, script.reply)
    }

    @Test
    fun recordsGiveTheTypesTheApiHas() {
        val text = listOf(
            "\u0001.id\u0002id\u0002*1",
            "\u0001uptime\u0002time\u00021w2d03:04:05",
            "\u0001policy\u0002array\u0002local;ssh;!dude",
            "\u0001disabled\u0002bool\u0002false",
            "\u0001comment\u0002str\u0002line one",
            "line two; a=b",
            "\u0001gone\u0002nil\u0002",
            "\u0001local\u0002ip6\u0002::ffff:192.0.2.66",
            "\u0001servers\u0002array\u0002::ffff:1.1.1.1;2001:db8::1",
            "\u0003",
            "\u0001.id\u0002id\u0002*2ab",
            "\u0001ttl\u0002time\u000200:00:02",
            "\u0003",
        ).joinToString("\n")
        val records = records(text)
        assertEquals(
            listOf(
                mapOf(
                    ".id" to "*1", "uptime" to "1w2d3h4m5s", "policy" to "local,ssh,!dude", "disabled" to "false", "comment" to "line one\nline two; a=b",
                    "local" to "192.0.2.66", "servers" to "1.1.1.1,2001:db8::1",
                ),
                mapOf(".id" to "*2AB", "ttl" to "2s"),
            ),
            records.rows,
        )
        assertEquals(setOf("disabled"), records.flags)
    }

    @Test
    fun whatARouterOs6ConsoleSaysOfACountIsWhatTheApiSays() {
        assertEquals("unknown parameter", probed("expected end of command (line 1 column 27)"))
        assertEquals("unknown parameter", probed("bad parameter count-only (line 1 column 47)"))
        assertEquals("no such command", probed("bad parameter print (line 1 column 38)"))
        assertEquals("no such command or directory (print)", probed("bad command name print (line 1 column 17)"))
        assertEquals("no such command or directory (nope)", probed("bad command name nope (line 1 column 14)"))
        assertEquals("no such item (4)", probed("no such item (4)"))
    }
}
