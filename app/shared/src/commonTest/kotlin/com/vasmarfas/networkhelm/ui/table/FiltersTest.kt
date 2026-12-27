package com.vasmarfas.networkhelm.ui.table

import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.ValueType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FiltersTest {

    @Test
    fun aMissingDynamicFlagIsStaticAndSavedBooleanFiltersStillWork() {
        val flag = FilterField(null, flag = true)
        assertEquals(listOf("yes", "no"), flag.choices)
        for (on in listOf("true", "1", "yes", "YES")) {
            assertTrue(Condition("dynamic", FilterOperator.Is, "yes").matches(on, flag))
            assertTrue(Condition("dynamic", FilterOperator.Is, on).matches("true", flag))
            assertFalse(Condition("dynamic", FilterOperator.IsNot, "yes").matches(on, flag))
        }
        for (off in listOf(null, "false", "0", "no")) {
            assertTrue(Condition("dynamic", FilterOperator.Is, "no").matches(off, flag))
            assertFalse(Condition("dynamic", FilterOperator.Is, "yes").matches(off, flag))
        }
        assertFalse(Condition("comment", FilterOperator.Is, "no").matches(null, FilterField(null, false)))
        assertFalse(Condition("comment", FilterOperator.Is, "yes").matches("true", FilterField(null, false)))
    }

    @Test
    fun anOffloadedConnectionWithNoAssuredFlagDoesNotMatchEitherAnswer() {
        val flag = FilterField(Argument("assured", ValueType.Text()), flag = true, connection = true)
        assertEquals(listOf("yes", "no"), flag.choices)
        for (answer in flag.choices) {
            assertFalse(Condition("assured", FilterOperator.Is, answer).matches(null, flag))
            assertFalse(Condition("assured", FilterOperator.IsNot, answer).matches(null, flag))
        }
        assertTrue(Condition("assured", FilterOperator.Is, "yes").matches("true", flag))
        assertTrue(Condition("assured", FilterOperator.Is, "no").matches("false", flag))
    }

    @Test
    fun onlyLinuxComparesConnectionMarksAsNumbers() {
        val column = "connection-mark"
        val linux = FilterField(Argument(column, ValueType.Text()), flag = false, connection = true)
        val router = FilterField(Argument(column, ValueType.Text()), flag = false)
        for (mark in listOf("16", "0016", "0x10", "0X0010")) {
            assertTrue(Condition(column, FilterOperator.Is, mark).matches("0x10", linux))
            assertFalse(Condition(column, FilterOperator.IsNot, mark).matches("0x10", linux))
            assertTrue(Condition(column, FilterOperator.IsNot, mark).matches("0x11", linux))
        }
        assertTrue(Condition(column, FilterOperator.Is, "4294967295").matches("0xffffffff", linux))
        assertTrue(Condition(column, FilterOperator.Is, "0x0").matches(null, linux))
        assertFalse(Condition(column, FilterOperator.Is, "4294967296").matches(null, linux))
        assertFalse(Condition(column, FilterOperator.Contains, "16").matches("0x10", linux))
        assertTrue(Condition(column, FilterOperator.Contains, "x1").matches("0x10", linux))
        assertFalse(Condition(column, FilterOperator.Is, "16").matches("0x10", router))
        assertTrue(Condition(column, FilterOperator.Is, "wan").matches("wan", router))
    }

    @Test
    fun filterChoicesUseTheValueBehindTheLabelAndTheDefaultOfAFlag() {
        val status = FilterField(Argument("status", ValueType.Enumeration(closed = true), listOf("1", "2"), labels = mapOf("2" to "bound")), false)
        assertTrue(status.fixed)
        assertEquals("bound", status.labels[status.choices.last()])
        assertTrue(Condition("status", FilterOperator.Is, "2").matches("2", status))
        val enabled = FilterField(Argument("enabled", ValueType.Flag, default = "1"), false)
        assertTrue(Condition("enabled", FilterOperator.Is, "yes").matches(null, enabled))
        val bare = FilterField(Argument("brief", ValueType.Switch), false)
        assertTrue(Condition("brief", FilterOperator.Is, "yes").matches("", bare))
        assertTrue(Condition("brief", FilterOperator.Is, "no").matches(null, bare))
    }

    @Test
    fun textOperatorsCompareTheWholeValueOrAPart() {
        assertTrue(Condition("chain", FilterOperator.Is, "input").matches("input"))
        assertFalse(Condition("chain", FilterOperator.Is, "input").matches("Input"))
        assertTrue(Condition("chain", FilterOperator.IsNot, "input").matches(null))
        assertTrue(Condition("comment", FilterOperator.Contains, "WEB").matches("web server"))
        assertFalse(Condition("comment", FilterOperator.ContainsNot, "web").matches("web server"))
        assertTrue(Condition("comment", FilterOperator.Contains, "").matches(null), "a line without a value lets rows through")
    }

    @Test
    fun inChecksThatAnAddressOrPrefixLiesInTheSubnet() {
        val lan = Condition("dst-address", FilterOperator.In, "192.168.88.0/24")
        assertTrue(lan.matches("192.168.88.1"))
        assertTrue(lan.matches("192.168.88.128/25"))
        assertFalse(lan.matches("192.168.0.0/16"), "a wider prefix is not inside")
        assertFalse(lan.matches("192.168.89.1"))
        assertFalse(lan.matches("ether1"))
        assertTrue(Condition("dst-address", FilterOperator.In, "0.0.0.0/0").matches("10.1.2.3/32"))
        assertTrue(Condition("dst-address", FilterOperator.In, "10.1.2.3").matches("10.1.2.3"))
        assertFalse(Condition("dst-address", FilterOperator.In, "10.1.2.300/8").matches("10.1.2.3"))
        assertTrue(lan.matches("192.168.88.10-192.168.88.20"), "a range of a pool")
    }

    @Test
    fun inTakesIpv6Too() {
        val site = Condition("address", FilterOperator.In, "2001:db8::/32")
        assertTrue(site.matches("2001:db8:1::1/64"))
        assertTrue(site.matches("2001:db8::1"))
        assertFalse(site.matches("2001:db9::1"))
        assertFalse(site.matches("192.0.2.1"))
        assertTrue(Condition("address", FilterOperator.In, "fe80::/10").matches("fe80::1%ether1"))
        assertTrue(FilterOperator.In in operatorsFor("2001:db8::/32"))
    }

    @Test
    fun onlyAddressColumnsOfferIn() {
        assertEquals(FilterOperator.entries, operatorsFor("10.0.0.0/8"))
        assertFalse(FilterOperator.In in operatorsFor("ether1"))
        assertFalse(FilterOperator.In in operatorsFor(null))
    }
}
