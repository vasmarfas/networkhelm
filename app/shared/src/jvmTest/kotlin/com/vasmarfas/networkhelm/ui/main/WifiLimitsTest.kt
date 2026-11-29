package com.vasmarfas.networkhelm.ui.main

import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.ui.tools.wifiStacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WifiLimitsTest {

    private fun radio(caps: String, bands: String) = Item("*1", mapOf("interface" to "wifi1", "hw-caps" to caps, "bands" to bands))

    @Test
    fun aRadioOfWifiQcomAcLacksRtsTheDscpClassifierPuncturingSuperchannelAndDistance() {
        val ac = wifiLimits(listOf(radio("sniffer", "2ghz-n,5ghz-ac")), setOf("routeros", "wifi-qcom-ac"))
        assertEquals(setOf("hw-protection-mode", "preamble-puncturing", "distance"), ac.fields)
        assertEquals(mapOf("qos-classifier" to setOf("dscp-high-3-bits"), "country" to setOf("Superchannel")), ac.values)
        val ax = wifiLimits(listOf(radio("channel-switch,hw-protection-mode,qos-classifier-dscp,sniffer,spectral", "2ghz-ax,5ghz-ax")), setOf("routeros", "wifi-qcom"))
        assertEquals(setOf("preamble-puncturing"), ax.fields, "puncturing is of 802.11be")
        assertEquals(emptyMap(), ax.values)
        assertTrue(wifiLimits(listOf(radio("hw-protection-mode,qos-classifier-dscp", "5ghz-be")), setOf("routeros", "wifi-qcom")).none)
        assertTrue(wifiLimits(emptyList(), setOf("routeros", "wifi-qcom-ac")).none, "without a radio nothing is known")
    }

    @Test
    fun bandsWithTheirWidthsRadiosThatTellNothingAndCapsOfAnotherDriverLimitNothingTheyCanDo() {
        val be = radio("hw-protection-mode,qos-classifier-dscp", "2ghz-ax:20mhz,20/40mhz,5ghz-be:20mhz,20/40mhz,20/40/80mhz,20/40/80/160mhz")
        assertTrue(wifiLimits(listOf(be), setOf("routeros", "wifi-qcom")).none, "a band of 802.11be with its widths")
        val ac = radio("sniffer", "5ghz-a:20mhz,5ghz-n:20mhz,20/40mhz,5ghz-ac:20mhz,20/40mhz,20/40/80mhz")
        assertEquals(setOf("hw-protection-mode", "preamble-puncturing", "distance"), wifiLimits(listOf(ac), setOf("routeros", "wifi-qcom-ac")).fields)
        val silent = Item("*2", mapOf("interface" to "wifi2"))
        assertTrue(wifiLimits(listOf(silent), setOf("routeros", "wifi-qcom-ac")).none, "a radio without hw-caps and bands")
        val cap = radio("hw-protection-mode,qos-classifier-dscp", "5ghz-ax:20mhz,20/40mhz,20/40/80mhz")
        assertEquals(setOf("preamble-puncturing"), wifiLimits(listOf(ac, cap), setOf("routeros", "wifi-qcom-ac")).fields)
        assertTrue("wifi" !in wifiStacks(setOf("routeros", "wifiwave2")))
    }

    @Test
    fun theFieldsARadioCannotHaveGoReadOnlyAndTheValuesItCannotTakeLeaveTheChoices() {
        val schema = MenuSchema(
            MenuPath.parse("interface/wifi"), NodeKind.List, emptyList(), listOf("set"),
            listOf(
                Argument("configuration.hw-protection-mode", ValueType.Enumeration(), choices = listOf("cts-to-self", "none", "rts-cts")),
                Argument("configuration.qos-classifier", ValueType.Enumeration(), choices = listOf("dscp-high-3-bits", "priority")),
                Argument("configuration.country", ValueType.Enumeration(), choices = listOf("Latvia", "Superchannel")),
                Argument("channel.preamble-puncturing", ValueType.YesNo),
                Argument("configuration.ssid", ValueType.Text()),
            ),
        )
        val sealed = schema.sealed(wifiLimits(listOf(radio("sniffer", "5ghz-ac")), setOf("wifi-qcom-ac")))
        assertEquals(listOf(true, false, false, true, false), sealed.arguments.map { it.readOnly })
        assertEquals(listOf("priority"), sealed.argument("configuration.qos-classifier")?.choices)
        assertEquals(listOf("Latvia"), sealed.argument("configuration.country")?.choices)
    }
}
