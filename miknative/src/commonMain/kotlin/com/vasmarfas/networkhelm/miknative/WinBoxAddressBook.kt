package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.winbox.WinBoxBookException
import com.vasmarfas.networkhelm.winbox.WinBoxSession

private const val MAGIC = 0xC01DF00DL
private const val EXPORT = 0xBEC0100FL
private const val HEADER = 4

object WinBoxAddressBook {
    private const val ADDRESS = 0x01
    private const val USER = 0x02
    private const val PASSWORD = 0x03
    private const val COMMENT = 0x04
    private const val GROUP = 0x08
    private const val IP = 0x0B

    fun read(bytes: ByteArray): List<WinBoxSession>? {
        if (bytes.size < HEADER) return null
        if (number(bytes, 0) == EXPORT) return export(bytes)
        if (number(bytes, 0) != MAGIC) return null
        val sessions = ArrayList<WinBoxSession>()
        var position = HEADER
        while (position < bytes.size) {
            if (bytes.size - position < 4) throw WinBoxBookException("the file ends inside a length")
            val length = number(bytes, position)
            position += 4
            if (length > bytes.size - position) throw WinBoxBookException("the file ends inside a session")
            val message = try {
                // WinBox 3 writes the text in the code page of Windows, cp1251 on a Russian one
                M2Message.decode(bytes.copyOfRange(position, position + length.toInt()), ApiEncoding.Utf8::decode)
            } catch (e: M2FormatException) {
                throw WinBoxBookException("a session is not a message: ${e.message}")
            }
            position += length.toInt()
            val address = message.text(ADDRESS).orEmpty().trim()
            if (address.isEmpty()) continue
            sessions += WinBoxSession(
                address = address,
                user = message.text(USER).orEmpty(),
                password = message.text(PASSWORD).orEmpty(),
                group = message.text(GROUP).orEmpty(),
                comment = message.text(COMMENT).orEmpty(),
                ip = message.text(IP).orEmpty().trim(),
            )
        }
        return sessions
    }

    // Export in the Tools menu of WinBox 3 (.wbx), plain even under a master password: fields of a 2-byte length, a byte of
    // name length, the name and the value, an empty field after each session. A session of type romon takes its agent from
    // romon-agent, the name the command line of WinBox 3 gives the agent
    private fun export(bytes: ByteArray): List<WinBoxSession> {
        val sessions = ArrayList<WinBoxSession>()
        val fields = HashMap<String, ByteArray>()
        var position = HEADER
        while (position < bytes.size) {
            if (bytes.size - position < 2) throw WinBoxBookException("the file ends inside a length")
            val length = (bytes[position].toInt() and 0xFF) or ((bytes[position + 1].toInt() and 0xFF) shl 8)
            position += 2
            if (length == 0) {
                fun text(name: String) = fields[name]?.let(ApiEncoding.Utf8::decode).orEmpty()
                val address = text("host").trim()
                val agent = if (text("type") == "romon") text("romon-agent").trim() else ""
                if (address.isNotEmpty()) sessions += WinBoxSession(address, text("login"), text("pwd"), text("group"), text("note"), "", agent)
                fields.clear()
                continue
            }
            if (length > bytes.size - position) throw WinBoxBookException("the file ends inside a session")
            val name = bytes[position].toInt() and 0xFF
            if (name >= length) throw WinBoxBookException("a field is shorter than its name")
            fields[bytes.decodeToString(position + 1, position + 1 + name)] = bytes.copyOfRange(position + 1 + name, position + length)
            position += length
        }
        if (fields.isNotEmpty()) throw WinBoxBookException("the file ends inside a session")
        return sessions
    }

    private fun number(bytes: ByteArray, at: Int): Long {
        var value = 0L
        for (index in 0 until 4) value = value or ((bytes[at + index].toLong() and 0xFF) shl (8 * index))
        return value
    }
}
