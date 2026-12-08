package com.vasmarfas.networkhelm.ui.games

import kotlin.random.Random

internal const val CHECKERS = 15
internal const val POINTS = 24

// the last six steps of a way, where a side gathers its checkers before it bears them off
internal const val HOME = 18

private val TWO_FROM_HEAD = setOf(3, 4, 6)

enum class Side {
    White,
    Black;

    val other: Side get() = if (this == White) Black else White

    // White starts on point 0, Black across the board on point 12, and both go up the numbers round the board. The same sum turns a
    // step of the way into its point and the point back into the step
    fun point(step: Int): Int = if (this == White) step else (step + 12) % POINTS
}

// a checker of the side to move goes from a step of its way by one die. A step past the last point bears it off
data class Move(val from: Int, val die: Int) {
    val to: Int get() = from + die
    val off: Boolean get() = to >= POINTS
}

// long nardy: no checker is hit, a point with a checker of one side is closed to the other
data class Nardy(
    // the checkers of each side by the steps of its own way: 0 is the head
    val white: List<Int>,
    val black: List<Int>,
    val turn: Side,
    // the dice not yet played: two, four of a double, none before the roll
    val dice: List<Int> = emptyList(),
    val rolled: List<Int> = emptyList(),
    // how many more checkers may leave the head in this turn
    val head: Int = 0,
) {
    fun of(side: Side): List<Int> = if (side == Side.White) white else black

    fun off(side: Side): Int = CHECKERS - of(side).sum()

    // the side and the number of its checkers on a point of the board
    fun at(point: Int): Pair<Side, Int>? = Side.entries.firstNotNullOfOrNull { side -> of(side)[side.point(point)].takeIf { it > 0 }?.let { side to it } }

    val winner: Side? get() = Side.entries.firstOrNull { off(it) == CHECKERS }

    // the loser has borne off no checker, and the game counts twice
    val mars: Boolean get() = winner?.let { off(it.other) == 0 } == true

    fun roll(first: Int, second: Int): Nardy {
        val dice = if (first == second) List(4) { first } else listOf(first, second)
        // every first turn takes a checker from the head, so a full head is the first turn
        val twice = first == second && first in TWO_FROM_HEAD && of(turn)[0] == CHECKERS
        return copy(dice = dice, rolled = dice, head = if (twice) 2 else 1)
    }

    fun roll(random: Random): Nardy = roll(random.nextInt(1, 7), random.nextInt(1, 7))

    fun play(move: Move): Nardy {
        val own = of(turn).toMutableList()
        own[move.from]--
        if (!move.off) own[move.to]++
        val left = dice.toMutableList().apply { remove(move.die) }
        val head = if (move.from == 0) head - 1 else head
        return if (turn == Side.White) copy(white = own, dice = left, head = head) else copy(black = own, dice = left, head = head)
    }

    fun pass(): Nardy = copy(turn = turn.other, dice = emptyList(), rolled = emptyList(), head = 0)

    // each move begins a way through as many dice as can be played, and where a single die can be played either way, it is the larger
    val moves: List<Move> by lazy {
        val reached = allowed().associateWith { 1 + play(it).reach() }
        val most = reached.values.maxOrNull() ?: return@lazy emptyList()
        val longest = reached.filterValues { it == most }.keys.toList()
        if (most == 1 && dice.size == 2) longest.filter { it.die == dice.max() }.ifEmpty { longest } else longest
    }

    // where a checker can go by one die or by several in a row, each a move the rules allow, with the moves that take it there, the
    // fewest first. POINTS stands for the tray
    fun ways(from: Int): Map<Int, List<Move>> {
        val found = LinkedHashMap<Int, List<Move>>()
        var front = listOf(Triple(this, from, emptyList<Move>()))
        while (front.isNotEmpty()) {
            front = front.flatMap { (position, at, way) ->
                position.moves.filter { it.from == at }.sortedBy { it.die }.mapNotNull { move ->
                    val to = minOf(move.to, POINTS)
                    if (to in found) return@mapNotNull null
                    found[to] = way + move
                    if (move.off) null else Triple(position.play(move), move.to, way + move)
                }
            }
        }
        return found
    }

    private fun reach(): Int {
        var most = 0
        for (move in allowed()) {
            most = maxOf(most, 1 + play(move).reach())
            if (most == dice.size) break
        }
        return most
    }

    // the moves the rules allow one at a time
    private fun allowed(): List<Move> {
        val own = of(turn)
        val home = (0 until HOME).none { own[it] > 0 }
        val farthest = own.indexOfFirst { it > 0 }
        return dice.distinct().flatMap { die ->
            own.indices.filter { own[it] > 0 && (it > 0 || head > 0) }.map { Move(it, die) }.filter { move ->
                if (move.off) {
                    // a die past the edge takes only the checker farthest from it
                    home && (move.to == POINTS || move.from == farthest)
                } else {
                    of(turn.other)[across(move.to)] == 0 && !play(move).walls(move.to)
                }
            }
        }
    }

    // six points in a row on the way of the other side shut it in, so they stand only with a checker of the other side already past them
    private fun walls(step: Int): Boolean {
        val own = of(turn)
        val other = of(turn.other)
        val at = across(step)
        return (maxOf(0, at - 5)..minOf(at, POINTS - 6)).any { start ->
            (start until start + 6).all { own[across(it)] > 0 } && (start + 6 until POINTS).none { other[it] > 0 }
        }
    }

    companion object {
        fun start(first: Side): Nardy {
            val head = List(POINTS) { if (it == 0) CHECKERS else 0 }
            return Nardy(head, head, first)
        }
    }
}

// the step of the other side on the same point
private fun across(step: Int) = (step + 12) % POINTS

// the computer bears off where it can, then takes a checker from the head, then brings one home, and otherwise plays any move
internal fun computerMove(moves: List<Move>, random: Random): Move? = moves.groupBy { move ->
    when {
        move.off -> 3
        move.from == 0 -> 2
        move.from < HOME && move.to >= HOME -> 1
        else -> 0
    }
}.maxByOrNull { it.key }?.value?.random(random)
