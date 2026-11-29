package com.vasmarfas.networkhelm.nettools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WifiChannelsTest {

    private fun channel(band: WifiBand, number: Int) = WifiChannels.of(band).single { it.number == number }

    private fun numbers(channels: List<WifiChannel>?) = channels?.map { it.number }

    @Test
    fun theChannelsStandAtTheirFrequencies() {
        assertEquals(listOf(2412, 2437, 2462, 2472, 2484), listOf(1, 6, 11, 13, 14).map { channel(WifiBand.Ghz2, it).mhz })
        assertEquals(listOf(5180, 5320, 5500, 5720, 5745, 5885), listOf(36, 64, 100, 144, 149, 177).map { channel(WifiBand.Ghz5, it).mhz })
        assertEquals(listOf(5935, 5955, 7115), listOf(2, 1, 233).map { channel(WifiBand.Ghz6, it).mhz })
        assertEquals(14, WifiChannels.of(WifiBand.Ghz2).size)
        assertEquals(28, WifiChannels.of(WifiBand.Ghz5).size)
    }

    @Test
    fun aWidthTakesTheBlockTheBandFixes() {
        assertEquals(listOf(36, 40, 44, 48), numbers(WifiChannels.block(channel(WifiBand.Ghz5, 44), 80)))
        assertEquals(listOf(132, 136, 140, 144), numbers(WifiChannels.block(channel(WifiBand.Ghz5, 140), 80)))
        assertEquals(listOf(149, 153, 157, 161), numbers(WifiChannels.block(channel(WifiBand.Ghz5, 157), 80)))
        assertEquals((100..128 step 4).toList(), numbers(WifiChannels.block(channel(WifiBand.Ghz5, 116), 160)))
        assertNull(WifiChannels.block(channel(WifiBand.Ghz5, 140), 160), "132 to 160 is no block, 148 to 160 are no channels")
        assertEquals(listOf(33, 37, 41, 45), numbers(WifiChannels.block(channel(WifiBand.Ghz6, 37), 80)))
        assertNull(WifiChannels.block(channel(WifiBand.Ghz2, 6), 40))
    }

    @Test
    fun theControlChannelPlacesTheRestOfTheWidth() {
        assertEquals(listOf(1, 5), numbers(WifiChannels.bonded(channel(WifiBand.Ghz2, 1), 40, 0)))
        assertEquals(listOf(2, 6), numbers(WifiChannels.bonded(channel(WifiBand.Ghz2, 6), 40, 1)))
        assertNull(WifiChannels.bonded(channel(WifiBand.Ghz2, 2), 40, 1), "below channel 1 there is none")
        assertEquals(listOf(36, 40, 44, 48), numbers(WifiChannels.bonded(channel(WifiBand.Ghz5, 44), 80, 2)))
        assertNull(WifiChannels.bonded(channel(WifiBand.Ghz5, 40), 40, 0), "40 and 44 are in two blocks")
    }

    @Test
    fun aRangeRunsIntoTheChannelsItTouches() {
        assertEquals("3-9", runsOf(WifiChannels.touched(WifiBand.Ghz2, 2427, 2447)))
        assertEquals("3-13", runsOf(WifiChannels.touched(WifiBand.Ghz2, 2427, 2467)))
        assertEquals("36-48", runsOf(WifiChannels.touched(WifiBand.Ghz5, 5170, 5250)))
        assertEquals("64, 100", runsOf(listOf(channel(WifiBand.Ghz5, 64), channel(WifiBand.Ghz5, 100))))
    }

    @Test
    fun theNotesOfAChannel() {
        assertEquals(listOf(WifiNote.Apart), WifiChannels.notes(channel(WifiBand.Ghz2, 6)))
        assertEquals(listOf(WifiNote.Japan), WifiChannels.notes(channel(WifiBand.Ghz2, 14)))
        assertEquals(emptyList(), WifiChannels.notes(channel(WifiBand.Ghz5, 48)))
        assertEquals(listOf(WifiNote.Dfs), WifiChannels.notes(channel(WifiBand.Ghz5, 52)))
        assertEquals(listOf(WifiNote.Weather), WifiChannels.notes(channel(WifiBand.Ghz5, 124)))
        assertEquals(listOf(WifiNote.Preferred), WifiChannels.notes(channel(WifiBand.Ghz6, 37)))
        assertEquals(emptyList(), WifiChannels.notes(channel(WifiBand.Ghz6, 33)))
    }

    @Test
    fun theWidthsOfRouterOs() {
        fun shown(width: String?, extension: String? = null) = channelWidth(width, extension)?.let { it.mhz to it.control }
        assertEquals(40 to 0, shown("20/40mhz-Ce"))
        assertEquals(40 to 1, shown("20/40mhz-eC"))
        assertEquals(80 to 2, shown("20/40/80mhz-eeCe"))
        assertEquals(80 to null, shown("20/40/80mhz-XXXX"))
        assertEquals(160 to null, shown("20/40/80/160mhz"))
        assertEquals(20 to 0, shown("20mhz"))
        assertEquals(10 to 0, shown("10mhz"))
        assertEquals(80 to 1, shown("20", "eCee"))
        assertEquals(20 to 0, shown("20", "disabled"))
        assertEquals(null, shown(null))
        assertEquals(WifiBand.Ghz5, wifiBand("5ghz-a/n/ac"))
        assertEquals(null, wifiBand(null))
    }
}
