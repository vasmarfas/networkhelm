package com.vasmarfas.networkhelm.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LaunchTest {

    @Test
    fun theCommandLineNamesAnAddressOrASavedRouterWithAUser() {
        assertEquals(Launch("192.0.2.1", user = "admin"), parseLaunch(listOf("192.0.2.1", "--user", "admin")))
        assertEquals(Launch(saved = "Office 3", user = "ops"), parseLaunch(listOf("--saved=Office 3", "--user=ops")))
        assertEquals(Launch("router.lan", alone = true), parseLaunch(listOf("--new", "router.lan", "198.51.100.1")))
        assertTrue(parseLaunch(listOf("--saved", "192.0.2.7")).opens)
    }

    @Test
    fun anOptionTheAppDoesNotKnowOrAnEmptyValueOpensNothing() {
        assertEquals(Launch(), parseLaunch(listOf("-psn_0_12345")))
        assertEquals(Launch(), parseLaunch(listOf("--saved")))
        assertEquals(Launch(user = "admin"), parseLaunch(listOf("--saved=", "--user", "admin")))
        assertFalse(parseLaunch(emptyList()).opens)
    }
}
