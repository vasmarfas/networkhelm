package com.vasmarfas.networkhelm.ui.workspace

import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame

class WorkspaceStateTest {

    private fun workspace(vararg titles: String) = WorkspaceState().apply {
        titles.forEach { open(it, DpOffset.Zero, DpSize(200.dp, 100.dp)) }
    }

    private fun WorkspaceState.order() = windows.joinToString(" ") { it.title }

    @Test
    fun aWindowOpensInsideTheWorkspace() {
        val state = WorkspaceState()
        assertEquals(DpSize(1200.dp, 600.dp), state.open("before", DpOffset.Zero, DpSize(1200.dp, 600.dp)).size)
        state.viewport = DpSize(1000.dp, 700.dp)
        assertEquals(DpSize(976.dp, 600.dp), state.open("wide", DpOffset(16.dp, 16.dp), DpSize(1200.dp, 600.dp)).size)
        assertEquals(DpSize(400.dp, 300.dp), state.open("small", DpOffset(16.dp, 16.dp), DpSize(400.dp, 300.dp)).size)
    }

    @Test
    fun aWindowTheAreaNoLongerHoldsMovesBackAndShrinksToIt() {
        val state = WorkspaceState()
        val wide = state.open("wide", DpOffset(300.dp, 40.dp), DpSize(600.dp, 500.dp))
        val small = state.open("small", DpOffset(20.dp, 20.dp), DpSize(200.dp, 100.dp))
        val whole = state.open("whole", DpOffset(500.dp, 500.dp), DpSize(900.dp, 900.dp)).also { it.maximized = true }
        state.keepInside(DpSize(420.dp, 400.dp))
        assertEquals(DpOffset(0.dp, 0.dp), wide.position)
        assertEquals(DpSize(420.dp, 400.dp), wide.size)
        assertEquals(DpOffset(20.dp, 20.dp), small.position)
        assertEquals(DpSize(200.dp, 100.dp), small.size)
        assertEquals(DpSize(900.dp, 900.dp), whole.size)
    }

    @Test
    fun aWindowGetsItsPlaceAndSizeBackWhenTheAreaGrowsAgain() {
        val state = WorkspaceState()
        val wide = state.open("wide", DpOffset(300.dp, 40.dp), DpSize(600.dp, 500.dp))
        val moved = state.open("moved", DpOffset(500.dp, 300.dp), DpSize(300.dp, 200.dp))
        state.keepInside(DpSize(420.dp, 400.dp))
        state.keepInside(DpSize(500.dp, 450.dp))
        assertEquals(DpSize(500.dp, 450.dp), wide.size, "an area still too small gives back what it holds")
        moved.position = DpOffset(10.dp, 10.dp)
        state.keepInside(DpSize(1000.dp, 800.dp))
        assertEquals(DpOffset(300.dp, 40.dp), wide.position)
        assertEquals(DpSize(600.dp, 500.dp), wide.size)
        assertEquals(DpOffset(10.dp, 10.dp), moved.position, "a window moved by hand stays where it was put")
    }

    @Test
    fun closingTellsTheIdOfTheWindow() {
        val closed = mutableListOf<Long>()
        val state = WorkspaceState { closed += it }
        val window = state.open("a", DpOffset.Zero, DpSize(200.dp, 100.dp))
        state.minimize(window)
        state.bringToFront(window)
        state.close(window)
        assertEquals(listOf(window.id), closed)
    }

    @Test
    fun switchToPreviousTogglesBetweenTheTwoLastWindows() {
        val state = workspace("a", "b", "c")
        state.switchToPrevious()
        assertEquals("a c b", state.order())
        state.switchToPrevious()
        assertEquals("a b c", state.order())
    }

    @Test
    fun raiseBottomWalksUpThroughTheStack() {
        val state = workspace("a", "b", "c")
        state.raiseBottom()
        assertEquals("b c a", state.order())
        state.raiseBottom()
        assertEquals("c a b", state.order())
    }

    @Test
    fun minimizedWindowGoesToTheBottomAndComesBackOnTop() {
        val state = workspace("a", "b", "c")
        val c = state.windows.last()
        state.minimize(c)
        assertEquals("c a b", state.order())
        assertEquals("b", state.active?.title)
        state.bringToFront(c)
        assertFalse(c.minimized)
        assertSame(c, state.active)
    }

    @Test
    fun aWindowWhollyBeyondTheAreaComesIntoItWhenBroughtUpAndAWindowPartlyInStays() {
        val state = WorkspaceState()
        val far = state.open("far", DpOffset(2400.dp, 1500.dp), DpSize(400.dp, 300.dp))
        val edge = state.open("edge", DpOffset(900.dp, 100.dp), DpSize(400.dp, 300.dp))
        state.viewport = DpSize(1000.dp, 700.dp)
        state.bringToFront(far)
        assertEquals(DpOffset(600.dp, 400.dp), far.position)
        state.bringToFront(edge)
        assertEquals(DpOffset(900.dp, 100.dp), edge.position)
    }

    @Test
    fun theLeftEdgeMovesTheWindowAndStopsAtTheEdgeOfTheWorkspace() {
        val window = WorkspaceState().open("a", DpOffset(100.dp, 50.dp), DpSize(400.dp, 300.dp))
        window.resize(-1, 0, (-40).dp, 0.dp)
        assertEquals(DpOffset(60.dp, 50.dp), window.position)
        assertEquals(DpSize(440.dp, 300.dp), window.size)
        window.resize(-1, 1, (-200).dp, 20.dp)
        assertEquals(DpOffset(0.dp, 50.dp), window.position, "no further left than the workspace")
        assertEquals(DpSize(500.dp, 320.dp), window.size)
        window.resize(-1, 0, 1000.dp, 0.dp)
        assertEquals(DpSize(160.dp, 320.dp), window.size, "no narrower than the smallest window")
        assertEquals(DpOffset(340.dp, 50.dp), window.position, "the right edge stays where it was")
    }

    @Test
    fun closingTheLastWindowLeavesNoActiveOne() {
        val state = workspace("a")
        state.close(state.windows.single())
        assertNull(state.active)
        state.switchToPrevious()
        state.raiseBottom()
        assertEquals("", state.order())
    }
}
