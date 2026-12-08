package com.vasmarfas.networkhelm.ui.games

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NardyTest {

    // the checkers of a side by the steps of its way
    private fun way(vararg at: Pair<Int, Int>): List<Int> = List(POINTS) { step -> at.toMap()[step] ?: 0 }

    @Test
    fun bothSidesStartOnTheirHeadsAcrossTheBoard() {
        val start = Nardy.start(Side.White)
        assertEquals(Side.White to CHECKERS, start.at(0))
        assertEquals(Side.Black to CHECKERS, start.at(12))
        assertNull(start.at(6))
        assertEquals(0, start.off(Side.Black))
        assertNull(start.winner)
        for (point in 0 until POINTS) assertEquals(point, Side.Black.point(Side.Black.point(point)))
    }

    @Test
    fun aSingleCheckerClosesItsPoint() {
        val position = Nardy(way(0 to 15), way(0 to 14, 17 to 1), Side.White).roll(5, 2)
        assertEquals(listOf(Move(0, 2)), position.moves)
    }

    @Test
    fun oneCheckerLeavesTheHeadInATurn() {
        val rolled = Nardy.start(Side.White).roll(6, 5)
        assertEquals(setOf(Move(0, 6), Move(0, 5)), rolled.moves.toSet())
        assertEquals(listOf(Move(6, 5)), rolled.play(Move(0, 6)).moves)
    }

    @Test
    fun theFirstSixesFoursAndThreesTakeTwoCheckersFromTheHead() {
        var sixes = Nardy.start(Side.White).roll(6, 6)
        repeat(2) {
            assertEquals(listOf(Move(0, 6)), sixes.moves)
            sixes = sixes.play(Move(0, 6))
        }
        assertEquals(emptyList(), sixes.moves, "the head of Black closes the other sixes")
        assertEquals(2, sixes.dice.size)
        assertEquals(2, Nardy.start(Side.White).roll(4, 4).head)
        assertEquals(2, Nardy.start(Side.White).roll(3, 3).head)
        assertEquals(1, Nardy.start(Side.White).roll(5, 5).head)
        val second = Nardy(way(0 to 14, 6 to 1), way(0 to 15), Side.Black)
        assertEquals(2, second.roll(4, 4).head)
        assertEquals(1, second.copy(turn = Side.White).roll(6, 6).head)
    }

    @Test
    fun aDoubleIsPlayedFourTimes() {
        var position = Nardy.start(Side.White).roll(2, 2)
        assertEquals(listOf(2, 2, 2, 2), position.dice)
        for (from in listOf(0, 2, 4, 6)) {
            assertEquals(listOf(Move(from, 2)), position.moves)
            position = position.play(Move(from, 2))
        }
        assertEquals(emptyList(), position.dice)
        assertEquals(1, position.white[8])
    }

    @Test
    fun bothDiceArePlayedWhenTheyCanBe() {
        val position = Nardy(way(10 to 1, 22 to 1, 23 to 13), way(0 to 14, 5 to 1), Side.White).roll(6, 1)
        assertEquals(setOf(Move(10, 6), Move(22, 1)), position.moves.toSet())
        assertEquals(listOf(Move(10, 6)), position.play(Move(22, 1)).moves)
    }

    @Test
    fun whenOnlyOneDieCanBePlayedItIsTheLargerOne() {
        val either = Nardy(way(10 to 1, 23 to 14), way(0 to 14, 7 to 1), Side.White).roll(6, 3)
        assertEquals(listOf(Move(10, 6)), either.moves)
        val smaller = Nardy(way(10 to 1, 23 to 14), way(0 to 13, 4 to 1, 7 to 1), Side.White).roll(6, 3)
        assertEquals(listOf(Move(10, 3)), smaller.moves)
    }

    @Test
    fun sixPointsInARowStandOnlyWithACheckerOfTheOtherSideAheadOfThem() {
        val white = way(3 to 1, 4 to 1, 5 to 1, 6 to 1, 7 to 1, 8 to 1, 23 to 9)
        assertFalse(Move(3, 6) in Nardy(white, way(0 to 15), Side.White).roll(6, 5).moves)
        assertTrue(Move(3, 6) in Nardy(white, way(0 to 14, 22 to 1), Side.White).roll(6, 5).moves)
    }

    @Test
    fun eightPointsInARowStandWhileCheckersOfTheOtherSideAreAheadOfThem() {
        val white = way(13 to 1, 14 to 2, 15 to 1, 16 to 1, 17 to 1, 18 to 1, 19 to 1, 23 to 7)
        assertTrue(Move(14, 6) in Nardy(white, way(0 to 6, 10 to 4, 15 to 5), Side.White).roll(6, 5).moves)
        assertFalse(Move(14, 6) in Nardy(white, way(0 to 15), Side.White).roll(6, 5).moves)
    }

    @Test
    fun aCheckerGoesByBothDiceThroughAPointOpenOnTheWay() {
        val closed = Nardy(way(0 to 15), way(0 to 14, 18 to 1), Side.White).roll(6, 2)
        assertEquals(mapOf(2 to listOf(Move(0, 2)), 8 to listOf(Move(0, 2), Move(2, 6))), closed.ways(0))
        val double = Nardy.start(Side.White).roll(4, 4)
        assertEquals(mapOf(4 to listOf(Move(0, 4)), 8 to listOf(Move(0, 4), Move(4, 4))), double.ways(0), "the head of Black closes the third four")
        val home = Nardy(way(16 to 1, 23 to 14), way(0 to 15), Side.White).roll(5, 4)
        assertEquals(listOf(Move(16, 4), Move(20, 5)), home.ways(16)[POINTS])
    }

    @Test
    fun aRowOverTheHeadCountsOnTheWayOfTheOtherSide() {
        val white = way(0 to 9, 1 to 1, 2 to 1, 3 to 1, 17 to 2, 22 to 1)
        assertFalse(Move(17, 6) in Nardy(white, way(0 to 15), Side.White).roll(6, 5).moves)
        assertTrue(Move(17, 6) in Nardy(white, way(0 to 14, 20 to 1), Side.White).roll(6, 5).moves)
    }

    @Test
    fun checkersBearOffOnceAllAreHome() {
        var position = Nardy(way(17 to 1, 23 to 14), way(0 to 15), Side.White).roll(6, 1)
        assertEquals(setOf(Move(17, 6), Move(17, 1)), position.moves.toSet())
        position = position.play(Move(17, 6))
        assertEquals(listOf(Move(23, 1)), position.moves)
        assertEquals(1, position.play(Move(23, 1)).off(Side.White))
    }

    @Test
    fun aDiePastTheEdgeTakesOnlyTheFarthestChecker() {
        val past = Nardy(way(20 to 5, 23 to 10), way(0 to 15), Side.White).roll(6, 5)
        assertEquals(setOf(Move(20, 6), Move(20, 5)), past.moves.toSet())
        val exact = Nardy(way(18 to 2, 20 to 3, 23 to 10), way(0 to 15), Side.White).roll(6, 3)
        assertEquals(setOf(Move(18, 6), Move(18, 3), Move(20, 3)), exact.moves.toSet())
    }

    @Test
    fun theLastCheckerEndsTheGameAndAMarsCountsTwice() {
        val last = Nardy(way(23 to 1), way(0 to 15), Side.White).roll(2, 1)
        assertEquals(listOf(Move(23, 2)), last.moves)
        val mars = last.play(Move(23, 2))
        assertEquals(Side.White, mars.winner)
        assertTrue(mars.mars)
        assertEquals(emptyList(), mars.moves)
        val single = Nardy(way(23 to 1), way(18 to 14), Side.White).roll(2, 1).play(Move(23, 2))
        assertEquals(Side.White, single.winner)
        assertFalse(single.mars)
    }

    @Test
    fun aTurnWithoutMovesGoesToTheOtherSide() {
        val stuck = Nardy(way(10 to 1, 23 to 14), way(0 to 13, 4 to 1, 7 to 1), Side.White).roll(6, 6)
        assertEquals(emptyList(), stuck.moves)
        val next = stuck.pass()
        assertEquals(Side.Black, next.turn)
        assertEquals(emptyList(), next.dice)
    }

    @Test
    fun theComputerBearsOffThenLeavesTheHeadThenComesHome() {
        val random = Random(1)
        assertEquals(Move(20, 6), computerMove(listOf(Move(0, 6), Move(20, 6), Move(14, 6)), random))
        assertEquals(Move(0, 3), computerMove(listOf(Move(5, 3), Move(0, 3), Move(16, 3)), random))
        assertEquals(Move(16, 3), computerMove(listOf(Move(5, 3), Move(16, 3)), random))
        assertNull(computerMove(emptyList(), random))
    }

    @Test
    fun theComputerPlaysAGameAgainstItselfToTheEnd() {
        val random = Random(7)
        var position = Nardy.start(Side.White)
        var turns = 0
        while (position.winner == null) {
            assertTrue(turns++ < 1000, "the game ends")
            position = position.roll(random)
            val heads = position.head
            var fromHead = 0
            while (true) {
                val move = computerMove(position.moves, random) ?: break
                if (move.from == 0) fromHead++
                position = position.play(move)
                assertTrue((0 until POINTS).none { position.white[it] > 0 && position.black[Side.Black.point(it)] > 0 })
                assertTrue(position.white.all { it >= 0 } && position.black.all { it >= 0 })
            }
            assertTrue(fromHead <= heads)
            if (position.winner == null) position = position.pass()
        }
    }
}
