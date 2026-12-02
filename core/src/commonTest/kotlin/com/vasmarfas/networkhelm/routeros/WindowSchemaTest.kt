package com.vasmarfas.networkhelm.routeros

import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.MIRROR_TIME
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.PackNativeField
import com.vasmarfas.networkhelm.packs.PackNativeRef
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.PackTab
import com.vasmarfas.networkhelm.packs.PackWindow
import com.vasmarfas.networkhelm.session.NativeObjects
import com.vasmarfas.networkhelm.session.NativeSide
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class WindowSchemaTest {

    private val addresses = MenuPath.parse("ip/address")
    private val interfaces = PackNativeRef(listOf(20, 0), listOf(0x10006))

    private val mirror = PackNative(
        listOf(20, 1),
        listOf(
            PackNativeField("address", 1, "string"),
            PackNativeField("list", 7, "string", offered = true),
            PackNativeField("network", 2, "ipaddr"),
            PackNativeField("link-address", 8, "ip6addr"),
            PackNativeField("interface", 3, "enm", refers = interfaces, negation = 9),
            PackNativeField("disabled", 0xFE000A, "bool"),
            PackNativeField("timeout", 4, MIRROR_TIME),
            PackNativeField("distance", 5, "number"),
            PackNativeField("mode", 6, "enm", names = mapOf(0L to "fast lane", 1L to "slow")),
        ),
        whole = true,
    )

    private class Names : NativeObjects {
        var asked = 0

        override suspend fun read(spec: PackNative, limit: Int?): List<Item> = emptyList()

        override suspend fun names(ref: PackNativeRef): Map<Long, String> {
            asked++
            return mapOf(1L to "vlan10", 2L to "ether1", 3L to "vlan5")
        }

        override fun close() = Unit
    }

    private fun windows(objects: NativeObjects, spec: PackNative) = NativeWindows(NativeSide { objects }, { 8291 }, 1.seconds).apply {
        keep(listOf(Pack(menu = listOf("IP"), window = PackWindow("Addresses", listOf(PackTab("Addresses", addresses.toString()))), paths = mapOf(addresses.toString() to PackPath(mirror = spec)))))
    }

    @Test
    fun theDescriptionOfAMirroredWindowTypesItsPlainFieldsAndNamesItsReferences() = runTest {
        val names = Names()
        val typed = windows(names, mirror).typed(addresses)
        // a list of choices, the words of an enumeration, a number or a time, which the console also takes as auto or none, and an IPv6 address,
        // which may be a prefix there, stay with the console
        assertEquals(setOf("address", "network", "interface", "disabled"), typed.keys)
        assertEquals(ValueType.Text(), typed.getValue("address").type)
        assertEquals(ValueType.Ip4, typed.getValue("network").type)
        assertEquals(ValueType.YesNo, typed.getValue("disabled").type)
        val reference = typed.getValue("interface")
        assertEquals(ValueType.Enumeration(), reference.type)
        assertEquals(listOf("ether1", "vlan5", "vlan10"), reference.choices, "as WinBox lists them")
        assertTrue(reference.negatable)
        assertEquals(1, names.asked)
    }

    @Test
    fun aMirrorThatLacksFieldsOfTheFormTypesNothing() = runTest {
        assertTrue(windows(Names(), mirror.copy(partial = true)).typed(addresses).isEmpty())
        assertTrue(windows(Names(), mirror).typed(MenuPath.parse("ip/route")).isEmpty())
    }
}
