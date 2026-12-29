package com.vasmarfas.networkhelm.ui.terminal

internal data class Rendition(
    val foreground: Int? = null,
    val background: Int? = null,
    val bold: Boolean = false,
    val underline: Boolean = false,
    val reverse: Boolean = false,
    val hidden: Boolean = false,
)

internal data class Cell(val text: String = " ", val style: Rendition = Rendition())

// DEC VT100 and xterm control sequences, https://invisible-island.net/xterm/ctlseqs/ctlseqs.html
internal class TerminalScreen(columns: Int, rows: Int, history: Int, private val reply: (String) -> Unit = {}) {
    var columns = columns.coerceAtLeast(1)
        private set
    var rows = rows.coerceAtLeast(1)
        private set
    private val scrollback = ArrayDeque<Array<Cell>>()
    var offset = 0
        private set
    var limit = history.coerceAtLeast(0)
        set(value) {
            field = value.coerceAtLeast(0)
            trim()
        }
    var cursorVisible = true
        private set
    var bracketedPaste = false
        private set
    private var style = Rendition()
    private var wrap = true
    private var origin = false
    private var insert = false
    private var top = 0
    private var bottom = this.rows - 1
    private var graphics = false
    private var g0 = false
    private var g1 = false
    private var pending = false

    private inner class Page {
        val lines = ArrayDeque<Array<Cell>>().apply { repeat(rows) { addLast(blank()) } }
        var x = 0
        var y = 0
        var savedX = 0
        var savedY = 0
        var savedStyle = Rendition()

        fun resize(width: Int, height: Int, primary: Boolean) {
            while (lines.size > height) {
                if (y < lines.lastIndex) {
                    lines.removeLast()
                } else {
                    val first = lines.removeFirst()
                    if (primary) rememberLine(first)
                    y--
                }
            }
            if (primary) while (lines.size < height && scrollback.isNotEmpty()) {
                lines.addFirst(scrollback.removeLast())
                y++
            }
            for (i in lines.indices) {
                val line = lines[i]
                if (line.size != width) lines[i] = Array(width) { line.getOrNull(it) ?: SPACE }
            }
            while (lines.size < height) lines.addLast(Array(width) { SPACE })
            x = x.coerceAtMost(width - 1)
        }
    }

    private var main = Page()
    private var page = main
    val alternate get() = page !== main
    val column get() = page.x
    val row get() = page.y

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || width == columns && height == rows) return
        main.resize(width, height, true)
        if (alternate) page.resize(width, height, false)
        columns = width
        rows = height
        top = 0
        bottom = rows - 1
        pending = false
        trim()
    }

    fun scroll(lines: Int) {
        if (!alternate) offset = (offset + lines).coerceIn(0, scrollback.size)
    }

    operator fun get(x: Int, y: Int): Cell {
        val index = y - offset
        return if (index >= 0) page.lines[index][x] else scrollback[scrollback.size + index].getOrNull(x) ?: SPACE
    }

    fun selection(start: Int, end: Int): String = buildString {
        val first = minOf(start, end)
        val last = maxOf(start, end)
        if (first < 0 || last >= columns * rows) return@buildString
        for (y in first / columns..last / columns) {
            val left = if (y == first / columns) first % columns else 0
            val right = if (y == last / columns) last % columns else columns - 1
            if (y > first / columns) append('\n')
            for (x in left..right) append(get(x, y).text)
            while (lastOrNull() == ' ') setLength(length - 1)
        }
    }

    private fun blank() = Array(columns) { SPACE }

    private fun trim() {
        while (scrollback.size > limit) scrollback.removeFirst()
        offset = offset.coerceAtMost(scrollback.size)
    }

    private fun rememberLine(line: Array<Cell>) {
        if (limit == 0) return
        scrollback.addLast(line)
        if (offset > 0) offset++
        trim()
    }

    private fun erase(y: Int, from: Int = 0, until: Int = columns) {
        val empty = if (style.background == null) SPACE else Cell(style = Rendition(background = style.background))
        page.lines[y].fill(empty, from, until)
    }

    private fun shift(first: Int, count: Int, up: Boolean) {
        repeat(count.coerceIn(0, bottom - first + 1)) {
            if (up) {
                val line = page.lines.removeAt(first)
                if (first == 0 && bottom == rows - 1 && !alternate) rememberLine(line)
                page.lines.add(bottom, blank())
                erase(bottom)
            } else {
                page.lines.removeAt(bottom)
                page.lines.add(first, blank())
                erase(first)
            }
        }
    }

    private fun move(x: Int, y: Int) {
        page.x = x.coerceIn(0, columns - 1)
        page.y = if (origin) y.coerceIn(top, bottom) else y.coerceIn(0, rows - 1)
        pending = false
    }

    private fun lineFeed() {
        if (row == bottom) shift(top, 1, true) else move(column, row + 1)
        pending = false
    }

    private fun save() {
        page.savedX = column
        page.savedY = row
        page.savedStyle = style
    }

    private fun restore() {
        move(page.savedX, page.savedY)
        style = page.savedStyle
    }

    private fun shiftCells(count: Int, right: Boolean) {
        val line = page.lines[row]
        val n = minOf(columns - column, count)
        if (right) {
            line.copyInto(line, column + n, column, columns - n)
            erase(row, column, column + n)
        } else {
            line.copyInto(line, column, column + n)
            erase(row, columns - n)
        }
    }

    private fun put(code: Int) {
        val lineArt = if (graphics) g1 else g0
        val point = if (lineArt && code in 96..126) GRAPHICS[code - 96].code else code
        if (Character.getType(point) == Character.NON_SPACING_MARK.toInt() || point == 0x200d) {
            val x = if (pending) column else column - 1
            if (x >= 0) {
                val previous = page.lines[row][x]
                if (previous.text.length < 16) page.lines[row][x] = previous.copy(text = previous.text + Character.toString(point))
            }
            return
        }
        val wide = columns > 1 && (point in 0x2e80..0xa4cf || point in 0xac00..0xd7a3 || point in 0xf900..0xfaff ||
            point in 0xff01..0xff60 || point in 0x1f300..0x1faff || point in 0x20000..0x3fffd)
        if (wrap && (pending || wide && column == columns - 1)) {
            page.x = 0
            lineFeed()
        }
        val width = if (wide && column < columns - 1) 2 else 1
        if (insert) shiftCells(width, true)
        page.lines[row][column] = if (point in 32..126 && style == DEFAULT) ASCII[point - 32] else Cell(Character.toString(point), style)
        if (width == 2) page.lines[row][column + 1] = Cell("", style)
        pending = column + width >= columns
        page.x = (column + width).coerceAtMost(columns - 1)
    }

    private enum class State { TEXT, ESC, CSI, DISCARD, STRING, STRING_ESC, G0, G1, IGNORE }
    private var state = State.TEXT
    private val params = StringBuilder()

    fun write(text: String) {
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            when {
                c == '\u0018' || c == '\u001a' -> state = State.TEXT
                state == State.STRING || state == State.STRING_ESC -> {
                    state = when {
                        c == '\u0007' || c == '\u009c' || state == State.STRING_ESC && c == '\\' -> State.TEXT
                        c == '\u001b' -> State.STRING_ESC
                        else -> State.STRING
                    }
                }
                c == '\u001b' -> state = State.ESC
                c == '\u009b' -> {
                    params.clear()
                    state = State.CSI
                }
                c == '\r' -> move(0, row)
                c == '\n' || c == '\u000b' || c == '\u000c' -> lineFeed()
                c == '\b' -> move(column - 1, row)
                c == '\t' -> move((column / 8 + 1) * 8, row)
                c == '\u000e' || c == '\u000f' -> graphics = c == '\u000e'
                c < ' ' || c in '\u007f'..'\u009f' -> continue
                state == State.TEXT -> {
                    val point = text.codePointAt(i - 1)
                    if (point > 0xffff) i++
                    put(point)
                }
                state == State.ESC -> escape(c)
                state == State.CSI -> when {
                    c in '@'..'~' -> {
                        command(c)
                        state = State.TEXT
                    }
                    params.length < 128 -> params.append(c)
                    else -> state = State.DISCARD
                }
                state == State.DISCARD -> if (c in '@'..'~') state = State.TEXT
                else -> {
                    if (state == State.G0) g0 = c == '0'
                    if (state == State.G1) g1 = c == '0'
                    state = State.TEXT
                }
            }
        }
    }

    private fun escape(c: Char) {
        state = State.TEXT
        when (c) {
            '[' -> {
                params.clear()
                state = State.CSI
            }
            ']', 'P', '^', '_', 'X' -> state = State.STRING
            '(' -> state = State.G0
            ')' -> state = State.G1
            '%', '#', '*', '+' -> state = State.IGNORE
            '7' -> save()
            '8' -> restore()
            'D' -> lineFeed()
            'E' -> {
                move(0, row)
                lineFeed()
            }
            'M' -> if (row == top) shift(top, 1, false) else move(column, row - 1)
            'c' -> {
                main = Page()
                page = main
                scrollback.clear()
                offset = 0
                top = 0
                bottom = rows - 1
                cursorVisible = true
                bracketedPaste = false
                origin = false
                wrap = true
                insert = false
                pending = false
                style = DEFAULT
                g0 = false
                g1 = false
                graphics = false
            }
        }
    }

    private fun command(c: Char) {
        val privateMode = params.startsWith('?')
        val raw = params.toString().removePrefix("?")
        if (raw.any { it !in '0'..'9' && it != ';' && it != ':' }) return
        val args = raw.replace("::", ":").split(';', ':').map { it.toIntOrNull()?.coerceAtMost(65535) ?: 0 }
        val n = args.first().coerceAtLeast(1)
        val home = if (origin) top else 0
        if (privateMode) {
            if (c == 'h' || c == 'l') args.forEach { mode(it, c == 'h') }
            return
        }
        when (c) {
            'A' -> move(column, row - n)
            'B', 'e' -> move(column, row + n)
            'C', 'a' -> move(column + n, row)
            'D' -> move(column - n, row)
            'E' -> move(0, row + n)
            'F' -> move(0, row - n)
            'G', '`' -> move(n - 1, row)
            'd' -> move(column, home + n - 1)
            'H', 'f' -> move(((args.getOrNull(1) ?: 1) - 1).coerceAtLeast(0), home + n - 1)
            'J' -> when (args.first()) {
                0 -> {
                    erase(row, column)
                    for (y in row + 1 until rows) erase(y)
                }
                1 -> {
                    for (y in 0 until row) erase(y)
                    erase(row, until = column + 1)
                }
                2 -> repeat(rows) { erase(it) }
                3 -> {
                    scrollback.clear()
                    offset = 0
                }
            }
            'K' -> when (args.first()) {
                0 -> erase(row, column)
                1 -> erase(row, until = column + 1)
                2 -> erase(row)
            }
            'L', 'M' -> if (row in top..bottom) shift(row, n, c == 'M')
            'S', 'T' -> shift(top, n, c == 'S')
            'P', '@' -> shiftCells(n, c == '@')
            'X' -> erase(row, column, minOf(column + n, columns))
            'h', 'l' -> if (4 in args) insert = c == 'h'
            'm' -> rendition(args)
            's' -> save()
            'u' -> restore()
            'n' -> when (n) {
                5 -> reply("\u001b[0n")
                6 -> reply("\u001b[${row - home + 1};${column + 1}R")
            }
            'c' -> reply("\u001b[?1;2c")
            'r' -> {
                val last = args.getOrNull(1)?.takeIf { it > 0 } ?: rows
                if (n < last && last <= rows) {
                    top = n - 1
                    bottom = last - 1
                    move(0, if (origin) top else 0)
                }
            }
        }
        if (c in "JKLMPSTX@") pending = false
    }

    private fun mode(number: Int, on: Boolean) {
        when (number) {
            6 -> {
                origin = on
                move(0, if (origin) top else 0)
            }
            7 -> wrap = on
            25 -> cursorVisible = on
            1048 -> if (on) save() else restore()
            47, 1047, 1049 -> if (on != alternate) {
                if (number == 1049 && on) save()
                page = if (on) Page() else main
                offset = 0
                top = 0
                bottom = rows - 1
                pending = false
                if (number == 1049 && !on) restore()
            }
            2004 -> bracketedPaste = on
        }
    }

    fun paste(text: String): String {
        val normalized = text.replace("\r\n", "\r").replace('\n', '\r').replace("\u001b", "")
        return if (bracketedPaste) "\u001b[200~${normalized}\u001b[201~" else normalized
    }

    private fun rendition(args: List<Int>) {
        var i = 0
        while (i < args.size) {
            style = when (val code = args[i++]) {
                0 -> DEFAULT
                1, 22 -> style.copy(bold = code == 1)
                4, 24 -> style.copy(underline = code == 4)
                7, 27 -> style.copy(reverse = code == 7)
                8, 28 -> style.copy(hidden = code == 8)
                in 30..37 -> style.copy(foreground = COLORS[code - 30])
                in 40..47 -> style.copy(background = COLORS[code - 40])
                in 90..97 -> style.copy(foreground = COLORS[code - 90 + 8])
                in 100..107 -> style.copy(background = COLORS[code - 100 + 8])
                39 -> style.copy(foreground = null)
                49 -> style.copy(background = null)
                38, 48 -> {
                    val rgb = when (args.getOrNull(i++)) {
                        5 -> indexed(args.getOrNull(i++) ?: return)
                        2 -> {
                            if (i + 3 > args.size) return
                            (args[i++].coerceAtMost(255) shl 16) or (args[i++].coerceAtMost(255) shl 8) or args[i++].coerceAtMost(255)
                        }
                        else -> return
                    }
                    if (code == 38) style.copy(foreground = rgb) else style.copy(background = rgb)
                }
                else -> style
            }
        }
    }

    private companion object {
        val DEFAULT = Rendition()
        val ASCII = Array(95) { Cell((it + 32).toChar().toString(), DEFAULT) }
        val SPACE = ASCII[0]
        const val GRAPHICS = "\u25c6\u2592\u2409\u240c\u240d\u240a\u00b0\u00b1\u2424\u240b\u2518\u2510\u250c\u2514\u253c\u23ba" +
            "\u23bb\u2500\u23bc\u23bd\u251c\u2524\u2534\u252c\u2502\u2264\u2265\u03c0\u2260\u00a3\u00b7"
        val COLORS = intArrayOf(
            0x000000, 0xcd0000, 0x00cd00, 0xcdcd00, 0x0000ee, 0xcd00cd, 0x00cdcd, 0xe5e5e5,
            0x7f7f7f, 0xff0000, 0x00ff00, 0xffff00, 0x5c5cff, 0xff00ff, 0x00ffff, 0xffffff,
        )

        fun indexed(index: Int): Int {
            if (index < 16) return COLORS[index]
            if (index >= 232) return (8 + 10 * (index.coerceAtMost(255) - 232)) * 0x010101
            fun channel(n: Int) = if (n == 0) 0 else n * 40 + 55
            val n = index - 16
            return (channel(n / 36) shl 16) or (channel(n / 6 % 6) shl 8) or channel(n % 6)
        }
    }
}
