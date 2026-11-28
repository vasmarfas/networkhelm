package com.vasmarfas.networkhelm.ui.files

// a look into a database file for a quick read: SQLite tables and the buckets of bbolt, which AdGuard Home and other Go
// programs keep. Nothing is written back
enum class DbNote { WithoutRowid, Damaged }

class DbTable(val name: String, val columns: List<String>, val rows: List<List<String>>, val total: Int, val note: DbNote? = null)

class Database(val kind: String, val tables: List<DbTable>)

const val DB_ROWS = 2_000

private const val CELL_CHARS = 400

fun openDatabase(bytes: ByteArray): Database? = try {
    when {
        bytes.size >= 100 && bytes.copyOfRange(0, 16).contentEquals("SQLite format 3\u0000".encodeToByteArray()) -> Sqlite(bytes).database()
        bytes.size >= 80 && Bolt.magicAt(bytes, 16) -> Bolt(bytes).database()
        else -> null
    }
} catch (e: IndexOutOfBoundsException) {
    // a file that only starts as a database, cut short or of another kind, shows as its bytes
    null
}

// a text that reads as one shows as itself, anything else as its first bytes in hex
fun cellText(bytes: ByteArray): String {
    val text = bytes.decodeToString()
    val plain = '�' !in text && text.none { it < ' ' && it != '\n' && it != '\r' && it != '\t' }
    return if (plain) text.take(CELL_CHARS) else "0x" + bytes.take(64).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') } + if (bytes.size > 64) "..." else ""
}

private class Sqlite(private val bytes: ByteArray) {
    private val pageSize = u16(16).let { if (it == 1) 65_536 else it }
    private val usable = pageSize - (bytes[20].toInt() and 0xFF)
    private val encoding = u32(56)

    fun database(): Database {
        val schema = rows(1).mapNotNull { (_, values) ->
            val type = values.getOrNull(0) as? String
            val name = values.getOrNull(1) as? String ?: return@mapNotNull null
            val root = (values.getOrNull(3) as? Long)?.toInt() ?: return@mapNotNull null
            if (type == "table") Triple(name, root, values.getOrNull(4) as? String ?: "") else null
        }
        return Database("SQLite", schema.map { (name, root, sql) -> table(name, root, sql) })
    }

    private fun table(name: String, root: Int, sql: String): DbTable {
        if (Regex("without\\s+rowid", RegexOption.IGNORE_CASE).containsMatchIn(sql)) return DbTable(name, emptyList(), emptyList(), 0, DbNote.WithoutRowid)
        val (columns, alias) = columnsOf(sql)
        val found = try {
            rows(root)
        } catch (e: IndexOutOfBoundsException) {
            return DbTable(name, columns, emptyList(), 0, DbNote.Damaged)
        }
        val width = maxOf(columns.size, found.maxOfOrNull { it.second.size } ?: 0)
        val header = listOf("rowid") + columns + (columns.size until width).map { "column ${it + 1}" }
        val shown = found.take(DB_ROWS).map { (rowid, values) ->
            listOf("$rowid") + (0 until width).map { at ->
                when {
                    at == alias && values.getOrNull(at) == null -> "$rowid"
                    // a row written before ALTER TABLE ADD COLUMN ends early and takes the default of the column, which is not read here
                    at >= values.size -> ""
                    else -> shown(values[at])
                }
            }
        }
        return DbTable(name, header, shown, found.size)
    }

    private fun shown(value: Any?): String = when (value) {
        null -> "NULL"
        is ByteArray -> cellText(value)
        is String -> value.take(CELL_CHARS)
        else -> value.toString()
    }

    // the rows of a table b-tree in the order of rowid. A page met twice ends the walk, as a damaged file would loop
    private fun rows(root: Int): List<Pair<Long, List<Any?>>> {
        val out = ArrayList<Pair<Long, List<Any?>>>()
        val seen = HashSet<Int>()
        fun walk(page: Int) {
            if (!seen.add(page)) return
            val start = (page - 1) * pageSize
            val header = start + if (page == 1) 100 else 0
            val kind = bytes[header].toInt()
            val cells = u16(header + 3)
            val pointers = header + if (kind == 5) 12 else 8
            for (i in 0 until cells) {
                val cell = start + u16(pointers + i * 2)
                if (kind == 5) {
                    walk(u32(cell))
                } else if (kind == 13) {
                    val (size, afterSize) = varint(cell)
                    val (rowid, at) = varint(afterSize)
                    out += rowid to record(payload(at, size.toInt()))
                }
            }
            if (kind == 5) walk(u32(header + 8))
        }
        walk(root)
        return out
    }

    private fun payload(at: Int, size: Int): ByteArray {
        val most = usable - 35
        if (size <= most) return bytes.copyOfRange(at, at + size)
        val least = (usable - 12) * 32 / 255 - 23
        val fits = least + (size - least) % (usable - 4)
        val local = if (fits <= most) fits else least
        val out = ByteArray(size)
        bytes.copyInto(out, 0, at, at + local)
        var filled = local
        var next = u32(at + local)
        while (filled < size && next != 0) {
            val start = (next - 1) * pageSize
            val part = minOf(usable - 4, size - filled)
            bytes.copyInto(out, filled, start + 4, start + 4 + part)
            filled += part
            next = u32(start)
        }
        return out
    }

    private fun record(data: ByteArray): List<Any?> {
        val (headerSize, first) = varint(data, 0)
        val types = ArrayList<Long>()
        var at = first
        while (at < headerSize) {
            val (type, next) = varint(data, at)
            types += type
            at = next
        }
        var body = headerSize.toInt()
        return types.map { type ->
            val length = when {
                type in 1..4 -> type.toInt()
                type == 5L -> 6
                type == 6L || type == 7L -> 8
                type >= 12 -> ((type - 12) / 2).toInt()
                else -> 0
            }
            val value: Any? = when {
                type == 0L -> null
                type in 1..6 -> signed(data, body, length)
                type == 7L -> Double.fromBits(signed(data, body, 8))
                type == 8L -> 0L
                type == 9L -> 1L
                type >= 12 && type % 2 == 0L -> data.copyOfRange(body, body + length)
                type >= 13 -> text(data.copyOfRange(body, body + length))
                else -> null
            }
            body += length
            value
        }
    }

    private fun text(raw: ByteArray): String = when (encoding) {
        2 -> CharArray(raw.size / 2) { ((raw[it * 2].toInt() and 0xFF) or ((raw[it * 2 + 1].toInt() and 0xFF) shl 8)).toChar() }.concatToString()
        3 -> CharArray(raw.size / 2) { (((raw[it * 2].toInt() and 0xFF) shl 8) or (raw[it * 2 + 1].toInt() and 0xFF)).toChar() }.concatToString()
        else -> raw.decodeToString()
    }

    private fun signed(data: ByteArray, at: Int, length: Int): Long {
        var value = data[at].toLong()
        for (i in 1 until length) value = (value shl 8) or (data[at + i].toLong() and 0xFF)
        return value
    }

    private fun varint(at: Int) = varint(bytes, at)

    private fun varint(data: ByteArray, at: Int): Pair<Long, Int> {
        var value = 0L
        for (i in 0 until 8) {
            val byte = data[at + i].toInt() and 0xFF
            value = (value shl 7) or (byte and 0x7F).toLong()
            if (byte < 0x80) return value to at + i + 1
        }
        return ((value shl 8) or (data[at + 8].toLong() and 0xFF)) to at + 9
    }

    private fun u16(at: Int) = ((bytes[at].toInt() and 0xFF) shl 8) or (bytes[at + 1].toInt() and 0xFF)

    private fun u32(at: Int) = (u16(at) shl 16) or u16(at + 2)

    // the names of the columns from CREATE TABLE, and the place of an INTEGER PRIMARY KEY, which stands for the rowid
    private fun columnsOf(sql: String): Pair<List<String>, Int> {
        val inner = sql.substringAfter('(', "").substringBeforeLast(')', "")
        val parts = ArrayList<String>()
        var depth = 0
        var from = 0
        inner.forEachIndexed { at, char ->
            when (char) {
                '(' -> depth++
                ')' -> depth--
                ',' -> if (depth == 0) {
                    parts += inner.substring(from, at)
                    from = at + 1
                }
            }
        }
        parts += inner.substring(from)
        val constraints = setOf("primary", "unique", "check", "foreign", "constraint")
        val defs = parts.map { it.trim() }.filter { it.isNotEmpty() && it.substringBefore(' ').lowercase() !in constraints }
        val names = defs.map { it.substringBefore(' ').trim('"', '`', '[', ']', '\'') }
        val alias = defs.indexOfFirst { Regex("^\\S+\\s+integer\\s+primary\\s+key", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        return names to alias
    }
}

private class Bolt(private val bytes: ByteArray) {
    private val pageSize: Int
    private val root: Long

    init {
        val first = u32(24)
        val metas = listOf(0, first).filter { at -> at + 80 <= bytes.size && magicAt(bytes, at + 16) }
        val meta = metas.maxBy { u64(it + 64) }
        pageSize = u32(meta + 24)
        root = u64(meta + 32)
    }

    private val tables = ArrayList<DbTable>()
    private val seen = HashSet<Long>()

    fun database(): Database {
        try {
            bucket(page(root), "", top = true)
        } catch (e: IndexOutOfBoundsException) {
            tables += DbTable("...", emptyList(), emptyList(), 0, DbNote.Damaged)
        }
        return Database("bbolt", tables)
    }

    private fun page(id: Long): Int {
        if (!seen.add(id)) throw IndexOutOfBoundsException("page $id met twice")
        return (id * pageSize).toInt()
    }

    // the keys of a bucket and, beside them, its buckets as tables of their own. The root bucket holds only buckets
    private fun bucket(start: Int, path: String, top: Boolean = false) {
        val rows = ArrayList<List<String>>()
        var total = 0
        val inner = ArrayList<Pair<String, Int>>()
        fun walk(at: Int) {
            val flags = u16(at + 8)
            val count = u16(at + 10)
            for (i in 0 until count) {
                val element = at + 16 + i * 16
                if (flags and 0x01 != 0) {
                    walk(page(u64(element + 8)))
                    continue
                }
                val keyAt = element + u32(element + 4)
                val key = bytes.copyOfRange(keyAt, keyAt + u32(element + 8))
                val valueAt = keyAt + key.size
                val name = cellText(key)
                if (u32(element) and 0x01 != 0) {
                    val nested = u64(valueAt)
                    inner += "$path/$name".trimStart('/') to if (nested == 0L) valueAt + 16 else page(nested)
                    if (!top) {
                        total++
                        if (rows.size < DB_ROWS) rows += listOf(name, "bucket")
                    }
                } else {
                    total++
                    if (rows.size < DB_ROWS) rows += listOf(name, cellText(bytes.copyOfRange(valueAt, valueAt + u32(element + 12))))
                }
            }
        }
        walk(start)
        if (!top) tables += DbTable(path, listOf("key", "value"), rows, total)
        for ((name, at) in inner) bucket(at, name)
    }

    private fun u16(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)

    private fun u32(at: Int) = u16(at) or (u16(at + 2) shl 16)

    private fun u64(at: Int) = (u32(at).toLong() and 0xFFFFFFFFL) or (u32(at + 4).toLong() shl 32)

    companion object {
        fun magicAt(bytes: ByteArray, at: Int) =
            bytes[at] == 0xED.toByte() && bytes[at + 1] == 0xDA.toByte() && bytes[at + 2] == 0x0C.toByte() && bytes[at + 3] == 0xED.toByte()
    }
}
