package com.vasmarfas.networkhelm.routeros

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.MIRROR_TIME
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackLookup
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.PackNativeField
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.PackTab
import com.vasmarfas.networkhelm.packs.PackWindow
import com.vasmarfas.networkhelm.session.NativeObjects
import com.vasmarfas.networkhelm.session.NativeSide
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class NativeWindowsTest {

    private val spec = PackNative(listOf(167, 1), listOf(PackNativeField("pairing-status", 0x211c, "string")))

    private class Script(private vararg val answers: () -> List<Item>?) : NativeObjects {
        var reads = 0
        var closed = false

        override suspend fun read(spec: PackNative, limit: Int?): List<Item>? = answers[minOf(reads++, answers.lastIndex)]()

        override fun close() {
            closed = true
        }
    }

    private class Side(vararg objects: NativeObjects, override val sessionPort: Int? = null) : NativeSide {
        private val queue = objects.toMutableList()
        var opened = 0
        var port: Int? = null

        override suspend fun open(port: Int): NativeObjects {
            opened++
            this.port = port
            return queue.removeFirst()
        }
    }

    private class Router(override val directTcp: Boolean = false, private val answer: (spec: PackNative, served: Int) -> List<Item>?) : NativeSide {
        var opened = 0
        var reading = 0
        var overlap = 0

        override suspend fun open(port: Int): NativeObjects {
            opened++
            var served = 0
            return object : NativeObjects {
                override suspend fun read(spec: PackNative, limit: Int?): List<Item>? {
                    overlap = maxOf(overlap, ++reading)
                    try {
                        delay(100)
                        return answer(spec, served++)
                    } finally {
                        reading--
                    }
                }

                override fun close() = Unit
            }
        }
    }

    private fun other(handler: Long) = PackNative(listOf(167, handler), spec.fields)

    private val dropped = DeviceException(ErrorCategory.ConnectionLost, "dropped")

    private fun row(id: String, status: String) = Item(id, mapOf("pairing-status" to status))

    private fun rows(vararg items: Item): () -> List<Item>? = { items.toList() }

    private fun failure(category: ErrorCategory): () -> List<Item>? = { throw DeviceException(category, "failed") }

    private fun native(side: NativeSide?, port: Int? = 8291, time: TimeSource = TimeSource.Monotonic) = NativeWindows(side, { port }, 1.seconds, time)

    private fun shown(into: MutableMap<String, Item>): (ListEvent) -> Unit = { event ->
        when (event) {
            is ListEvent.Snapshot -> {
                into.clear()
                event.items.forEach { into[it.id] = it }
            }
            is ListEvent.Upsert -> into[event.item.id] = event.item
            is ListEvent.Removed -> into.remove(event.id)
            is ListEvent.Progress -> Unit
        }
    }

    @Test
    fun theWindowsAreMadeOnlyWhereThereIsAChannelAndTheRouterServesIt() = runTest {
        assertFalse(native(null).usable())
        assertFalse(native(Side(), port = null).usable())
        assertTrue(native(Side()).usable())
    }

    @Test
    fun aPathOfTheNativeChannelIsKnownByItsFirstSegmentAndItsSchemaIsAReadOnlyList() = runTest {
        val windows = native(Side())
        assertTrue(windows.stands(MenuPath.parse("native/167/44")))
        assertFalse(windows.stands(MenuPath.parse("cmr/device")))
        val schema = windows.schema(MenuPath.parse("native/167/1"), spec)
        assertEquals(NodeKind.List, schema.kind)
        assertEquals(listOf("pairing-status"), schema.arguments.map { it.name })
        assertTrue(schema.arguments.all { it.readOnly })
        assertFalse(schema.listens)
    }

    @Test
    fun aLookupFollowsTheFirstSnapshotIsBoundedAndNeverGuessesAVlan() = runTest {
        val mac = "FE:00:00:00:00:04"
        val address = PackNativeField("mac-address", 2, "macaddr")
        val column = PackLookup("bridge-port", listOf(16, 3), address.name, address.name, "interface")
        val arp = PackNative(listOf(20, 8), listOf(address), lookups = listOf(column))
        val hosts = PackNative(column.handler, listOf(address, PackNativeField("interface", 1, "enm"), PackNativeField("vid", 3, "number"), PackNativeField("secret", 4, "string", secret = true)))
        val tab = PackTab("Hosts", "native/16/3")
        val pack = Pack(menu = listOf("Bridge"), window = PackWindow("Bridge", listOf(tab)), paths = mapOf(tab.path to PackPath(native = hosts)))
        fun host(vid: String, port: String) = Item(vid, mapOf(address.name to mac, "vid" to vid, "interface" to port))
        val rows = listOf(
            Item("*1", mapOf(address.name to mac.lowercase(), "vid" to "10")),
            Item("*2", mapOf(address.name to mac, "vid" to "30")),
            Item("*3", mapOf(address.name to mac)),
        )
        var reads = 0
        val objects = object : NativeObjects {
            override suspend fun read(spec: PackNative, limit: Int?): List<Item>? {
                if (spec.handler == arp.handler) return rows
                assertEquals(column.handler, spec.handler)
                assertTrue(limit != null && limit in 1..500)
                assertTrue(spec.whole && spec.fields.none { it.secret })
                return when (++reads) {
                    1 -> listOf(host("10", "ether1"), host("20", "ether2"))
                    2 -> listOf(host("10", "ether3"))
                    3 -> throw DeviceException(ErrorCategory.PermissionDenied, "hosts")
                    else -> null
                }
            }

            override fun close() = Unit
        }
        val windows = native(Side(objects), time = testTimeSource)
        windows.keep(listOf(pack))
        val schema = windows.schema(MenuPath.parse("native/20/8"), arp)
        assertTrue(schema.argument(column.name)?.readOnly == true)
        val touched = MutableStateFlow(emptyMap<String, Int>())
        val changes = mutableListOf<List<String?>>()
        val job = launch {
            windows.list(arp, touched = touched).collect { event ->
                if (event is ListEvent.Snapshot) {
                    if (changes.isEmpty()) assertEquals(0, reads)
                    changes += event.items.map { it[column.name] }
                }
            }
        }
        advanceTimeBy(9.seconds)
        assertEquals(1, reads)
        assertEquals(listOf(listOf(null, null, null), listOf("ether1", null, null)), changes)
        touched.value = mapOf(tab.path to 1)
        advanceTimeBy(2.seconds)
        assertEquals(listOf("ether3", null, "ether3"), changes.last())
        job.cancel()
        val filtered = windows.list(arp, Filter.Equals(column.name, "ether1")).take(1).toList()
        assertEquals(listOf<ListEvent>(ListEvent.Snapshot(emptyList())), filtered)
        val events = windows.list(arp).take(1).toList()
        assertEquals(listOf<ListEvent>(ListEvent.Snapshot(rows)), events)
        assertEquals(3, reads)
        reads = 0
        assertEquals(1, windows.count(arp, Filter.Equals(column.name, "ether1")))
        assertEquals(1, reads)
    }

    @Test
    fun anEnumerationOffersTheNamesTheRouterGivesAndNotTheBlankOfAFieldNotSet() = runTest {
        val mode = PackNative(listOf(120, 6), listOf(PackNativeField("mode", 0x1, "enm", names = mapOf(0L to "", 1L to "Router", 2L to "Bridge"))), single = true, edit = true)
        assertEquals(listOf("Router", "Bridge"), native(Side()).schema(MenuPath.parse("native/120/6"), mode).arguments.single().choices)
    }

    @Test
    fun aNumberWithNamesOffersTheNamesTakesAnyNumberAndAFieldStartsWithTheDefaultOfItsDescription() = runTest {
        val protocol = PackNativeField("protocol", 0x1, "number", names = mapOf(6L to "tcp", 17L to "udp"), writable = true)
        val chain = PackNativeField("chain", 0x2, "string", writable = true, default = "forward")
        val (first, second) = native(Side()).schema(MenuPath.parse("native/20/3"), PackNative(listOf(20, 3), listOf(protocol, chain), edit = true, add = true)).arguments
        assertEquals(ValueType.Enumeration(), first.type)
        assertEquals(listOf("tcp", "udp"), first.choices)
        assertTrue(first.editable)
        assertEquals("forward", second.default)
    }

    @Test
    fun nativeDnsFieldsKeepTheirNumericUnits() = runTest {
        val size = PackNativeField("cache-size", 4, "number", postfix = " KiB", writable = true, default = "2048 KiB")
        val timeout = PackNativeField("query-server-timeout", 12, "fixedpoint", scale = 1000, postfix = " s", writable = true)
        val spec = PackNative(listOf(14, 2), listOf(size, timeout), single = true, edit = true)
        val (cache, seconds) = native(Side()).schema(MenuPath.parse("native/14/2"), spec).arguments
        assertEquals(ValueType.Integer(unit = "KiB"), cache.type)
        assertEquals("2048 KiB", cache.default)
        assertEquals(ValueType.Decimal(unit = "s"), seconds.type)
    }

    @Test
    fun aListOfAFormIsALineForEachValueWithTheChoicesOfItsElement() = runTest {
        val days = PackNativeField("day", 0x2, "enm", names = mapOf(1L to "mon", 2L to "tue"))
        val form = PackNative(
            listOf(120, 7),
            listOf(PackNativeField("days", 0x1, "multi", parts = listOf(days)), PackNativeField("servers", 0x3, "multiipaddr")),
            single = true,
            edit = true,
        )
        val (each, servers) = native(Side()).schema(MenuPath.parse("native/120/7"), form).arguments
        assertEquals(ValueType.Many(ValueType.Enumeration(closed = true), separator = ", "), each.type)
        assertEquals(listOf("mon", "tue"), each.choices)
        assertEquals(ValueType.Many(ValueType.Ip4), servers.type)
    }

    @Test
    fun aSettingsReadNeedsNoIdButAListReadStillRequiresOne() = runTest {
        val settings = row("#0", "online")
        val windows = native(Side(Script(rows(settings))))
        assertEquals(settings, windows.item(spec.copy(single = true), null))
        assertEquals(settings, windows.item(spec.copy(single = true), "#0"))
        assertNull(windows.item(spec.copy(single = true), "*5"))
        assertNull(windows.item(spec, null))
    }

    @Test
    fun aWindowOfOneRecordIsSettingsAndNotAList() = runTest {
        val one = PackNative(listOf(24, 2), listOf(PackNativeField("uptime", 0x1, "interval")), single = true)
        assertEquals(NodeKind.Settings, native(Side()).schema(MenuPath.parse("native/24/2"), one).kind)
    }

    @Test
    fun aTabOfTheChannelThatTheRouterRefusesIsNoTabOfThisRouterAndOneThatCannotBeAskedAboutStays() = runTest {
        val live = other(1)
        val dead = other(2)
        fun tab(spec: PackNative) = PackTab(spec.handler.last().toString(), "native/167/${spec.handler.last()}")
        fun pack(menu: Boolean, vararg specs: PackNative) = Pack(
            menu = listOf("Controller", "Things"),
            window = PackWindow("Things", listOfNotNull(PackTab("Devices", "cmr/device").takeIf { menu }) + specs.map(::tab)),
            paths = mapOf("cmr/device" to PackPath(native = spec)) + specs.associate { tab(it).path to PackPath(native = it) },
        )
        fun titles(packs: List<Pack>) = packs.map { it.window.tabs.map { tab -> tab.title } }
        val refusing = Router { read, _ -> if (read === dead) throw DeviceException(ErrorCategory.General, "the router refused the request") else listOf(row("*1", "paired")) }
        assertEquals(listOf(listOf("Devices", "1"), listOf("1")), titles(native(refusing, time = testTimeSource).alive(listOf(pack(true, live, dead), pack(false, dead), pack(false, live)))))
        assertEquals(listOf(listOf("1")), titles(native(Router { _, _ -> throw dropped }, time = testTimeSource).alive(listOf(pack(false, live)))))
    }

    @Test
    fun onlyNeighborsWithTheLldpBitAppearInTheLldpWindow() = runTest {
        val all = listOf("1", "2", "3", "4").map { Item("*$it", mapOf(".discovered-by" to it)) }
        val windows = native(Side(Script({ all })))
        val lldp = spec.copy(filter = mapOf(".discovered-by" to listOf("&2=2")))
        assertEquals(ListEvent.Snapshot(all.subList(1, 3)), windows.list(lldp).take(1).toList().single())
        assertEquals(2, windows.count(lldp))
        assertEquals(1, windows.count(lldp, Filter.Equals(".id", "*2")))
        assertEquals(0, windows.count(lldp, Filter.Equals(".id", "*1")))
    }

    @Test
    fun onlyColdChecksOnDirectTcpUseTheLargerWindow() = runTest {
        val tabs = (1..15).map { PackTab("$it", "native/167/$it") }
        val pack = Pack(
            menu = listOf("Controller"),
            window = PackWindow("Controller", tabs),
            paths = tabs.mapIndexed { index, tab -> tab.path to PackPath(native = other(index + 1L).copy(autostart = true)) }.toMap(),
        )
        for (direct in listOf(false, true)) {
            val router = Router(direct) { _, _ -> emptyList() }
            val windows = native(router)
            val found = ArrayList<WindowVerdicts>()
            assertEquals(tabs, windows.alive(listOf(pack)) { found += it }.single().window.tabs)
            assertEquals(if (direct) 12 else 6, router.overlap)
            router.overlap = 0
            val read = async { windows.count(other(1)) }
            runCurrent()
            assertNull(windows.recheck(listOf(pack), found.single()))
            assertFalse(read.isCompleted)
            assertEquals(0, read.await())
            router.overlap = 0
            assertNull(windows.recheck(listOf(pack), found.single()))
            assertEquals(1, router.overlap)
        }
    }

    @Test
    fun readyWindowsCanBeReadBeforeTheLastProbeButWritesAndIncompleteWindowsWait() = runTest {
        val live = other(1)
        val late = other(2)
        val refused = other(3)
        var writes = 0
        val objects = object : NativeObjects {
            override suspend fun read(spec: PackNative, limit: Int?) = listOf(row("*1", "ready"))

            override suspend fun answers(spec: PackNative): Boolean {
                if (spec === late) delay(2_000)
                return spec !== refused
            }

            override suspend fun change(spec: PackNative, id: String?, values: Map<String, String?>) {
                writes++
            }

            override fun close() = Unit
        }
        fun pack(title: String, vararg entries: PackNative): Pack {
            val tabs = entries.map { PackTab(it.handler.last().toString(), "native/167/${it.handler.last()}") }
            return Pack(menu = listOf(title), window = PackWindow(title, tabs), paths = tabs.mapIndexed { i, tab -> tab.path to PackPath(native = entries[i]) }.toMap())
        }
        val first = pack("Interfaces", live)
        val second = pack("Combined", live, late)
        val all = listOf(first, second, pack("None", refused))
        val windows = native(Side(objects))
        val previews = ArrayList<List<Pack>>()
        val found = ArrayList<WindowVerdicts>()
        val reading = async {
            windows.alive(all, preview = {
                assertEquals(1, windows.count(live))
                previews += it
            }) { found += it }
        }
        advanceTimeBy(500)
        assertEquals(listOf(first), previews.single())
        assertFalse(reading.isCompleted)
        assertTrue(found.isEmpty())
        val change = async { windows.change(live, "*1", mapOf("name" to "new")) }
        runCurrent()
        assertEquals(0, writes)
        assertEquals(listOf(first, second), reading.await())
        change.await()
        assertEquals(1, writes)
        assertEquals(1, previews.size)
        assertEquals(3, found.single().stands.size)
    }

    @Test
    fun aMissingTableDoesNotHideTheSettingsOfTheSameHandler() = runTest {
        val settings = spec.copy(single = true, autostart = true)
        val objects = object : NativeObjects {
            val asked = mutableListOf<Boolean>()

            override suspend fun read(spec: PackNative, limit: Int?) = listOf(row("*1", "paired"))

            override suspend fun answers(spec: PackNative): Boolean {
                asked += spec.single
                return spec.single
            }

            override fun close() = Unit
        }
        val pack = Pack(
            menu = listOf("Resources"),
            window = PackWindow("Resources", listOf(PackTab("Settings", "native/settings"), PackTab("Rows", "native/rows"))),
            paths = mapOf("native/settings" to PackPath(native = settings), "native/rows" to PackPath(native = spec)),
        )
        val windows = native(Side(objects))
        val found = ArrayList<WindowVerdicts>()
        val kept = windows.alive(listOf(pack)) { found += it }
        assertEquals(listOf("Settings"), kept.single().window.tabs.map { it.title })
        assertEquals(1, windows.count(settings))
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { windows.count(spec) }.category)
        assertEquals(2, objects.asked.size)
        val recent = decodeVerdicts(encodeVerdicts(found.single()))
        assertEquals(null, windows.recheck(listOf(pack), recent))
        assertEquals(3, objects.asked.size)
        assertTrue(objects.asked.last())
        val old = WindowVerdicts(found.single().stands, found.single().silent, 1)
        assertEquals(found.single().stands, windows.recheck(listOf(pack), old)?.stands)
        assertEquals(5, objects.asked.size)
    }

    @Test
    fun aHandlerTheRouterIgnoresLosesItsTabAndIsNotAskedAgainWhileTheChannelStays() = runTest {
        val live = other(1)
        val silent = other(2)
        val objects = object : NativeObjects {
            var reads = 0

            override suspend fun read(spec: PackNative, limit: Int?): List<Item>? {
                reads++
                return listOf(row("*1", "paired"))
            }

            override suspend fun answers(spec: PackNative) = spec !== silent

            override fun close() = Unit
        }
        fun tab(spec: PackNative) = PackTab(spec.handler.last().toString(), "native/167/${spec.handler.last()}")
        val pack = Pack(menu = listOf("Controller", "Things"), window = PackWindow("Things", listOf(tab(live), tab(silent)), selector = true), paths = mapOf(tab(live).path to PackPath(native = live), tab(silent).path to PackPath(native = silent)), hidden = true)
        val side = Side(objects)
        val windows = native(side)
        val standing = windows.alive(listOf(pack))
        assertEquals(listOf(listOf("1")), standing.map { it.window.tabs.map { tab -> tab.title } })
        assertEquals(listOf(true to true), standing.map { it.window.selector to it.hidden })
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { windows.count(silent) }.category)
        assertEquals(1, windows.count(live))
        assertEquals(1, objects.reads)
        assertEquals(1, side.opened)
    }

    @Test
    fun aCheckOfTheWindowsMadeBeforeStandsInWithoutAskingAndTheCheckAgainFindsAHandlerThatAnswersNow() = runTest {
        val live = other(1)
        val silent = other(2)
        var answering = false
        val objects = object : NativeObjects {
            var asked = 0

            override suspend fun read(spec: PackNative, limit: Int?): List<Item>? = listOf(row("*1", "paired"))

            override suspend fun answers(spec: PackNative): Boolean {
                asked++
                return spec !== silent || answering
            }

            override fun close() = Unit
        }
        fun tab(spec: PackNative) = PackTab(spec.handler.last().toString(), "native/167/${spec.handler.last()}")
        val pack = Pack(menu = listOf("Controller", "Things"), window = PackWindow("Things", listOf(tab(live), tab(silent))), paths = mapOf(tab(live).path to PackPath(native = live), tab(silent).path to PackPath(native = silent)))
        val found = ArrayList<WindowVerdicts>()
        val first = native(Side(objects)).alive(listOf(pack)) { found += it }
        assertEquals(listOf(listOf("1")), first.map { it.window.tabs.map { tab -> tab.title } })
        val kept = decodeVerdicts(encodeVerdicts(found.single()))
        assertEquals(setOf("167,2/"), kept?.silent)
        assertEquals(2, objects.asked)
        val windows = native(Side(objects))
        val again = windows.alive(listOf(pack), kept) { found += it }
        assertEquals(listOf(listOf("1")), again.map { it.window.tabs.map { tab -> tab.title } })
        assertEquals(2, objects.asked)
        assertEquals(1, found.size)
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { windows.count(silent) }.category)
        answering = true
        val reload = native(Side(objects))
        reload.alive(listOf(pack), kept)
        reload.forgetSilent()
        assertEquals(listOf("1", "2"), reload.alive(listOf(pack)).single().window.tabs.map { it.title })
        assertEquals(mapOf("167,1/" to true, "167,2/" to true), windows.recheck(listOf(pack))?.stands)
        assertEquals(1, windows.count(silent))
    }

    @Test
    fun theButtonsOfAWindowAreItsCommandsAndPressingOneGoesThroughTheChannel() = runTest {
        val buttons = PackNative(listOf(24, 2), listOf(PackNativeField("uptime", 0x1, "interval")), single = true, doits = listOf(3, 4))
        val objects = object : NativeObjects {
            val pressed = ArrayList<Pair<Int, String?>>()

            override suspend fun read(spec: PackNative, limit: Int?): List<Item>? = emptyList()

            override suspend fun act(spec: PackNative, command: Int, id: String?) {
                pressed += command to id
            }

            override fun close() = Unit
        }
        val windows = native(Side(objects))
        assertEquals(listOf("3", "4"), windows.schema(MenuPath.parse("native/24/2"), buttons).commands)
        windows.act(buttons, "3", null)
        windows.act(buttons, "4", "*A")
        assertEquals(listOf(3 to null, 4 to "*A"), objects.pressed)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { windows.act(buttons, "renew", null) }.category)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { windows.act(buttons, "7", null) }.category)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { windows.act(buttons.copy(arrayCommands = listOf(4)), "4", null) }.category)
        assertEquals(2, objects.pressed.size)
    }

    @Test
    fun aListIsEmittedAgainOnlyWhenItChangesAndTheChannelIsOpenedOnce() = runTest {
        val objects = Script(rows(row("*1", "paired")), rows(row("*1", "paired")), rows(row("*1", "lost")))
        val side = Side(objects)
        val events = native(side).list(spec).take(2).toList()
        assertEquals(listOf(ListEvent.Snapshot(listOf(row("*1", "paired"))), ListEvent.Snapshot(listOf(row("*1", "lost")))), events)
        assertEquals(1, side.opened)
        assertEquals(8291, side.port)
        assertEquals(3, objects.reads)
    }

    @Test
    fun aNativeTableKeepsTheRowsBeyondTheMirrorLimitAndFiltersItsFirstPage() = runTest {
        val first = listOf(row("*1", "paired"), row("*2", "lost"))
        val all = first + row("*3", "paired")
        val objects = object : NativeObjects {
            override suspend fun read(spec: PackNative, limit: Int?) = all.takeIf { limit == null || all.size <= limit }
            override suspend fun readTable(spec: PackNative, typeFilter: Filter?, page: suspend (List<Item>) -> Unit): List<Item> {
                assertNull(typeFilter)
                page(all.take(2))
                return all
            }
            override fun close() = Unit
        }
        val events = native(Side(objects)).list(spec.copy(most = 1), Filter.Equals("pairing-status", "paired")).take(2).toList()
        assertEquals(ListEvent.Progress(1, 0, listOf(first.first())), events.first())
        assertEquals(ListEvent.Snapshot(listOf(first.first(), all.last())), events.last())
    }

    @Test
    fun connectionsUseTheInitialSubscriptionAndFallBackWhenItIsMissing() = runTest {
        val rows = listOf(row("*1", "paired"), row("*2", "lost"), row("*3", "paired"))
        var supported = true
        val objects = object : NativeObjects {
            override suspend fun dump(spec: PackNative, expected: Int?, page: suspend (List<Item>) -> Unit): List<Item>? {
                assertEquals(null, expected)
                if (!supported) return null
                page(rows.take(2))
                page(rows.drop(2))
                return rows
            }

            override suspend fun read(spec: PackNative, limit: Int?): List<Item> {
                assertFalse(supported)
                return rows
            }

            override fun close() = Unit
        }
        val table = spec.copy(handler = listOf(20, 32))
        val flow = native(Side(objects)).list(table, Filter.Equals("pairing-status", "paired"))
        val expected = listOf(rows.first(), rows.last())
        assertEquals(
            listOf(ListEvent.Progress(1, 0, expected.take(1)), ListEvent.Progress(2, 0, expected.drop(1)), ListEvent.Snapshot(expected)),
            flow.take(3).toList(),
        )
        supported = false
        val fallback = native(Side(objects)).list(table, Filter.Equals("pairing-status", "paired"))
        assertEquals(listOf(ListEvent.Snapshot(expected)), fallback.take(1).toList())
    }

    @Test
    fun theNextWindowChoosesTheReadByTheWholeTableBeforeFiltering() = runTest {
        val calls = mutableListOf<String>()
        var size = 800
        val objects = object : NativeObjects {
            override suspend fun dump(spec: PackNative, expected: Int?, page: suspend (List<Item>) -> Unit): List<Item> {
                calls += "subscription"
                return List(size) { row("*$it", "lost") }
            }

            override suspend fun read(spec: PackNative, limit: Int?): List<Item> {
                calls += "pages"
                if (spec.handler == listOf(20L, 35L)) delay(600)
                return List(size) { row("*$it", "lost") }
            }

            override fun close() = Unit
        }
        val windows = native(Side(objects), time = testTimeSource)
        val connections = windows.list(spec.copy(handler = listOf(20, 32)), Filter.Equals("pairing-status", "paired"))
        val addresses = windows.list(spec.copy(handler = listOf(20, 35)))
        connections.take(1).toList()
        size = 3000
        connections.take(1).toList()
        connections.take(1).toList()
        size = 800
        addresses.take(1).toList()
        addresses.take(1).toList()
        assertEquals(listOf("subscription", "pages", "subscription", "pages", "subscription"), calls)
    }

    @Test
    fun slowConnectionsSuggestASubscriptionUntilTheAddressListHasItsOwnTiming() = runTest {
        val calls = mutableListOf<String>()
        val connection = spec.copy(handler = listOf(20, 32))
        val address = spec.copy(handler = listOf(20, 35))
        val objects = object : NativeObjects {
            override suspend fun dump(spec: PackNative, expected: Int?, page: suspend (List<Item>) -> Unit): List<Item>? {
                calls += "subscription"
                if (spec == address) return null
                delay(600)
                return List(3000) { row("*$it", "lost") }
            }

            override suspend fun read(spec: PackNative, limit: Int?): List<Item> {
                calls += "pages"
                return List(800) { row("*$it", "lost") }
            }

            override fun close() = Unit
        }
        val windows = native(Side(objects), time = testTimeSource)
        repeat(2) {
            windows.list(connection).take(1).toList()
            windows.list(address).take(1).toList()
        }
        assertEquals(listOf("subscription", "subscription", "pages", "subscription", "pages"), calls)
    }

    @Test
    fun theWindowOfOneRowSeesOnlyThatRow() = runTest {
        val side = Side(Script(rows(row("*1", "paired"), row("*2", "lost"))))
        val events = native(side).list(spec, Filter.Equals(".id", "*2")).take(1).toList()
        assertEquals(listOf(ListEvent.Snapshot(listOf(row("*2", "lost")))), events)
    }

    @Test
    fun theChannelOfTheSessionItselfNeedsNoServiceOfTheRouter() = runTest {
        val side = Side(Script(rows(row("*1", "paired"))), sessionPort = 18291)
        var asked = 0
        val windows = NativeWindows(side, { asked++; null }, 1.seconds)
        assertTrue(windows.usable())
        assertEquals(listOf(ListEvent.Snapshot(listOf(row("*1", "paired")))), windows.list(spec).take(1).toList())
        assertEquals(18291, side.port)
        assertEquals(0, asked)
    }

    @Test
    fun theChannelOfTheSessionItselfIsTakenAgainAsSoonAsTheSessionHasItBack() = runTest {
        var down = 3
        val side = object : NativeSide {
            override val sessionPort = 18291

            override suspend fun open(port: Int): NativeObjects {
                if (down-- > 0) throw DeviceException(ErrorCategory.ConnectionLost, "lost")
                return Script(rows(row("*1", "paired")))
            }
        }
        val windows = native(side, time = testTimeSource)
        repeat(3) { assertEquals(ErrorCategory.ConnectionLost, assertFailsWith<DeviceException> { windows.count(spec) }.category) }
        assertEquals(1, windows.count(spec))
    }

    @Test
    fun aPortThatAFirewallClosedCountsAsAServiceThatIsOff() = runTest {
        val windows = native(NativeSide { throw IllegalStateException("Connection refused: getsockopt") })
        assertEquals(null, windows.facts())
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { windows.create(spec, emptyMap()) }.category)
    }

    @Test
    fun theChannelIsOpenedAgainAfterItIsLost() = runTest {
        val broken = Script(failure(ErrorCategory.ConnectionLost))
        val side = Side(broken, Script(rows(row("*1", "paired"))))
        val windows = native(side)
        assertFailsWith<DeviceException> { windows.count(spec) }
        assertTrue(broken.closed)
        assertEquals(1, windows.count(spec))
        assertEquals(2, side.opened)
    }

    @Test
    fun aChannelThatDropsAtEveryReadIsNotOpenedAtEveryPoll() = runTest {
        val side = Router { _, _ -> throw dropped }
        val windows = native(side, time = testTimeSource)
        repeat(600) { at ->
            assertFailsWith<DeviceException> { windows.count(other(at.toLong())) }
            delay(1.seconds)
        }
        assertTrue(side.opened < 10, "${side.opened} logins for 600 polls")
    }

    @Test
    fun aReadThatDropsTheChannelAgainAfterANewLoginIsRefusedForGood() = runTest {
        val side = Router { _, _ -> throw dropped }
        val windows = native(side, time = testTimeSource)
        repeat(2) { assertEquals(ErrorCategory.ConnectionLost, assertFailsWith<DeviceException> { windows.count(spec) }.category) }
        repeat(100) {
            assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { windows.count(spec) }.category)
            delay(10.seconds)
        }
        assertEquals(2, side.opened)
    }

    @Test
    fun aWindowWhoseReadDropsTheChannelTwiceStopsReadingAndKeepsTheConsole() = runTest {
        val side = Router { _, _ -> throw dropped }
        val console = flow {
            emit(ListEvent.Snapshot(listOf(Item("*1", mapOf("identity" to "a")))))
            awaitCancellation()
        }
        val items = HashMap<String, Item>()
        val job = launch { native(side, time = testTimeSource).joined(console, spec).collect(shown(items)) }
        advanceTimeBy(10.minutes)
        runCurrent()
        assertEquals(2, side.opened)
        assertEquals(mapOf("identity" to "a"), items.getValue("*1").values)
        job.cancel()
    }

    @Test
    fun otherWindowsKeepReadingWhenOneReadIsRefused() = runTest {
        val bad = other(5)
        val side = Router { read, _ -> if (read === bad) throw dropped else listOf(row("*1", "paired")) }
        val windows = native(side, time = testTimeSource)
        assertFailsWith<DeviceException> { windows.count(bad) }
        assertEquals(1, windows.count(spec))
        assertFailsWith<DeviceException> { windows.count(bad) }
        delay(6.seconds)
        assertEquals(1, windows.count(spec))
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { windows.count(bad) }.category)
        assertEquals(3, side.opened)
    }

    @Test
    fun aChannelThatLivedLongIsOpenedAgainAtOnceEveryTime() = runTest {
        val side = Router { _, served -> if (served == 0) listOf(row("*1", "paired")) else throw dropped }
        val windows = native(side, time = testTimeSource)
        repeat(5) {
            assertEquals(1, windows.count(spec))
            delay(3.minutes)
            assertFailsWith<DeviceException> { windows.count(spec) }
        }
        assertEquals(5, side.opened)
    }

    @Test
    fun theWindowsOfOneSessionShareOneChannelAndReadAtTheSameTime() = runTest {
        val side = Router { _, _ -> listOf(row("*1", "paired")) }
        val windows = native(side, time = testTimeSource)
        val console = flow {
            emit(ListEvent.Snapshot(listOf(Item("*1", mapOf("identity" to "a")))))
            awaitCancellation()
        }
        val jobs = listOf(
            launch { windows.list(other(1)).collect { } },
            launch { windows.list(other(2)).collect { } },
            launch { windows.joined(console, other(3)).collect { } },
            launch { windows.joined(console, other(4)).collect { } },
        )
        advanceTimeBy(5.minutes)
        runCurrent()
        assertEquals(1, side.opened)
        assertEquals(4, side.overlap)
        jobs.forEach { it.cancel() }
    }

    @Test
    fun aMenuTableIsReadWholeFromItsWindowOnlyUpToTheRowsTheWindowShows() = runTest {
        val limits = ArrayList<Int?>()
        val objects = object : NativeObjects {
            override suspend fun read(spec: PackNative, limit: Int?): List<Item>? {
                limits += limit
                return listOf(row("*1", "paired"))
            }

            override fun close() = Unit
        }
        native(Side(objects)).whole(spec.copy(most = 10000))
        assertEquals(listOf<Int?>(10000), limits)
    }

    @Test
    fun aListIsReadAgainAsOftenAsItsWindowSaysButNoMoreOftenThanEachPoll() = runTest {
        var reads = 0
        val windows = native(Router { _, _ -> listOf(row("*1", "paired")).also { reads++ } }, time = testTimeSource)
        val paths = mapOf("ip/arp" to PackPath(refresh = 5000), "tool/scan" to PackPath(refresh = 100), "ip/pool" to PackPath())
        windows.keep(listOf(Pack(menu = listOf("IP"), window = PackWindow("ARP", emptyList()), paths = paths)))
        assertEquals(5.seconds, windows.refresh(MenuPath.parse("ip/arp")))
        assertEquals(1.seconds, windows.refresh(MenuPath.parse("tool/scan")))
        assertEquals(null, windows.refresh(MenuPath.parse("ip/pool")))
        val job = launch { windows.list(spec, period = 5.seconds).collect { } }
        advanceTimeBy(1.minutes)
        runCurrent()
        job.cancel()
        assertTrue(reads in 11..13, "$reads reads in a minute")
    }

    @Test
    fun aDropUnderReadsSideBySideIsChargedToNoneUntilTheReadThatMakesItDropsAlone() = runTest {
        val bad = other(5)
        val side = object : NativeSide {
            override suspend fun open(port: Int): NativeObjects {
                var dead = false
                return object : NativeObjects {
                    override suspend fun read(spec: PackNative, limit: Int?): List<Item>? {
                        delay(if (spec === bad) 50 else 100)
                        if (spec === bad) dead = true
                        if (dead) throw dropped
                        return listOf(row("*1", "paired"))
                    }

                    override fun close() = Unit
                }
            }
        }
        val windows = native(side, time = testTimeSource)
        val together = listOf(async { runCatching { windows.count(bad) } }, async { runCatching { windows.count(spec) } }).awaitAll()
        assertEquals(listOf(ErrorCategory.ConnectionLost, ErrorCategory.ConnectionLost), together.map { (it.exceptionOrNull() as DeviceException).category })
        assertEquals(1, windows.count(spec))
        repeat(2) {
            delay(1.minutes)
            assertEquals(ErrorCategory.ConnectionLost, assertFailsWith<DeviceException> { windows.count(bad) }.category)
        }
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { windows.count(bad) }.category)
        delay(1.minutes)
        assertEquals(1, windows.count(spec))
    }

    @Test
    fun aSessionThatIsClosedOpensNoChannel() = runTest {
        val side = Router { _, _ -> listOf(row("*1", "paired")) }
        val windows = native(side, time = testTimeSource)
        windows.close()
        assertEquals(ErrorCategory.ConnectionLost, assertFailsWith<DeviceException> { windows.count(spec) }.category)
        assertEquals(0, side.opened)
    }

    @Test
    fun aChannelOpenedWhileTheSessionClosesIsClosedAtOnce() = runTest {
        val channel = Script(rows(row("*1", "paired")))
        lateinit var windows: NativeWindows
        windows = native(NativeSide { windows.close(); channel }, time = testTimeSource)
        assertFailsWith<DeviceException> { windows.count(spec) }
        assertTrue(channel.closed)
    }

    @Test
    fun theFieldsOfTheChannelAreJoinedToTheElementsOfTheConsoleById() = runTest {
        val side = Side(Script(rows(row("*1", "paired"), row("*2", "pending"), row("*9", "stale"))))
        val console = Channel<ListEvent>(Channel.UNLIMITED)
        val items = HashMap<String, Item>()
        val job = launch { native(side).joined(console.receiveAsFlow(), spec).collect(shown(items)) }
        console.send(ListEvent.Snapshot(listOf(Item("*1", mapOf("identity" to "a")), Item("*2", mapOf("identity" to "b")))))
        runCurrent()
        assertEquals(mapOf("identity" to "a", "pairing-status" to "paired"), items.getValue("*1").values)
        assertEquals(mapOf("identity" to "b", "pairing-status" to "pending"), items.getValue("*2").values)
        assertEquals(setOf("*1", "*2"), items.keys)
        console.send(ListEvent.Upsert(Item("*3", mapOf("identity" to "c"))))
        runCurrent()
        assertEquals(mapOf("identity" to "c"), items.getValue("*3").values)
        console.send(ListEvent.Removed("*2"))
        runCurrent()
        assertEquals(setOf("*1", "*3"), items.keys)
        job.cancel()
    }

    @Test
    fun theOneRecordOfAWindowOfSettingsIsJoinedToTheOneRowOfTheConsoleWhateverIdsTheyHave() = runTest {
        val settings = PackNative(listOf(24, 24), listOf(PackNativeField("changelog", 4, "multilinestring", letter = "s")), single = true)
        fun said(text: String) = rows(Item("#0", mapOf("changelog" to text)))
        val console = flow {
            emit(ListEvent.Snapshot(listOf(Item("", mapOf("status" to "New version is available")))))
            awaitCancellation()
        }
        val items = HashMap<String, Item>()
        val job = launch { native(Side(Script(said("What's new in 7.1"), said("What's new in 7.2")))).joined(console, settings).collect(shown(items)) }
        runCurrent()
        assertEquals(mapOf("changelog" to "What's new in 7.1", "status" to "New version is available"), items.getValue("").values)
        advanceTimeBy(4.seconds)
        runCurrent()
        assertEquals("What's new in 7.2", items.getValue("")["changelog"])
        job.cancel()
        val one = native(Side(Script(said("What's new in 7.1")))).joined(Item("", mapOf("status" to "up to date")), settings)
        assertEquals(mapOf("changelog" to "What's new in 7.1", "status" to "up to date"), one.values)
    }

    @Test
    fun aValueThatChangesInTheChannelReachesTheElementWithoutAnEventOfTheConsole() = runTest {
        val side = Side(Script(rows(row("*1", "paired")), rows(row("*1", "lost"))))
        val console = flow {
            emit(ListEvent.Snapshot(listOf(Item("*1", mapOf("identity" to "a")))))
            awaitCancellation()
        }
        val items = HashMap<String, Item>()
        val job = launch { native(side).joined(console, spec).collect(shown(items)) }
        runCurrent()
        assertEquals("paired", items.getValue("*1")["pairing-status"])
        advanceTimeBy(4.seconds)
        runCurrent()
        assertEquals("lost", items.getValue("*1")["pairing-status"])
        assertEquals("a", items.getValue("*1")["identity"])
        job.cancel()
    }

    @Test
    fun aChannelUpdateCannotBringBackThePreviousTableDuringARead() = runTest {
        val side = Side(Script(rows(row("*1", "paired")), rows(row("*1", "lost"), row("*2", "paired"))))
        val next = Item("*2", mapOf("identity" to "b"))
        val page = ListEvent.Progress(1, 2, listOf(next))
        val console = flow {
            emit(ListEvent.Snapshot(listOf(Item("*1", mapOf("identity" to "a")))))
            delay(1.seconds)
            emit(ListEvent.Progress(0, 2))
            emit(page)
            delay(4.seconds)
            emit(ListEvent.Snapshot(listOf(next)))
            awaitCancellation()
        }
        val seen = mutableListOf<ListEvent>()
        val job = launch { native(side).joined(console, spec).toList(seen) }
        advanceTimeBy(4.seconds)
        runCurrent()
        assertEquals(page, seen.last())
        advanceTimeBy(1.seconds)
        runCurrent()
        val row = (seen.last() as ListEvent.Snapshot).items.single()
        assertEquals("*2", row.id)
        assertEquals("paired", row["pairing-status"])
        job.cancel()
    }

    @Test
    fun aLostChannelIsOpenedAgainLaterAndTheFieldsComeThen() = runTest {
        val side = Side(Script(failure(ErrorCategory.ConnectionLost)), Script(rows(row("*1", "paired"))))
        val console = flow {
            emit(ListEvent.Snapshot(listOf(Item("*1", mapOf("identity" to "a")))))
            awaitCancellation()
        }
        val items = HashMap<String, Item>()
        val job = launch { native(side).joined(console, spec).collect(shown(items)) }
        runCurrent()
        assertEquals(null, items.getValue("*1")["pairing-status"])
        advanceTimeBy(31.seconds)
        runCurrent()
        assertEquals("paired", items.getValue("*1")["pairing-status"])
        assertEquals(2, side.opened)
        job.cancel()
    }

    @Test
    fun aRouterThatDoesNotServeTheChannelLeavesTheElementsOfTheConsoleAsTheyAre() = runTest {
        val side = Side(Script(failure(ErrorCategory.Unsupported)))
        val only = ListEvent.Snapshot(listOf(Item("*1", mapOf("identity" to "a"))))
        assertEquals(listOf<ListEvent>(only), native(side).joined(flowOf(only), spec).toList())
    }

    @Test
    fun anElementIsJoinedToItsFieldsAndKeptAsItIsWhereTheChannelFails() = runTest {
        val item = Item("*1", mapOf("identity" to "a"))
        assertEquals(Item("*1", mapOf("identity" to "a", "pairing-status" to "paired")), native(Side(Script(rows(row("*1", "paired"))))).joined(item, spec))
        assertEquals(item, native(Side(Script(rows(row("*2", "paired"))))).joined(item, spec))
        assertEquals(item, native(Side(Script(failure(ErrorCategory.ConnectionLost)))).joined(item, spec))
    }

    @Test
    fun theChannelIsClosedWithTheSession() = runTest {
        val objects = Script(rows(row("*1", "paired")))
        val windows = native(Side(objects))
        windows.count(spec)
        windows.close()
        assertTrue(objects.closed)
    }

    @Test
    fun aMenuTableThatChangedUnderItsReadIsReadAgainAndOneTheChannelCannotGiveIsNone() = runTest {
        val changed = failure(ErrorCategory.MissingItem)
        val again = Script(changed, rows(row("*1", "paired")))
        assertEquals(listOf(row("*1", "paired")), native(Side(again)).mirrored(spec, 1) {})
        assertEquals(2, again.reads)
        val restless = Script(changed)
        assertEquals(null, native(Side(restless)).mirrored(spec, 1) {})
        assertEquals(3, restless.reads)
        val refusing = Script(failure(ErrorCategory.General))
        assertEquals(null, native(Side(refusing)).mirrored(spec, 1) {})
        assertEquals(1, refusing.reads)
    }

    @Test
    fun aMenuTableComesPageByPageFromTheSubscriptionAndByGetallWhereTheRouterSendsNone() = runTest {
        val pages = ArrayList<List<Item>>()
        val dumping = object : NativeObjects {
            var reads = 0

            override suspend fun read(spec: PackNative, limit: Int?): List<Item>? {
                reads++
                return listOf(row("*9", "read"))
            }

            override suspend fun dump(spec: PackNative, expected: Int?, page: suspend (List<Item>) -> Unit): List<Item>? {
                assertEquals(2, expected)
                page(listOf(row("*1", "paired")))
                page(listOf(row("*2", "lost")))
                return listOf(row("*1", "paired"), row("*2", "lost"))
            }

            override fun close() = Unit
        }
        assertEquals(listOf(row("*1", "paired"), row("*2", "lost")), native(Side(dumping)).mirrored(spec, 2) { pages += it })
        assertEquals(listOf(listOf(row("*1", "paired")), listOf(row("*2", "lost"))), pages)
        assertEquals(0, dumping.reads)
        val silent = Script(rows(row("*9", "read")))
        assertEquals(listOf(row("*9", "read")), native(Side(silent)).mirrored(spec, 1) { pages += it })
        assertEquals(1, silent.reads)
    }

    @Test
    fun aSecretOfTheWinBoxPortIsAHiddenField() = runTest {
        val spec = PackNative(listOf(13, 1), listOf(PackNativeField("password", 0x3, "string", writable = true, secret = true)), single = true, edit = true)
        assertEquals(ValueType.Secret, native(Side()).schema(MenuPath.parse("native/13/1"), spec).arguments.single().type)
    }

    @Test
    fun anUnsetBridgeAdminMacIsOmittedWithoutHidingOtherZeroAddresses() = runTest {
        val bridge = PackNative(listOf(16), listOf(
            PackNativeField("admin-mac", 1, "macaddr", optional = true),
            PackNativeField("mac-address", 2, "macaddr", optional = true),
        ))
        val zero = "00:00:00:00:00:00"
        val unset = Item("*1", mapOf("admin-mac" to zero, "mac-address" to zero))
        val chosen = Item("*2", mapOf("admin-mac" to "02:00:00:00:00:01"))
        assertEquals(listOf(Item("*1", mapOf("mac-address" to zero)), chosen), native(Side(Script(rows(unset, chosen)))).whole(bridge))
    }

    @Test
    fun optionalZeroNumbersAndMirrorIntervalsAreOmittedWhileRequiredZerosAndThoseSetByTheirKeyStay() = runTest {
        val peer = PackNative(
            listOf(20, 110),
            listOf(
                PackNativeField("name", 0xFE0010, "string", letter = "s"),
                PackNativeField("client-mtu", 0x409, "number", letter = "u", optional = true),
                PackNativeField("client-keepalive", 0x404, MIRROR_TIME, letter = "u", optional = true),
                PackNativeField("current-endpoint-port", 0x3F8, "number", letter = "u", optional = false),
                PackNativeField("cost", 0x2C7204, "number", letter = "u", optional = true, keyed = true),
            ),
        )
        val unset = Item("*1", mapOf("name" to "p1", "client-mtu" to "0", "client-keepalive" to "0", "current-endpoint-port" to "0", "cost" to "0"))
        val chosen = Item("*2", mapOf("name" to "p2", "client-mtu" to "1380", "client-keepalive" to "25", "current-endpoint-port" to "51820"))
        val read = native(Side(Script(rows(unset, chosen)))).whole(peer)
        assertEquals(
            listOf(
                Item("*1", mapOf("name" to "p1", "current-endpoint-port" to "0", "cost" to "0")),
                Item("*2", mapOf("name" to "p2", "client-mtu" to "1380", "client-keepalive" to "25", "current-endpoint-port" to "51820")),
            ),
            read,
        )
    }

    @Test
    fun aListOfAWindowReadsAgainAtOnceAfterATouch() = runTest {
        val nat = PackNative(listOf(20, 5), listOf(PackNativeField("comment", 0xFE0009, "string", letter = "s")), move = true)
        val first = listOf(Item("*1", mapOf("comment" to "a")), Item("*2", mapOf("comment" to "b")))
        val second = listOf(Item("*2", mapOf("comment" to "b")), Item("*1", mapOf("comment" to "a")))
        val windows = native(Side(Script(rows(*first.toTypedArray()), rows(*second.toTypedArray()))))
        val touched = MutableStateFlow<Map<String, Int>>(emptyMap())
        val seen = mutableListOf<List<Item>>()
        val job = launch {
            windows.list(nat, period = 10.seconds, touched = touched, key = "nat").collect { event ->
                if (event is ListEvent.Snapshot) seen += event.items
            }
        }
        runCurrent()
        assertEquals(listOf(first), seen)
        touched.value = mapOf("nat" to 1)
        runCurrent()
        assertEquals(listOf(first, second), seen)
        job.cancel()
    }
}
