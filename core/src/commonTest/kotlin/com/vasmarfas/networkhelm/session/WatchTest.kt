package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.transport.RequestOutcomeUnknownException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds

class WatchTest {

    private fun item(id: String, comment: String = "") = Item(id, mapOf("comment" to comment))

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aLostHttpReadRetriesTwiceAndTheNextSnapshotResetsTheDelay() = runTest {
        val attempts = mutableListOf<Long>()
        val list = flow<ListEvent> {
            attempts += currentTime
            if (attempts.size == 3) emit(ListEvent.Snapshot(listOf(item("up"))))
            throw DeviceException(ErrorCategory.ConnectionLost, "lost")
        }.retryHttpReads()
        val seen = mutableListOf<ListEvent>()
        assertFailsWith<DeviceException> { list.toList(seen) }
        assertEquals(listOf(0L, 1000L, 3000L, 4000L, 6000L), attempts)
        assertEquals(listOf<ListEvent>(ListEvent.Snapshot(listOf(item("up")))), seen)
    }

    @Test
    fun anHttpListDoesNotRetryAnUnknownOutcomeOrAnErrorOfTheDevice() = runTest {
        for (error in listOf(
            RequestOutcomeUnknownException(),
            DeviceException(ErrorCategory.ConnectionLost, LINK_LOST),
            DeviceException(ErrorCategory.PermissionDenied, "denied"),
            DeviceException(ErrorCategory.Api, "invalid response"),
        )) {
            var attempts = 0
            val list = flow<ListEvent> {
                attempts++
                throw error
            }.retryHttpReads()
            assertEquals(error.message, assertFailsWith<DeviceException> { list.toList() }.message)
            assertEquals(1, attempts)
        }
    }

    @Test
    fun eventsKeepTheRouterOrder() = runTest {
        val rows = flowOf(
            ListEvent.Snapshot(listOf(item("*1"), item("*2"), item("*3"))),
            ListEvent.Upsert(item("*3"), next = "*1"),
            ListEvent.Upsert(item("*1", "changed")),
            ListEvent.Upsert(item("*4"), next = ""),
            ListEvent.Removed("*2"),
        ).rows().last()
        assertEquals(listOf(item("*3"), item("*1", "changed"), item("*4")), rows)
    }

    @Test
    fun theProgressOfABigTableIsNotARowsList() = runTest {
        val rows = flowOf(ListEvent.Progress(2_000, 5_000), ListEvent.Progress(4_000, 5_000, listOf(item("*9"))), ListEvent.Snapshot(listOf(item("*1")))).rows().toList()
        assertEquals(listOf(emptyList(), listOf(item("*1"))), rows)
    }

    @Test
    fun theRowsOfABigTableShowAsTheyComeAndTheWholeTableTakesTheirPlace() = runTest {
        val rows = flowOf(
            ListEvent.Progress(0, 4),
            ListEvent.Progress(2, 4, listOf(item("*1"), item("*2"))),
            ListEvent.Progress(3, 4, listOf(item("*2", "again"), item("*3"))),
            ListEvent.Snapshot(listOf(item("*1"), item("*3"), item("*4"))),
            ListEvent.Removed("*3"),
        ).rowsSoFar().toList()
        assertEquals(
            listOf(
                emptyList(),
                listOf(item("*1"), item("*2")),
                listOf(item("*1"), item("*2", "again"), item("*3")),
                listOf(item("*1"), item("*3"), item("*4")),
                listOf(item("*1"), item("*4")),
            ),
            rows,
        )
    }

    @Test
    fun progressKeepsTheOrderOfIdsWithoutReusingItForTheSnapshot() = runTest {
        val seen = flowOf(
            ListEvent.Progress(2, 0, listOf(item("*2"), item("*1"))),
            ListEvent.Progress(4, 0, listOf(item("*2", "edit"), item("*3"))),
            ListEvent.Snapshot(listOf(item("*1"), item("*1"))),
        ).tableRows(0.milliseconds).toList()
        assertEquals(listOf("*2", "*1"), seen.first().ids)
        assertEquals(listOf("*2", "*1", "*3"), seen[1].ids)
        assertEquals(item("*2", "edit"), seen[1].items?.first())
        assertEquals(null, seen.last().ids)
        assertEquals(2, seen.last().items?.size)
    }

    @Test
    fun aFinalPageExtendsTheIdsOnlyWhileTheirOrderAndUniquenessHold() = runTest {
        val start = listOf(item("*2"), item("*1"))
        suspend fun read(rows: List<Item>) = flowOf(
            ListEvent.Progress(2, 0, start),
            ListEvent.Snapshot(rows),
        ).tableRows(0.milliseconds).toList()
        val changed = listOf(item("*2", "latest"), item("*1"), item("*3"))
        val seen = read(changed)
        assertEquals(listOf("*2", "*1"), seen.first().ids)
        assertEquals(listOf("*2", "*1", "*3"), seen.last().ids)
        assertEquals(changed, seen.last().items)
        assertEquals(listOf("*2", "*1"), read(start).last().ids)
        for (different in listOf(start.reversed(), start.take(1), changed + item("*2"), changed + item("*3"))) {
            val last = read(different).last()
            assertEquals(null, last.ids)
            assertEquals(different, last.items)
        }
    }

    @Test
    fun progressWithoutRowsKeepsTheLastPageUntilRestart() = runTest {
        val seen = flowOf(
            ListEvent.Progress(1, 3, listOf(item("*2"))),
            ListEvent.Progress(2, 3),
            ListEvent.Progress(0, 3),
            ListEvent.Upsert(item("*3")),
        ).tableRows(0.milliseconds).toList()
        assertEquals(listOf(item("*2")), seen[1].items)
        assertEquals(listOf("*2"), seen[1].ids)
        assertEquals(null, seen[2].items)
        assertEquals(listOf(item("*3")), seen[3].items)
    }

    @Test
    fun aReadAfterReconnectStartsWithItsOwnRows() = runTest {
        val rows = flowOf(
            ListEvent.Snapshot(listOf(item("*1"))),
            ListEvent.Progress(1, 3, listOf(item("*2"))),
            ListEvent.Progress(0, 3),
            ListEvent.Progress(1, 3, listOf(item("*3"))),
        ).rowsSoFar().toList()
        assertEquals(listOf(emptyList(), listOf(item("*1")), listOf(item("*2")), listOf(item("*3"))), rows)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theLastPageDoesNotHoldTheSnapshotForAnotherPeriod() = runTest {
        val seen = mutableListOf<TableRows>()
        val sent = flow {
            emit(ListEvent.Progress(1, 0, listOf(item("*1"))))
            delay(20)
            emit(ListEvent.Progress(2, 0, listOf(item("*2"))))
            delay(20)
            emit(ListEvent.Snapshot(listOf(item("*2"), item("*3"))))
        }
        val start = testTimeSource.markNow()
        sent.tableRows(150.milliseconds, testTimeSource).collect {
            seen += it
            assertEquals(if (it.progress == null) 40.milliseconds else 0.milliseconds, start.elapsedNow())
        }
        assertEquals(listOf(1, null), seen.map { it.progress?.read })
        assertEquals(listOf(item("*2"), item("*3")), seen.last().items)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun smallIncrementsOfALongTableArePublishedTogether() = runTest {
        val rows = List(3_000) { item("*$it") }
        val sent = flow {
            emit(ListEvent.Progress(2_000, 0, rows.take(2_000)))
            repeat(6) { index ->
                delay(150)
                val start = 2_000 + index * 10
                emit(ListEvent.Progress(start + 10, 0, rows.subList(start, start + 10)))
            }
            delay(150)
            emit(ListEvent.Progress(2_500, 0, rows.subList(2_060, 2_500)))
            delay(10)
            emit(ListEvent.Snapshot(rows))
        }
        val shown = sent.tableRows(150.milliseconds, testTimeSource).toList()
        assertEquals(listOf(2_000, 2_060, 2_500, null), shown.map { it.progress?.read })
        assertEquals(rows.take(2_500), shown[2].items)
        assertEquals(rows, shown.last().items)
        assertEquals(rows.map { it.id }, shown.last().ids)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aThrottledTableIncludesThePagesBetweenUpdates() = runTest {
        val sent = flow {
            emit(ListEvent.Progress(1, 5, listOf(item("*1"))))
            delay(10)
            emit(ListEvent.Progress(2, 5, listOf(item("*2"))))
            delay(150)
            emit(ListEvent.Progress(3, 5, listOf(item("*3"))))
            delay(10)
            emit(ListEvent.Progress(0, 1))
            delay(10)
            emit(ListEvent.Progress(1, 1, listOf(item("*9"))))
        }
        val shown = sent.tableRows(150.milliseconds, testTimeSource).toList()
        assertEquals(listOf(1, 3, 0, 1), shown.map { it.progress?.read })
        assertEquals(listOf(item("*1"), item("*2"), item("*3")), shown[1].items)
        assertEquals(listOf(item("*9")), shown.last().items)
    }

    @Test
    fun aPolledListSendsASnapshotForEachReadingThatDiffers() = runTest {
        val readings = ArrayDeque(
            listOf(
                listOf(item("*1"), item("*2")),
                listOf(item("*1", "1 KiB"), item("*2", "2 KiB")),
                listOf(item("*1", "1 KiB"), item("*2", "2 KiB")),
                listOf(item("*2", "3 KiB")),
            ),
        )
        val events = polled(1.milliseconds) { readings.removeFirst() }.take(3).toList()
        assertEquals(
            listOf(
                ListEvent.Snapshot(listOf(item("*1"), item("*2"))),
                ListEvent.Snapshot(listOf(item("*1", "1 KiB"), item("*2", "2 KiB"))),
                ListEvent.Snapshot(listOf(item("*2", "3 KiB"))),
            ),
            events,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun valuesComeAtTheTurnOfASecond() = runTest {
        val turns = flow {
            while (true) {
                delay(1000 - currentTime % 1000)
                emit(Unit)
            }
        }.shareIn(backgroundScope, SharingStarted.Eagerly)
        val sent = flow {
            emit(1)
            delay(300)
            emit(2)
            delay(100)
            emit(3)
            delay(1700)
            emit(4)
        }
        val seen = mutableListOf<Pair<Int, Long>>()
        sent.onTheSecond(turns).collect { seen += it to currentTime }
        assertEquals(listOf(1 to 0L, 3 to 1000L, 4 to 3000L), seen)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aBurstGoesOutAsItsFirstAndLastValues() = runTest {
        val sent = flow {
            for (value in 1..10) {
                emit(value)
                delay(10)
            }
            delay(500)
            emit(11)
        }
        val seen = mutableListOf<Pair<Int, Long>>()
        sent.atMostEvery(150.milliseconds).collect { seen += it to currentTime }
        assertEquals(listOf(1, 10, 11), seen.map { it.first })
        assertEquals(listOf(0L, 150L, 600L), seen.map { it.second }, "the last of the burst waits out the period")
    }

    @Test
    fun roundsGoOutWholeByTheirSection() = runTest {
        fun row(section: String?, name: String, rate: String) =
            Item("", listOfNotNull(section?.let { ".section" to it }, "name" to name, "rx-bits-per-second" to rate).toMap())
        val sections = flowOf(row("0", "ether1", "1"), row("0", "ether2", "2"), row("1", "ether1", "3"), row("1", "ether2", "4"))
            .rounds { it["name"] }.toList()
        assertEquals(listOf(mapOf("ether1" to "1", "ether2" to "2"), mapOf("ether1" to "3", "ether2" to "4")), sections.map { round -> round.mapValues { it.value.getValue("rx-bits-per-second") } })
        assertEquals(setOf("name", "rx-bits-per-second"), sections.first().getValue("ether1").keys, ".section stays out")

        val plain = flowOf(row(null, "ether1", "5"), row(null, "ether1", "6")).rounds { it["name"] }.toList()
        assertEquals(listOf("5", "6"), plain.map { it.getValue("ether1").getValue("rx-bits-per-second") })
    }
}
