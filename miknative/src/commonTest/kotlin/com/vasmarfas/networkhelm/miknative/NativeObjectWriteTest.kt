package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.packs.NATIVE_NO_KEY
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.PackNativeField
import com.vasmarfas.networkhelm.packs.PackNativeRef
import com.vasmarfas.networkhelm.packs.PackQuery
import com.vasmarfas.networkhelm.packs.QUERY_NO_COMMAND
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val GET_ALL = 0xFE0004L
private const val SET_RECORD = 0xFE0003L
private const val ADD = 0xFE0005L
private const val REMOVE = 0xFE0006L
private const val MOVE = 0xFE0007L
private const val SET_SINGLETON = 0xFE000EL
private const val ELEMENT_ID = 0xFE0001
private const val RECORDS = 0xFE0002
private const val NAME = 0x10006

private class Writer(private val code: Long? = null, private val text: String? = null, private val interfaces: Map<Long, String>? = null) {
    val asked = ArrayList<M2Message>()

    suspend fun FakeRouter.handle(message: M2Message) {
        val command = message.number(M2Key.Command)
        if (command == GET_ALL) {
            val rows = interfaces?.map { (id, name) -> M2Message.of(ELEMENT_ID to M2Value.U32(id), NAME to M2Value.Text(name)) }
            return reply(message, if (rows == null) M2Key.ErrorCode to M2Value.U32(0xFE0003) else RECORDS to M2Value.Messages(rows))
        }
        if (command !in setOf(SET_RECORD, ADD, REMOVE, MOVE, SET_SINGLETON) && command !in 0L..0xFFL) return
        asked += message
        if (code != null) return reply(message, *listOfNotNull(M2Key.ErrorCode to M2Value.U32(code), text?.let { M2Key.Error to M2Value.Text(it) }).toTypedArray())
        if (command == ADD) reply(message, 0xFE0001 to M2Value.U8(7)) else reply(message)
    }
}

class NativeObjectWriteTest {

    private val scripts = PackNative(
        listOf(48, 101),
        listOf(
            PackNativeField("name", 0x66, "string", letter = "s", writable = true),
            PackNativeField("dont-require-permissions", 0x74, "bool", letter = "b", writable = true),
            PackNativeField("run-count", 0x6D, "number", letter = "u"),
        ),
        edit = true,
        add = true,
        remove = true,
        move = true,
    )

    private val clock = PackNative(listOf(24, 0), listOf(PackNativeField("time-zone-name", 0x1A, "string", letter = "s", writable = true)), single = true, edit = true)

    private fun session(writer: Writer = Writer(), block: suspend CoroutineScope.(NativeObjectModel, Writer) -> Unit) = runTest {
        val (client, server) = pipe()
        val fake = FakeRouter(this, server, "admin", "secret") { with(writer) { handle(it) } }
        val connection = NativeConnection.open(client, "admin", "secret", this)
        try {
            withTimeout(30_000) { block(NativeObjectModel(connection), writer) }
        } finally {
            connection.close()
            fake.close()
        }
    }

    private fun M2Message.fieldsAfterTheHead() = fields.filter { it.key < 0xFF0000 }.map { it.key to it.value }

    @Test
    fun aRecordOfATableIsChangedWithItsIdAndOnlyTheFieldsGiven() = session { model, writer ->
        model.change(scripts, "*A", mapOf("name" to "rd-test", "dont-require-permissions" to "yes"))
        val asked = writer.asked.single()
        assertEquals(SET_RECORD, asked.number(M2Key.Command))
        assertEquals(listOf(48L, 101L), asked.numbers(M2Key.To)?.toList()?.takeLast(2))
        assertEquals(listOf(0xFE0001 to M2Value.U32(10), 0x66 to M2Value.Text("rd-test"), 0x74 to M2Value.Bool(true)), asked.fieldsAfterTheHead())
    }

    @Test
    fun aValueTakenOffGoesAsTheEmptyValueOfItsTypeAndItsKeyWithThatTypeAmongTheUnset() = session { model, writer ->
        model.change(scripts, "*A", mapOf("name" to null, "dont-require-permissions" to null))
        val asked = writer.asked.single()
        assertEquals(listOf(0xFE0001 to M2Value.U32(10), 0x66 to M2Value.Text(""), 0x74 to M2Value.Bool(false)), asked.fieldsAfterTheHead())
        assertEquals(listOf(0x20000066L, 0x00000074L), asked.numbers(M2Key.Unset))
    }

    @Test
    fun theProcessOfRoutingIsToldOnlyTheKeysOfTheValuesTakenOff() = session { model, writer ->
        val hold = PackNativeField("hold-time", 0x2C3009, "interval", letter = "u", writable = true, optional = true, keyed = true)
        val templates = PackNative(listOf(44, 32), listOf(PackNativeField("name", 0x10, "string", letter = "s", writable = true), hold), edit = true)
        model.change(templates, "*2", mapOf("name" to "rd-test", "hold-time" to null))
        val asked = writer.asked.single()
        assertEquals(listOf(0xFE0001 to M2Value.U32(2), 0x10 to M2Value.Text("rd-test")), asked.fieldsAfterTheHead())
        assertEquals(listOf(0x082C3009L), asked.numbers(M2Key.Unset))
    }

    @Test
    fun aPartThatAValueLeavesOutIsTakenOffWithIt() = session { model, writer ->
        fun part(key: Int) = PackNativeField("as", key, "as", letter = "u", writable = true, optional = true, keyed = true)
        fun window(handler: Long) = PackNative(listOf(handler, 48), listOf(PackNativeField("as", NATIVE_NO_KEY, "tuple", parts = listOf(part(5), part(6)), writable = true)), edit = true)
        model.change(window(44), "*2", mapOf("as" to "65001"))
        model.change(window(44), "*2", mapOf("as" to "65001 65010"))
        model.change(window(48), "*2", mapOf("as" to "65001"))
        val (left, whole, other) = writer.asked
        assertEquals(listOf(0xFE0001 to M2Value.U32(2), 5 to M2Value.U32(65001)), left.fieldsAfterTheHead())
        assertEquals(listOf(0x08000006L), left.numbers(M2Key.Unset))
        assertNull(whole[M2Key.Unset])
        assertEquals(listOf(0xFE0001 to M2Value.U32(2), 5 to M2Value.U32(65001), 6 to M2Value.U32(0)), other.fieldsAfterTheHead())
    }

    @Test
    fun aButtonOfAWindowIsPressedWithACommandOfOneByteAndTheIdOfItsElement() = session { model, writer ->
        model.act(scripts, 7, "*A")
        model.act(clock, 9, null)
        val (row, holder) = writer.asked
        assertEquals(M2Value.U8(7), row[M2Key.Command])
        assertEquals(listOf(0xFE0001 to M2Value.U32(10)), row.fieldsAfterTheHead())
        assertEquals(M2Value.U8(9), holder[M2Key.Command])
        assertEquals(emptyList(), holder.fieldsAfterTheHead())
    }

    @Test
    fun anArrayActionAndASelectedQueryUseOnlyTheSelectedIds() = session { model, writer ->
        val trigger = scripts.copy(doits = listOf(2), arrayCommands = listOf(2))
        val field = PackNativeField("id", 0xFE0001, "multinumber", letter = "U", writable = true)
        val pair = scripts.copy(query = PackQuery(false, listOf(field), 1, QUERY_NO_COMMAND, QUERY_NO_COMMAND, required = listOf("id")))
        for (ids in listOf("", "*", "12", "*1,*1", "*1,", "*+1", "*100000000", "#0")) {
            assertFailsWith<DeviceException> { model.act(trigger, 2, ids) }
            assertFailsWith<DeviceException> { model.start(pair, mapOf("id" to ids)) }
        }
        assertFailsWith<DeviceException> { model.act(trigger, 2, null) }
        assertFailsWith<DeviceException> { model.start(pair, emptyMap()) }
        assertEquals(0, writer.asked.size)
        model.act(trigger, 2, "*A,*12")
        model.start(pair, mapOf("id" to "*F"))
        assertEquals(2, writer.asked.size)
        assertEquals(listOf(10L, 18L), writer.asked.first().numbers(0xFE0001)?.toList())
        assertEquals(listOf(15L), writer.asked.last().numbers(0xFE0001)?.toList())
    }

    @Test
    fun labelsKeepTheirOrderAndOperatorsInsideTheMessageArray() {
        val parts = listOf(PackNativeField("Label", 0, "string", letter = "s"), PackNativeField("+", 2, "bool"), PackNativeField("-", 3, "bool"))
        val field = PackNativeField("labels", 0x2012, "tags", letter = "M", parts = parts, writable = true)
        val text = "floor, east\n+lab\n-backup\n=-special"
        val value = encoded(field, text, null).single().second as M2Value.Messages
        assertEquals(listOf(0), value.value.first().fields.map { it.key })
        assertEquals(M2Value.Bool(true), value.value[1][2])
        assertEquals(M2Value.Bool(true), value.value[2][3])
        assertEquals(M2Value.Text("-special"), value.value.last()[0])
        assertEquals(text, written(field, value, null))
        for (invalid in listOf("", "+", "office\n\nlab", "office\n", "- ")) {
            assertFailsWith<DeviceException> { encoded(field, invalid, null) }
        }
    }

    @Test
    fun aLabelMayShareItsKeyWithAnOperatorOfAnotherType() {
        val label = PackNativeField("Label", 2, "string", letter = "s")
        val plus = PackNativeField("+", 2, "bool", letter = "b")
        val field = PackNativeField("labels", 0x2012, "tags", letter = "M", parts = listOf(label, plus), writable = true)
        val value = encoded(field, "+office", null).single().second
        assertEquals("+office", written(field, value, null))
        val missing = PackNativeField("labels", 0x2012, "tags", letter = "M", writable = true)
        assertFailsWith<DeviceException> { encoded(missing, "+office", null) }
        assertNull(written(missing, value, null))
    }

    @Test
    fun anElementThatHoldsSettingsIsChangedWithoutAnId() = session { model, writer ->
        model.change(clock, null, mapOf("time-zone-name" to "Asia/Tokyo"))
        val asked = writer.asked.single()
        assertEquals(SET_SINGLETON, asked.number(M2Key.Command))
        assertEquals(listOf(0x1A to M2Value.Text("Asia/Tokyo")), asked.fieldsAfterTheHead())
    }

    @Test
    fun aNewElementIsAddedAndItsIdComesBackAsTheConsoleWritesIt() = session { model, writer ->
        assertEquals("*7", model.create(scripts, mapOf("name" to "rd-test")))
        assertEquals(ADD, writer.asked.single().number(M2Key.Command))
        assertEquals(listOf(0x66 to M2Value.Text("rd-test")), writer.asked.single().fieldsAfterTheHead())
        model.create(scripts, mapOf("name" to "next"), before = "*3")
        assertEquals(listOf(0x66 to M2Value.Text("next"), 0xFE0005 to M2Value.U32(3)), writer.asked.last().fieldsAfterTheHead())
    }

    @Test
    fun anElementIsRemovedByItsIdAndMovedBeforeAnotherOrToTheEnd() = session { model, writer ->
        model.delete(scripts, "*2")
        model.move(scripts, "*3", "*1")
        model.move(scripts, "*3", null)
        assertEquals(listOf(REMOVE, MOVE, MOVE), writer.asked.map { it.number(M2Key.Command) })
        assertEquals(
            listOf(listOf(0xFE0001 to M2Value.U32(2)), listOf(0xFE0001 to M2Value.U32(3), 0xFE0005 to M2Value.U32(1)), listOf(0xFE0001 to M2Value.U32(3))),
            writer.asked.map { it.fieldsAfterTheHead() },
        )
    }

    private val interfaces = PackNativeRef(listOf(20, 0), listOf(NAME))

    private val queue = PackNative(
        listOf(20, 9),
        listOf(
            PackNativeField("target", 0x72, "multi", letter = "M", parts = listOf(target()), writable = true),
            PackNativeField("parent", 0x73, "enm", letter = "u", refers = interfaces, writable = true),
        ),
        edit = true,
    )

    // a network or an interface, as the target of a simple queue
    private fun target(): PackNativeField {
        val network = PackNativeField("target", 0x1, "network", letter = "u", pair = 0x2, writable = true)
        return PackNativeField("target", 0x1, "union", members = listOf(network, PackNativeField("target", 0x5, "enm", letter = "u", refers = interfaces, writable = true)), writable = true)
    }

    @Test
    fun aRowCalledByDigitsIsWrittenByItsIdAndNotByThoseDigits() = session(Writer(interfaces = mapOf(1L to "ether1", 7L to "100"))) { model, writer ->
        model.change(queue, "*A", mapOf("parent" to "100"))
        assertEquals(M2Value.U32(7), writer.asked.single()[0x73])
    }

    @Test
    fun theElementsOfAListAreWrittenByTheRowsTheyName() = session(Writer(interfaces = mapOf(1L to "ether1", 7L to "100"))) { model, writer ->
        model.change(queue, "*A", mapOf("target" to "ether1, 192.0.2.0/24, 100"))
        assertEquals(listOf(1L, null, 7L), writer.asked.single().messages(0x72)?.map { it.number(0x5) })
    }

    @Test
    fun digitsStayANumberWhereTheRouterRefusesTheTableTheFieldNames() = session { model, writer ->
        model.change(queue, "*A", mapOf("parent" to "7"))
        assertEquals(M2Value.U32(7), writer.asked.single()[0x73])
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { model.change(queue, "*A", mapOf("parent" to "ether1")) }.category)
        assertEquals(1, writer.asked.size)
    }

    @Test
    fun aFieldThatIsNotWritableOrNotThereOrAnElementWithoutAnIdIsRefusedBeforeAnythingLeaves() = session { model, writer ->
        assertFailsWith<DeviceException> { model.change(scripts, "*1", mapOf("run-count" to "3")) }
        assertFailsWith<DeviceException> { model.change(scripts, "*1", mapOf("colour" to "red")) }
        assertEquals(ErrorCategory.MissingItem, assertFailsWith<DeviceException> { model.change(scripts, "#0", mapOf("name" to "a")) }.category)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { model.change(scripts, "*1", mapOf("dont-require-permissions" to "maybe")) }.category)
        assertEquals(emptyList(), writer.asked)
    }

    @Test
    fun aValueTheRouterRejectsComesBackWithTheWordsOfTheRouter() = session(Writer(0xFE0006, "invalid time zone name")) { model, _ ->
        assertEquals("invalid time zone name", assertFailsWith<DeviceException> { model.change(clock, null, mapOf("time-zone-name" to "Nowhere/None")) }.message)
    }

    @Test
    fun anElementThatIsGoneIsAMissingItem() = session(Writer(0xFE0004)) { model, _ ->
        assertEquals(ErrorCategory.MissingItem, assertFailsWith<DeviceException> { model.change(scripts, "*9", mapOf("name" to "a")) }.category)
    }

    @Test
    fun aUserWithoutTheRightIsDenied() = session(Writer(0xFE0009)) { model, _ ->
        assertEquals(ErrorCategory.PermissionDenied, assertFailsWith<DeviceException> { model.delete(scripts, "*1") }.category)
    }

    @Test
    fun aCommandTheHandlerDoesNotHaveIsUnsupported() = session(Writer(0xFE0003)) { model, _ ->
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { model.move(scripts, "*1", null) }.category)
    }
}
