package com.vasmarfas.networkhelm.routeros

import kotlinx.coroutines.delay
import kotlin.concurrent.Volatile
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

// questions to the console of a router taken in turns: after answers that took a while the console rests the given times as long, and the
// questions asked meanwhile wait out the rest and go together, which the console sends in one line
internal class Breather(private val rest: Int, private val time: TimeSource.WithComparableMarks = TimeSource.Monotonic) {
    @Volatile
    private var rested: ComparableTimeMark = time.markNow()

    suspend fun <T> taken(block: suspend () -> T): T {
        val left = -rested.elapsedNow()
        if (left.isPositive()) delay(left)
        val began = time.markNow()
        return block().also {
            val until = time.markNow() + minOf(began.elapsedNow() * rest, 500.milliseconds)
            if (until > rested) rested = until
        }
    }
}
