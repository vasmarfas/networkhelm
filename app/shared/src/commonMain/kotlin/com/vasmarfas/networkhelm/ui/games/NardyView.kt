package com.vasmarfas.networkhelm.ui.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.dialogPanel
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.on
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.nardy_black
import networkhelm.app.shared.generated.resources.nardy_black_won
import networkhelm.app.shared.generated.resources.nardy_close
import networkhelm.app.shared.generated.resources.nardy_computer
import networkhelm.app.shared.generated.resources.nardy_computer_moves
import networkhelm.app.shared.generated.resources.nardy_computer_won
import networkhelm.app.shared.generated.resources.nardy_done
import networkhelm.app.shared.generated.resources.nardy_finish
import networkhelm.app.shared.generated.resources.nardy_mars
import networkhelm.app.shared.generated.resources.nardy_new
import networkhelm.app.shared.generated.resources.nardy_no_moves
import networkhelm.app.shared.generated.resources.nardy_passing
import networkhelm.app.shared.generated.resources.nardy_point
import networkhelm.app.shared.generated.resources.nardy_roll
import networkhelm.app.shared.generated.resources.nardy_title
import networkhelm.app.shared.generated.resources.nardy_turn
import networkhelm.app.shared.generated.resources.nardy_two
import networkhelm.app.shared.generated.resources.nardy_undo
import networkhelm.app.shared.generated.resources.nardy_white
import networkhelm.app.shared.generated.resources.nardy_white_won
import networkhelm.app.shared.generated.resources.nardy_you
import networkhelm.app.shared.generated.resources.nardy_you_won
import kotlin.math.min
import kotlin.random.Random

const val NARDY_WINDOW = "nardy"

// typed whole into the search of the menu, these words find the game
private val NARDY_WORDS = setOf("нарды", "nardy", "backgammon")

// the tray of the borne off checkers, as a place of the board
internal const val TRAY = POINTS

// the computer waits before its roll and each move, so that its turn can be followed
private const val PAUSE = 700L

// the turn passes a moment after its last move, which the undo can still take back
private const val FINISH_PAUSE = 1200L

enum class NardyMode { Computer, Two }

@Stable
class NardyGame(private val random: Random = Random.Default) {
    var mode by mutableStateOf<NardyMode?>(null)
        private set
    var position by mutableStateOf(Nardy.start(Side.White))
        private set

    // the step of the chosen checker on the way of the side to move
    var chosen by mutableStateOf<Int?>(null)
        private set

    // the point the last moved checker went to
    var landed by mutableStateOf<Int?>(null)
        private set
    var turned by mutableStateOf(false)

    // the turn passes by itself once no move is left
    var finishes by mutableStateOf(true)

    // the positions before each move of the turn, for the undo
    private var before by mutableStateOf(emptyList<Nardy>())

    // against the computer the player has White
    val computer: Boolean get() = mode == NardyMode.Computer && position.turn == Side.Black && position.winner == null
    val rolls: Boolean get() = mode != null && !computer && position.rolled.isEmpty() && position.winner == null
    val undoes: Boolean get() = !computer && before.isNotEmpty() && position.winner == null
    val passes: Boolean get() = !computer && position.rolled.isNotEmpty() && position.moves.isEmpty() && position.winner == null

    // where the chosen checker can go, a point or the tray, by one die or several, with the moves that take it there
    private val ways by derivedStateOf {
        chosen?.let { from -> position.ways(from).mapKeys { (to, _) -> if (to == POINTS) TRAY else position.turn.point(to) } }.orEmpty()
    }

    val targets: List<Int> get() = ways.keys.toList()

    // no mode is the choice before a game
    fun begin(mode: NardyMode?) {
        this.mode = mode
        position = Nardy.start(if (mode != null && random.nextBoolean()) Side.Black else Side.White)
        before = emptyList()
        chosen = null
        landed = null
    }

    fun roll() {
        position = position.roll(random)
        before = emptyList()
        landed = null
    }

    fun play(move: Move) = play(listOf(move))

    // a press can take a checker through several dice, and the undo takes them all back
    private fun play(way: List<Move>) {
        before = before + position
        landed = way.last().takeUnless { it.off }?.let { position.turn.point(it.to) }
        position = way.fold(position, Nardy::play)
        chosen = null
    }

    fun undo() {
        position = before.last()
        before = before.dropLast(1)
        chosen = null
        landed = null
    }

    fun pass() {
        position = position.pass()
        before = emptyList()
        chosen = null
    }

    // a step of the computer: its roll, one move or the end of its turn
    fun think() {
        if (position.rolled.isEmpty()) roll() else computerMove(position.moves, random)?.let(::play) ?: pass()
    }

    // a press on a checker of the side to move chooses it, a press on a place the chosen one can go to moves it there
    fun tap(point: Int?) {
        if (mode == null || computer || position.winner != null) return
        val way = point?.let(ways::get)
        if (way != null) {
            play(way)
            return
        }
        val step = point?.takeIf { it != TRAY }?.let(position.turn::point)
        chosen = step?.takeIf { it != chosen && position.moves.any { move -> move.from == it } }
    }
}

@Composable
internal fun nardyFound(text: String): Pair<String, MenuEntry>? {
    if (text.lowercase() !in NARDY_WORDS) return null
    val title = stringResource(Res.string.nardy_title)
    return title to MenuEntry(title, window = NARDY_WINDOW)
}

// the game without a router, over the connection screen
@Composable
fun NardyDialog(onClose: () -> Unit) {
    val game = remember { NardyGame() }
    BoxWithConstraints(Modifier.fillMaxSize().scrim(Theme.palette.workspace.copy(alpha = 0.6f), onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 860.dp).height(minOf(maxHeight, 680.dp)).padding(8.dp).dialogPanel(8.dp).testTag("nardy-dialog"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.nardy_title), Modifier.weight(1f).padding(start = 4.dp), style = Theme.type.strong)
                IconButton(Lucide.X, stringResource(Res.string.nardy_close), onClose, Modifier.testTag("nardy-close"))
            }
            NardyView(game, Modifier.weight(1f))
        }
    }
}

@Composable
fun NardyView(game: NardyGame, modifier: Modifier = Modifier) {
    val palette = Theme.palette
    LaunchedEffect(game.position, game.mode) {
        if (game.computer) {
            delay(PAUSE)
            game.think()
        }
    }
    LaunchedEffect(game.position, game.finishes) {
        if (game.finishes && game.passes) {
            delay(FINISH_PAUSE)
            game.pass()
        }
    }
    Column(modifier.fillMaxSize().background(palette.surface).testTag("nardy")) {
        FlowRow(
            Modifier.fillMaxWidth().background(palette.raised).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val mode = game.mode
            if (mode == null) {
                Button(stringResource(Res.string.nardy_computer), { game.begin(NardyMode.Computer) }, Modifier.testTag("nardy-computer"), primary = true)
                Button(stringResource(Res.string.nardy_two), { game.begin(NardyMode.Two) }, Modifier.testTag("nardy-two"))
            } else {
                Button(stringResource(Res.string.nardy_roll), { game.roll() }, Modifier.testTag("nardy-roll"), enabled = game.rolls, primary = true)
                Button(stringResource(Res.string.nardy_undo), { game.undo() }, Modifier.testTag("nardy-undo"), enabled = game.undoes)
                Button(stringResource(Res.string.nardy_done), { game.pass() }, Modifier.testTag("nardy-done"), enabled = game.passes)
                if (mode == NardyMode.Two) Button(stringResource(Res.string.nardy_turn), { game.turned = !game.turned }, Modifier.testTag("nardy-turn"))
                Button(stringResource(Res.string.nardy_new), { game.begin(null) }, Modifier.testTag("nardy-new"))
                Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Checkbox(game.finishes, { game.finishes = it }, Modifier.testTag("nardy-finish"))
                    Text(stringResource(Res.string.nardy_finish), Modifier.clickable { game.finishes = !game.finishes }.hand(), color = palette.muted)
                }
            }
        }
        if (game.mode != null) {
            Text(
                status(game),
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag("nardy-status"),
                color = if (game.position.winner != null) palette.success else palette.text,
            )
        }
        Board(game, Modifier.weight(1f).fillMaxWidth().padding(8.dp))
    }
}

@Composable
private fun status(game: NardyGame): String {
    val position = game.position
    val against = game.mode == NardyMode.Computer
    val winner = position.winner
    if (winner != null) {
        val who = when {
            against && winner == Side.White -> Res.string.nardy_you_won
            against -> Res.string.nardy_computer_won
            winner == Side.White -> Res.string.nardy_white_won
            else -> Res.string.nardy_black_won
        }
        return stringResource(who) + ", " + stringResource(if (position.mars) Res.string.nardy_mars else Res.string.nardy_point)
    }
    return stringResource(
        when {
            game.computer -> Res.string.nardy_computer_moves
            game.passes -> if (game.finishes) Res.string.nardy_passing else Res.string.nardy_no_moves
            against -> Res.string.nardy_you
            position.turn == Side.White -> Res.string.nardy_white
            else -> Res.string.nardy_black
        },
    )
}

private val PIPS = mapOf(
    1 to listOf(Offset(0.5f, 0.5f)),
    2 to listOf(Offset(0.27f, 0.27f), Offset(0.73f, 0.73f)),
    3 to listOf(Offset(0.27f, 0.27f), Offset(0.5f, 0.5f), Offset(0.73f, 0.73f)),
    4 to listOf(Offset(0.27f, 0.27f), Offset(0.73f, 0.27f), Offset(0.27f, 0.73f), Offset(0.73f, 0.73f)),
    5 to listOf(Offset(0.27f, 0.27f), Offset(0.73f, 0.27f), Offset(0.5f, 0.5f), Offset(0.27f, 0.73f), Offset(0.73f, 0.73f)),
    6 to listOf(Offset(0.27f, 0.27f), Offset(0.73f, 0.27f), Offset(0.27f, 0.5f), Offset(0.73f, 0.5f), Offset(0.27f, 0.73f), Offset(0.73f, 0.73f)),
)

@Composable
private fun Board(game: NardyGame, modifier: Modifier) {
    val palette = Theme.palette
    val measurer = rememberTextMeasurer()
    val type = Theme.type.strong
    // the lighter colour is White in either theme
    val (light, dark) = listOf(palette.surface, palette.text).sortedByDescending { it.luminance() }
    Canvas(
        modifier.graphicsLayer { rotationZ = if (game.turned) 180f else 0f }
            .pointerInput(game) { detectTapGestures { game.tap(BoardShape(size.toSize()).pointAt(it)) } }
            .hand()
            .testTag("nardy-board"),
    ) {
        val position = game.position
        val shape = BoardShape(size)
        val cell = shape.cell
        val line = 1.dp.toPx()
        val corner = CornerRadius(cell * 0.2f)
        for (frame in listOf(shape.board, shape.tray)) {
            drawRoundRect(palette.raised, frame.topLeft, frame.size, corner)
            drawRoundRect(palette.line, frame.topLeft, frame.size, corner, style = Stroke(line))
        }
        drawRect(palette.line, shape.bar.topLeft, shape.bar.size)
        for (point in 0 until POINTS) {
            val left = shape.x(point)
            val base = shape.base(point)
            val tip = base + shape.inward(point) * DEPTH * cell
            val spike = Path().apply {
                moveTo(left, base)
                lineTo(left + cell, base)
                lineTo(left + cell / 2, tip)
                close()
            }
            drawPath(spike, (if (point % 2 == 0) palette.accent else palette.faint).copy(alpha = 0.45f))
        }
        val fill = { side: Side -> if (side == Side.White) light else dark }
        val inset = cell * 0.15f
        val piece = (shape.tray.height / 2 - 2 * inset) / CHECKERS
        for (side in Side.entries) {
            for (index in 0 until position.off(side)) {
                val y = if (side == Side.White) shape.tray.bottom - inset - (index + 1) * piece else shape.tray.top + inset + index * piece
                val topLeft = Offset(shape.tray.left + inset, y + piece * 0.1f)
                val slab = Size(shape.tray.width - 2 * inset, piece * 0.8f)
                drawRoundRect(fill(side), topLeft, slab, CornerRadius(piece * 0.3f))
                drawRoundRect(palette.muted, topLeft, slab, CornerRadius(piece * 0.3f), style = Stroke(line))
            }
        }
        val targets = game.targets
        if (TRAY in targets) {
            val half = shape.tray.height / 2
            drawRect(palette.success.copy(alpha = 0.35f), Offset(shape.tray.left, if (position.turn == Side.White) shape.tray.top + half else shape.tray.top), Size(shape.tray.width, half))
        }
        val radius = shape.disc / 2
        for (point in 0 until POINTS) {
            val (side, count) = position.at(point) ?: continue
            for (place in 0 until count) {
                val centre = shape.checker(point, place, count)
                drawCircle(fill(side), radius, centre)
                drawCircle(palette.muted, radius, centre, style = Stroke(line))
                drawCircle(palette.muted.copy(alpha = 0.5f), radius * 0.6f, centre, style = Stroke(line))
            }
            if (count > 5) {
                val text = measurer.measure("$count", type.copy(color = palette.on(fill(side)), fontSize = (radius * 0.9f).toSp()))
                drawText(text, topLeft = shape.checker(point, count - 1, count) - Offset(text.size.width / 2f, text.size.height / 2f))
            }
        }
        fun top(point: Int): Offset? = position.at(point)?.let { (_, count) -> shape.checker(point, count - 1, count) }
        game.landed?.let(::top)?.let { drawCircle(palette.accent, radius + line, it, style = Stroke(2 * line)) }
        game.chosen?.let { top(position.turn.point(it)) }?.let { drawCircle(palette.warning, radius + line, it, style = Stroke(3 * line)) }
        for (target in targets) {
            if (target == TRAY) continue
            val count = position.at(target)?.second ?: 0
            val centre = shape.checker(target, count, count + 1)
            drawCircle(palette.success.copy(alpha = 0.45f), radius, centre)
            drawCircle(palette.success, radius, centre, style = Stroke(2 * line))
        }
        val dice = position.rolled
        if (dice.isNotEmpty()) {
            val side = cell * 0.9f
            val gap = cell * 0.2f
            val width = dice.size * side + (dice.size - 1) * gap
            val centre = if (position.turn == Side.White) (shape.x(18) + shape.x(23) + cell) / 2 else (shape.x(12) + shape.x(17) + cell) / 2
            val left = position.dice.toMutableList()
            dice.forEachIndexed { index, value ->
                val alpha = if (left.remove(value)) 1f else 0.35f
                val topLeft = Offset(centre - width / 2 + index * (side + gap), shape.board.center.y - side / 2)
                drawRoundRect(light, topLeft, Size(side, side), CornerRadius(side * 0.18f), alpha = alpha)
                drawRoundRect(palette.muted, topLeft, Size(side, side), CornerRadius(side * 0.18f), style = Stroke(line), alpha = alpha)
                for (pip in PIPS.getValue(value)) drawCircle(dark, side * 0.09f, topLeft + Offset(pip.x * side, pip.y * side), alpha = alpha)
            }
        }
    }
}

// the board and its tray in widths of a point
private const val WIDE = 14.5f
private const val HIGH = 10.9f
private const val EDGE = 0.25f
private const val BAR = 0.5f
private const val DEPTH = 4.6f
private const val DISC = 0.92f

// twelve points a side with the bar in the middle, the tray of borne off checkers on the right. Point 0, the head of White, is the top
// right one: the top row runs to the left, the bottom row back to the right, and both sides go round the same way
internal class BoardShape(size: Size) {
    val cell = min(size.width / WIDE, size.height / HIGH)
    private val left = (size.width - WIDE * cell) / 2
    private val top = (size.height - HIGH * cell) / 2
    val board = Rect(left, top, left + (12 + BAR + 2 * EDGE) * cell, top + HIGH * cell)
    val tray = Rect(board.right + EDGE * cell, top, left + WIDE * cell, board.bottom)
    val bar = Rect(left + (EDGE + 6) * cell, top, left + (EDGE + 6 + BAR) * cell, board.bottom)
    val disc = DISC * cell

    fun x(point: Int): Float {
        val column = if (point < 12) 11 - point else point - 12
        return left + (EDGE + column + if (column >= 6) BAR else 0f) * cell
    }

    fun base(point: Int): Float = if (point < 12) board.top + EDGE * cell else board.bottom - EDGE * cell

    fun inward(point: Int): Float = if (point < 12) 1f else -1f

    // the checkers of a stack longer than five stand closer, to keep on their point
    fun checker(point: Int, place: Int, count: Int): Offset {
        val gap = if (count <= 5) disc else (DEPTH * cell - disc) / (count - 1)
        return Offset(x(point) + cell / 2, base(point) + inward(point) * (disc / 2 + place * gap))
    }

    fun pointAt(at: Offset): Int? {
        if (tray.contains(at)) return TRAY
        if (!board.contains(at)) return null
        val inner = (at.x - board.left) / cell - EDGE
        val column = when {
            inner < 0 || inner >= 12 + BAR -> return null
            inner < 6 -> inner.toInt()
            inner < 6 + BAR -> return null
            else -> (inner - BAR).toInt()
        }
        return if (at.y < board.center.y) 11 - column else column + 12
    }
}
