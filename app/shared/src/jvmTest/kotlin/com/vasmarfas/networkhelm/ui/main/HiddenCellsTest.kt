package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackCondition
import com.vasmarfas.networkhelm.packs.PackForm
import com.vasmarfas.networkhelm.packs.PackFormTab
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.PackTab
import com.vasmarfas.networkhelm.packs.PackWindow
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class HiddenCellsTest {

    private val fields = listOf("name", "type", "address", "forward-to")

    private val dns = Pack(
        menu = listOf("DNS Static"),
        window = PackWindow("DNS Static", listOf(PackTab("Static", "ip/dns/static"))),
        paths = mapOf("ip/dns/static" to PackPath(columns = fields, form = "static")),
        forms = mapOf(
            "static" to PackForm(
                tabs = listOf(PackFormTab("General", fields)),
                only = listOf(
                    PackCondition(listOf("address"), mapOf("type" to listOf("", "A", "AAAA")), hide = true),
                    PackCondition(listOf("forward-to"), mapOf("type" to listOf("FWD")), hide = true),
                ),
            ),
        ),
    )

    private val schema = MenuSchema(
        MenuPath.parse("ip/dns/static"), NodeKind.List, emptyList(), listOf("add", "print", "remove", "set"),
        fields.map { Argument(it, ValueType.Text()) },
    )

    @Test
    fun aCellTheFormHidesForItsRowStaysEmpty() = runDesktopComposeUiTest(1000, 620) {
        Locale.setDefault(Locale.ENGLISH)
        val rows = listOf(
            Item("*1", mapOf("name" to "my.example.com", "type" to "A", "address" to "192.0.2.151", "forward-to" to "tun.dns")),
            Item("*2", mapOf("name" to "example.com", "address" to "192.0.2.152", "forward-to" to "tun.dns")),
            Item("*3", mapOf("name" to "corp", "type" to "FWD", "address" to "192.0.2.9", "forward-to" to "tun.dns")),
        )
        val router = FakeRouter(mapOf("ip/dns/static" to rows), schemas = mapOf("ip/dns/static" to schema))
        val storage = MemoryStorage()
        val tab = RouterTab(router, "192.0.2.1", listOf(dns), storage, TableLayouts(storage))
        setContent { NetworkHelmTheme(dark = true) { MainScreen(tab, onDisconnect = {}) } }
        tab.open(MenuEntry("DNS Static", "ip/dns/static"))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("corp")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodes(hasText("tun.dns")).fetchSemanticsNodes().size, "forward-to stays only in the row of type FWD")
        assertEquals(2, onAllNodes(hasText("192.0.2.15", substring = true)).fetchSemanticsNodes().size, "an entry without a type is of type A")
        assertEquals(0, onAllNodes(hasText("192.0.2.9")).fetchSemanticsNodes().size)
    }
}
