package com.vasmarfas.networkhelm.routeros.api

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.session.QUERY_END
import com.vasmarfas.networkhelm.session.QUERY_PASS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoundsTest {
    private val asked = mutableListOf<List<String>>()

    private fun drive(vararg words: String, answer: (Int) -> List<Map<String, String>>): Flow<ApiReply>? =
        rounds(words.asList()) { sent ->
            asked += sent
            answer(asked.size - 1)
        }

    @Test
    fun rootPingStopsAfterCancellationAndKeepsTheStatisticsOfSuccessfulPackets() = runTest {
        val replies = checkNotNull(drive("/ping", "=address=127.0.0.1") {
            listOf(when (it) {
                0 -> mapOf("status" to "timeout")
                1 -> mapOf("time" to "0ms")
                else -> mapOf("time" to "2ms")
            })
        }).take(3).toList().map { it.attributes }
        assertEquals(List(3) { listOf("/ping", "=address=127.0.0.1", "=count=1") }, asked)
        assertNull(replies.first()["avg-rtt"])
        assertEquals("0us", replies.last()["min-rtt"])
        assertEquals("1ms", replies.last()["avg-rtt"])
        assertEquals("2ms", replies.last()["max-rtt"])
        assertEquals("33", replies.last()["packet-loss"])
        assertNull(drive("/tool/romon/ping") { emptyList() })
    }

    @Test
    fun aMonitorIsAskedForOneSnapshotARoundAndOnceGivenLeavesItAlone() = runTest {
        val replies = checkNotNull(drive("/interface/monitor-traffic", "=interface=ether1") { listOf(mapOf("name" to "ether1")) }).take(3).toList()
        assertEquals(List(3) { listOf("/interface/monitor-traffic", "=interface=ether1", "=once=") }, asked)
        assertEquals(listOf("0", "1", "2"), replies.map { it.attributes[".section"] })
        assertNull(drive("/interface/monitor-traffic", "=interface=ether1", "=once=") { emptyList() })
    }

    @Test
    fun aProfileIsAskedThreeSecondsAtATimeAndEveryRoundIsASection() = runTest {
        val table = listOf(mapOf("name" to "total", "usage" to "0"), mapOf("name" to "ipc", "usage" to "1"))
        val replies = checkNotNull(drive("/tool/profile") { table }).take(5).toList()
        assertEquals(List(3) { listOf("/tool/profile", "=duration=3") }, asked)
        assertEquals(listOf("0", "0", "1", "1", "2"), replies.map { it.attributes[".section"] })
        assertEquals(listOf("total", "ipc", "total", "ipc", "total"), replies.map { it.attributes["name"] })
    }

    @Test
    fun ofTheSecondsOfARunTheLastIsTheTableOfTheRound() = runTest {
        val run = listOf(
            mapOf(".section" to "0", "name" to "total", "usage" to "0"),
            mapOf(".section" to "1", "name" to "total", "usage" to "0"),
            mapOf(".section" to "2", "name" to "total", "usage" to "2"),
            mapOf(".section" to "2", "name" to "ipc", "usage" to "1"),
        )
        val replies = checkNotNull(drive("/tool/profile") { run }).take(4).toList()
        assertEquals(listOf("total", "ipc", "total", "ipc"), replies.map { it.attributes["name"] })
        assertEquals(listOf("0", "0", "1", "1"), replies.map { it.attributes[".section"] })
    }

    @Test
    fun aTraceSendsAProbeARoundAndCountsTheHopsHere() = runTest {
        fun hop(address: String, last: String) = mapOf("address" to address, "loss" to if (last == "timeout") "100" else "0", "sent" to "1", "last" to last, "status" to "")
        val tables = listOf(
            listOf(hop("192.0.2.1", "2.6"), hop("", "timeout"), mapOf("address" to "", "loss" to "0", "sent" to "0", "last" to "0", "status" to "")),
            listOf(hop("192.0.2.1", "17.9"), hop("198.51.100.1", "20")),
            listOf(hop("192.0.2.1", "6.4"), hop("198.51.100.2", "timeout")),
        )
        val replies = checkNotNull(drive("/tool/traceroute", "=address=198.51.100.1", "=count=3") { tables[it] }).toList().map { it.attributes }
        assertEquals(List(3) { listOf("/tool/traceroute", "=address=198.51.100.1", "=count=1") }, asked)
        assertEquals(listOf("0", "0", "1", "1", "2", "2"), replies.map { it[".section"] })
        assertEquals(mapOf("address" to "", "loss" to "100", "sent" to "1", "last" to "timeout", "status" to "", ".section" to "0"), replies[1])
        assertEquals(
            mapOf("address" to "192.0.2.1", "loss" to "0", "sent" to "3", "last" to "6.4", "status" to "", ".section" to "2", "avg" to "9", "best" to "2.6", "worst" to "17.9", "std-dev" to "6.5"),
            replies[4],
        )
        assertEquals(listOf("198.51.100.1,198.51.100.2", "66.7", "20", "timeout"), listOf("address", "loss", "avg", "last").map { replies[5][it] })
    }

    @Test
    fun aScanWithoutADurationLooksTwiceAsLongWithEachRound() = runTest {
        val replies = checkNotNull(drive("/tool/ip-scan", "=address-range=192.0.2.0/24") { listOf(mapOf("address" to "192.0.2.$it")) }).take(7).toList()
        assertEquals(listOf("3", "6", "12", "24", "48", "48", "48").map { listOf("/tool/ip-scan", "=address-range=192.0.2.0/24", "=duration=$it") }, asked)
        assertEquals(List(7) { "$it" }, replies.map { it.attributes[".section"] })
        assertNull(drive("/tool/ip-scan", "=duration=30s") { emptyList() })
    }

    @Test
    fun anEmptyScanClearsThePreviousPassOnceAndKeepsScanning() = runTest {
        val replies = checkNotNull(drive("/tool/ip-scan") {
            if (it in 1..2) emptyList() else listOf(mapOf("address" to "192.0.2.${it + 1}"))
        }).take(3).toList().map { it.attributes }
        assertEquals(mapOf("address" to "192.0.2.1", ".section" to "0"), replies.first())
        assertEquals(mapOf(".id" to QUERY_END, QUERY_PASS to "1"), replies[1])
        assertEquals(mapOf("address" to "192.0.2.4", ".section" to "3"), replies.last())
    }

    @Test
    fun aDurationGivenBoundsTheRoundsAndOneThatIsNoTimeIsLeftToTheRouter() = runTest {
        val replies = checkNotNull(drive("/tool/torch", "=interface=ether1", "=duration=3s") { listOf(mapOf("tx" to "1")) }).toList()
        assertEquals(2, replies.size)
        assertEquals(listOf(2, 1).map { listOf("/tool/torch", "=interface=ether1", "=duration=$it") }, asked)
        assertNull(drive("/tool/torch", "=duration=soon") { emptyList() })
    }

    @Test
    fun aShortDurationEndsAfterOneRound() = runTest {
        val replies = checkNotNull(drive("/tool/sniffer/quick", "=duration=500ms") { listOf(mapOf("size" to "54")) }).take(2).toList()
        assertEquals(1, replies.size)
        assertEquals(listOf(listOf("/tool/sniffer/quick", "=duration=500ms")), asked)
    }

    @Test
    fun aLastRoundTakesOnlyTheTimeLeft() = runTest {
        for ((tool, seconds) in listOf("profile" to 3, "torch" to 2, "sniffer/quick" to 3, "ping-speed" to 3, "bandwidth-test" to 5)) {
            val path = "/tool/$tool"
            val replies = checkNotNull(drive(path, "=duration=$seconds.500001s") { listOf(emptyMap()) }).take(3).toList()
            assertEquals(listOf("0", "1"), replies.map { it.attributes[".section"] })
            assertEquals(listOf(listOf(path, "=duration=$seconds"), listOf(path, "=duration=500ms1us")), asked)
            asked.clear()
        }
    }

    @Test
    fun aWholeNumberOfRoundsNeedsNoExtraCallAndZeroRemainsContinuous() = runTest {
        val path = "/tool/profile"
        val replies = checkNotNull(drive(path, "=duration=00:00:06") { listOf(emptyMap()) }).take(3).toList()
        assertEquals(2, replies.size)
        assertEquals(List(2) { listOf(path, "=duration=3") }, asked)
        val continuous = checkNotNull(drive(path, "=duration=0s") { listOf(emptyMap()) }).take(3).toList()
        assertEquals(3, continuous.size)
    }

    @Test
    fun aProfileThatTheLastWindowLeftRunningIsWaitedFor() = runTest {
        val replies = checkNotNull(
            drive("/tool/profile") { sent ->
                if (sent < 2) throw ApiTrapException(4, "failure: profile already running")
                listOf(mapOf("name" to "total"))
            },
        ).take(1).toList()
        assertEquals(1, replies.size)
        assertEquals(3, asked.size)
        assertFailsWith<ApiTrapException> { checkNotNull(drive("/tool/profile") { throw ApiTrapException(0, "no such command") }).take(1).toList() }
    }

    @Test
    fun aPingIsCountedHereRoundByRound() = runTest {
        val answers = listOf(
            mapOf(".id" to "*0", "host" to "10.0.0.1", "seq" to "0", "size" to "56", "ttl" to "64", "time" to "00:00:00.000061"),
            mapOf(".id" to "*0", "host" to "10.0.0.1", "seq" to "0", "status" to "timeout"),
            mapOf("host" to "10.0.0.1", "seq" to "0", "size" to "56", "ttl" to "64", "time" to "1ms234us", "sent" to "1"),
        )
        val replies = checkNotNull(drive("/tool/ping", "=address=10.0.0.1", "=count=3", "=interval=2s") { listOf(answers[it]) }).toList().map { it.attributes }
        assertEquals(List(3) { listOf("/tool/ping", "=address=10.0.0.1", "=interval=2s", "=count=1") }, asked)
        assertEquals(
            mapOf(
                "host" to "10.0.0.1", "seq" to "0", "size" to "56", "ttl" to "64", "time" to "61us", "sent" to "1", "received" to "1", "packet-loss" to "0",
                "min-rtt" to "61us", "avg-rtt" to "61us", "max-rtt" to "61us",
            ),
            replies[0],
        )
        assertEquals(
            mapOf(
                "host" to "10.0.0.1", "seq" to "1", "status" to "timeout", "sent" to "2", "received" to "1", "packet-loss" to "50",
                "min-rtt" to "61us", "avg-rtt" to "61us", "max-rtt" to "61us",
            ),
            replies[1],
        )
        assertEquals(
            mapOf(
                "host" to "10.0.0.1", "seq" to "2", "size" to "56", "ttl" to "64", "time" to "1ms234us", "sent" to "3", "received" to "2", "packet-loss" to "33",
                "min-rtt" to "61us", "avg-rtt" to "647us", "max-rtt" to "1ms234us",
            ),
            replies[2],
        )
    }

    @Test
    fun aBadCountOrIntervalStopsPingBeforeSending() = runTest {
        for (word in listOf("=count=0", "=count=-1", "=count=many", "=interval=0ms", "=interval=99999999999999999999ms")) {
            val error = assertFailsWith<DeviceException> {
                checkNotNull(drive("/ping", "=address=127.0.0.1", word) { emptyList() }).take(1).toList()
            }
            assertEquals(ErrorCategory.ArgumentValue, error.category)
        }
        assertTrue(asked.isEmpty())
        val stream = checkNotNull(drive("/tool/ping", "=count=1k") { emptyList() })
        assertEquals(2, stream.take(2).toList().size)
        assertEquals(List(2) { listOf("/tool/ping", "=count=1") }, asked)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aPingWithoutACountGoesOnAtItsInterval() = runTest {
        val replies = checkNotNull(drive("/tool/ping", "=address=10.0.0.1", "=interval=500ms") { listOf(mapOf("time" to "50us")) }).take(3).toList()
        assertEquals(listOf("0", "1", "2"), replies.map { it.attributes["seq"] })
        assertEquals(List(3) { listOf("/tool/ping", "=address=10.0.0.1", "=interval=500ms", "=count=1") }, asked)
        assertTrue(currentTime in 900L..1_000L, "$currentTime")
    }

    @Test
    fun aTimeIsReadAsTheApiAndTheConsoleWriteIt() {
        assertEquals(61L, micros("61us"))
        assertEquals(1_234L, micros("1ms234us"))
        assertEquals(500_000L, micros("500ms"))
        assertEquals(2_000_000L, micros("2s"))
        assertEquals(61L, micros("00:00:00.000061"))
        assertEquals(1_500_000L, micros("00:00:01.5"))
        assertEquals(500_000L, micros("0.5s"))
        assertEquals(Long.MAX_VALUE, micros("9223372036854s775807us"))
        assertNull(micros("9223372036854s775808us"))
        assertNull(micros("99999999999999999999:00:00"))
        assertNull(micros("9223372036854775807d"))
        assertNull(micros("soon"))
        assertEquals("61us", routerTime(61))
        assertEquals("1ms234us", routerTime(1_234))
        assertEquals("1s500ms", routerTime(1_500_000))
        assertEquals("0us", routerTime(0))
    }
}
