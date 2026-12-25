package com.vasmarfas.networkhelm.miknative

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MacBroadcastTest {
    @Test
    fun theBroadcastAddressOfTheInterfaceIsTakenAsItIs() {
        assertEquals("192.0.2.255", broadcastOf("192.0.2.255", "192.0.2.7", 24))
        assertEquals("255.255.255.255", broadcastOf("255.255.255.255", "192.0.2.7", 24))
    }

    @Test
    fun anAddressSetWithoutABroadcastTakesTheLastOneOfItsSubnet() {
        assertEquals("192.0.2.255", broadcastOf("0.0.0.0", "192.0.2.7", 24))
        assertEquals("192.0.2.15", broadcastOf("0.0.0.0", "192.0.2.10", 29))
        assertEquals("10.255.255.255", broadcastOf("0.0.0.0", "10.1.2.3", 8))
    }

    @Test
    fun aLinkOfTwoAddressesOrOneHasNoBroadcast() {
        assertNull(broadcastOf("0.0.0.0", "192.0.2.6", 31))
        assertNull(broadcastOf("0.0.0.0", "192.0.2.7", 32))
    }
}
