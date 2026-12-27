package com.vasmarfas.networkhelm.routeros

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class BreatherTest {

    @Test
    fun anAnswerThatTookAWhileGivesTheConsoleARestAndOneFromACacheNone() = runTest {
        val time = TestTimeSource()
        val breather = Breather(4, time)
        breather.taken { time += 100.milliseconds }
        val before = currentTime
        breather.taken { }
        assertEquals(400, currentTime - before, "a rest four times as long as the answer")
        time += 400.milliseconds
        val rested = currentTime
        breather.taken { }
        breather.taken { }
        assertEquals(rested, currentTime, "answers that took no time leave no rest")
        breather.taken { time += 5_000.milliseconds }
        breather.taken { }
        assertEquals(500, currentTime - rested, "a slow reply does not stall the next group for seconds")
    }
}
