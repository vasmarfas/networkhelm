package com.vasmarfas.networkhelm.nettools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RegulatoryTest {

    // the shape of db.txt of wireless-regdb: wmm rules, comments, the world and countries
    private val regdb = """
        wmmrule ETSI:
        	vo_c: cw_min=3, cw_max=7, aifsn=2, cot=2

        # This is the world regulator
        country 00:
        	(2402 - 2472 @ 40), (20)
        	# Channel 12 - 13.
        	(2457 - 2482 @ 20), (20), NO-IR, AUTO-BW

        country DE: DFS-ETSI
        	(2400 - 2483.5 @ 40), (100 mW)
        	(5150 - 5250 @ 80), (200 mW), NO-OUTDOOR, AUTO-BW, wmmrule=ETSI
        	(5250 - 5350 @ 80), (100 mW), NO-OUTDOOR, DFS, AUTO-BW, wmmrule=ETSI
        	(5470 - 5725 @ 160), (500 mW), DFS, wmmrule=ETSI

        country US: DFS-FCC
        	(2400 - 2472 @ 40), (30)
        	(5730 - 5850 @ 80), (30), AUTO-BW
    """.trimIndent()

    private fun domain(code: String) = parseRegdb(regdb).single { it.code == code }

    private fun channel(band: WifiBand, number: Int) = WifiChannels.of(band).single { it.number == number }

    @Test
    fun theRulesOfACountryAreReadWithTheirPowerInDbm() {
        assertEquals(listOf("00", "DE", "US"), parseRegdb(regdb).map { it.code })
        val germany = domain("DE").rules
        assertEquals(4, germany.size)
        assertEquals(2483.5, germany[0].high)
        assertEquals(20, germany[0].dbm.toInt())
        assertEquals(setOf(RegFlag.Indoor, RegFlag.AutoBw), germany[1].flags)
        assertEquals(setOf(RegFlag.Indoor, RegFlag.Dfs, RegFlag.AutoBw), germany[2].flags)
        assertEquals(160, germany[3].width)
        assertEquals(500, milliwatts(germany[3].dbm))
        assertEquals(setOf(RegFlag.Passive, RegFlag.AutoBw), domain("00").rules[1].flags)
    }

    @Test
    fun aChannelIsAllowedWhereItsWholeWidthFits() {
        assertEquals(20, domain("DE").allows(channel(WifiBand.Ghz2, 13), 20)?.dbm?.toInt())
        assertNull(domain("US").allows(channel(WifiBand.Ghz2, 13), 20), "the United States stop at 2472, channel 13 ends at 2482")
        assertEquals(30, domain("US").allows(channel(WifiBand.Ghz2, 11), 20)?.dbm?.toInt())
        // 36 to 64 joins two rules of AUTO-BW, the power is the lower one
        val wide = domain("DE").allows(channel(WifiBand.Ghz5, 52), 160)
        assertEquals(20, wide?.dbm?.toInt())
        assertEquals(setOf(RegFlag.Indoor, RegFlag.Dfs, RegFlag.AutoBw), wide?.flags)
        assertNull(domain("DE").allows(channel(WifiBand.Ghz5, 149), 20))
        assertEquals(500, domain("DE").allows(channel(WifiBand.Ghz5, 100), 160)?.dbm?.let(::milliwatts))
        // channel 13 has no 20 MHz above it, the one below fits
        assertEquals(40, domain("DE").allows(channel(WifiBand.Ghz2, 13), 40)?.width)
        assertNull(domain("US").allows(channel(WifiBand.Ghz5, 149), 160))
    }

    @Test
    fun theRangesOfRouterOsAreReadWithTheWidestModeAndTheirFlags() {
        val russia = parseRouterOsRanges(
            "2402-2482/b,g,gn20,gn40(20dBm),2417-2457/g-turbo(20dBm),5170-5250/a,an20,an40,ac20,ac40,ac80,ac160,ac80+80(20dBm)/passive,indoor," +
                "5250-5330/a,an20,an40,ac20,ac40,ac80,ac160,ac80+80(20dBm)/dfs,passive,5520-5680/a-turbo(27dBm)/dfs,passive,5755-5815/a,an20,an40(23dBm)",
        )
        assertEquals(listOf(2402.0, 5170.0, 5250.0, 5755.0), russia.map { it.low }, "the ranges of turbo modes alone are left out")
        assertEquals(listOf(40, 160, 160, 40), russia.map { it.width })
        assertEquals(setOf(RegFlag.Passive, RegFlag.Indoor), russia[1].flags)
        assertEquals(setOf(RegFlag.Dfs, RegFlag.Passive), russia[2].flags)
        assertEquals(23, russia[3].dbm.toInt())
        assertEquals(20, RegDomain("russia", russia).allows(channel(WifiBand.Ghz5, 36), 80)?.dbm?.toInt())
    }

    @Test
    fun theRangesOfARadioOfTheWifiPackageAreReadWithTheirWidthAndFlags() {
        val latvia = parseWifiRanges("2402-2482/20dBm/40MHz,5170-5250/23dBm/160MHz/indoor,5250-5330/23dBm/160MHz/indoor/dfs,5490-5730/30dBm/160MHz/dfs,5735-5875/14dBm/80MHz")
        assertEquals(listOf(2402.0, 5170.0, 5250.0, 5490.0, 5735.0), latvia.map { it.low })
        assertEquals(listOf(40, 160, 160, 160, 80), latvia.map { it.width })
        assertEquals(listOf(20, 23, 23, 30, 14), latvia.map { it.dbm.toInt() })
        assertEquals(setOf(RegFlag.Indoor, RegFlag.Dfs), latvia[2].flags)
        assertEquals(30, RegDomain("Latvia", latvia).allows(channel(WifiBand.Ghz5, 100), 160)?.dbm?.toInt())
        // the console writes a range a line under ranges:
        assertEquals(2, parseWifiRanges("  ranges: 2402-2482/20dBm/40MHz\n          5170-5250/23dBm/160MHz/indoor").size)
    }

    @Test
    fun theChannelsOfARule() {
        assertEquals("1-13", channelsOf(RegRule(2400.0, 2483.5, 40, 20.0, emptySet())))
        assertEquals("36-64", channelsOf(RegRule(5150.0, 5350.0, 160, 20.0, emptySet())))
        assertEquals("100-144", channelsOf(RegRule(5470.0, 5730.0, 160, 27.0, emptySet())))
        assertEquals("", channelsOf(RegRule(57000.0, 66000.0, 2160, 40.0, emptySet())))
    }
}
