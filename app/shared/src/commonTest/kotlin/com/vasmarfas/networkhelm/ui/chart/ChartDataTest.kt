package com.vasmarfas.networkhelm.ui.chart

import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.packs.PackMonitor
import com.vasmarfas.networkhelm.packs.PackPath
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class ChartDataTest {

    @Test
    fun aValueOfTheRouterIsANumberInTheUnitItIsWrittenIn() {
        assertEquals(1500.0 to "", amount("1500"))
        assertEquals(12_500_000.0 to BITS, amount("12.5Mbps"))
        assertEquals(5_767_168.0 to BYTES, amount("5.5 MiB"))
        assertEquals(1.396 to MILLIS, amount("1ms396us"))
        assertEquals(12.0 to PERCENT, amount("12%"))
        assertEquals(-3.5 to "C", amount("-3.5C"))
        assertNull(amount("ether1"))
        assertNull(amount("100/200"))
    }

    @Test
    fun aNumberWithoutAUnitTakesItFromItsNameOrItsWindow() {
        assertEquals(BYTES, unitOf("tx-byte", "48201334118"))
        assertEquals(BYTES, unitOf("free-memory", "812941312"))
        assertEquals(BYTES, unitOf("free-hdd-space", "89849856"))
        assertEquals(PERCENT, unitOf("cpu-load", "4"))
        assertEquals(BITS, unitOf("tx-bits-per-second", "151880"))
        assertEquals(BITS, unitOf("rx-rate", "1000"))
        assertEquals(MILLIS, unitOf("uptime", "1d2h"))
        assertEquals("", unitOf("mtu", "1500"))
        assertNull(unitOf("name", "ether1"))
        assertEquals(KIBI, unitOf("total-memory", "262144", PackPath(kibi = listOf("total-memory"))))
        val queue = PackPath(bits = listOf("max-limit"), pairs = mapOf("max-limit" to listOf("upload-max-limit", "download-max-limit")))
        assertEquals(BITS, unitOf("download-max-limit", "10000000", queue))
    }

    @Test
    fun aReadingTakesItsHalfAndCountsKibInBytes() {
        val queue = Probe("queue/simple", "bytes", "Bytes", id = "*1", half = 1, unit = BYTES)
        assertEquals(250.0, queue.reading("100/250"))
        assertNull(queue.copy(half = 2).reading("100/250"))
        val memory = Probe("system/resource", "total-memory", "Total Memory", id = "", unit = KIBI)
        assertEquals(1_048_576.0, memory.reading("1024"))
        assertEquals(5_767_168.0, memory.reading("5.5 MiB"))
        assertNull(memory.reading("auto"))
        assertEquals(BYTES, memory.shownUnit)
    }

    @Test
    fun countersAreChartedAsTheirChangeASecond() {
        assertTrue(listOf("tx-byte", "rx-packet", "bytes", "tx-drop", "fp-rx-byte", "hits").all(::counter))
        assertFalse(listOf("cpu-load", "queued-bytes", "rx-packets-per-second", "tx-bits-per-second", "free-memory").any(::counter))
        assertEquals("B/s", rateUnit(BYTES, bits = false))
        assertEquals("B/s", rateUnit(KIBI, bits = false))
        assertEquals("/s", rateUnit("", bits = false))
        assertEquals(BITS, rateUnit(BYTES, bits = true))
    }

    @Test
    fun axesAndLegendsWriteNumbersAsTheWindowsDo() {
        assertEquals("", shown(Double.NaN, BYTES))
        assertEquals("1.2 kbps", shown(1234.0, BITS))
        assertEquals("1.5 KiB", shown(1536.0, BYTES))
        assertEquals("1.5 KiB/s", shown(1536.0, "B/s"))
        assertEquals("2.5/s", shown(2.5, "/s"))
        assertEquals("42 %", shown(42.0, PERCENT))
        assertEquals("12.3k", shown(12_345.0, ""))
        assertEquals(listOf("0", "-0.5", "9999", "2.5M", "1000T"), listOf(0.0, -0.5, 9999.0, 2_500_000.0, 1e15).map(::brief))
        assertEquals(listOf("0", "1.5", "2", "123456789012"), listOf(-0.0001 to 3, 1.5 to 3, 2.0 to 3, 123_456_789_012.0 to 0).map { (value, places) -> decimal(value, places) })
    }

    @Test
    fun anAxisEndsAtARoundNumber() {
        assertEquals(1.0, niceTop(0.0, ""))
        assertEquals(100.0, niceTop(73.0, ""))
        assertEquals(50.0, niceTop(42.0, PERCENT))
        assertEquals(2.0, niceTop(1.2, ""))
        assertEquals(0.5, niceTop(0.3, ""), 1e-12)
        assertEquals(5120.0, niceTop(3000.0, BYTES))
        assertEquals(1000.0, niceTop(700.0, BYTES))
        assertEquals(2_147_483_648.0, niceTop(1.5e9, "B/s"))
    }

    @Test
    fun aCounterGivesItsChangeASecondByTheTimesTheRouterAnsweredAt() {
        val samples = Samples(counter = true)
        samples.add(0, 100.0, 1_000)
        samples.add(1_000, 300.0, 2_000)
        samples.add(2_000, 250.0, 3_000)
        samples.add(3_000, 450.0, 3_500)
        samples.add(4_000, 450.0, 3_500)
        val rates = samples.data.rates.take(samples.data.size)
        assertEquals(5, rates.size)
        assertTrue(rates[0].isNaN() && rates[2].isNaN() && rates[4].isNaN())
        assertEquals(listOf(200.0, 400.0), listOf(rates[1], rates[3]))
        val bits = Samples(counter = true, rateScale = 8.0)
        bits.add(0, 100.0, 1_000)
        bits.add(1_000, 300.0, 2_000)
        assertEquals(1_600.0, bits.data.rates[1])
        val gauge = Samples(counter = false)
        gauge.add(0, 10.0, 1_000)
        gauge.add(1_000, 4.0, 2_000)
        assertEquals(-6.0, gauge.data.rates[1])
    }

    @Test
    fun aFullLineDropsItsOlderHalf() {
        val samples = Samples(counter = false, limit = 8)
        for (second in 0L until 10L) samples.add(second * 1_000, second.toDouble(), second * 1_000 + 500)
        val data = samples.data
        assertEquals(listOf(4_000L, 5_000L, 6_000L, 7_000L, 8_000L, 9_000L), data.times.take(data.size))
        assertEquals(listOf(4.0, 5.0, 6.0, 7.0, 8.0, 9.0), data.values.take(data.size))
        assertEquals(1.0, data.rates[0])
        assertEquals(listOf(0, 2, 6), listOf(4_000L, 5_500L, 20_000L).map { data.from(it) })
    }

    @Test
    fun anExportHasARowForEveryTimeOfALineOrAMark() {
        val start = Instant.parse("2026-12-08T10:00:00Z").toEpochMilliseconds()
        val columns = listOf(
            Column("ether1 Tx Byte (B/s)", longArrayOf(start, start + 1_000), doubleArrayOf(Double.NaN, 1_500.0), 2),
            Column("ether1 Tx Byte (B/s)", longArrayOf(start + 1_000, start + 2_000), doubleArrayOf(2.5, 0.12345), 2),
        )
        val marks = listOf(Mark(start + 2_000, "reboot, \"planned\""))
        assertEquals(
            listOf(
                "time,ether1 Tx Byte (B/s),ether1 Tx Byte (B/s) (2),mark",
                "2026-12-08 10:00:00,,,",
                "2026-12-08 10:00:01,1500,2.5,",
                "2026-12-08 10:00:02,,0.123,\"reboot, \"\"planned\"\"\"",
            ).joinToString("\n", postfix = "\n"),
            csv(columns, marks, TimeZone.UTC),
        )
        assertEquals(
            """{"columns":["time","ether1 Tx Byte (B/s)","ether1 Tx Byte (B/s) (2)"],"rows":[["2026-12-08 10:00:00",null,null],["2026-12-08 10:00:01",1500,2.5],["2026-12-08 10:00:02",null,0.123]],"marks":[{"time":"2026-12-08 10:00:02","text":"reboot, \"planned\""}]}""",
            json(columns, marks, TimeZone.UTC),
        )
    }

    @Test
    fun aTemplateFindsARowByItsNameOnAnyRouter() {
        val tx = Probe("interface", "tx-byte", "Tx Byte", id = "*2", key = "name", name = "ether1", unit = BYTES)
        val kept = tx.portable()
        assertTrue(kept.unresolved)
        val rows = listOf(Item("*1", mapOf("name" to "bridge")), Item("*7", mapOf("name" to "ether1")))
        assertEquals(tx.copy(id = "*7"), kept.on(rows))
        assertNull(kept.on(rows.take(1)))
        val load = Probe("system/resource", "cpu-load", "CPU Load", id = "", unit = PERCENT)
        assertEquals(load, load.portable())
        assertEquals(load, load.on(emptyList()))
        val traffic = Probe("interface", "rx-bits-per-second", "Rx", name = "ether1", monitor = "interface/monitor-traffic", argument = "interface", unit = BITS)
        assertEquals(traffic, traffic.portable())
        assertFalse(traffic.unresolved)
        assertEquals("ether1", traffic.row)
        assertEquals(listOf("ether1 Tx Byte", "CPU Load", "ether1 Rx"), listOf(tx, load, traffic).map { it.label })
    }

    @Test
    fun aFieldOfAFormIsChartedByItsRowOrByTheMonitorOfTheWindow() {
        assertEquals(
            Probe("interface", "tx-byte", "Tx Byte", id = "*1", key = "name", name = "ether1", unit = BYTES),
            formProbe("interface", "tx-byte", "Tx Byte", "48201334118", "*1", "ether1", null),
        )
        assertNull(formProbe("interface", "name", "Name", "ether1", "*1", "ether1", null))
        assertNull(formProbe("interface", "tx-byte", "Tx Byte", "5", null, null, null))
        assertEquals(
            Probe("queue/simple", "bytes", "Download", id = "*3", key = "name", name = "office", half = 1, unit = BYTES),
            formProbe("queue/simple", "bytes", "Download", "1024/2048", "*3", "office", null, half = 1),
        )
        val traffic = PackMonitor("interface/monitor-traffic", "interface")
        assertEquals(
            Probe("interface", "rx-bits-per-second", "Rx", name = "ether1", monitor = "interface/monitor-traffic", argument = "interface", unit = BITS),
            formProbe("interface", "rx-bits-per-second", "Rx", "1.2Mbps", "*1", "ether1", null, traffic),
        )
        assertNull(formProbe("interface", "rx-bits-per-second", "Rx", "1.2Mbps", null, null, null, traffic))
        assertEquals(
            Probe("interface/ethernet", "rate", "Rate", monitor = "interface/ethernet/monitor", unit = BITS),
            formProbe("interface/ethernet", "rate", "Rate", "1Gbps", "*1", null, null, PackMonitor("interface/ethernet/monitor")),
        )
    }

    @Test
    fun aColumnOfATableIsChartedForEveryChosenRow() {
        val queues = PackPath(pairs = mapOf("bytes" to listOf("upload-bytes", "download-bytes")))
        val queue = Item("*1", mapOf("name" to "office", "bytes" to "100/200"))
        assertEquals(
            listOf(Probe("queue/simple", "bytes", "Download Bytes", id = "*1", key = "name", name = "office", half = 1, unit = BYTES)),
            tableProbes(MenuPath.parse("queue/simple"), queues, listOf(Item("*1", queue.values + ("download-bytes" to "200"))), "download-bytes", "Download Bytes", listOf(queue), emptyMap(), emptyMap()),
        )
        val interfaces = PackPath(monitor = PackMonitor("interface/monitor-traffic", "interface"))
        val ports = listOf(Item("*1", mapOf("name" to "ether1", "rx-bits-per-second" to "1.5Mbps")), Item("*2", mapOf("name" to "ether2", "rx-bits-per-second" to "0bps")))
        assertEquals(
            listOf(
                Probe("interface", "rx-bits-per-second", "Rx", name = "ether1", monitor = "interface/monitor-traffic", argument = "interface", unit = BITS),
                Probe("interface", "rx-bits-per-second", "Rx", id = "*2", key = "name", name = "ether2", unit = BITS),
            ),
            tableProbes(MenuPath.parse("interface"), interfaces, ports, "rx-bits-per-second", "Rx", ports, emptyMap(), mapOf("ether1" to mapOf("rx-bits-per-second" to "1500000"))),
        )
        val ethernet = PackPath(join = "interface")
        val port = Item("*5", mapOf("name" to "ether2", "speed" to "1G-baseT-full"))
        assertEquals(
            listOf(Probe("interface", "tx-byte", "Tx Byte", key = "name", name = "ether2", unit = BYTES)),
            tableProbes(MenuPath.parse("interface/ethernet"), ethernet, listOf(Item("*5", port.values + ("tx-byte" to "4118900"))), "tx-byte", "Tx Byte", listOf(port), emptyMap(), emptyMap()),
        )
        assertEquals(emptyList<Probe>(), tableProbes(MenuPath.parse("interface/ethernet"), ethernet, listOf(port), "speed", "Speed", listOf(port), emptyMap(), emptyMap()))
    }
}
