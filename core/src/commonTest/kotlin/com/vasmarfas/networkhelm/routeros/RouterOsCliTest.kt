package com.vasmarfas.networkhelm.routeros

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.EditRecord
import com.vasmarfas.networkhelm.model.MenuPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class RouterOsCliTest {

    private fun record(kind: EditKind, ids: List<String>, after: Map<String, String?>, path: String = "ip/address", moveBefore: String? = null) =
        EditRecord(Instant.fromEpochSeconds(0), "lab", MenuPath.parse(path), kind, ids, emptyMap(), after, moveBefore)

    @Test
    fun addListsEveryWrittenProperty() {
        assertEquals(
            "/ip address add address=10.0.0.1/24 interface=bridge comment=\"lab network\"",
            record(EditKind.Add, listOf("*5"), mapOf("address" to "10.0.0.1/24", "interface" to "bridge", "comment" to "lab network")).toCli(),
        )
    }

    @Test
    fun removingAnInterfaceAndDisablingTheRuleIsOneCommand() {
        val changes = mapOf("disabled" to "yes", "in-interface" to null, "comment" to "")
        assertEquals(
            "/ip firewall mangle set *6 disabled=yes !in-interface comment=\"\"",
            record(EditKind.Set, listOf("*6"), changes, "ip/firewall/mangle").toCli(),
        )
        assertEquals(
            "/ipv6 firewall filter set *2 !out-interface-list",
            record(EditKind.Set, listOf("*2"), mapOf("out-interface-list" to ""), "ipv6/firewall/filter").toCli(),
        )
    }

    @Test
    fun setWritesAndUnsetsSeparately() {
        assertEquals(
            "/ip firewall filter set *1A action=drop\n/ip firewall filter unset *1A value-name=comment",
            record(EditKind.Set, listOf("*1A"), linkedMapOf("action" to "drop", "comment" to null), "ip/firewall/filter").toCli(),
        )
    }

    @Test
    fun settingsMenuHasNoTarget() {
        assertEquals("/ip dns set servers=1.1.1.1,9.9.9.9", record(EditKind.Set, emptyList(), mapOf("servers" to "1.1.1.1,9.9.9.9"), "ip/dns").toCli())
    }

    @Test
    fun removeAndMoveAddressElementsById() {
        assertEquals("/ip address remove *1,*2", record(EditKind.Remove, listOf("*1", "*2"), emptyMap()).toCli())
        assertEquals("/ip firewall filter move *7 destination=*2", record(EditKind.Move, listOf("*7"), emptyMap(), "ip/firewall/filter", "*2").toCli())
        assertEquals("/ip firewall filter move *7", record(EditKind.Move, listOf("*7"), emptyMap(), "ip/firewall/filter").toCli())
    }

    @Test
    fun aSwitchCopiedFromARowIsWrittenAsTheConsoleTakesIt() {
        assertEquals(
            "/ip firewall filter add chain=input log=no disabled=yes comment=true",
            record(EditKind.Add, listOf("*3"), mapOf("chain" to "input", "log" to "false", "disabled" to "true", "comment" to "true"), "ip/firewall/filter").toCli(),
        )
    }

    @Test
    fun aWordWithoutAValueIsWrittenAlone() {
        val route = mapOf("dst-address" to "203.0.113.0/24", "blackhole" to "")
        assertEquals("/ip route add dst-address=203.0.113.0/24 blackhole", record(EditKind.Add, listOf("*3"), route, "ip/route").toCli())
        assertEquals("/ip route add dst-address=203.0.113.0/24 blackhole", record(EditKind.Add, listOf("*3"), route + ("blackhole" to "true"), "ip/route").toCli())
        assertEquals("/routing table set *400 fib", record(EditKind.Set, listOf("*400"), mapOf("fib" to "yes"), "routing/table").toCli())
        assertEquals("/routing table set *400 !fib", record(EditKind.Set, listOf("*400"), mapOf("fib" to "no"), "routing/table").toCli())
        assertEquals("/routing table unset *400 value-name=fib", record(EditKind.Set, listOf("*400"), mapOf("fib" to null), "routing/table").toCli())
        assertEquals("/routing ospf interface set *1 passive=yes", record(EditKind.Set, listOf("*1"), mapOf("passive" to "yes"), "routing/ospf/interface").toCli())
    }

    @Test
    fun valuesAreQuotedOnlyWhenTheConsoleNeedsIt() {
        assertEquals("!10.0.0.0/8", cliValue("!10.0.0.0/8"))
        assertEquals("ether1,ether2", cliValue("ether1,ether2"))
        assertEquals("\"\"", cliValue(""))
        assertEquals("\"a b\"", cliValue("a b"))
        assertEquals("\"say \\\"hi\\\" \\\$HOME \\\\ \\?\"", cliValue("say \"hi\" \$HOME \\ ?"))
        assertEquals("\"line\\nnext\"", cliValue("line\nnext"))
        assertEquals("Привет", cliValue("Привет"))
    }
}
