package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.winbox.WinBoxBookException
import com.vasmarfas.networkhelm.winbox.WinBoxSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WinBoxAddressBookTest {

    @Test
    fun aDeeplyNestedBookIsAnOrdinaryImportFailure() {
        val message = deepMessage()
        val bytes = byteArrayOf(0x0D, 0xF0.toByte(), 0x1D, 0xC0.toByte()) + length(message.size) + message
        assertFailsWith<WinBoxBookException> { WinBoxAddressBook.read(bytes) }
    }
    private val address = 0x01
    private val user = 0x02
    private val password = 0x03
    private val comment = 0x04
    private val group = 0x08
    private val ip = 0x0B

    private fun text(value: String) = M2Value.Text(value)

    private fun length(size: Int) = byteArrayOf(size.toByte(), (size shr 8).toByte(), (size shr 16).toByte(), (size shr 24).toByte())

    private fun book(vararg sessions: M2Message): ByteArray {
        val out = ByteSink()
        out.write(byteArrayOf(0x0D, 0xF0.toByte(), 0x1D, 0xC0.toByte()))
        for (session in sessions) {
            val bytes = session.encode()
            out.write(length(bytes.size))
            out.write(bytes)
        }
        return out.toByteArray()
    }

    private fun read(bytes: ByteArray): List<WinBoxSession> = assertNotNull(WinBoxAddressBook.read(bytes))

    @Test
    fun aSessionKeepsItsAddressLoginPasswordGroupAndComment() {
        val bytes = book(
            M2Message.of(
                address to text("192.0.2.10:8292"), user to text("admin"), password to text("secret-1"), group to text("Lab"), comment to text("Core router"),
            ),
        )
        val session = read(bytes).single()
        assertEquals("192.0.2.10:8292", session.address)
        assertEquals("admin", session.user)
        assertEquals("secret-1", session.password)
        assertEquals("Lab", session.group)
        assertEquals("Core router", session.comment)
        assertEquals("", session.ip)
    }

    @Test
    fun theOrderOfTheFieldsDoesNotMatterAndOtherKeysAreLeftAlone() {
        val bytes = book(
            M2Message.of(
                0x07 to M2Value.Bool(true), 0x09 to M2Value.U32(0xFFFFFFFFL), 0xFE0001 to M2Value.U8(3), 0x06 to text("(x)"), comment to text("edge"),
                0xFE0009 to text("edge"), password to text("p"), user to text("u"), address to text("router.example.net"), group to text(""), 0x0A to M2Value.Bool(false),
            ),
            M2Message.of(address to text("198.51.100.7"), user to text("root"), 0xFE000C to M2Value.U8(5)),
        )
        val sessions = read(bytes)
        assertEquals(listOf("router.example.net", "198.51.100.7"), sessions.map { it.address })
        assertEquals(listOf("u", "root"), sessions.map { it.user })
        assertEquals(listOf("p", ""), sessions.map { it.password })
        assertEquals(listOf("edge", ""), sessions.map { it.comment })
    }

    @Test
    fun aSessionSavedByMacAddressCarriesTheIpAddressWinBoxKnew() {
        val bytes = book(M2Message.of(address to text("02:00:00:00:00:01"), user to text("admin"), ip to text("192.0.2.77:8291")))
        val session = read(bytes).single()
        assertEquals("02:00:00:00:00:01", session.address)
        assertEquals("192.0.2.77:8291", session.ip)
    }

    @Test
    fun aSessionWithoutAnAddressIsLeftOut() {
        val bytes = book(M2Message.of(user to text("admin")), M2Message.of(address to text("  "), user to text("x")), M2Message.of(address to text("192.0.2.1")))
        assertEquals(listOf("192.0.2.1"), read(bytes).map { it.address })
    }

    @Test
    fun textOfAnyKindIsRead() {
        val long = "x".repeat(300)
        val bytes = book(M2Message.of(address to text("маршрутизатор.example.net"), comment to text(long), password to text("пароль-1")))
        val session = read(bytes).single()
        assertEquals("маршрутизатор.example.net", session.address)
        assertEquals(long, session.comment)
        assertEquals("пароль-1", session.password)
    }

    @Test
    fun aBookWithoutSessionsIsEmpty() {
        assertTrue(read(book()).isEmpty())
    }

    @Test
    fun otherBytesAtTheStartAreNotABook() {
        assertNull(WinBoxAddressBook.read("address,user\n192.0.2.1,admin\n".encodeToByteArray()))
        assertNull(WinBoxAddressBook.read(ByteArray(2)))
    }

    @Test
    fun aFileCutShortIsAnError() {
        val whole = book(M2Message.of(address to text("192.0.2.1"), user to text("admin")))
        assertFailsWith<WinBoxBookException> { WinBoxAddressBook.read(whole.copyOf(whole.size - 3)) }
        assertFailsWith<WinBoxBookException> { WinBoxAddressBook.read(whole.copyOf(7)) }
    }

    @Test
    fun aSessionThatIsNoMessageIsAnError() {
        val out = ByteSink()
        out.write(byteArrayOf(0x0D, 0xF0.toByte(), 0x1D, 0xC0.toByte()))
        out.write(length(3))
        out.write(byteArrayOf(1, 2, 3))
        assertFailsWith<WinBoxBookException> { WinBoxAddressBook.read(out.toByteArray()) }
    }

    private fun ansi(text: String) = ApiEncoding.Windows1251.encode(text)

    // the encoder of M2Message writes UTF-8 only, WinBox 3 on a Russian Windows writes cp1251
    private fun ansiMessage(vararg fields: Pair<Int, String>): ByteArray {
        val out = ByteSink()
        out.write(byteArrayOf('M'.code.toByte(), '2'.code.toByte()))
        for ((key, value) in fields) {
            out.write(byteArrayOf(key.toByte(), 0, 0, 0x21, ansi(value).size.toByte()))
            out.write(ansi(value))
        }
        return out.toByteArray()
    }

    @Test
    fun theTextOfABookOfWinBox3IsReadInCp1251() {
        val message = ansiMessage(address to "router.example.net", user to "operator", password to "пароль-3", comment to "Маршрутизатор в стойке", group to "Лаборатория")
        val session = read(byteArrayOf(0x0D, 0xF0.toByte(), 0x1D, 0xC0.toByte()) + length(message.size) + message).single()
        assertEquals("router.example.net", session.address)
        assertEquals("пароль-3", session.password)
        assertEquals("Маршрутизатор в стойке", session.comment)
        assertEquals("Лаборатория", session.group)
    }

    private fun export(vararg sessions: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteSink()
        out.write(byteArrayOf(0x0F, 0x10, 0xC0.toByte(), 0xBE.toByte()))
        for (session in sessions) {
            for ((name, value) in session) {
                val size = 1 + name.length + value.size
                out.write(byteArrayOf(size.toByte(), (size shr 8).toByte(), name.length.toByte()))
                out.write(name.encodeToByteArray())
                out.write(value)
            }
            out.write(byteArrayOf(0, 0))
        }
        return out.toByteArray()
    }

    // the fields in the order and form WinBox 3.41 exported them on a Russian Windows 7
    private fun exported(host: String, login: String, password: String?, group: String, note: String) = listOfNotNull(
        "group" to ansi(group),
        "host" to ansi(host),
        "keep-pwd" to byteArrayOf(if (password == null) 0 else 1),
        "login" to ansi(login),
        "note" to ansi(note),
        password?.let { "pwd" to ansi(it) },
        "secure-mode" to byteArrayOf(0),
        "type" to ansi("addr"),
    )

    @Test
    fun anExportOfWinBox3KeepsItsAddressLoginPasswordGroupAndNote() {
        val sessions = read(
            export(
                exported("192.0.2.31:8292", "rd-test", "s3cret-A1", "Lab", "CHR core"),
                exported("02:00:00:00:00:09", "admin", "mac-pass-2", "", ""),
                exported("router.example.net", "operator", "пароль-3", "Лаборатория", "Маршрутизатор в стойке"),
                exported("198.51.100.7", "nopass", null, "Lab", "no saved password"),
            ),
        )
        assertEquals(listOf("192.0.2.31:8292", "02:00:00:00:00:09", "router.example.net", "198.51.100.7"), sessions.map { it.address })
        assertEquals(listOf("rd-test", "admin", "operator", "nopass"), sessions.map { it.user })
        assertEquals(listOf("s3cret-A1", "mac-pass-2", "пароль-3", ""), sessions.map { it.password })
        assertEquals(listOf("Lab", "", "Лаборатория", "Lab"), sessions.map { it.group })
        assertEquals(listOf("CHR core", "", "Маршрутизатор в стойке", "no saved password"), sessions.map { it.comment })
        assertTrue(sessions.all { it.ip.isEmpty() })
    }

    @Test
    fun aSessionOfAnExportWithoutAHostIsLeftOutAndOtherFieldsAreLeftAlone() {
        val sessions = read(
            export(
                listOf("login" to ansi("admin"), "pwd" to ansi("p")),
                listOf("type" to ansi("romon"), "note" to "Стойка".encodeToByteArray(), "x" to byteArrayOf(7, 7), "host" to ansi(" 192.0.2.8 ")),
            ),
        )
        val session = sessions.single()
        assertEquals("192.0.2.8", session.address)
        assertEquals("Стойка", session.comment)
        assertEquals("", session.user)
        assertEquals("", session.password)
        assertEquals("", session.agent)
    }

    @Test
    fun aSessionOfRoMonKeepsItsAgentAndAnAddressSessionHasNone() {
        val romon = exported("02:00:00:00:00:0B", "rd-test", "s3cret-A1", "Lab", "behind CHR").map { if (it.first == "type") "type" to ansi("romon") else it }
        val sessions = read(
            export(
                romon + ("romon-agent" to ansi(" 192.0.2.31:8292 ")),
                exported("192.0.2.40", "admin", null, "", "") + ("romon-agent" to ansi("192.0.2.31")),
            ),
        )
        assertEquals(listOf("02:00:00:00:00:0B", "192.0.2.40"), sessions.map { it.address })
        assertEquals(listOf("192.0.2.31:8292", ""), sessions.map { it.agent })
        assertEquals("s3cret-A1", sessions.first().password)
    }

    @Test
    fun anExportWithoutSessionsIsEmpty() {
        assertTrue(read(export()).isEmpty())
    }

    @Test
    fun anExportCutShortIsAnError() {
        val whole = export(exported("192.0.2.1", "admin", "secret", "", ""))
        assertFailsWith<WinBoxBookException> { WinBoxAddressBook.read(whole.copyOf(whole.size - 1)) }
        assertFailsWith<WinBoxBookException> { WinBoxAddressBook.read(whole.copyOf(whole.size - 2)) }
        assertFailsWith<WinBoxBookException> { WinBoxAddressBook.read(whole.copyOf(10)) }
    }

    @Test
    fun aFieldOfAnExportShorterThanItsNameIsAnError() {
        val bytes = byteArrayOf(0x0F, 0x10, 0xC0.toByte(), 0xBE.toByte(), 3, 0, 4) + "host".encodeToByteArray() + byteArrayOf(0, 0)
        assertFailsWith<WinBoxBookException> { WinBoxAddressBook.read(bytes) }
    }
}
