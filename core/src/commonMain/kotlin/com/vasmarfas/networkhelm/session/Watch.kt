package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.transport.RequestOutcomeUnknownException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

fun Flow<ListEvent>.rows(): Flow<List<Item>> = filterNot { it is ListEvent.Progress }.runningFold(emptyList(), ::folded)

// the rows of a table as they come: those a long read has given so far, then the whole table
fun Flow<ListEvent>.rowsSoFar(): Flow<List<Item>> = tableRows(Duration.ZERO).mapNotNull { it.items }.onStart { emit(emptyList()) }

class TableRows(val items: List<Item>?, val progress: ListEvent.Progress?, val ids: List<String>? = null, val total: Int? = null)

private class PartialTable {
    val rows = ArrayList<Item>()
    val ids = ArrayList<String>()
    private val positions = HashMap<String, Int>()

    fun add(items: List<Item>) {
        for (item in items) {
            val at = positions[item.id]
            if (at == null) {
                positions[item.id] = rows.size
                rows += item
                ids += item.id
            } else rows[at] = item
        }
    }

    // a final page can change the order or repeat an id, in which case the table builds its own keys
    fun finish(items: List<Item>): List<String>? {
        if (items.size < ids.size) return null
        for ((index, item) in items.withIndex()) {
            if (index < ids.size) {
                if (ids[index] != item.id) return null
            } else {
                if (positions.put(item.id, index) != null) return null
                ids += item.id
            }
        }
        return ids
    }
}

fun Flow<ListEvent>.tableRows(period: Duration, time: TimeSource = TimeSource.Monotonic): Flow<TableRows> {
    val updates = flow {
        var rows = emptyList<Item>()
        var partial: PartialTable? = null
        var published: TimeMark? = null
        collect { event ->
            if (event is ListEvent.Progress) {
                if (event.read == 0) {
                    rows = emptyList()
                    partial = null
                    published = null
                }
                if (event.added.isEmpty()) {
                    val page = partial
                    if (page != null) rows = page.rows.toList()
                    emit(TableRows(rows.takeIf { page != null }, event, page?.ids?.toList()))
                    return@collect
                }
                val page = partial ?: PartialTable().also { partial = it }
                page.add(event.added)
                val elapsed = published?.elapsedNow()
                if (period > Duration.ZERO && elapsed != null) {
                    if (elapsed < period) return@collect
                    if (page.rows.size - rows.size in 1 until rows.size / 8 && elapsed < period * 6) return@collect
                }
                published = time.markNow()
                rows = page.rows.toList()
                emit(TableRows(rows, event, page.ids.toList()))
            } else {
                val ids = if (event is ListEvent.Snapshot) partial?.finish(event.items) else null
                partial = null
                published = null
                rows = folded(rows, event)
                emit(TableRows(rows, null, ids, (event as? ListEvent.Snapshot)?.total))
            }
        }
    }
    if (period == Duration.ZERO) return updates
    return updates.conflate().transform {
        emit(it)
        if (it.progress == null) delay(period)
    }
}

private fun folded(rows: List<Item>, event: ListEvent): List<Item> =
    when (event) {
        is ListEvent.Progress -> rows
        is ListEvent.Snapshot -> event.items
        is ListEvent.Removed -> rows.filterNot { it.id == event.id }
        is ListEvent.Upsert -> {
            val at = rows.indexOfFirst { it.id == event.item.id }
            val next = event.next
            when {
                next == null && at >= 0 -> rows.toMutableList().also { it[at] = event.item }
                next == null || next.isEmpty() -> rows.filterNot { it.id == event.item.id } + event.item
                else -> {
                    val others = rows.filterNot { it.id == event.item.id }
                    val before = others.indexOfFirst { it.id == next }
                    if (before < 0) others + event.item else others.toMutableList().also { it.add(before, event.item) }
                }
            }
        }
    }

fun <T> Flow<T>.atMostEvery(period: Duration): Flow<T> = conflate().transform {
    emit(it)
    delay(period)
}

private val turnsOfSeconds: Flow<Unit> = flow {
    while (true) {
        delay(1000 - Clock.System.now().toEpochMilliseconds() % 1000)
        emit(Unit)
    }
}.shareIn(CoroutineScope(Dispatchers.Default), SharingStarted.WhileSubscribed(5_000))

fun <T> Flow<T>.onTheSecond(turns: Flow<Unit> = turnsOfSeconds): Flow<T> = channelFlow {
    val values = buffer(Channel.CONFLATED).produceIn(this)
    var first = true
    for (value in values) {
        if (!first) turns.first()
        first = false
        val newer = values.tryReceive()
        send(if (newer.isSuccess) newer.getOrThrow() else value)
    }
}

fun Flow<Item>.rounds(key: (Item) -> String?): Flow<Map<String, Map<String, String>>> = flow {
    var round = HashMap<String, Map<String, String>>()
    var section: String? = null
    collect { item ->
        val now = item[".section"]
        if (now != section && round.isNotEmpty()) {
            emit(round.toMap())
            round = HashMap()
        }
        section = now
        key(item)?.let { round[it] = item.values - ".section" }
        if (now == null) {
            emit(round.toMap())
            round = HashMap()
        }
    }
    if (round.isNotEmpty()) emit(round.toMap())
}

// a read takes at most a tenth of the time, so a slow table is asked less often than the period; a change asks at once
// ticks: the reads of every list of a session wait for the same beats of the period from this mark, so they go out together
fun polled(period: Duration, again: Flow<Unit> = emptyFlow(), ticks: TimeMark? = null, read: suspend () -> List<Item>): Flow<ListEvent> =
    polledSnapshots(period, again, ticks) { ListEvent.Snapshot(read()) }

internal fun polledSnapshots(period: Duration, again: Flow<Unit>, ticks: TimeMark? = null, read: suspend () -> ListEvent.Snapshot): Flow<ListEvent> = channelFlow {
    val asked = again.buffer(Channel.CONFLATED).produceIn(this)
    var waiting = true
    var items: ListEvent.Snapshot? = null
    while (true) {
        val started = TimeSource.Monotonic.markNow()
        val fresh = read()
        if (fresh != items) send(fresh)
        items = fresh
        val least = maxOf(period, started.elapsedNow() * 9)
        // the first beat at least that long after the start of this read, give or take a tenth of the period
        val wait = ticks?.let { mark ->
            val offset = mark.elapsedNow()
            period * ceil((offset - started.elapsedNow() + least - period / 10) / period) - offset
        } ?: least
        if (!waiting || withTimeoutOrNull(wait) { asked.receiveCatching() }?.isClosed == true) {
            waiting = false
            delay(wait)
        }
    }
}

// HTTP lists have no persistent link to wait for. Keep the last snapshot for two more tries before showing Retry.
internal fun Flow<ListEvent>.retryHttpReads(): Flow<ListEvent> = flow {
    var failures = 0
    this@retryHttpReads.retryWhen { cause, _ ->
        if (cause !is DeviceException || cause.category != ErrorCategory.ConnectionLost || cause is RequestOutcomeUnknownException ||
            cause.message == LINK_LOST || failures >= 2
        ) return@retryWhen false
        delay((++failures).seconds)
        true
    }.collect {
        if (it is ListEvent.Snapshot) failures = 0
        emit(it)
    }
}

// a list goes on by itself once the connection is back: its rows stay meanwhile, and the state of the session tells of the loss
internal fun <T> Flow<T>.outliving(link: Flow<LinkState>?): Flow<T> = if (link == null) this else retryWhen { cause, _ ->
    if (cause !is DeviceException || cause.message != LINK_LOST) return@retryWhen false
    delay(1.seconds)
    link.first { it != LinkState.Reconnecting } == LinkState.Up
}

fun DeviceSession.watchSettings(path: MenuPath, properties: List<String>? = null): Flow<Item> =
    watch(path, properties = properties).mapNotNull { event ->
        when (event) {
            is ListEvent.Snapshot -> event.items.firstOrNull()
            is ListEvent.Upsert -> event.item
            is ListEvent.Removed, is ListEvent.Progress -> null
        }
    }
