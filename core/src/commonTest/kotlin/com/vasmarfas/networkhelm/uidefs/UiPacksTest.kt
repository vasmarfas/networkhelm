package com.vasmarfas.networkhelm.uidefs

import com.vasmarfas.networkhelm.model.ABOUT
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.NATIVE_NO_KEY
import com.vasmarfas.networkhelm.packs.PRESENCE
import com.vasmarfas.networkhelm.packs.PackCondition
import com.vasmarfas.networkhelm.packs.PackLookup
import com.vasmarfas.networkhelm.packs.PackNativeRef
import com.vasmarfas.networkhelm.packs.PackNativeRows
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.packs.withTablesAsTabs
import com.vasmarfas.networkhelm.packs.worded
import com.vasmarfas.networkhelm.session.RouterFacts
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UiPacksTest {

    private class Router(val menus: Map<String, Pair<UiMembers, List<String>>>) : UiSchema {
        override suspend fun members(path: MenuPath) = menus[path.toString()]?.first

        override suspend fun properties(path: MenuPath) = menus[path.toString()]?.second.orEmpty()
    }

    private fun members(menus: String = "", commands: String = "") = UiMembers(menus.split(' ').filter { it.isNotEmpty() }, commands.split(' ').filter { it.isNotEmpty() })

    private val router = Router(
        mapOf(
            "" to (members("ip cmr user") to emptyList()),
            "ip" to (members("gadget pool") to emptyList()),
            "ip/gadget" to (members("option", "print set add get renew") to listOf("name", "use-peer-dns", "allow-reconfigure", "address", "state", "disabled", "dynamic")),
            "ip/gadget/option" to (members("", "print set add get") to listOf("name", "code")),
            "cmr" to (members("device alert", "print set get") to listOf("enabled", "pairing-requirement")),
            "cmr/device" to (members("", "print set get") to listOf("identity", "board", "version")),
            "cmr/alert" to (members("", "print set add get") to listOf("name", "severity")),
            "user" to (members("", "print set add get") to listOf("name", "group")),
        ),
    )

    private fun entries(text: String) = uiNodes(parseJg(text))

    @Test
    fun resourcesOpenRpsUnderIrqOnlyWhereTheRouterHasIt() = runTest {
        val source = entries("[{name:'Resources',group:'System',c:[" +
            "{type:'item',title:'Resources',path:[24,2],ro:1,c:[{type:'kbytes',name:'Free Memory',id:'u3'}]}," +
            "{type:'map',title:'RPS',path:[20,58],nonaddable:1,pred:{type:'syscap',value:108},c:[" +
            "{type:'enm',name:'Interface',id:'ufe0001',width:120},{type:'enable'}]}]}]")
        val facts = RouterFacts(capabilities = listOf(0, 0, 0, 4096))
        val pack = uiWindowPacks(source, facts).single()
        val path = pack.window.tabs.single().path
        assertEquals(listOf("free-memory"), pack.forms.getValue(path).tabs.single().fields)
        val rps = pack.paths.getValue(path).links.single()
        assertEquals("RPS", rps.title)
        assertEquals(listOf(path, rps.path), pack.withTablesAsTabs().window.tabs.map { it.path })
        val native = assertNotNull(pack.paths.getValue(rps.path).native)
        assertFalse(native.add)
        assertFalse(native.remove)
        assertEquals(listOf("disabled"), native.fields.filter { it.writable }.map { it.name })
        assertTrue(uiWindowPacks(source, RouterFacts()).single().paths.values.single().links.isEmpty())

        val bundled = bundledPacks().values.single { "system/resource/irq/rps" in it.paths }
        val console = Router(mapOf(
            "" to (members("system") to emptyList()),
            "system" to (members("resource") to emptyList()),
            "system/resource" to (members("irq", "print") to listOf("free-memory")),
            "system/resource/irq/rps" to (members("", "print set") to listOf("interface", "disabled")),
        ))
        val described = uiPacks(source, console, mapOf("system/resources" to "system/resource"), bundled = listOf(bundled)).single()
        assertEquals("system/resource/irq/rps", described.paths.getValue("system/resource").links.single().path)
    }

    @Test
    fun aHiddenWindowDoesNotOwnTheFirstTabAndGraphsStayWithTheirOwnSection() = runTest {
        val source = entries("[{name:'Stats',selector:1,c:[" +
            "{type:'map',title:'Details',hide:1,path:[7,1],c:[{type:'number',name:'Value',id:'u1'}]}," +
            "{type:'item',title:'Status',path:[7,2],ro:1,c:[" +
            "{type:'tab',name:'Rate',inline:1},{type:'bigfixedpoint',name:'Delay',id:'q12',scale:1000}," +
            "{type:'tab',name:'Rate',inline:1},{type:'graph',name:'History',curves:[{value:'Delay'}]}," +
            "{type:'tab',name:'Empty'},{type:'graph',name:'Missing',curves:[{value:'Unknown'}]}]}]}]")
        val pack = uiWindowPacks(source, RouterFacts()).single()
        assertEquals("Status", pack.window.tabs.single().title)
        val tabs = pack.forms.getValue(pack.window.tabs.single().path).tabs
        assertEquals(listOf("Rate", "Rate"), tabs.map { it.title })
        assertTrue(tabs.all { it.inline })
        assertTrue(tabs.first().graphs.isEmpty())
        assertEquals(listOf("delay"), tabs.last().graphs.single().curves)
        val merged = routerFirst(listOf(pack), listOf(pack)).single().worded(mapOf("Rate" to "Speed"))
        assertTrue(merged.window.selector)
        val sections = merged.forms.getValue(pack.window.tabs.single().path).tabs
        assertEquals(listOf("Speed", "Speed"), sections.map { it.title })
        assertTrue(sections.all { it.inline })
        assertEquals(listOf("delay"), sections.last().graphs.single().curves)
    }

    private val gadgets = "[{name:'Gadgets',group:'IP',c:[" +
        "{name:'Gadgets',title:'Gadgets',type:'map',path:[1,1],nameval:'Name',c:[" +
        "{name:'General',type:'tab'},{name:'Name',type:'string',id:'sfe0010',width:100},{name:'Use Peer DNS',type:'bool',id:'b3',width:45},{type:'separator'}," +
        "{name:'Allow Reconfigure Messages',type:'bool',id:'b4'},{name:'Status',type:'tab'},{name:'IP Address',type:'network',id:'u6',ro:1,width:80}," +
        "{name:'Unknown Thing',type:'string',id:'s9'},{type:'doit',name:'Renew',cmd:1},{type:'statusbar',c:[{name:'State',type:'enm',id:'u5',width:70}]}]}," +
        "{name:'Gadget Option',title:'Gadget Options',type:'map',path:[1,5],c:[{name:'Name',type:'string',id:'sfe0010',width:80},{name:'Code',type:'number',id:'u1',width:50}]}]}]"

    @Test
    fun anEntryBecomesAPackWithTheTabsTheColumnsAndTheLabelsOfItsWindows() = runTest {
        val pack = uiPacks(entries(gadgets), router, emptyMap()).single()
        assertEquals(listOf("IP", "Gadgets"), pack.menu)
        assertEquals(listOf("Gadgets" to "ip/gadget", "Gadget Options" to "ip/gadget/option"), pack.window.tabs.map { it.title to it.path })
        val path = pack.paths.getValue("ip/gadget")
        assertEquals(listOf("name", "use-peer-dns", "address", "state"), path.columns)
        assertEquals(listOf("address"), path.readonly)
        assertEquals(listOf("renew"), path.actions.map { it.command })
        val form = pack.forms.getValue(path.form.orEmpty())
        assertEquals(listOf("General", "Status"), form.tabs.map { it.title })
        assertEquals(listOf("name", "use-peer-dns", "-", "allow-reconfigure"), form.tabs[0].fields)
        assertEquals(listOf("address"), form.tabs[1].fields)
        assertEquals(mapOf("allow-reconfigure" to "Allow Reconfigure Messages", "address" to "IP Address"), path.labels)
        assertEquals(listOf("name", "code"), pack.paths.getValue("ip/gadget/option").columns)
    }

    @Test
    fun dashboardBarsUseTheTotalOfTheirOwnSection() = runTest {
        val source = entries("[{name:'Controller',c:[{type:'item',title:'Dashboard',path:[167,1],ro:1,getcmd:4,c:[" +
            "{type:'tab',name:'Access Points',inline:1},{type:'X_valuebar',name:'Total',id:'u1041',maxid:'u1041'}," +
            "{type:'X_valuebar',name:'Running',id:'u1042',maxid:'u1041'}," +
            "{type:'tab',name:'Stations',inline:1},{type:'X_valuebar',name:'Open',id:'u1054',maxid:'u1050'}," +
            "{type:'X_valuebar',name:'Total',id:'u1050',maxid:'u1050'},{type:'X_valuebar',name:'Other',id:'u1055',maxid:'u1090'}]}]}]")
        val packs = uiWindowPacks(source, null)
        val path = assertNotNull(decodeUiPacks(encodeUiPacks(packs))).single().paths.values.single()
        assertEquals(mapOf("total" to "total", "running" to "total", "open" to "total-2", "total-2" to "total-2"), path.gauges)
        assertTrue("other" in path.readonly)
    }

    @Test
    fun aDashboardKeepsItsTableModelsGraphsAndCounters() = runTest {
        val source = entries("[{name:'Controller',c:[" +
            "{type:'item',title:'Dashboard',path:[167,1],ro:1,getcmd:4,c:[" +
            "{type:'tab',name:'Stations',inline:1},{type:'X_valuebar',name:'Running',id:'u1042'}," +
            "{type:'table',model:{type:'map',title:'Updates',path:[167,1],ro:1,filteron:'version',autorefresh:2000,c:[" +
            "{type:'string',name:'Available Version',id:'s2115'}," +
            "{type:'cond',name:'version',c:[{on:'Available Version',pred:{type:'not',pred:{type:'string',value:''}}}]}]}}," +
            "{type:'table',model:{type:'map',title:'Alerts',path:[167,5],ro:1,filteron:'triggered',c:[" +
            "{type:'tuple',name:'Devices',c:[{type:'number',name:'Devices On',id:'u2985'},{type:'number',id:'u2983'}]}," +
            "{type:'cond',name:'triggered',c:[{on:'Devices On',pred:{type:'not',pred:{type:'number',value:[0]}}}]}]}}," +
            "{type:'tab',name:'Bandwidth',inline:1},{type:'tuple',name:'Bandwidth',nonpublic:1,c:[" +
            "{type:'bigbitrate',name:'Upload',id:'q342'},{type:'bigbitrate',name:'Download',id:'q341'}]}," +
            "{type:'graphbox',graphs:[{name:'',curves:[{value:'Download'},{value:'Upload'}]}]}]}," +
            "{type:'map',title:'LLDP',path:[10,1],ro:1,filteron:'islldp',c:[" +
            "{type:'string',name:'Name',id:'s1'},{type:'number',name:'Discovered By',id:'u16',nonpublic:1}," +
            "{type:'cond',name:'islldp',c:[{on:'Discovered By',pred:{type:'bitmap',mask:2,value:2}}]}]}]}]")
        val pack = uiWindowPacks(source, null).single().withTablesAsTabs()
        assertEquals(listOf("Dashboard", "Updates", "Alerts", "LLDP"), pack.window.tabs.map { it.title })
        val (root, updates, alerts, lldp) = pack.window.tabs.map { it.path }
        val tabs = pack.forms.getValue(root).tabs
        assertEquals(listOf("running"), tabs.first().fields)
        assertEquals(listOf("download", "upload"), tabs.last().graphs.single().curves)
        assertTrue(tabs.last().fields.isEmpty())
        assertEquals(2000L, pack.paths.getValue(updates).refresh)
        assertEquals(listOf("!"), pack.paths.getValue(updates).native?.filter?.get("available-version"))
        val triggered = assertNotNull(pack.paths.getValue(alerts).native?.filter?.get("devices-on"))
        assertFalse(PackCondition.matches(triggered, "0"))
        assertFalse(PackCondition.matches(triggered, ""))
        assertTrue(PackCondition.matches(triggered, "1"))
        assertEquals(listOf("&2=2"), pack.paths.getValue(lldp).native?.filter?.get(".discovered-by"))
        assertEquals(listOf("name"), pack.forms.getValue(lldp).tabs.single().fields)
    }

    @Test
    fun aMonitorIsAReadOnlyWindowBesideTheTableOfItsHandler() = runTest {
        val source = entries("[{name:'QoS',c:[" +
            "{type:'map',title:'Ports',path:[20,51],c:[{type:'string',name:'Name',id:'s1'}]}," +
            "{type:'item',title:'QoS Monitor',path:[20,51],ro:1,getcmd:4,autorefresh:1000,c:[{type:'number',name:'Used',id:'u3'}]}," +
            "{type:'item',title:'Hidden',path:[20,51],ro:1,hide:1,getcmd:4,c:[{type:'number',name:'Used',id:'u3'}]}," +
            "{type:'item',title:'Generate',path:[153,2],ro:1,getcmd:1,c:[{type:'string',name:'ID',id:'s1'}]}]}]")
        val pack = uiWindowPacks(source, null).single()
        assertEquals(2, pack.paths.size)
        val ports = pack.paths.getValue(pack.window.tabs.single().path)
        assertFalse(assertNotNull(ports.native).monitor)
        val monitor = pack.paths.getValue(ports.links.single().path)
        val native = assertNotNull(monitor.native)
        assertTrue(native.single && native.monitor && !native.edit)
        assertEquals(1000L, monitor.refresh)
    }

    @Test
    fun automaticReadsAndRefreshIntervalsArePerWindow() = runTest {
        val source = entries("[{type:'entry',name:'Interfaces',c:[" +
            "{type:'map',title:'Interface',path:[20,0],autostart:1,autorefresh:1000,c:[{type:'string',name:'Name',id:'s1'}]}," +
            "{type:'map',title:'VTEP',path:[20,1],autorefresh:5000,c:[{type:'string',name:'Name',id:'s1'}]}]}]")
        val pack = assertNotNull(decodeUiPacks(encodeUiPacks(uiWindowPacks(source, null)))).single()
        val tables = pack.window.tabs.map { pack.paths.getValue(it.path) }
        assertEquals(listOf(true, false), tables.map { it.native?.autostart })
        assertEquals(listOf(1000L, 5000L), tables.map { it.refresh })
    }

    @Test
    fun aTableIsReadAgainAsOftenAsItsWindowSays() = runTest {
        val slow = gadgets.replace("type:'map',path:[1,1],", "type:'map',path:[1,1],autorefresh:5000,")
        val pack = uiPacks(entries(slow), router, emptyMap()).single()
        assertEquals(5000L, pack.paths.getValue("ip/gadget").refresh)
        assertNull(pack.paths.getValue("ip/gadget/option").refresh)
    }

    @Test
    fun anEnumerationTheRouterDrawsAsRadioButtonsIsNamedInTheRadiosOfItsPath() = runTest {
        val radios = gadgets.replace("{name:'Use Peer DNS',type:'bool',id:'b3',width:45}", "{name:'Use Peer DNS',type:'enm',id:'u3',radio:1,compact:1,values:{type:'static',map:['no','yes']},width:45}")
        val path = uiPacks(entries(radios), router, emptyMap()).single().paths.getValue("ip/gadget")
        assertEquals(listOf("use-peer-dns"), path.radios)
        assertEquals(emptyList(), uiPacks(entries(gadgets), router, emptyMap()).single().paths.getValue("ip/gadget").radios)
    }

    @Test
    fun aTitleThatSharesNoWordWithThePropertyItIsPairedWithGivesItNoLabel() = runTest {
        val lonely = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("gadget") to emptyList()),
                "ip/gadget" to (members("", "print set add") to listOf("name", "dscp")),
            ),
        )
        val text = "[{name:'Gadgets',group:'IP',c:[{name:'Gadgets',title:'Gadgets',type:'map',path:[1,1],c:[" +
            "{name:'Name',type:'string',id:'sfe0010',width:100},{name:'Differentiated Services',type:'number',id:'u1',width:50}]}]}]"
        val pack = uiPacks(entries(text), lonely, emptyMap()).single()
        assertEquals(listOf("name", "dscp"), pack.forms.getValue("ip/gadget").tabs.single().fields)
        assertEquals(emptyMap(), pack.paths.getValue("ip/gadget").labels)
    }

    @Test
    fun theWindowAfterOneThatIsLeftOutFindsItsOwnMenuAndNotTheMenuOfTheEntry() = runTest {
        val peers = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("gadget") to emptyList()),
                "ip/gadget" to (members("peer", "print set add") to listOf("name", "address")),
                "ip/gadget/peer" to (members("", "print set add") to listOf("name", "public-key")),
            ),
        )
        val text = "[{name:'Gadget',group:'IP',c:[" +
            "{name:'Interface',title:'Gadget',type:'map',path:[1,1],inherit:'iface',c:[{name:'Name',type:'string',id:'s1',width:100}]}," +
            "{name:'Gadget Peer',title:'Peers',type:'map',path:[1,2],c:[{name:'Name',type:'string',id:'s2',width:100},{name:'Public Key',type:'string',id:'s3',width:160}]}]}]"
        val pack = uiPacks(entries(text), peers, emptyMap()).single()
        assertEquals(listOf("Peers" to "ip/gadget/peer"), pack.window.tabs.map { it.title to it.path })
        assertEquals(listOf("name", "public-key"), pack.paths.getValue("ip/gadget/peer").columns)
    }

    @Test
    fun aListIsATabAndASettingsWindowIsAButtonOfTheTabBeforeItAndAllOthersAreButtonsOfAnEntryThatStartsWithSettings() = runTest {
        val gadgets = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("gadget") to emptyList()),
                "ip/gadget" to (members("option settings", "print set add") to listOf("name", "state")),
                "ip/gadget/option" to (members("", "print set add") to listOf("name", "code")),
                "ip/gadget/settings" to (members("", "print set") to listOf("limit", "enabled")),
            ),
        )
        val list = "{name:'Gadgets',title:'Gadgets',type:'map',path:[1,1],c:[{name:'Name',type:'string',id:'s1',width:100},{name:'State',type:'enm',id:'u2',width:60}]}"
        val settings = "{name:'Gadget Settings',title:'Settings',type:'item',path:[1,2],c:[{name:'Limit',type:'number',id:'u1'},{name:'Enabled',type:'bool',id:'b2'}]}"
        val options = "{name:'Gadget Option',title:'Options',type:'map',path:[1,5],c:[{name:'Name',type:'string',id:'s1',width:80},{name:'Code',type:'number',id:'u1',width:50}]}"
        val listFirst = uiPacks(entries("[{name:'Gadgets',group:'IP',c:[$list,$settings,$options]}]"), gadgets, emptyMap()).single()
        assertEquals(listOf("Gadgets" to "ip/gadget", "Options" to "ip/gadget/option"), listFirst.window.tabs.map { it.title to it.path })
        assertEquals(listOf("Settings" to "ip/gadget/settings"), listFirst.paths.getValue("ip/gadget").links.map { it.title to it.path })
        val settingsFirst = uiPacks(entries("[{name:'Gadgets',group:'IP',c:[${settings.replace("[1,2]", "[1,1]").replace("Limit", "Name").replace("Enabled", "State")},$options]}]"), gadgets, emptyMap()).single()
        assertEquals(listOf("Settings" to "ip/gadget"), settingsFirst.window.tabs.map { it.title to it.path })
        assertEquals(listOf("Options" to "ip/gadget/option"), settingsFirst.paths.getValue("ip/gadget").links.map { it.title to it.path })
    }

    @Test
    fun aPropertyInsideAGroupOfTheRouterIsTheFieldOfThatNameInTheTabOfTheGroupOrTheOnlyOne() = runTest {
        val wifi = Router(
            mapOf(
                "" to (members("interface") to emptyList()),
                "interface" to (members("wifi") to emptyList()),
                "interface/wifi" to (
                    members("", "print set add") to
                        listOf("name", "channel.band", "channel.frequency", "security.encryption", "security.passphrase", "security.ft-reassociation-deadline", "interworking.encryption")
                    ),
            ),
        )
        val text = "[{name:'WiFi',c:[{name:'WiFi',title:'WiFi',type:'map',path:[1,1],c:[{name:'General',type:'tab'},{name:'Name',type:'string',id:'s1'}," +
            "{name:'Channel',type:'tab'},{name:'Band',type:'opt',c:[{type:'enm',id:'u1'}]},{name:'Frequency',type:'number',id:'u2'}," +
            "{name:'Security',type:'tab'},{name:'Passphrase',type:'secret',id:'s3'},{name:'Encryption',type:'set',id:'u4'},{name:'FT Reassoc. Deadline',type:'interval',id:'u5'}," +
            "{name:'Interworking',type:'tab'},{name:'Encryption',type:'set',id:'u6'}]}]}]"
        val pack = uiPacks(entries(text), wifi, emptyMap()).single()
        val tabs = pack.forms.getValue("interface/wifi").tabs
        assertEquals(
            listOf(
                "General" to listOf("name"),
                "Channel" to listOf("channel.band", "channel.frequency"),
                "Security" to listOf("security.passphrase", "security.encryption", "security.ft-reassociation-deadline"),
                "Interworking" to listOf("interworking.encryption"),
            ),
            tabs.map { it.title to it.fields },
        )
    }

    @Test
    fun aWindowThatFitsNothingOfTheMenuOfTheEntryFindsTheMenuBesideItAndOneThatFitsNoMenuGetsNoPack() = runTest {
        val beside = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("gadget pool") to emptyList()),
                "ip/gadget" to (members("", "print set add") to listOf("name", "use-peer-dns", "address")),
                "ip/pool" to (members("", "print set add") to listOf("name", "ranges")),
            ),
        )
        val known = mapOf("ip/gadgets" to "ip/pool")
        val window = "[{name:'Gadgets',group:'IP',c:[{name:'Gadgets',title:'Gadgets',type:'map',path:[1,1],c:[" +
            "{name:'Name',type:'string',id:'sfe0010',width:100},{name:'Use Peer DNS',type:'bool',id:'b3',width:45},{name:'IP Address',type:'network',id:'u6',width:80}]}]}]"
        val pack = uiPacks(entries(window), beside, known).single()
        assertEquals(listOf("Gadgets" to "ip/gadget"), pack.window.tabs.map { it.title to it.path })
        assertEquals(listOf("name", "use-peer-dns", "address"), pack.paths.getValue("ip/gadget").columns)
        val strangers = "[{name:'Gadgets',group:'IP',c:[{name:'Gadgets',title:'Gadgets',type:'map',path:[1,1],c:[" +
            "{name:'Name',type:'string',id:'sfe0010',width:100},{name:'Alpha',type:'bool',id:'b3',width:45},{name:'Beta',type:'network',id:'u6',width:80},{name:'Gamma',type:'string',id:'s7',width:80}]}]}]"
        assertEquals(emptyList(), uiPacks(entries(strangers), beside, known))
    }

    @Test
    fun theFlagsAndOtherMenusOfEveryElementAreNotTakenForFieldsOfAWindow() = runTest {
        val pack = uiPacks(entries(gadgets), router, emptyMap()).single()
        val fields = pack.forms.getValue("ip/gadget").tabs.flatMap { it.fields }
        assertTrue("disabled" !in fields && "dynamic" !in fields, fields.toString())
    }

    @Test
    fun aSectionAndAnEntryNamedByTheMenuItHoldsFindTheirMenus() = runTest {
        val text = "[{name:'CMR Devices',dname:'Devices',section:'Controller',c:[{name:'Devices',title:'Devices',type:'map',path:[167,1],c:[" +
            "{name:'Identity',type:'string',id:'s9',width:100},{name:'Board',type:'string',id:'s6',ro:1,width:120},{name:'Version',type:'string',id:'s5',ro:1,width:70}]}]}," +
            "{name:'CMR Alerts',dname:'Alerts',section:'Controller',c:[{name:'Alerts',title:'Alerts',type:'map',path:[167,5],c:[{name:'Name',type:'string',id:'sfe0010',width:100}]}]}," +
            "{name:'CMR Settings',dname:'Settings',section:'Controller',c:[{title:'Settings',type:'item',path:[167,2],c:[{name:'Enabled',type:'bool',id:'b1'},{name:'Pairing Requirement',type:'enm',id:'u2301'}]}]}," +
            "{name:'CMR Dashboard',dname:'Dashboard',section:'Controller',c:[{name:'Dashboard',title:'Dashboard',type:'item',path:[167,1],c:[]}]}]"
        val packs = uiPacks(entries(text), router, emptyMap())
        assertEquals(
            listOf(listOf("Controller", "Devices") to "cmr/device", listOf("Controller", "Alerts") to "cmr/alert", listOf("Controller", "Settings") to "cmr"),
            packs.map { it.menu to it.window.tabs.first().path },
        )
        assertEquals(listOf("identity", "board", "version"), packs[0].paths.getValue("cmr/device").columns)
        assertEquals(listOf("enabled", "pairing-requirement"), packs[2].forms.getValue("cmr").tabs.single().fields)
    }

    @Test
    fun aPathTheBundledMenuKnowsIsTakenFromIt() = runTest {
        val text = "[{name:'Users',group:'System',c:[{name:'Users',title:'Users',type:'map',path:[9,1],c:[{name:'Name',type:'string',id:'sfe0010',width:100},{name:'Group',type:'enm',id:'u2',width:80}]}]}]"
        assertEquals(emptyList(), uiPacks(entries(text), router, emptyMap()))
        val known = uiKnownPaths(listOf(MenuEntry("System", items = listOf(MenuEntry("Users", "user")))), emptyList())
        assertEquals("user", uiPacks(entries(text), router, known).single().window.tabs.single().path)
    }

    @Test
    fun anEntryInAGroupOfItsOwnNameIsTheItemOfTheTopLevel() = runTest {
        val radios = Router(
            mapOf(
                "" to (members("interface") to emptyList()),
                "interface" to (members("wireless") to emptyList()),
                "interface/wireless" to (members("access-list", "print set") to listOf("name", "ssid")),
                "interface/wireless/access-list" to (members("", "print set add get") to listOf("mac-address", "interface", "authentication")),
            ),
        )
        val text = "[{name:'Wireless',group:'Wireless',c:[{name:'Interface',title:'WiFi Interfaces',type:'map',path:[20,0],inherit:'iface',typevalue:12,c:[]}," +
            "{name:'Access List',title:'Access List',type:'map',path:[88,2],c:[{name:'MAC Address',type:'macaddr',id:'r1',width:100},{name:'Interface',type:'string',id:'s2',width:80}," +
            "{name:'Authentication',type:'bool',id:'b3',width:45}]}]}]"
        val known = uiKnownPaths(listOf(MenuEntry("Wireless", "interface/wireless")), emptyList())
        // without a bundled window of that path, as Switch, the entry finds no menu as before
        assertEquals(emptyList(), uiPacks(entries(text), radios, known))
        val bundled = bundledPacks().values.filter { it.platform == "routeros" }
        val pack = uiPacks(entries(text), radios, known, bundled = bundled).single()
        assertEquals(listOf("Wireless", "Wireless"), pack.menu)
        assertEquals(listOf("Access List" to "interface/wireless/access-list"), pack.window.tabs.map { it.title to it.path })
        // the bundled window brings the tab of the interfaces back, which the description makes of the table of all interfaces
        val window = routerFirst(bundled, listOf(pack)).single { it.menu == listOf("Wireless") }.window
        assertEquals("WiFi Interfaces" to "interface/wireless", window.tabs.first().let { it.title to it.path })
    }

    @Test
    fun aWindowThatStandsForSeveralKindsAndAnEntryOfNoMenuGetNoPack() = runTest {
        val text = "[{name:'Gadgets',group:'IP',c:[{name:'Interface',title:'Gadget',type:'map',path:[1,1],generic:'iface',typeon:'type',c:[{name:'Name',type:'string',id:'s1',width:10}]}]}," +
            "{name:'Nothing',group:'IP',c:[{name:'Nothing',title:'Nothing',type:'map',path:[2,1],c:[{name:'Name',type:'string',id:'s1',width:10}]}]}]"
        assertEquals(emptyList(), uiPacks(entries(text), router, emptyMap()))
    }

    @Test
    fun anEntryThatDoesNotFitIsLeftOutAndTheOthersStayButALostConnectionIsNot() = runTest {
        val users = "[{name:'Users',group:'System',c:[{name:'Users',title:'Users',type:'map',path:[9,1],c:[{name:'Name',type:'string',id:'sfe0010',width:100},{name:'Group',type:'enm',id:'u2',width:80}]}]}]"
        val known = uiKnownPaths(listOf(MenuEntry("System", items = listOf(MenuEntry("Users", "user")))), emptyList())
        val both = entries(gadgets) + entries(users)
        val odd = object : UiSchema {
            override suspend fun members(path: MenuPath) = router.members(path)

            override suspend fun properties(path: MenuPath) = if (path.toString() == "ip/gadget") error("odd") else router.properties(path)
        }
        assertEquals(listOf(listOf("System", "Users")), uiPacks(both, odd, known).map { it.menu })
        val lost = object : UiSchema {
            override suspend fun members(path: MenuPath) = router.members(path)

            override suspend fun properties(path: MenuPath): List<String> = throw DeviceException(ErrorCategory.ConnectionLost, "lost")
        }
        assertFailsWith<DeviceException> { uiPacks(both, lost, known) }
    }

    @Test
    fun theFlagsAndTheToolsOfAListBecomeTheLettersOfItsRowsItsActionsAndItsLinks() = runTest {
        val tools = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("gadget") to emptyList()),
                "ip/gadget" to (members("", "print set add reboot pair run-script") to listOf("name", "state", "controller", "upgrade-available", "disabled")),
            ),
        )
        val text = "[{name:'Gadgets',group:'IP',c:[{name:'Gadgets',title:'Gadgets',type:'map',path:[7,1],c:[{type:'enable'},{name:'controller',type:'flag',id:'b1',hint:'L'}," +
            "{name:'upgrade available',type:'flag',id:'b2',hint:'U'},{name:'Name',type:'string',id:'sfe0010',width:100},{name:'State',type:'string',id:'s3',ro:1,width:80}]}," +
            "{title:'Reboot Tool',type:'doit',path:[7,1],cmd:2,confirm:'Reboot?'},{title:'Pair Tool',type:'query',path:[7,1]},{title:'Script Tool',type:'query',path:[7,1]}," +
            "{title:'Hidden Tool',type:'doit',path:[7,1],hide:1},{title:'Elsewhere Tool',type:'doit',path:[7,2]}]}]"
        val path = uiPacks(entries(text), tools, emptyMap()).single().paths.getValue("ip/gadget")
        assertEquals(listOf("disabled" to "X", "controller" to "L", "upgrade-available" to "U"), path.flags.map { it.property to it.letter })
        assertEquals(listOf("reboot" to true), path.actions.map { it.command to it.confirm })
        assertEquals(listOf("Pair Tool" to "ip/gadget/pair", "Script Tool" to "ip/gadget/run-script"), path.links.map { it.title to it.path })
    }

    @Test
    fun aButtonThatOpensAnotherEntryIsALinkToTheWindowOfThatEntry() = runTest {
        val controller = Router(
            mapOf(
                "" to (members("cmr") to emptyList()),
                "cmr" to (members("device upgrade", "print set") to emptyList()),
                "cmr/device" to (members("", "print set add") to listOf("identity")),
                "cmr/upgrade" to (members("", "print set add") to listOf("name")),
            ),
        )
        val text = "[{name:'CMR Devices',dname:'Devices',section:'Controller',c:[{name:'Devices',title:'Devices',type:'map',path:[167,1],c:[{name:'Identity',type:'string',id:'s9',width:100}," +
            "{name:'Upgrade Rules',type:'contextmenu',globalbutton:1,open:'CMR Upgrades',link:[]},{name:'Pair',type:'contextmenu',open:'CMR Devices',tab:'Pair'}]}]}," +
            "{name:'CMR Upgrades',dname:'Upgrades',section:'Controller',c:[{name:'Upgrades',title:'Upgrades',type:'map',path:[167,9],c:[{name:'Name',type:'string',id:'s1',width:100}]}]}]"
        val packs = uiPacks(entries(text), controller, emptyMap())
        assertEquals(listOf("Upgrade Rules" to "cmr/upgrade"), packs.first().paths.getValue("cmr/device").links.map { it.title to it.path })
        assertEquals(emptyList(), packs.last().paths.getValue("cmr/upgrade").links)
    }

    @Test
    fun aControllerButtonFindsItsOwnNamedQueryAndAnExplicitlyLinkedHiddenSection() = runTest {
        val source = entries("[{name:'CMR WiFi',dname:'WiFi',section:'Controller',c:[" +
            "{title:'Interfaces',type:'map',path:[167,34],ro:1,c:[{name:'Name',type:'string',id:'s1'}]}," +
            "{title:'Clients',type:'map',path:[167,35],ro:1,c:[{name:'Address',type:'macaddr',id:'r1'}," +
            "{name:'Monitor Clients',type:'contextmenu',open:'CMR WiFi',tab:'Monitor Clients',link:[]}," +
            "{name:'Wifi Logs',type:'contextmenu',open:'CMR WiFi',tab:'Wifi Logs',link:[]}," +
            "{name:'Missing',type:'contextmenu',open:'CMR WiFi',tab:'Unknown',link:[]}]}," +
            "{title:'Monitor Clients',type:'query',path:[167,42],hide:1,nonpublic:1,c:[{name:'Address',type:'macaddr',id:'r1'}]}," +
            "{title:'Wifi Logs',type:'query',path:[167,41],hide:1,nonpublic:1,c:[{name:'Message',type:'string',id:'s1'}]}]}," +
            "{name:'CMR Devices',dname:'Devices',section:'Controller',c:[{title:'Devices',type:'map',path:[167,1],c:[" +
            "{name:'Identity',type:'string',id:'s1'},{name:'Upgrade Rules',type:'contextmenu',globalbutton:1,open:'CMR Upgrades',link:[]}," +
            "{name:'Private',type:'contextmenu',globalbutton:1,hide:1,open:'Internal',link:[]}]}]}," +
            "{name:'CMR Upgrades',dname:'Upgrades',section:'Controller',nonpublic:1,c:[" +
            "{title:'Rules',type:'map',path:[167,3],c:[{name:'Name',type:'string',id:'s1'}," +
            "{name:'Show Devices',type:'contextmenu',open:'CMR Upgrades',tab:'Show Upgrade Devices',link:[{dst:'Upgrade ID'}]}]}," +
            "{title:'Show Upgrade Devices',type:'query',path:[167,3],hide:1,nonpublic:1,request:[{name:'Upgrade ID',type:'number',id:'ufe0001',nonpublic:1}]}]}," +
            "{name:'Internal',nonpublic:1,c:[{title:'Internal',type:'map',path:[167,9],c:[{name:'Name',type:'string',id:'s1'}]}]}]")
        val packs = uiWindowPacks(source, null)
        val wifi = packs.single { it.menu == listOf("Controller", "WiFi") }
        val clients = wifi.paths.getValue(wifi.window.tabs.last().path)
        val targets = clients.links.associate { it.title to it.path }
        assertEquals(setOf("Monitor Clients", "Wifi Logs"), targets.keys)
        assertTrue(targets.getValue("Monitor Clients").startsWith("native/167/42/"))
        assertTrue(targets.getValue("Wifi Logs").startsWith("native/167/41/"))
        val upgrades = packs.single { it.menu == listOf("Controller", "Upgrades") }
        assertTrue(upgrades.hidden)
        assertFalse(packs.any { "Internal" in it.menu })
        val devices = packs.single { it.menu.last() == "Devices" }.paths.values.single()
        assertEquals(upgrades.window.tabs.single().path, devices.links.single().path)
        val show = upgrades.paths.values.single().menu.single()
        assertEquals("Show Devices", show.title)
        assertEquals("id" to ".id", show.fill.single().let { it.to to it.from })
    }

    @Test
    fun aButtonFindsTheTableBehindASettingsWindowInsteadOfOpeningItsFirstTab() = runTest {
        val source = entries("[{name:'NTP Client',group:'System',c:[{title:'Servers',type:'map',path:[47,1],c:[" +
            "{name:'Name',type:'string',id:'s1'},{name:'Keys',type:'contextmenu',group:'System',open:'NTP Server',tab:'Keys',link:[]}]}]}," +
            "{name:'NTP Server',group:'System',c:[{title:'NTP Server',type:'item',path:[47,2],c:[{name:'Enabled',type:'bool',id:'b1'}]}," +
            "{name:'NTP Key',title:'Keys',type:'map',path:[47,3],c:[{name:'Key ID',type:'number',id:'u1'}]}]}]")
        val packs = uiWindowPacks(source, null)
        val client = packs.first().paths.values.single()
        val keys = packs.last().paths.keys.single { it.startsWith("native/47/3/") }
        assertEquals(keys, client.links.single().path)
        assertEquals(keys, client.menu.single().path)
    }

    @Test
    fun anInvertedFlagUsesTheOppositeTextAndTriggerTakesAllChosenRowsAtOnce() = runTest {
        val source = entries("[{name:'Upgrades',c:[{title:'Rules',type:'map',path:[167,3],c:[" +
            "{name:'Name',type:'string',id:'s1'},{name:'stale',type:'flag',id:'b2111',hint:'S',inv:1}," +
            "{name:'Trigger',type:'doit',arrayids:1,cmd:2},{name:'Inspect',type:'doit',cmd:3}]}]}]")
        val table = uiWindowPacks(source, null).single().paths.values.single()
        val native = assertNotNull(table.native)
        val flag = native.fields.single { it.name == "stale" }
        assertEquals(mapOf(0L to "true", 1L to "false"), flag.names)
        assertEquals(listOf("Trigger", "Inspect"), table.actions.map { it.title })
        assertEquals(listOf(2, 3), native.doits)
        assertEquals(listOf(2), native.arrayCommands)
        val trigger = table.actions.first()
        assertTrue(trigger.confirm)
        assertTrue(trigger.runs(emptyList()).isEmpty())
        assertEquals(listOf(mapOf("id" to "*A,*F")), trigger.runs(listOf("*A", "*F")))
        assertEquals(listOf(mapOf("id" to "*A"), mapOf("id" to "*F")), table.actions.last().runs(listOf("*A", "*F")))
    }

    @Test
    fun pairingTakesOneSelectionAndKeepsThePasswordCondition() = runTest {
        val source = entries("[{name:'CMR Devices',section:'Controller',c:[" +
            "{title:'Devices',type:'map',path:[167,1],c:[{name:'Identity',type:'string',id:'s1'}," +
            "{name:'Need Password',type:'bool',id:'b211f',hide:1,ro:1}," +
            "{name:'Pair',type:'contextmenu',open:'CMR Devices',tab:'Pair',on:'pwd',mergeobjs:1," +
            "link:[{conv:'u32_u32vector',dst:'Device ID'},{conv:'u32_u32vector',dst:'Devices'}]}," +
            "{name:'pwd',type:'cond',c:[{on:'Need Password',pred:{type:'bool',value:1}}]}]}," +
            "{title:'Pair',type:'doit',path:[167,1],cmd:1,hide:1,nonpublic:1,c:[" +
            "{name:'Device ID',type:'multinumber',id:'Ufe0001',nonpublic:1,c:[{type:'number'}]}," +
            "{name:'Username',type:'string',id:'s2401'},{name:'Password',type:'secret',id:'s2402'}," +
            "{name:'Devices',type:'multinumber',id:'Ufe0001',ro:1,c:[{type:'enm',values:{type:'dynamic',path:[167,1]}}]}]}]}]")
        val paths = uiWindowPacks(source, null).flatMap { it.paths.entries }.associate { it.key to it.value }
        val device = paths.values.single { it.native?.query == null }
        val pair = device.links.single()
        assertTrue(pair.mergeRows)
        assertEquals(listOf(mapOf(".need-password" to "true")), pair.depends)
        assertEquals("id" to ".id", pair.fill.single().let { it.to to it.from })
        assertTrue(device.menu.isEmpty())
        val window = paths.getValue(pair.path)
        assertTrue(window.confirm)
        val query = assertNotNull(window.native?.query)
        assertEquals(listOf("id"), query.required)
        assertEquals(listOf("username", "password", "id"), query.request.map { it.name })
        assertTrue(query.request.single { it.name == "password" }.secret)
        assertEquals("U", query.request.last().letter)
        assertEquals("Devices", window.labels["id"])
        assertEquals("id", query.missingTarget(mapOf("username" to "owner")))
    }

    @Test
    fun anAlertAndItsDisplayNamePassOneRowIdToTheDeviceList() = runTest {
        val source = entries("[{name:'CMR Alerts',dname:'Alerts',section:'Controller',c:[" +
            "{title:'Rules',type:'map',path:[167,5],c:[{name:'Name',type:'string',id:'s1'}," +
            "{name:'Show Devices',type:'contextmenu',open:'CMR Alerts',tab:'Show Alert Devices',autostart:1,link:[{dst:'Alert ID'},{dst:'Alert'}]}]}," +
            "{title:'Show Alert Devices',type:'query',path:[167,5],hide:1,nonpublic:1,request:[" +
            "{name:'Alert ID',type:'number',id:'ufe0001',nonpublic:1}," +
            "{name:'Alert',type:'enm',id:'ufe0001',ro:1,values:{type:'dynamic',path:[167,5]}}," +
            "{name:'On Only',type:'bool',id:'b1',def:1}]}]}]")
        val packs = withQueries(uiWindowPacks(source, null), emptyList())
        val rules = packs.single { !it.hidden }.paths.values.single()
        val link = rules.menu.single { it.title == "Show Devices" }
        assertTrue(link.autostart)
        assertEquals(listOf("id" to ".id"), link.fill.map { it.to to it.from })
        val query = assertNotNull(packs.single { it.hidden }.paths.getValue(link.path).native?.query)
        assertEquals(listOf("id"), query.required)
        assertNull(query.missingTarget(mapOf("id" to "*1")))
    }

    @Test
    fun aControllerToolWithAnUnknownRowConditionCannotFallBackToAnUnconditionalMenu() = runTest {
        val source = entries("[{name:'CMR Devices',section:'Controller',c:[" +
            "{title:'Devices',type:'map',path:[167,1],c:[{name:'Identity',type:'string',id:'s1'}," +
            "{name:'Upgrade',type:'contextmenu',open:'CMR Devices',tab:'Upgrade',on:'unknown',mergeobjs:1," +
            "link:[{conv:'u32_u32vector',dst:'Device ID'}]}]}," +
            "{title:'Upgrade',type:'query',path:[167,1],startcmd:3,hide:1,nonpublic:1,request:[" +
            "{name:'Device ID',type:'multinumber',id:'Ufe0001',nonpublic:1}]}]}]")
        val packs = withQueries(uiWindowPacks(source, null), emptyList())
        val device = packs.single { !it.hidden }.paths.values.single()
        assertTrue(device.links.isEmpty())
        assertTrue(device.menu.isEmpty())
    }

    @Test
    fun aControllerToolNeedsAnExplicitLabelEvenWhenTheLabelEditorDefaultsToAll() {
        val source = entries("[{name:'CMR Devices',section:'Controller',c:[" +
            "{title:'Reboot Tool',type:'doit',path:[167,1],cmd:2,c:[" +
            "{name:'Labels',type:'tags',id:'M2012',min:1,c:[{type:'tag',c:[" +
            "{type:'enmbools',bools:[{name:''},{name:'+',id:'b2'},{name:'-',id:'b3'}]}," +
            "{name:'Label',type:'string',id:'s0',def:'all'}]}]}]}]}]")
        val window = uiQueries(source, null).single().paths.values.single()
        assertTrue(window.confirm)
        assertNull(window.defaults["labels"])
        val query = assertNotNull(window.native?.query)
        assertEquals(listOf("labels"), query.required)
        assertEquals("labels", query.missingTarget(emptyMap()))
        assertEquals("labels", query.missingTarget(mapOf("labels" to " ")))
        assertNull(query.missingTarget(mapOf("labels" to "office")))
        val labels = query.request.single()
        assertEquals(0x2012, labels.key)
        assertEquals(listOf("Label", "+", "-"), labels.parts.map { it.name })
        assertEquals(listOf(0, 2, 3), labels.parts.map { it.key })
    }

    @Test
    fun controllerActionsMatchEitherPendingFlagAndAPresenceFlag() = runTest {
        val source = entries("[{name:'CMR Devices',section:'Controller',c:[{title:'Devices',type:'map',path:[167,1],c:[" +
            "{name:'Identity',type:'string',id:'s1'}," +
            "{name:'pending',type:'flag',id:'b211a',hint:'P'},{name:'remote pending',type:'flag',id:'b211b',hint:'p'}," +
            "{name:'connected',type:'flag',hasid:'m2112',hint:'C'},{name:'controller',type:'flag',id:'b211d',hint:'L'}," +
            "{name:'Need Password',type:'bool',id:'b211f',hide:1,ro:1}," +
            "{name:'Quick Pair',type:'doit',cmd:1,on:'pair'},{name:'Reboot',type:'doit',cmd:2,on:'online'}," +
            "{name:'pair',type:'cond',oron:'remote',c:[{on:'pending',pred:{type:'bool',value:1}},{on:'Need Password',pred:{type:'bool',value:0}}]}," +
            "{name:'remote',type:'cond',c:[{on:'remote pending',pred:{type:'bool',value:1}},{on:'Need Password',pred:{type:'bool',value:0}}]}," +
            "{name:'online',type:'cond',oron:'local',c:[{on:'connected',pred:{type:'bool',value:1}},{on:'pending',pred:{type:'bool',value:0}}]}," +
            "{name:'local',type:'cond',c:[{on:'controller',pred:{type:'bool',value:1}}]}]}]}]")
        val actions = uiWindowPacks(source, null).single().paths.values.single().actions
        assertEquals(listOf(mapOf("pending" to "true", ".need-password" to "false|"), mapOf("remote-pending" to "true", ".need-password" to "false|")), actions.first().depends)
        assertEquals(listOf(mapOf("connected" to "true", "pending" to "false|"), mapOf("controller" to "true")), actions.last().depends)
    }

    @Test
    fun aHiddenWindowGivesItsDialogItsLayoutAndNoTab() = runTest {
        val update = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("gadget") to emptyList()),
                "ip/gadget" to (members("update", "print set add") to listOf("name")),
                "ip/gadget/update" to (members("", "print set") to listOf("channel", "mode", "installed-version", "latest-version", "status")),
            ),
        )
        val text = "[{name:'Gadgets',group:'IP',c:[{name:'Gadgets',title:'Gadgets',type:'map',path:[7,1],c:[{name:'Name',type:'string',id:'sfe0010',width:100}]}," +
            "{title:'Check For Updates',type:'item',path:[7,2],hide:1,c:[{type:'autoset',c:[{name:'Channel',type:'enm',id:'u1'}]},{type:'autoset',c:[{name:'Mode',type:'enm',id:'u2'}]},{type:'separator'}," +
            "{name:'Installed Version',type:'string',id:'s1',ro:1},{name:'Latest Version',type:'string',id:'s2',ro:1}]}]}]"
        val pack = uiPacks(entries(text), update, emptyMap()).single()
        assertEquals(listOf("ip/gadget"), pack.window.tabs.map { it.path })
        val form = pack.forms.getValue("ip/gadget/update")
        assertEquals(listOf("General" to listOf("channel", "mode", "-", "installed-version", "latest-version")), form.tabs.map { it.title to it.fields })
        assertEquals(listOf("channel", "mode"), pack.paths.getValue("ip/gadget/update").autoset)
        assertNull(pack.paths.getValue("ip/gadget/update").native)
    }

    @Test
    fun theTextBoxWithoutATitleOfAWindowOfSettingsIsReadFromTheRouterAsTheChangelogAndStandsAtTheEndOfTheForm() = runTest {
        val update = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("gadget") to emptyList()),
                "ip/gadget" to (members("update", "print set add") to listOf("name")),
                "ip/gadget/update" to (members("", "print set") to listOf("channel", "installed-version", "latest-version", "status")),
            ),
        )
        val text = "[{name:'Gadgets',group:'IP',c:[{name:'Gadgets',title:'Gadgets',type:'map',path:[7,1],c:[{name:'Name',type:'string',id:'sfe0010',width:100}]}," +
            "{title:'Check For Updates',type:'item',path:[7,2],hide:1,c:[{type:'autoset',c:[{name:'Channel',type:'enm',id:'ua'}]},{type:'separator'}," +
            "{name:'Installed Version',type:'string',id:'s1',ro:1},{name:'Latest Version',type:'string',id:'s2',ro:1},{type:'separator'}," +
            "{name:'',type:'multilinestring',id:'s4',cols:40,hold:1,lines:25,ro:1},{type:'statusbar',c:[{type:'string',id:'s3'}]}]}]}]"
        val path = uiPacks(entries(text), update, emptyMap(), natively = true).single().let { it.paths.getValue("ip/gadget/update") to it.forms.getValue("ip/gadget/update") }
        val native = assertNotNull(path.first.native)
        assertEquals(listOf(7L, 2L), native.handler)
        assertTrue(native.single)
        assertEquals(listOf("changelog" to 4), native.fields.map { it.name to it.key })
        assertEquals("multilinestring", native.fields.single().kind)
        assertEquals(listOf("channel", "-", "installed-version", "latest-version", "-", "changelog"), path.second.tabs.single().fields)
        assertEquals(listOf("channel"), path.first.autoset)
        assertEquals("", path.first.labels.getValue("changelog"))
    }

    @Test
    fun theActionsOfAnEntryOnTheTableOfAListStandInThatListAndThoseOfARowInTheMenuOfTheRow() = runTest {
        val files = "[{name:'Files',c:[{name:'Cloud Backup',title:'Cloud Backup',type:'map',path:[123,2],nameval:'Name',ro:1,c:[{name:'Name',type:'string',id:'sfe0010',width:140}," +
            "{name:'Secret Download Key',type:'string',id:'s6'},{name:'Download',type:'contextmenu',link:[{dst:'id'}],open:'Files',tab:'Download Backup'}," +
            "{name:'Remove',type:'contextmenu',autostart:1,link:[{dst:'id'}],open:'Files',tab:'Remove Backup'}]}," +
            "{title:'Upload Backup',type:'action',path:[123,2],request:[{name:'Name',type:'opt',c:[{type:'string',id:'sfe0010'}]}]}," +
            "{title:'Download Backup',type:'action',path:[123,2],request:[{name:'Number',type:'string',id:'sfe0001'}]}," +
            "{title:'Remove Backup',type:'action',path:[123,2],request:[{name:'Number',type:'string',id:'sfe0001'}]}]}]"
        val packs = uiWindowPacks(entries(files), RouterFacts(board = "x86"))
        val list = packs.first { it.menu == listOf("Files") }.paths.values.single()
        assertEquals(listOf("Download" to false, "Remove" to false, "Upload Backup" to true), list.menu.map { it.title to it.global })
        val queries = packs.filter { it.hidden }.associate { it.window.title to it.window.tabs.single().path }
        assertEquals(listOf("Download Backup", "Remove Backup", "Upload Backup").map(queries::getValue), list.menu.map { it.path })
    }

    @Test
    fun theMenuOfARowOpensTheCommandWindowOfItsEntryForThatRow() = runTest {
        val container = "[{name:'Container',c:[{name:'Container',title:'Container',type:'map',path:[146,1],c:[{name:'Name',type:'string',id:'sfe0010',width:100}," +
            "{name:'Repull',type:'contextmenu',link:[{dst:'id'}],open:'Container',tab:'Repull'}]}," +
            "{title:'Repull',type:'doit',path:[146],cmd:4,hide:1,c:[{name:'id',type:'number',id:'ufe0001',nonpublic:1},{name:'File',type:'string',id:'s1'}]}]}]"
        val packs = uiWindowPacks(entries(container), RouterFacts(board = "x86"))
        val list = packs.first { it.menu == listOf("Container") }.paths.values.single()
        val repull = packs.single { it.window.title == "Repull" }
        assertEquals(listOf("Repull" to repull.window.tabs.single().path), list.menu.map { it.title to it.path })
        assertEquals(listOf("id" to ".id"), list.menu.single().fill.map { it.to to it.from })
    }

    @Test
    fun aPanelButtonOfOneRowFillsTheHiddenIdOnItsHandler() = runTest {
        val source = "[{name:'Interfaces',c:[{name:'Ethernet',title:'Ethernet',type:'map',path:[20,0],c:[{name:'Name',type:'string',id:'s1',width:80}," +
            "{name:'Power Cycle',type:'contextmenu',globalbutton:1,mergeobjs:1,open:'Interfaces',tab:'Power Cycle',link:[{dst:'Interfaces',conv:'u32_u32vector'}]}]}," +
            "{title:'Power Cycle',type:'doit',path:[20,0],hide:1,cmd:1005,multicmddst:'id',multicmdsrc:'Interfaces',c:[{name:'id',type:'number',id:'ufe0001',nonpublic:1}]}]}]"
        val packs = uiWindowPacks(entries(source), RouterFacts(board = "x86"))
        val link = packs.first { it.menu == listOf("Interfaces") }.paths.values.single().links.single()
        assertEquals(listOf("id" to ".id"), link.fill.map { it.to to it.from })
        assertTrue(!link.autostart)
    }

    @Test
    fun anActionAndACommandTakeTheHiddenIdOfTheSelectedRow() = runTest {
        val tools = "[{name:'Devices',c:[{name:'Devices',title:'Devices',type:'map',path:[20,0],c:[{name:'Name',type:'string',id:'s1',width:80}," +
            "{name:'Test',type:'contextmenu',link:[{dst:'Interface'}],open:'Devices',tab:'Test'}," +
            "{name:'Monitor',type:'contextmenu',link:[{dst:'Target',src:'Name'}],open:'Devices',tab:'Monitor'}," +
            "{name:'Install',type:'contextmenu',link:[{dst:'Dummy ID'}],open:'Devices',tab:'Install'}]}," +
            "{title:'Monitor',type:'query',path:[20,0],hide:1,startcmd:6,request:[{name:'Target',type:'number',id:'ufe0001'}]}," +
            "{title:'Test',type:'action',path:[20,0],hide:1,startcmd:4,request:[{name:'Interface',type:'enm',id:'ufe0001',nonpublic:1,values:{type:'dynamic',path:[20,0]}}]}," +
            "{title:'Install',type:'doit',path:[20,0],hide:1,cmd:5,c:[{name:'Dummy ID',type:'number',id:'ufe0001',nonpublic:1}]}]}]"
        val packs = uiWindowPacks(entries(tools), RouterFacts(board = "x86"))
        val menu = packs.first { it.menu == listOf("Devices") }.paths.values.single().menu
        assertEquals(listOf("Test", "Monitor", "Install"), menu.map { it.title })
        assertEquals(listOf("Target" to "Name"), menu[1].fill.map { it.to to it.from })
        for (link in menu.filter { it.title != "Monitor" }) {
            assertEquals(listOf("id" to ".id"), link.fill.map { it.to to it.from })
            val query = assertNotNull(packs.single { it.window.title == link.title }.paths.values.single().native?.query)
            assertEquals("id", query.request.single().name)
            assertEquals(0xfe0001, query.request.single().key)
            assertEquals(listOf("id"), query.required)
        }
    }

    @Test
    fun thePasswordOfAUserIsChangedInTheWindowThatSavesWithItsOwnCommand() = runTest {
        val users = "[{name:'Users',group:'System',c:[{name:'User',title:'Users',type:'map',path:[13,1],nameval:'Name',c:[" +
            "{name:'id',type:'number',id:'ufe0001',nonpublic:1,ro:1},{name:'Name',type:'string',id:'s1',width:70}," +
            "{name:'Password...',type:'contextmenu',autostart:1,group:'System',link:[{dst:'User'}],on:'exist',open:'Users',tab:'Change Password'}," +
            "{name:'Copy',type:'contextmenu',link:[{dst:'User'}],on:'new',open:'Users',tab:'Change Password'}," +
            "{name:'exist',type:'cond',hidedynamicly:1,c:[{on:'id',pred:{type:'not',pred:{type:'number',value:[0]}}}]}," +
            "{name:'new',type:'cond',hidedynamicly:1,c:[{on:'id',pred:{type:'number',value:[0]}}]}]}," +
            "{title:'Change Password',type:'item',path:[13,1],hide:1,setcmd:3,c:[{name:'User',type:'enm',id:'ufe0001',nonpublic:1,values:{type:'dynamic',path:[13,1]}}," +
            "{name:'New Password',type:'password',id:'s3'},{name:'Confirm Password',type:'password',id:'s16'}]}]}]"
        val packs = uiWindowPacks(entries(users), RouterFacts(board = "x86"))
        val change = packs.single { it.window.title == "Change Password" }
        val query = assertNotNull(change.paths.values.single().native?.query)
        assertEquals(3L, query.start)
        assertEquals(listOf("new-password", "confirm-password", "id"), query.request.map { it.name })
        assertTrue(query.request.filter { it.name != "id" }.all { it.secret })
        val list = packs.first { it.menu == listOf("System", "Users") }.paths.values.single()
        assertEquals(listOf("Password..." to change.window.tabs.single().path), list.menu.map { it.title to it.path })
        assertTrue(!list.menu.single().autostart)
        assertEquals(listOf("id" to ".id"), list.menu.single().fill.map { it.to to it.from })
        // the menu of the row opens it, so the panel has no button for it
        val links = withQueries(packs, emptyList()).first { it.menu == listOf("System", "Users") }.paths.values.single().links
        assertTrue(links.none { it.title == "Password..." || it.title == "Change Password" }, links.map { it.title }.toString())
    }

    @Test
    fun aButtonOpensTheHiddenWindowOfItsEntry() = runTest {
        val interfaces = "[{name:'Interfaces',c:[{name:'Interface List',title:'Interface List',type:'map',path:[20,91],c:[{name:'List',type:'string',id:'s1',width:100}," +
            "{name:'Lists',type:'contextmenu',autostart:1,link:[],open:'Interfaces',tab:'Interface Lists'}]}," +
            "{name:'Interface List',title:'Interface Lists',type:'map',path:[20,90],hide:1,c:[{name:'Name',type:'string',id:'sfe0010',width:150}]}," +
            "{title:'Change Password',type:'item',path:[13,1],hide:1,setcmd:3,c:[{name:'New Password',type:'password',id:'s3'}]}]}]"
        val pack = uiWindowPacks(entries(interfaces), RouterFacts(board = "x86")).single { it.menu == listOf("Interfaces") }
        assertEquals(listOf("Interface List"), pack.window.tabs.map { it.title })
        val lists = pack.paths.keys.single { pack.paths.getValue(it).native?.handler == listOf(20L, 90L) }
        assertEquals(listOf("Lists" to lists), pack.paths.getValue(pack.window.tabs.single().path).links.map { it.title to it.path })
        // a window that saves with a command of its own is no form the client can save
        assertTrue(pack.paths.values.none { it.native?.handler == listOf(13L, 1L) })
    }

    @Test
    fun aTableThatShowsSoManyRowsAtMostIsReadOverTheWinBoxPortUpToThem() = runTest {
        val firewall = "[{name:'Firewall',group:'IP',c:[{name:'Connection',title:'Connections',type:'map',path:[20,32],autorefresh:5000,maxobjs:10000,ro:1,removable:1," +
            "c:[{name:'Src. Address',type:'ipaddr',id:'u7',width:100},{name:'Dst. Address',type:'ipaddr',id:'u9',width:100}]}]}]"
        val pack = uiWindowPacks(entries(firewall), RouterFacts(board = "x86")).single { it.menu == listOf("IP", "Firewall") }
        assertEquals(listOf("Connections"), pack.window.tabs.map { it.title })
        assertEquals(10000, pack.paths.getValue(pack.window.tabs.single().path).native?.most)
    }

    private val controller = Router(
        mapOf(
            "" to (members("cmr") to emptyList()),
            "cmr" to (members("device", "print set get") to emptyList()),
            "cmr/device" to (members("", "print set get") to listOf("identity", "address", "board")),
        ),
    )

    private val devices = "{name:'Devices',title:'Devices',type:'map',path:[167,1],nameval:{type:'concat',first:'Identity',second:'Address',sep:'@'},c:[" +
        "{name:'Identity',type:'string',id:'s2009',width:100},{name:'Address',type:'string',id:'s200a',ro:1,width:100},{name:'Board',type:'string',id:'s6',ro:1,width:120}," +
        "{name:'Pairing Status',type:'string',id:'s211c',ro:1,width:80},{name:'Connected Time',type:'interval',id:'u2118',ro:1,width:80}," +
        "{name:'Channel',type:'enm',id:'u2503',ro:1,width:70,values:{type:'static',map:{'2':'long term','3':'stable'}}},{name:'Comment Template',type:'addr',id:'m2510',ro:1}," +
        "{name:'Active Alerts',type:'multinumber',id:'U2200',ro:1,c:[{type:'enm',values:{type:'dynamic',path:[167,5]}}]}]}"

    private val resources = "{name:'Resources',title:'Resources',type:'map',path:[167,44],ro:1,c:[" +
        "{name:'Device',type:'enm',id:'ufe0001',ro:1,width:150,values:{type:'dynamic',path:[167,1]}},{name:'CPU',type:'number',id:'u202',ro:1,width:60,postfix:'%'}," +
        "{name:'Memory',type:'bignumber',id:'q204',ro:1,width:60,postfix:'%'},{name:'HDD',type:'bignumber',id:'q206',ro:1,width:60,postfix:'%'}]}"

    private fun controllerEntry(devices: String = this.devices, resources: String = this.resources) =
        entries("[{name:'CMR Dashboard',dname:'Dashboard',section:'Controller',c:[{name:'Dashboard',title:'Dashboard',type:'item',path:[167,1],ro:1,c:[]}]}," +
            "{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices,$resources]}," +
            "{name:'CMR Alerts',dname:'Alerts',section:'Controller',c:[{name:'Rules',title:'Rules',type:'map',path:[167,5],nonpublic:1,nameval:'Name',c:[{name:'Name',type:'string',id:'sfe0010',width:100}]}]}]")

    @Test
    fun theFieldsOfAListTheConsoleDoesNotPrintAreReadByTheNativeChannelAndNamedAfterTheirTitles() = runTest {
        val pack = uiPacks(controllerEntry(), controller, emptyMap(), natively = true).single()
        val path = pack.paths.getValue("cmr/device")
        val native = assertNotNull(path.native)
        assertEquals(listOf(167L, 1L), native.handler)
        assertEquals(listOf("pairing-status", "connected-time", "channel", "comment-template", "active-alerts"), native.fields.map { it.name })
        assertEquals(listOf(0x211c, 0x2118, 0x2503, 0x2510, 0x2200), native.fields.map { it.key })
        assertEquals(listOf("string", "interval", "enm", "addr", "multinumber"), native.fields.map { it.kind })
        assertEquals(PackNativeRef(listOf(20, 0), listOf(0x10006)), native.fields[3].refers)
        assertEquals(mapOf(2L to "long term", 3L to "stable"), native.fields[2].names)
        assertEquals(PackNativeRef(listOf(167, 5), listOf(0xFE0010)), native.fields.last().refers)
        assertEquals(listOf("identity", "address", "board", "pairing-status", "connected-time", "channel"), path.columns)
        assertEquals("Pairing Status", path.labels["pairing-status"])
        assertTrue("pairing-status" in path.readonly)
    }

    @Test
    fun aListTheConsoleHasNoMenuForIsATabOfItsOwnWithTheDevicesNamedByTheirIdentity() = runTest {
        val pack = uiPacks(controllerEntry(), controller, emptyMap(), natively = true).single()
        assertEquals(listOf("Devices" to "cmr/device", "Resources" to "native/167/44"), pack.window.tabs.map { it.title to it.path })
        val native = assertNotNull(pack.paths.getValue("native/167/44").native)
        assertEquals(listOf("device", "cpu", "memory", "hdd"), native.fields.map { it.name })
        assertEquals(listOf(0xFE0001, 0x202, 0x204, 0x206), native.fields.map { it.key })
        assertEquals(PackNativeRef(listOf(167, 1), listOf(0x2009, 0x200a), "@"), native.fields.first().refers)
        assertEquals(listOf("%", "%", "%"), native.fields.drop(1).map { it.postfix })
        assertEquals(listOf("device", "cpu", "memory", "hdd"), pack.paths.getValue("native/167/44").columns)
    }

    @Test
    fun aListKeepsTheConditionOfItsRowsAndTheRowsOfItsSecondWindow() = runTest {
        fun rows(path: String, slot: String, pred: String) = "{type:'dynamic',path:[$path],pred:{type:'slot',pred:$pred,slot:'$slot'}}"
        val interfaces = "{name:'Interface',title:'Interface',type:'map',path:[20,0],nameval:'Name',c:[{name:'type',type:'number',id:'u10001',nonpublic:1},{name:'caps',type:'number',id:'u10002',nonpublic:1},{name:'Name',type:'string',id:'s10006'}]}"
        val lists = "{name:'Interface List',title:'Interface Lists',type:'map',path:[20,90],nameval:'Name',c:[{name:'Name',type:'string',id:'sfe0010'},{type:'dynamic'}]}"
        val members = "{name:'Members',title:'Members',type:'map',path:[167,9],c:[" +
            "{name:'Tunnel',type:'enm',id:'u1',values:${rows("20,0", "type", "{type:'number',value:[70]}")}}," +
            "{name:'Port',type:'enm',id:'u2',values:{type:'pair',c:[${rows("20,0", "caps", "{type:'bitmap',mask:64,value:64}")},${rows("20,90", "dynamic", "{type:'bool',value:0}")}]}}," +
            "{name:'Trunk',type:'enm',id:'u3',values:${rows("20,0", "caps", "{type:'not',pred:{type:'bitmap',mask:6,value:0}}")}}," +
            "{name:'Other',type:'enm',id:'u4',values:${rows("20,0", "colour", "{type:'number',value:[1]}")}}]}"
        val packs = uiPacks(entries("[{name:'Members',section:'Controller',c:[$members,$interfaces,$lists]}]"), controller, emptyMap(), natively = true)
        val fields = assertNotNull(packs.firstNotNullOf { it.paths["native/167/9"] }.native).fields.associate { it.name to it.refers }
        fun interfaces(only: PackNativeRows?, also: PackNativeRef? = null) = PackNativeRef(listOf(20, 0), listOf(0x10006), only = only, also = also)
        assertEquals(interfaces(PackNativeRows(0x10001, "u", listOf("70"))), fields["tunnel"])
        val still = PackNativeRef(listOf(20, 90), listOf(0xFE0010), only = PackNativeRows(0xFE0007, "b", listOf("false", "")))
        assertEquals(interfaces(PackNativeRows(0x10002, "u", listOf("&64=64")), still), fields["port"])
        assertEquals(interfaces(PackNativeRows(0x10002, "u", listOf("!&6=0|"))), fields["trunk"])
        assertEquals(interfaces(null), fields["other"], "a condition on a field the window does not describe leaves every row")
    }

    private val ports = "{name:'CMR Ports',dname:'Ports',section:'Controller',c:[{name:'Ports',title:'Ports',type:'map',path:[167,32],ro:1,c:[" +
        "{name:'running',type:'flag',id:'b8102',hint:'R'},{name:'Device',type:'enm',id:'u8110',width:200,values:{type:'dynamic',path:[167,1]}}," +
        "{name:'Interface',type:'string',id:'s8100',width:100},{name:'Rate',type:'enm',id:'u8107',width:100,values:{type:'static',map:['Unknown','10Mbps','100Mbps']}}," +
        "{name:'Bandwidth',type:'tuple',separate:1,c:[{name:'Tx',type:'bigbitrate',id:'q8104',width:100},{name:'Rx',type:'bigbitrate',id:'q8103',width:100}]}," +
        "{name:'Last Hour (In/Out)',type:'tuple',width:160,c:[{name:'',type:'bigbytes',id:'q83'},{name:'',type:'bigbytes',id:'q82'}]}]}]}"

    private fun portsEntry(ports: String = this.ports) = entries("[$ports,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]")

    @Test
    fun anEntryWithoutAMenuOfItsOwnIsReadFromTheObjectModelWhereTheRouterDoesNotHideItBehindACondition() = runTest {
        val pack = uiPacks(portsEntry(), controller, emptyMap(), natively = true).first { it.menu == listOf("Controller", "Ports") }
        assertEquals(listOf("Ports" to "native/167/32"), pack.window.tabs.map { it.title to it.path })
        val path = pack.paths.getValue("native/167/32")
        assertEquals(listOf("device", "interface", "rate", "bandwidth-tx", "bandwidth-rx", "last-hour-in", "last-hour-out"), path.columns)
        assertEquals(listOf("bandwidth-tx", "bandwidth-rx"), path.bits)
        assertEquals(listOf("last-hour-in", "last-hour-out"), path.bytes)
        assertEquals(listOf("running" to "R"), path.flags.map { it.property to it.letter })
        val native = assertNotNull(path.native)
        assertEquals(listOf(167L, 32L), native.handler)
        assertEquals(listOf(0x8110, 0x8100, 0x8107, 0x8104, 0x8103, 0x83, 0x82, 0x8102), native.fields.map { it.key })
        assertEquals(PackNativeRef(listOf(167, 1), listOf(0x2009, 0x200a), "@"), native.fields.first().refers)
        assertEquals("Bandwidth Tx", path.labels["bandwidth-tx"])
        assertTrue(uiPacks(portsEntry(), controller, emptyMap(), natively = false).none { it.menu.last() == "Ports" })
        val hidden = ports.replace("section:'Controller',", "section:'Controller',pred:{type:'syscap',value:34},")
        assertTrue(uiPacks(portsEntry(hidden), controller, emptyMap(), natively = true).none { it.menu.last() == "Ports" })
    }

    private val rules = "{name:'CMR Rules',dname:'Rules',section:'Controller',c:[{name:'Rules',title:'Rules',type:'map',path:[167,60],ro:1,c:[" +
        "{name:'Src. Address',type:'opt',id:'b1a2',c:[{type:'not',id:'bc8',c:[{type:'network',id:'u32',maskid:'u33',range:1}]}]}," +
        "{name:'Address',type:'network',id:'u1',maskid:'u3'},{name:'Prefix',type:'network6',id:'a5',maskid:'u6'}," +
        "{name:'States',type:'set',id:'u9',values:{type:'static',map:{'0':'new','1':'related'}}}," +
        "{name:'Mode',type:'enm',id:'bd',values:{type:'enumfilter',filters:[{id:0}],values:{type:'defenum',defid:0,defname:'none',values:{type:'static',map:{'1':'on'}}}}}," +
        "{name:'Counters',type:'multibignumber',id:'Q7',c:[{type:'bignumber'}]}," +
        "{name:'Code',type:'numberrange',id:'u40',highid:'u41',deflow:0,defhigh:255},{name:'Rate',type:'bigunit',id:'q50',postfix:'bps'}," +
        "{name:'Speed (Tx/Rx)',type:'tuple',postfix:'bits/s',c:[{name:'',type:'bigunit',id:'q51'},{name:'',type:'bigunit',id:'q52'}]}," +
        "{name:'Server',type:'ipaddrandport',id:'u60',portid:'u61'},{name:'Owner',type:'hyperlink',id:'u70',path:[167,1]},{name:'Hop',type:'hyperlink',id:'u71',path:[167,99]}," +
        "{name:'Hardware',type:'macnetwork',id:'r80',maskid:'r81'},{name:'Tcp Flags',type:'multitristate',id:'u90',maskid:'u91',values:{type:'static',map:{'1':'syn'}}}," +
        "{name:'Target',type:'union',single:1,c:[{type:'network',id:'u3',maskid:'u4',range:1},{type:'string',id:'s8'}]}," +
        "{name:'Old File',type:'string',id:'s1',values:{type:'dynamic',path:[72]}}]}]}"

    @Test
    fun anOptionalFieldIsReadAtTheKeyOfItsValueWithTheFlagOfItsWrapperAndTheMaskOfANetworkIsKept() = runTest {
        val pack = uiPacks(entries("[$rules,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Controller", "Rules") }
        val fields = assertNotNull(pack.paths.getValue("native/167/60").native).fields.associateBy { it.name }
        val source = fields.getValue("src-address")
        assertEquals(listOf(0x32, 0x1a2, 0x33, true, "u", 0xc8), listOf(source.key, source.flag, source.pair, source.range, source.letter, source.negation))
        assertEquals("network", source.kind)
        val address = fields.getValue("address")
        assertEquals(listOf(1, null, 3, false), listOf(address.key, address.flag, address.pair, address.range))
        assertEquals(listOf("network6", "a", 6), fields.getValue("prefix").let { listOf(it.kind, it.letter, it.pair) })
        assertEquals(mapOf(0L to "new", 1L to "related"), fields.getValue("states").names)
        assertEquals(mapOf(1L to "on", 0L to "none"), fields.getValue("mode").names)
        assertEquals(listOf("multibignumber", "Q", 7), fields.getValue("counters").let { listOf(it.kind, it.letter, it.key) })
        assertEquals(listOf(0x40, 0x41), fields.getValue("code").let { listOf(it.key, it.pair) })
        assertEquals("bps", fields.getValue("rate").postfix)
        assertEquals(listOf("bits/s", "bits/s"), listOf(fields.getValue("speed-tx").postfix, fields.getValue("speed-rx").postfix))
        assertEquals(0x61, fields.getValue("server").pair)
        assertEquals(PackNativeRef(listOf(167, 1), listOf(0x2009, 0x200a), "@"), fields.getValue("owner").refers)
        assertFalse("hop" in fields)
        assertEquals(0x81, fields.getValue("hardware").pair)
        assertEquals(listOf(0x91, mapOf(1L to "syn")), fields.getValue("tcp-flags").let { listOf(it.pair, it.names) })
        val target = fields.getValue("target")
        assertEquals(listOf("union", 3), listOf(target.kind, target.key))
        assertEquals(listOf("network" to 3, "string" to 8), target.members.map { it.kind to it.key })
        assertEquals(listOf("string", 1, null), fields.getValue("old-file").let { listOf(it.kind, it.key, it.refers) })
    }

    @Test
    fun theUnitOfATupleDoesNotReachItsPartsThatCountInBits() = runTest {
        val bits = "{name:'CMR Rules',dname:'Rules',section:'Controller',c:[{name:'Rules',title:'Rules',type:'map',path:[167,60],ro:1,c:[" +
            "{name:'Rate (Tx/Rx)',type:'tuple',postfix:'bps',c:[{name:'',type:'bigbitrate',id:'q51'},{name:'',type:'bigbitrate',id:'q52'}]}]}]}"
        val pack = uiPacks(entries("[$bits]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Controller", "Rules") }
        assertEquals(listOf(null, null), assertNotNull(pack.paths.getValue("native/167/60").native).fields.map { it.postfix })
    }

    @Test
    fun theColumnsOfSizesAndOfBigNumbersAreNamedSoThatATableWritesThemAsWinBoxDoes() = runTest {
        val sizes = "{name:'CMR Sizes',dname:'Sizes',section:'Controller',c:[{name:'Sizes',title:'Sizes',type:'map',path:[167,61],ro:1,c:[" +
            "{name:'Free',type:'kbytes',id:'u1'},{name:'Total',type:'bigbytes',id:'q2'},{name:'Packets',type:'bignumber',id:'q3'},{name:'Load',type:'decimal',id:'u4'},{name:'Count',type:'number',id:'u5'}]}]}"
        val path = uiPacks(entries("[$sizes]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Controller", "Sizes") }.paths.getValue("native/167/61")
        assertEquals(listOf("total"), path.bytes)
        assertEquals(listOf("free"), path.kibi)
        assertEquals(listOf("packets", "load"), path.groups)
    }

    @Test
    fun mangleShowsTheRateAndBurstOfEachLimitUnderItsOwnSwitch() = runTest {
        val source = entries("[{name:'Firewall',group:'IP',c:[{name:'Mangle Rule',title:'Mangle',type:'map',path:[20,7],c:[" +
            "{name:'Extra',type:'tab'},{name:'Limit',type:'group',id:'b1a0',c:[" +
            "{name:'Rate',type:'not',id:'be4',c:[{type:'tuple',sep:'/',c:[{type:'bigunit',id:'q87'},{type:'number',id:'u11'}]}]}," +
            "{name:'Burst',type:'unit',id:'u12'}]}," +
            "{name:'Dst. Limit',type:'group',id:'b1a4',c:[" +
            "{name:'Rate',type:'tuple',sep:'/',c:[{type:'unit',id:'u36'},{type:'number',id:'u39'}]}," +
            "{name:'Burst',type:'unit',id:'u37'},{name:'Expire',type:'interval',id:'u38'}]}]}]}]")
        val pack = uiWindowPacks(source, null).single()
        val path = pack.paths.values.single()
        val extra = pack.forms.values.single().tabs.single()
        val fields = assertNotNull(path.native).fields.associateBy { it.name }
        assertEquals("Extra", extra.title)
        assertEquals(listOf("limit", "rate", "burst", "dst-limit", "rate-2", "burst-2", "expire"), extra.fields)
        assertEquals(listOf(0x87, 0x11), fields.getValue("rate").parts.map { it.key })
        assertEquals(listOf(0x36, 0x39), fields.getValue("rate-2").parts.map { it.key })
        assertEquals(0x12, fields.getValue("burst").key)
        assertEquals(0x37, fields.getValue("burst-2").key)
        for (name in listOf("rate", "burst")) assertEquals(listOf(mapOf("limit" to "true")), fields.getValue(name).depends)
        for (name in listOf("rate-2", "burst-2", "expire")) assertEquals(listOf(mapOf("dst-limit" to "true")), fields.getValue(name).depends)
        assertTrue(extra.fields.all { fields.getValue(it).writable })
    }

    @Test
    fun aGroupKeepsTheVisibleFieldsItsDescriptionProvides() = runTest {
        val source = entries("[{name:'Gadgets',c:[{title:'Gadgets',type:'map',path:[7,1],c:[" +
            "{name:'Limits',type:'group',id:'b1',c:[{name:'Total',type:'bigunit',id:'q2'}," +
            "{name:'Hidden',type:'unit',id:'u3',hide:1},{name:'Internal',type:'unit',id:'u4',nonpublic:1}," +
            "{name:'Script',type:'script',id:'s5'},{name:'Count',type:'number',id:'u6',ro:1}]}," +
            "{name:'Traffic',type:'tuple',c:[{name:'Tx',type:'unit',id:'u7'},{name:'Rx',type:'unit',id:'u8'}]}]}]}]")
        val pack = uiWindowPacks(source, null).single()
        val path = pack.paths.values.single()
        val fields = assertNotNull(path.native).fields.associateBy { it.name }
        assertEquals(listOf("limits", "total", "script", "count", "traffic-tx", "traffic-rx"), pack.forms.values.single().tabs.single().fields)
        assertFalse(fields.getValue("count").writable)
        assertTrue(fields.getValue("traffic-tx").depends.isEmpty())
        assertEquals(listOf(mapOf("limits" to "true")), fields.getValue("total").depends)
    }

    private val lists = "{name:'CMR Rules',dname:'Rules',section:'Controller',c:[{name:'Rules',title:'Rules',type:'map',path:[167,60],ro:1,c:[" +
        "{name:'Status',type:'numflag',id:'u5',c:{0:[ 'stopped','S' ],2:[ 'running','R' ]}},{name:'Source',type:'script',id:'s11'},{name:'Log',type:'multilinestring',id:'s12',lines:4}," +
        "{name:'Local AS',type:'as',id:'u13'},{name:'LBT',type:'group',id:'b14',c:[{name:'Listen Time',type:'number',id:'u15'}]}," +
        "{name:'Ranges',type:'multinumberrange',id:'U16',c:[{type:'numberrange',max:599,min:100}]},{name:'Communities',type:'multinumberrange',id:'U17',c:[{type:'community'}]}," +
        "{name:'Pools',type:'multinetwork',id:'U18',min:1,c:[{type:'network',range:1}]},{name:'DNS',type:'multi',id:'Mf',c:[{type:'addr'}]}," +
        "{name:'Frequency',type:'multinumber',id:'U6008',opt:1,width:100,c:[{type:'fixedpoint',inlinepostfix:1,postfix:'MHz',scale:1000,trimzeros:1}]}," +
        "{name:'Mon',type:'multinumberrange',id:'U1b',c:[{type:'tuple',sep:'-',c:[{type:'interval'},{type:'interval'}]}]}," +
        "{name:'Routes',type:'multi',id:'M93',optid:'b94',c:[{type:'tuple',sep:'dist.',separate:1,c:[{type:'union',c:[{type:'enm',id:'u16',values:{type:'dynamic',path:[167,1]}}," +
        "{type:'enm',id:'u17',values:{type:'static',map:{4294967295:'default'}}}]},{type:'opt',c:[{type:'number',id:'uf'}]}]}]}," +
        "{name:'Secrets',type:'multi',id:'M2b',c:[{type:'tuple',sep:'=',c:[{type:'string',id:'s1'},{type:'secret',id:'s2'}]}]}]}]}"

    @Test
    fun theKindsThatHoldFlagsListsAndGroupsAreReadWithTheirElementsAndLetters() = runTest {
        val pack = uiPacks(entries("[$lists,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Controller", "Rules") }
        val fields = assertNotNull(pack.paths.getValue("native/167/60").native).fields.associateBy { it.name }
        assertEquals(listOf("numflag", mapOf(0L to "S", 2L to "R")), fields.getValue("status").let { listOf(it.kind, it.names) })
        assertEquals(listOf("script", "multilinestring", "as"), listOf("source", "log", "local-as").map { fields.getValue(it).kind })
        assertEquals(listOf("group", 0x14, "number", 0x15), listOf(fields.getValue("lbt").kind, fields.getValue("lbt").key, fields.getValue("listen-time").kind, fields.getValue("listen-time").key))
        assertEquals(listOf("multinumberrange", "U"), fields.getValue("ranges").let { listOf(it.kind, it.letter) })
        assertEquals(listOf("multicommunity", "U", 0x17), fields.getValue("communities").let { listOf(it.kind, it.letter, it.key) })
        assertEquals(listOf("multiintervalrange", "-", 0x1b), fields.getValue("mon").let { listOf(it.kind, it.separator, it.key) })
        assertEquals(listOf("multinetwork", true), fields.getValue("pools").let { listOf(it.kind, it.range) })
        // the channel of CAPsMAN v1 keeps kilohertz, the element of the list says so
        assertEquals(listOf("multinumber", 1000, null), fields.getValue("frequency").let { listOf(it.kind, it.scale, it.postfix) })
        val dns = fields.getValue("dns")
        assertEquals(listOf("multi", 0xf, "M", "addr", NATIVE_NO_KEY), listOf(dns.kind, dns.key, dns.letter, dns.parts.single().kind, dns.parts.single().key))
        assertEquals(PackNativeRef(listOf(20, 0), listOf(0x10006)), dns.parts.single().refers)
        val routes = fields.getValue("routes")
        assertEquals(0x94, routes.flag)
        val tuple = routes.parts.single()
        assertEquals(listOf("tuple", "dist.", NATIVE_NO_KEY), listOf(tuple.kind, tuple.separator, tuple.key))
        assertEquals(listOf("union", "number"), tuple.parts.map { it.kind })
        assertEquals(listOf(0x16, 0x17), tuple.parts.first().members.map { it.key })
        assertEquals(PackNativeRef(listOf(167, 1), listOf(0x2009, 0x200a), "@"), tuple.parts.first().members.first().refers)
        assertNull(fields["secrets"])
    }

    @Test
    fun theAddressesOfAPoolTheServersOfAnAlertAndThoseOfDnsCanBeEdited() = runTest {
        val source = "[{name:'IP Pool',c:[{name:'IP Pool',title:'Pools',type:'map',path:[84,2],c:[{name:'Name',type:'string',id:'sa',width:100}," +
            "{name:'Addresses',type:'multinetwork',id:'Ub',min:1,width:200,c:[{type:'network',range:1}]}]}]}," +
            "{name:'Alerts',c:[{name:'Alert',title:'Alerts',type:'map',path:[43,3],c:[{name:'Valid Servers',type:'multiraw',id:'R2',width:100,c:[{type:'macaddr'}]}," +
            "{name:'Unknown Servers',type:'multiraw',id:'R5',opt:1,ro:1,width:100,c:[{type:'macaddr'}]}]}]}," +
            "{name:'DNS',c:[{title:'Settings',type:'item',path:[14,2],c:[{name:'Servers',type:'multi',id:'Ma',c:[{type:'addr',allow:'46v',req:1}]}," +
            "{name:'Dynamic Servers',type:'multi',id:'M27',opt:1,ro:1,c:[{type:'addr',allow:'46v',req:1}]}]}]}]"
        val fields = uiWindowPacks(entries(source), null).flatMap { it.paths.values }.flatMap { assertNotNull(it.native).fields }.associateBy { it.name }
        assertEquals(listOf("multinetwork", true), fields.getValue("addresses").let { listOf(it.kind, it.writable) })
        assertEquals(listOf("multimacaddr", true), fields.getValue("valid-servers").let { listOf(it.kind, it.writable) })
        assertEquals(listOf("multimacaddr", false), fields.getValue("unknown-servers").let { listOf(it.kind, it.writable) })
        assertEquals(listOf("multi", true), fields.getValue("servers").let { listOf(it.kind, it.writable) })
        assertEquals(listOf("multi", false), fields.getValue("dynamic-servers").let { listOf(it.kind, it.writable) })
    }

    @Test
    fun aFieldSetByItsKeyAloneStartsUnsetAndNotWithTheFirstNameOfItsList() = runTest {
        val source = "[{name:'OSPF',c:[{name:'Instance',title:'Instances',type:'map',path:[44,109],c:[{name:'Name',type:'string',id:'sfe0010'}," +
            "{name:'Version',type:'enm',id:'u1',def:2,values:{type:'static',map:{2:'2',3:'3'}}}," +
            "{name:'Originate Default',type:'opt',c:[{type:'enm',id:'u2',values:{type:'static',map:['always','if installed','never']}}]}," +
            "{name:'Protocol',type:'opt',id:'b3',c:[{type:'number',id:'u4'}]}]}]}]"
        val fields = assertNotNull(uiWindowPacks(entries(source), null).single().paths.values.single().native).fields.associateBy { it.name }
        assertEquals("2", fields.getValue("version").default)
        val originate = fields.getValue("originate-default")
        assertEquals(listOf(true, true, null), listOf(originate.optional, originate.keyed, originate.default))
        assertFalse(fields.getValue("protocol").keyed)
    }

    @Test
    fun anOptionalFieldKnowsTheNumberThatSaysItIsNotSet() = runTest {
        val source = "[{name:'DHCP Server',c:[{name:'DHCP Server',title:'DHCP',type:'map',path:[23,0],nameval:'Name',c:[{name:'Name',type:'string',id:'s9'}," +
            "{name:'Client MAC Limit',type:'number',id:'u1d',def:4294967295,opt:1},{name:'Option Set',type:'enm',id:'u19',def:4294967295,opt:1,values:{type:'dynamic',path:[23,0]}}," +
            "{name:'Policy VLAN',type:'number',id:'u36',def:1,opt:1,optval:4294967295},{name:'Hop Limit',type:'number',id:'u37',def:64,opt:1,optval:0}," +
            "{name:'Total Priority',type:'number',id:'u56',def:8,opt:1},{name:'Table',type:'enm',id:'u57',def:4294967295,opt:1,values:{type:'static',map:{4294967295:'default'}}}]}]}]"
        val fields = assertNotNull(uiWindowPacks(entries(source), null).single().paths.values.single().native).fields.associateBy { it.name }
        for (name in listOf("client-mac-limit", "option-set", "policy-vlan")) assertEquals(0xFFFFFFFFL, fields.getValue(name).unset, name)
        for (name in listOf("hop-limit", "total-priority", "table")) assertNull(fields.getValue(name).unset, name)
    }

    @Test
    fun theHalvesOfAPairAreEditedApartAndATupleWithoutBoxesAsOneValue() = runTest {
        val source = "[{name:'Queues',c:[{name:'Simple Queue',title:'Simple Queues',type:'map',path:[20,9],c:[{name:'Name',type:'string',id:'sfe0010'}," +
            "{name:'Max Limit',type:'tuple',postfix:'bits/s',sep:' ',separate:1,c:[{name:'Upload Max Limit',type:'bigunit',id:'qd8'},{name:'Download Max Limit',type:'bigunit',id:'q13c'}]}," +
            "{name:'Bytes',type:'tuple',sep:' ',separate:1,c:[{name:'Upload Bytes',type:'bigbytes',id:'qc8',ro:1},{name:'Download Bytes',type:'bigbytes',id:'q12c',ro:1}]}]}]}," +
            "{name:'BGP',c:[{name:'Instance',title:'Instances',type:'map',path:[44,48],c:[{name:'Name',type:'string',id:'sfe0010'}," +
            "{name:'AS',type:'opt',c:[{type:'tuple',separate:1,c:[{name:'AS',type:'opt',c:[{type:'as',id:'u5'}]},{name:'Sub AS',type:'opt',opt:1,c:[{type:'as',id:'u6'}]}]}]}]}," +
            "{name:'Template',title:'Templates',type:'map',path:[44,32],c:[{name:'Name',type:'string',id:'sfe0010'}," +
            "{name:'AS',type:'tuple',opt:1,c:[{type:'as',id:'u5'},{type:'opt',c:[{type:'as',id:'u6'}]}]}]}]}," +
            "{name:'DHCPv6 Relay',c:[{name:'DHCP Relay',title:'DHCP Relay',type:'map',path:[23,10],c:[{name:'Name',type:'string',id:'sfe0010'}," +
            "{name:'DHCP Server',type:'multi',id:'M5',c:[{type:'tuple',sep:'%',separate:1,c:[{type:'ip6addr',id:'a4'},{type:'number',id:'u3',opt:1}]}]}]}]}]"
        val windows = uiWindowPacks(entries(source), null).flatMap { it.paths.values }.map { assertNotNull(it.native) }.associate { it.handler to it.fields.associateBy { field -> field.name } }
        val queues = windows.getValue(listOf(20L, 9L))
        assertEquals(listOf(true, true, false, false), listOf("upload-max-limit", "download-max-limit", "upload-bytes", "download-bytes").map { queues.getValue(it).writable })
        for (handler in listOf(listOf(44L, 48L), listOf(44L, 32L))) {
            val number = windows.getValue(handler).getValue("as")
            assertEquals(listOf("tuple", true, listOf(false, true)), listOf(number.kind, number.writable, number.parts.map { it.optional && it.key == 6 }))
        }
        assertTrue(windows.getValue(listOf(44L, 48L)).getValue("as").keyed)
        assertTrue(windows.getValue(listOf(23L, 10L)).getValue("dhcp-server").writable)
    }

    @Test
    fun containerDevicesUseTheHiddenHardwareNameAndKeepAnUnknownDeviceId() = runTest {
        val container = "{name:'Container',c:[{name:'Container',title:'Container',type:'map',path:[146,1],c:[" +
            "{name:'Envlists',type:'string',id:'s1',width:100},{name:'Devices',type:'multi',id:'M4e',width:100,c:[" +
            "{type:'tuple',sep:':',separate:1,c:[{name:'HW Device',type:'enm',id:'ufa',values:{type:'dynamic',path:[6,2]}}," +
            "{name:'Container Dev Name',type:'string',id:'sfb',opt:1}]}]},{name:'Tag',type:'string',id:'s2',width:100}]}]}"
        val hardware = "{name:'Resources',c:[{name:'Hardware',title:'Hardware',type:'map',path:[6,2],nameval:'std_descr',ro:1,c:[" +
            "{name:'Name',type:'string',id:'s3',width:100},{name:'std_descr',type:'string',id:'sfe0009',nonpublic:1}]}]}"
        for (target in listOf(hardware, hardware.replace("type:'string',id:'sfe0009'", "type:'secret',id:'sfe0009'"), "")) {
            val source = entries(listOf(container, target).filter { it.isNotEmpty() }.joinToString(",", "[", "]"))
            val packs = uiWindowPacks(source, null)
            val path = packs.single { it.menu == listOf("Container") }.paths.values.single()
            assertEquals(listOf("envlists", "devices", "tag"), path.columns)
            assertTrue("devices" in path.readonly)
            val field = assertNotNull(path.native).fields.single { it.name == "devices" }
            assertEquals(listOf("multi", 0x4e, "M", false), listOf(field.kind, field.key, field.letter, field.writable))
            val tuple = field.parts.single()
            assertEquals(listOf("tuple", ":", false), listOf(tuple.kind, tuple.separator, tuple.writable))
            val (device, override) = tuple.parts
            assertEquals(listOf("enm", 0xfa, "u"), listOf(device.kind, device.key, device.letter))
            assertEquals(listOf("string", 0xfb, "s", true), listOf(override.kind, override.key, override.letter, override.optional))
            if (target == hardware) {
                assertEquals(PackNativeRef(listOf(6, 2), listOf(0xfe0009)), device.refers)
                val resources = packs.single { it.menu == listOf("Resources") }
                assertEquals(listOf("name"), resources.paths.values.single().native?.fields?.map { it.name })
            } else assertNull(device.refers)
        }
    }

    private val about = "{name:'Patch About',title:'Patch About',c:[{title:'Patch About',type:'item',path:[24,2],ro:1,c:[{type:'gridcell'},{name:'Patch',type:'tab',inline:1}," +
        "{name:'Author',type:'string',def:'someone'},{name:'System',type:'tab',inline:1},{name:'Uptime',type:'interval',id:'u1'},{name:'Board Name',type:'string',id:'s2c'}," +
        "{name:'Version',type:'version',id:'s16'}]}]}"

    private fun aboutEntry(about: String = this.about) = entries("[$about,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]")

    @Test
    fun aReadOnlyWindowOfSettingsWithoutAMenuInTheConsoleIsOneRecordOfTheObjectModel() = runTest {
        val pack = uiPacks(aboutEntry(), controller, emptyMap(), natively = true).first { it.menu == listOf("Patch About") }
        assertEquals(listOf("Patch About" to "native/24/2"), pack.window.tabs.map { it.title to it.path })
        val path = pack.paths.getValue("native/24/2")
        assertEquals(listOf("uptime", "board-name", "version"), path.columns)
        val native = assertNotNull(path.native)
        assertEquals(listOf(24L, 2L), native.handler)
        assertTrue(native.single)
        assertEquals(listOf(0x1, 0x2c, 0x16), native.fields.map { it.key })
        assertEquals(listOf("interval", "string", "version"), native.fields.map { it.kind })
        assertEquals("Board Name", path.labels["board-name"])
        assertTrue(uiPacks(controllerEntry(), controller, emptyMap(), natively = true).single().paths.values.none { it.native?.single == true })
    }

    @Test
    fun aWindowOfTheObjectModelKeepsTheTabsOfItsDescriptionAsTheFormOfItsRecord() = runTest {
        val pack = uiPacks(aboutEntry(), controller, emptyMap(), natively = true).first { it.menu == listOf("Patch About") }
        assertEquals("native/24/2", pack.paths.getValue("native/24/2").form)
        assertEquals(listOf("System" to listOf("uptime", "board-name", "version")), pack.forms.getValue("native/24/2").tabs.map { it.title to it.fields })
    }

    @Test
    fun aWindowOfSettingsThatNamesACommandOfItsOwnOrAConditionOrIsHiddenIsNotRead() = runTest {
        suspend fun packs(about: String) = uiPacks(aboutEntry(about), controller, emptyMap(), natively = true).filter { it.menu == listOf("Patch About") }
        assertEquals(1, packs(about).size)
        assertEquals(0, packs(about.replace("path:[24,2],", "path:[24,2],getcmd:4,")).size)
        assertEquals(0, packs(about.replace("path:[24,2],", "path:[24,2],pred:{type:'syscap',value:3},")).size)
        assertEquals(0, packs(about.replace("path:[24,2],", "path:[24,2],hide:1,")).size)
        assertEquals(0, uiPacks(aboutEntry(), controller, emptyMap(), natively = false).count { it.menu == listOf("Patch About") })
    }

    @Test
    fun aWindowOfSettingsThatIsNotReadOnlyIsWrittenThroughTheChannelInTheFieldsItsKindsAllow() = runTest {
        suspend fun packs(about: String) = uiPacks(aboutEntry(about), controller, emptyMap(), natively = true).filter { it.menu == listOf("Patch About") }
        val kept = packs(about).single().paths.getValue("native/24/2")
        assertEquals(false, assertNotNull(kept.native).edit)
        assertEquals(listOf("uptime", "board-name", "version"), kept.readonly)
        val path = packs(about.replace("path:[24,2],ro:1,", "path:[24,2],")).single().paths.getValue("native/24/2")
        val native = assertNotNull(path.native)
        assertTrue(native.single && native.edit && !native.add && !native.remove)
        assertEquals(listOf("uptime" to true, "board-name" to true, "version" to false), native.fields.map { it.name to it.writable })
        assertEquals(listOf("version"), path.readonly)
    }

    private val quickSet = "{name:'Quick Set',title:'Quick Set',c:[{title:'Quick Set',type:'item',path:[120,6],c:[{type:'gridcell'}," +
        "{name:'Mode',type:'enm',id:'u1',values:{type:'static',map:['Router','Bridge']}}," +
        "{type:'cond',name:'router',c:[{on:'Mode',pred:{type:'number',value:0}}]},{type:'cond',name:'bridge',c:[{on:'Mode',pred:{type:'number',value:1}}]}," +
        "{type:'object',on:'router',c:[{name:'IP Address',type:'ipaddr',id:'u2'}]},{type:'object',on:'bridge',c:[{name:'IP Address',type:'ipaddr',id:'u3'}]}]}]}"

    @Test
    fun fieldsOfDifferentModesThatShareATitleAreToldApartAndStandWhereTheirModeIsChosen() = runTest {
        val pack = uiPacks(entries("[$quickSet,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Quick Set") }
        val path = pack.paths.getValue("native/120/6")
        val native = assertNotNull(path.native)
        assertEquals(listOf("mode", "ip-address", "ip-address-2"), native.fields.map { it.name })
        assertEquals(listOf(0x1, 0x2, 0x3), native.fields.map { it.key })
        assertEquals(listOf(emptyList(), listOf(mapOf("mode" to "Router")), listOf(mapOf("mode" to "Bridge"))), native.fields.map { it.depends })
        assertEquals(listOf("Mode", "IP Address", "IP Address"), native.fields.map { path.labels.getValue(it.name) })
        assertEquals(listOf("mode", "ip-address", "ip-address-2"), pack.forms.getValue("native/120/6").tabs.single().fields)
    }

    @Test
    fun aReadOnlyConditionKeepsTheFieldAndDoesNotHideTheRestOfTheTab() = runTest {
        val source = entries("[{name:'Devices',c:[{title:'Device',type:'map',path:[20,1],c:[" +
            "{name:'id',type:'number',id:'ufe0001',nonpublic:1,ro:1}," +
            "{name:'Name',type:'string',id:'s1',on:'new'}," +
            "{name:'Address',type:'ipaddr',id:'u2',on:'static'}," +
            "{name:'State',type:'tab',on:'started'},{name:'Speed',type:'number',id:'u4',ro:1}," +
            "{name:'running',type:'flag',id:'b3',hint:'R'},{type:'dynamic'}," +
            "{type:'cond',name:'new',makero:1,c:[{on:'id',pred:{type:'number',value:[0]}}]}," +
            "{type:'cond',name:'static',makero:1,c:[{on:'dynamic',pred:{type:'bool',value:0}}]}," +
            "{type:'cond',name:'started',hide:1,c:[{on:'running',pred:{type:'bool',value:1}}]}]}]}]")
        val pack = uiWindowPacks(source, null).single()
        val path = pack.window.tabs.single().path
        val form = pack.forms.getValue(path)
        val fields = assertNotNull(pack.paths.getValue(path).native).fields.associateBy { it.name }
        assertEquals(listOf("name", "address"), form.tabs.first().fields)
        assertTrue(fields.getValue("address").depends.isEmpty())
        assertEquals(listOf(mapOf(".id" to "0|")), form.editWhen["name"])
        assertEquals(listOf(mapOf("dynamic" to "false|")), form.editWhen["address"])
        assertEquals(listOf(mapOf("running" to "true")), fields.getValue("speed").depends)
        assertTrue(form.only.isEmpty())
    }

    @Test
    fun aBridgePortIsAColumnReadByMacAndTheActionReadsItsHiddenSwitch() = runTest {
        val source = entries("[{name:'ARP',c:[{title:'ARP List',type:'map',path:[20,8],c:[" +
            "{name:'MAC Address',type:'macaddr',id:'r2',width:100}," +
            "{name:'Bridge Port',type:'lookup',path:[16,3],src:'MAC Address',dst:'MAC Address',val:'Interface',ro:1,width:80}," +
            "{name:'Missing',type:'lookup',path:[16,4],src:'MAC Address',dst:'MAC Address',val:'Interface',ro:1,width:80}," +
            "{name:'ready',type:'bool',id:'b3',nonpublic:1,ro:1}," +
            "{name:'Check',type:'doit',cmd:8,on:'can-check'}," +
            "{name:'can-check',type:'cond',hide:1,c:[{on:'ready',pred:{type:'bool',value:1}}]}]}]}," +
            "{name:'Bridge',c:[{title:'Hosts',type:'map',path:[16,3],ro:1,c:[" +
            "{name:'MAC Address',type:'macaddr',id:'r2',width:100},{name:'Interface',type:'enm',id:'u1',width:80}]}]}]")
        val pack = uiWindowPacks(source, null).single { it.menu.last() == "ARP" }
        val path = pack.window.tabs.single().path
        val table = pack.paths.getValue(path)
        val native = assertNotNull(table.native)
        assertEquals(listOf("mac-address", "bridge-port"), table.columns)
        assertEquals("Bridge Port", table.labels["bridge-port"])
        assertTrue("bridge-port" in table.readonly)
        assertEquals(listOf(PackLookup("bridge-port", listOf(16, 3), "mac-address", "mac-address", "interface")), native.lookups)
        assertEquals(listOf("mac-address", ".ready"), native.fields.map { it.name })
        assertEquals(listOf("mac-address"), pack.forms.getValue(path).tabs.single().fields)
        assertEquals(listOf(mapOf(".ready" to "true")), table.actions.single().depends)
    }

    @Test
    fun aReadOnlyWirelessTableCanLookUpAHostNameAndAnInvalidRowHasItsOwnFlag() = runTest {
        val source = entries("[{name:'Wireless',c:[{title:'Registration',type:'map',path:[88,1],ro:1,c:[" +
            "{name:'MAC Address',type:'macaddr',id:'r1',width:115}," +
            "{name:'Host Name',type:'lookup',path:[23,1],src:'MAC Address',dst:'Active MAC Address',val:'Active Host Name',width:120}]}]}," +
            "{name:'DHCP Server',c:[{title:'Leases',type:'map',path:[23,1],c:[" +
            "{name:'Active MAC Address',type:'macaddr',id:'r70'},{name:'Active Host Name',type:'string',id:'s73'},{type:'invalid'}]}]}]")
        val packs = uiWindowPacks(source, null)
        val clients = packs.first().paths.values.single()
        val leases = packs.last().paths.values.single()
        val lookup = assertNotNull(clients.native).lookups.single()
        assertEquals("host-name", lookup.name)
        assertEquals(listOf("mac-address", "host-name"), clients.columns)
        assertTrue("host-name" in clients.readonly)
        assertEquals(listOf("invalid" to "I"), leases.flags.map { it.property to it.letter })
        val invalid = assertNotNull(leases.native).fields.single { it.name == "invalid" }
        assertEquals(0xFE0008, invalid.key)
        assertFalse(invalid.writable)
    }

    @Test
    fun formNotesKeepTheirPositionWithoutBecomingPropertiesOfTheRouter() = runTest {
        val source = entries("[{name:'Settings',c:[{title:'Options',type:'item',path:[8,5],c:[" +
            "{name:'Choose a disk',type:'label'},{name:'Check space',type:'label'}," +
            "{name:'Internal',type:'label',nonpublic:1},{name:'Disk',type:'string',id:'s1'}," +
            "{name:'Restart required',type:'label'}]}]}]")
        val pack = uiWindowPacks(source, null).single()
        val path = pack.window.tabs.single().path
        val tab = pack.forms.getValue(path).tabs.single()
        assertEquals(listOf("disk"), tab.fields)
        assertEquals(listOf("Choose a disk", "Check space"), tab.notes["disk"])
        assertEquals(listOf("Restart required"), tab.notes[""])
        assertEquals(listOf("disk"), assertNotNull(pack.paths.getValue(path).native).fields.map { it.name })
        val worded = pack.worded(mapOf("Restart required" to "Restart"))
        assertEquals(listOf("Restart"), worded.forms.getValue(path).tabs.single().notes[""])
    }

    @Test
    fun aFieldThatAConditionAsksAboutIsReadThoughNoFormShowsIt() = runTest {
        val hidden = "{name:'Quick Set',title:'Quick Set',c:[{title:'Quick Set',type:'item',path:[120,6],c:[{type:'gridcell'}," +
            "{name:'spare',type:'bool',id:'b51',nonpublic:1,ro:1},{name:'Channel',type:'enm',id:'u52',on:'hasspare',values:{type:'static',map:['Eth1','SFP1']}}," +
            "{type:'cond',name:'hasspare',c:[{on:'spare',pred:{type:'bool',value:1}}]}]}]}"
        val pack = uiPacks(entries("[$hidden,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Quick Set") }
        val native = assertNotNull(pack.paths.getValue("native/120/6").native)
        assertEquals(listOf("channel", ".spare"), native.fields.map { it.name })
        assertEquals(listOf(emptyList(), emptyList()), native.fields.map { it.depends })
        val form = pack.forms.getValue("native/120/6")
        assertEquals(listOf("channel"), form.tabs.single().fields)
        // a condition without hide greys the field out while the other field does not hold its value
        assertEquals(listOf(listOf("channel") to mapOf(".spare" to listOf("true"))), form.only.map { it.fields to it.where })
    }

    @Test
    fun theFlagAndTheValueOfAnOptionalFieldAskedByAConditionAreOneFieldAndAPortWaitsForAProtocolThatHasPorts() = runTest {
        val rules = "{name:'CMR Rules',dname:'Rules',section:'Controller',c:[{name:'Rules',title:'Rules',type:'map',path:[167,62],c:[" +
            "{name:'tcpudp',type:'cond',c:[{on:'Protocol',pred:{type:'bool',value:1}},{on:'Protocol-Not',pred:{type:'bool',value:0}},{on:'Protocol-Num',pred:{type:'number',value:[6,17]}}]}," +
            "{name:'Protocol',type:'opt',id:'b1',c:[{name:'Protocol-Not',type:'not',id:'b2',c:[{name:'Protocol-Num',type:'number',id:'u3',values:{type:'static',map:{'1':'icmp','6':'tcp','17':'udp'}}}]}]}," +
            "{name:'Dst. Port',type:'opt',id:'b4',on:'tcpudp',c:[{type:'not',id:'b5',c:[{type:'numberrangelist',id:'U6'}]}]}," +
            "{name:'Chain',type:'string',id:'s7',def:'forward'}]}]}"
        val pack = uiPacks(entries("[$rules]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Controller", "Rules") }
        val native = assertNotNull(pack.paths.getValue("native/167/62").native)
        assertEquals(listOf("protocol", "dst-port", "chain"), native.fields.map { it.name })
        assertEquals(listOf(true, true, true), native.fields.map { it.writable })
        assertEquals(listOf(null, null, "forward"), native.fields.map { it.default })
        assertEquals(listOf(listOf("dst-port") to mapOf("protocol" to listOf("tcp", "udp"))), pack.forms.getValue("native/167/62").only.map { it.fields to it.where })
    }

    @Test
    fun aColumnThatNamesAFieldByItsTitleStaysWithTheFirstFieldOfThatTitle() = runTest {
        val rules = "{name:'CMR Rules',dname:'Rules',section:'Controller',c:[{name:'Rules',title:'Rules',type:'map',path:[167,62],ro:1,c:[" +
            "{name:'General',type:'tab'},{name:'Action',type:'enm',id:'u1',values:{type:'static',map:['accept','drop']}},{name:'Time',type:'tab'}," +
            "{name:'Action',type:'enm',id:'u2',values:{type:'static',map:['accept','drop']}},{type:'columnalias',name:'Action'}]}]}"
        val path = uiPacks(entries("[$rules]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Controller", "Rules") }.paths.getValue("native/167/62")
        val native = assertNotNull(path.native)
        assertEquals(listOf("action"), path.columns)
        assertEquals(listOf("action", "action-2"), native.fields.map { it.name })
        assertEquals(listOf("Action", "Action"), native.fields.map { path.labels.getValue(it.name) })
    }

    @Test
    fun theButtonsOfAWindowOfTheObjectModelAreActionsThatStandWhereTheirFieldsDo() = runTest {
        val buttons = "{name:'Quick Set',title:'Quick Set',c:[{title:'Quick Set',type:'item',path:[120,6],c:[{type:'gridcell'}," +
            "{name:'Mode',type:'enm',id:'u1',values:{type:'static',map:['Router','Bridge']}},{type:'cond',name:'router',c:[{on:'Mode',pred:{type:'number',value:0}}]}," +
            "{name:'Address',type:'tuple',on:'router',c:[{type:'ipaddr',id:'u30',ro:1},{type:'toolbar',c:[{name:'Renew',type:'doit',cmd:11}]}]}," +
            "{type:'toolbar',c:[{name:'Reconnect',type:'doit',cmd:13,confirm:'Sure?'}]}]}]}"
        val path = uiPacks(entries("[$buttons,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Quick Set") }.paths.getValue("native/120/6")
        assertEquals(listOf(11, 13), assertNotNull(path.native).doits)
        assertEquals(listOf("Renew" to "11", "Reconnect" to "13"), path.actions.map { it.title to it.command })
        assertEquals(listOf(listOf(mapOf("mode" to "Router")), emptyList()), path.actions.map { it.depends })
        assertEquals(listOf(false, true), path.actions.map { it.confirm })
        assertEquals(listOf(listOf("General"), listOf("General")), path.actions.map { it.tabs })
        assertEquals(listOf("address" to null, null to "address"), path.actions.map { it.beside to it.below })
    }

    @Test
    fun aCommandThatStandsInTwoPlacesIsOneButtonInEachOfThem() = runTest {
        val twice = "{name:'Quick Set',title:'Quick Set',c:[{title:'Quick Set',type:'item',path:[120,6],c:[{type:'gridcell'}," +
            "{name:'Mode',type:'enm',id:'u1',values:{type:'static',map:['Router','Bridge']}}," +
            "{type:'cond',name:'router',c:[{on:'Mode',pred:{type:'number',value:0}}]},{type:'cond',name:'bridge',c:[{on:'Mode',pred:{type:'number',value:1}}]}," +
            "{name:'Internet',type:'tab',inline:1,on:'router'},{type:'object',on:'router',c:[{name:'IP Address',type:'tuple',c:[{type:'ipaddr',id:'u30',ro:1},{type:'toolbar',c:[{name:'Renew',type:'doit',cmd:11}]}]}]}," +
            "{name:'Bridge',type:'tab',inline:1,on:'bridge'},{type:'object',on:'bridge',c:[{name:'IP Address',type:'tuple',c:[{type:'ipaddr',id:'u31',ro:1},{type:'toolbar',c:[{name:'Renew',type:'doit',cmd:11}]}]}]}]}]}"
        val path = uiPacks(entries("[$twice,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Quick Set") }.paths.getValue("native/120/6")
        assertEquals(listOf("ip-address", "ip-address-2"), path.actions.map { it.beside })
        assertEquals(listOf(listOf("Internet"), listOf("Bridge")), path.actions.map { it.tabs })
    }

    @Test
    fun theSectionsOfAWindowAreTheInlineTabsOfItsDescriptionAndItsButtonsUnderAFieldKeepThatField() = runTest {
        val settings = "{name:'Quick Set',title:'Quick Set',c:[{title:'Quick Set',type:'item',path:[120,6],c:[{type:'gridcell'},{name:'Configuration',type:'tab',inline:1}," +
            "{name:'Mode',type:'enm',id:'u1',values:{type:'static',map:['Router','Bridge']}},{name:'System',type:'tab',inline:1},{name:'Identity',type:'string',id:'s5'}," +
            "{type:'toolbar',c:[{name:'Reboot',type:'contextmenu',group:'System',open:'Reboot',tab:'Reboot'}]}]}]}"
        val known = mapOf("system/reboot" to "system/reboot")
        val pack = uiPacks(entries("[$settings,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, known, natively = true).first { it.menu == listOf("Quick Set") }
        assertEquals(listOf("Configuration" to true, "System" to true), pack.forms.getValue("native/120/6").tabs.map { it.title to it.inline })
        assertEquals(listOf(null to "identity"), pack.paths.getValue("native/120/6").links.map { it.beside to it.below })
    }

    @Test
    fun aWindowAnotherWindowOwnsIsAHiddenPackAndTheButtonThatNamesItOpensItWhereItsConditionsHold() = runTest {
        val owned = "{name:'Mapping',nonpublic:1,owner:{title:'Quick Set'},c:[{name:'Mapping',title:'Mapping',type:'map',path:[120,105],nameval:'Description'," +
            "c:[{name:'Description',type:'string',id:'sfe0009',width:150},{name:'Port',type:'number',id:'u2',width:80}]}]}"
        val settings = "{name:'Quick Set',title:'Quick Set',c:[{title:'Quick Set',type:'item',path:[120,6],c:[{type:'gridcell'},{name:'NAT',type:'bool',id:'b9'}," +
            "{type:'cond',name:'nat',c:[{on:'NAT',pred:{type:'bool',value:1}}]},{type:'toolbar',on:'nat',c:[{name:'Mapping',type:'contextmenu',open:'Mapping',tab:'Mapping'}]}]}]}"
        val packs = uiPacks(entries("[$settings,$owned,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true)
        val hidden = packs.first { it.menu == listOf("Mapping") }
        assertTrue(hidden.hidden)
        assertEquals(listOf("Mapping" to "native/120/105"), hidden.window.tabs.map { it.title to it.path })
        val link = packs.first { it.menu == listOf("Quick Set") }.paths.getValue("native/120/6").links.single()
        assertEquals(listOf("Mapping", "native/120/105", "nat"), listOf(link.title, link.path, link.below))
        assertEquals(listOf(mapOf("nat" to "true")), link.depends)
        assertEquals(emptyList(), packs.filter { !it.hidden && it.menu == listOf("Mapping") })
    }

    @Test
    fun theActiveLabelOfAWindowReadsTheFlagOfItsRecordUnderAHiddenName() = runTest {
        val labelled = "{name:'Quick Set',title:'Quick Set',c:[{title:'Quick Set',type:'item',path:[120,6],c:[{type:'gridcell'},{name:'Mode',type:'enm',id:'u1',values:{type:'static',map:['Router','Bridge']}},{type:'active'}]}]}"
        val native = assertNotNull(uiPacks(entries("[$labelled,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Quick Set") }.paths.getValue("native/120/6").native)
        assertEquals(listOf("mode", ".inactive"), native.fields.map { it.name })
        assertEquals(listOf(0x1, 0xFE000A), native.fields.map { it.key })
        assertEquals(listOf("enm", "bool"), native.fields.map { it.kind })
        assertEquals(listOf("u", "b"), native.fields.map { it.letter })
    }

    @Test
    fun theWindowsOfASelectorAreTheModesOfOneWindowAndTheOnesTheRouterHasAreChoices() = runTest {
        val modes = "{name:'Modes',title:'Modes',selector:1,c:[" +
            "{title:'Ethernet',type:'item',path:[120,6],pred:{type:'quickset',bit:6},c:[{type:'gridcell'},{name:'Uptime',type:'interval',id:'u1'}]}," +
            "{title:'CPE',type:'item',path:[120,1],pred:{type:'quickset',bit:1},c:[{type:'gridcell'},{name:'Uptime',type:'interval',id:'u1'}]}]}"
        suspend fun window(word: Long) = uiPacks(entries("[$modes,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true, facts = RouterFacts(quickSet = word))
            .first { it.menu == listOf("Modes") }.window
        val both = window(0x42)
        assertTrue(both.selector)
        assertEquals(listOf("Ethernet" to "native/120/6", "CPE" to "native/120/1"), both.tabs.map { it.title to it.path })
        val one = window(0x40)
        assertTrue(one.selector)
        assertEquals(listOf("Ethernet"), one.tabs.map { it.title })
    }

    @Test
    fun theButtonsOfAWindowOfTheObjectModelThatOpenOtherEntriesLinkToTheWindowsTheMenuKnows() = runTest {
        val settings = "{name:'Quick Set',title:'Quick Set',c:[{title:'Quick Set',type:'item',path:[120,6],c:[{type:'gridcell'},{name:'Mode',type:'enm',id:'u1',values:{type:'static',map:['Router','Bridge']}}," +
            "{type:'toolbar',c:[{name:'Reboot',type:'contextmenu',group:'System',open:'Reboot',tab:'Reboot'},{name:'Password...',type:'contextmenu',group:'System',open:'Password',tab:'Change Now'}," +
            "{name:'Port Mapping',type:'contextmenu',open:'Port Mapping'}]}]}]}"
        val known = mapOf("system/reboot" to "system/reboot", "system/password" to "password")
        val path = uiPacks(entries("[$settings,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, known, natively = true).first { it.menu == listOf("Quick Set") }.paths.getValue("native/120/6")
        assertEquals(listOf("Reboot" to "system/reboot", "Password..." to "password"), path.links.map { it.title to it.path })
    }

    @Test
    fun aRuleThatTheFormCannotSayInTheTextsOfItsFieldsAsksNothing() = runTest {
        val range = quickSet.replace("value:0}", "value:[0,7]}")
        val native = assertNotNull(uiPacks(entries("[$range,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), controller, emptyMap(), natively = true).first { it.menu == listOf("Quick Set") }.paths.getValue("native/120/6").native)
        assertEquals(listOf(emptyList(), emptyList(), listOf(mapOf("mode" to "Bridge"))), native.fields.map { it.depends })
    }

    @Test
    fun anEntryWithoutAMenuStandsWhereTheConditionsOnTheRouterHoldAndKeepsOnlyTheWindowsThatHold() = runTest {
        val modes = "{name:'Modes',title:'Modes',pred:{type:'syscap',value:52},c:[" +
            "{title:'Ethernet',type:'item',path:[120,6],pred:{type:'quickset',bit:6},c:[{type:'gridcell'},{name:'Uptime',type:'interval',id:'u1'}]}," +
            "{title:'CPE',type:'item',path:[120,1],pred:{type:'quickset',bit:1},c:[{type:'gridcell'},{name:'Uptime',type:'interval',id:'u1'}]}]}"
        val host = "{name:'Host',group:'Switch',pred:{type:'syscap',value:52},c:[{name:'Switch Host',title:'Host',type:'map',path:[20,52],nameval:'MAC Address'," +
            "c:[{name:'MAC Address',type:'macaddr',id:'r2',width:100},{name:'Ports',type:'string',id:'s3',width:100}]}]}"
        val text = "[$modes,$host,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"
        val facts = RouterFacts(capabilities = listOf(0, 0x00100000, 0, 0), quickSet = 0x40)
        suspend fun menus(facts: RouterFacts?) = uiPacks(entries(text), controller, emptyMap(), natively = true, facts = facts).filter { it.menu == listOf("Modes") || it.menu == listOf("Switch", "Host") }
        val packs = menus(facts)
        assertEquals(listOf(listOf("Modes"), listOf("Switch", "Host")), packs.map { it.menu })
        assertEquals(listOf("Ethernet" to "native/120/6"), packs[0].window.tabs.map { it.title to it.path })
        assertEquals(listOf(120L, 6L), assertNotNull(packs[0].paths.getValue("native/120/6").native).handler)
        assertEquals(listOf("Host" to "native/20/52"), packs[1].window.tabs.map { it.title to it.path })
        assertEquals(listOf("mac-address", "ports"), assertNotNull(packs[1].paths.getValue("native/20/52").native).fields.map { it.name })
        assertEquals(emptyList(), menus(null))
        assertEquals(emptyList(), menus(facts.copy(capabilities = emptyList(), quickSet = null)))
        assertEquals(listOf(listOf("Switch", "Host")), menus(facts.copy(quickSet = null)).map { it.menu })
        assertEquals(listOf("CPE" to "native/120/1"), menus(facts.copy(quickSet = 0x2)).first { it.menu == listOf("Modes") }.window.tabs.map { it.title to it.path })
    }

    @Test
    fun anEntryOfTheTopLevelIsNotTakenForACommandOfTheRootOrOfAnInterfaceMenu() = runTest {
        val commands = Router(controller.menus + mapOf("" to (members("cmr", "set export") to emptyList()), "interface" to (members("ethernet", "set add print") to emptyList())))
        val entry = "{name:'Quick Set',c:[{title:'Ethernet',type:'item',path:[120,6],ro:1,c:[{type:'gridcell'},{name:'Uptime',type:'interval',id:'u1'}]}]}"
        val packs = uiPacks(entries("[$entry,{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]"), commands, emptyMap(), natively = true)
        assertEquals(listOf("Ethernet" to "native/120/6"), packs.first { it.menu == listOf("Quick Set") }.window.tabs.map { it.title to it.path })
    }

    @Test
    fun aReadOnlyTableTheMenuNamesFewFieldsOfIsTheRoutersOwnTableAndOneItNamesMostOfIsTheMenusWithTheRest() = runTest {
        val wifi = Router(controller.menus + mapOf("cmr" to (members("device wifi", "print set get") to emptyList()), "cmr/wifi" to (members("", "print set get") to listOf("mode", "ssid"))))
        fun interfaces(extra: String) = entries(
            "[{name:'CMR WiFi',dname:'WiFi',section:'Controller',c:[{name:'Interfaces',title:'Interfaces',type:'map',path:[167,34],ro:1,c:[" +
                "{name:'Device',type:'enm',id:'u8110',width:200,values:{type:'dynamic',path:[167,1]}},{name:'Interface',type:'string',id:'s8100',width:100}," +
                "{name:'MAC Address',type:'macaddr',id:'r2b04',width:200},{name:'Mode',type:'enm',id:'u8111',width:100,values:{type:'static',map:['ap','station']}}," +
                "{name:'SSID',type:'string',id:'s810d',width:100}$extra]}]},{name:'CMR Devices',dname:'Devices',section:'Controller',c:[$devices]}]",
        )
        val more = ",{name:'Channel',type:'string',id:'s8109',width:100},{name:'Clients',type:'number',id:'u810a',width:100},{name:'Master',type:'string',id:'s810e',width:100},{name:'CAP',type:'string',id:'s8113',width:100}"
        val own = uiPacks(interfaces(more), wifi, emptyMap(), natively = true).first { it.menu == listOf("Controller", "WiFi") }
        assertEquals(listOf("Interfaces" to "native/167/34"), own.window.tabs.map { it.title to it.path })
        assertEquals(listOf("device", "interface", "mac-address", "mode", "ssid", "channel", "clients", "master", "cap"), own.paths.getValue("native/167/34").columns)
        val joined = uiPacks(interfaces(more), wifi, emptyMap(), natively = false).first { it.menu == listOf("Controller", "WiFi") }
        assertEquals(listOf("Interfaces" to "cmr/wifi"), joined.window.tabs.map { it.title to it.path })
        assertEquals(listOf("mode", "ssid"), joined.paths.getValue("cmr/wifi").columns)
        val mostly = Router(wifi.menus + mapOf("cmr/wifi" to (members("", "print set get") to listOf("device", "interface", "mac-address", "mode", "ssid", "channel", "clients"))))
        assertEquals("cmr/wifi", uiPacks(interfaces(more), mostly, emptyMap(), natively = true).first { it.menu == listOf("Controller", "WiFi") }.window.tabs.single().path)
    }

    @Test
    fun aListWithoutATitleIsNotAWindowOfTheNativeChannelAndOneThatIsEditableCanBeAddedToAndRemovedFrom() = runTest {
        val untitled = resources.replace("name:'Resources',title:'Resources',", "name:'',")
        assertEquals(listOf("Devices" to "cmr/device"), uiPacks(controllerEntry(resources = untitled), controller, emptyMap(), natively = true).single().window.tabs.map { it.title to it.path })
        val editable = resources.replace("ro:1,c:[", "c:[")
        val pack = uiPacks(controllerEntry(resources = editable), controller, emptyMap(), natively = true).single()
        assertEquals(listOf("Devices" to "cmr/device", "Resources" to "native/167/44"), pack.window.tabs.map { it.title to it.path })
        val native = assertNotNull(pack.paths.getValue("native/167/44").native)
        assertTrue(native.add && native.remove && !native.single)
    }

    @Test
    fun aListThatFitsAMenuOfTheConsoleIsThatMenuUnderAnotherNameAndNotAWindowOfTheNativeChannel() = runTest {
        val usage = Router(controller.menus + mapOf("cmr" to (members("device usage", "print set get") to emptyList()), "cmr/usage" to (members("", "print") to listOf("device", "cpu", "memory", "hdd"))))
        val pack = uiPacks(controllerEntry(), usage, emptyMap(), natively = true).single()
        assertEquals(listOf("Devices" to "cmr/device"), pack.window.tabs.map { it.title to it.path })
    }

    @Test
    fun withoutTheNativeChannelTheWindowsStayAsTheConsoleHasThem() = runTest {
        val pack = uiPacks(controllerEntry(), controller, emptyMap()).single()
        assertEquals(listOf("Devices" to "cmr/device"), pack.window.tabs.map { it.title to it.path })
        assertEquals(null, pack.paths.getValue("cmr/device").native)
        assertEquals(listOf("identity", "address", "board"), pack.paths.getValue("cmr/device").columns)
    }

    @Test
    fun aWindowOfOneObjectOrOneThatWinBoxDoesNotShowWholeIsNotReadByTheNativeChannel() = runTest {
        val many = devices.replace("type:'map',", "type:'map',maxobjs:50,")
        assertEquals(null, uiPacks(controllerEntry(many), controller, emptyMap(), natively = true).single().paths.getValue("cmr/device").native)
        val settings = devices.replace("type:'map',", "type:'item',")
        assertEquals(null, uiPacks(controllerEntry(settings), controller, emptyMap(), natively = true).single().paths.getValue("cmr/device").native)
    }

    @Test
    fun theNativeFieldsAreKeptWithThePacks() = runTest {
        val packs = uiPacks(controllerEntry(), controller, emptyMap(), natively = true)
        val again = assertNotNull(decodeUiPacks(encodeUiPacks(packs)))
        assertEquals(packs.single().paths.getValue("cmr/device").native?.fields?.map { it.name to it.names }, again.single().paths.getValue("cmr/device").native?.fields?.map { it.name to it.names })
        assertEquals(packs.single().paths.getValue("native/167/44").native?.fields?.first()?.refers, again.single().paths.getValue("native/167/44").native?.fields?.first()?.refers)
    }

    @Test
    fun theKeptPacksReadBackAsTheyWere() = runTest {
        val packs = uiPacks(entries(gadgets), router, emptyMap())
        val again = assertNotNull(decodeUiPacks(encodeUiPacks(packs)))
        assertEquals(packs.map { it.menu }, again.map { it.menu })
        assertEquals(packs.single().forms.getValue("ip/gadget").tabs.map { it.fields }, again.single().forms.getValue("ip/gadget").tabs.map { it.fields })
        assertEquals(null, decodeUiPacks("not json"))
    }

    @Test
    fun theListOfFilesIsReadWithItsCommas() {
        val files = parseUiList(
            "{ crc: 1125591025, size: 84936, name: \"wave2.jg\", unique: \"wave2-ccd306e5479afab7.jg\", version: \"7.99\" },\n" +
                "{ crc: 105621509, size: 20319, name: \"hotspot.jg\", unique: \"hotspot-fc3ae9805bbb8acc.jg\",version: \"7.99\" },\n",
        )
        assertEquals(listOf("wave2.jg", "hotspot.jg"), files.map { it.name })
        assertEquals("hotspot-fc3ae9805bbb8acc.jg", files[1].unique)
        assertEquals(84936, files[0].size)
    }

    @Test
    fun theRoutesOfIpv4AreTheMenuOfTheirEntryThoughTheHiddenWindowOfAllRoutesStandsFirst() = runTest {
        val routes = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("route") to emptyList()),
                "ip/route" to (members("", "print set add get remove") to listOf("dst-address", "gateway", "distance", "disabled", "comment")),
            ),
        )
        val text = "[{name:'Routes',group:'IP',c:[{name:'Route',title:'All Routes',type:'map',path:[44,21],generic:'route',hide:1,maxobjs:10000,nonpublic:1,typeon:'rtype',c:[" +
            "{name:'rtype',type:'number',id:'u81',nonpublic:1,ro:1},{name:'General',type:'tab'},{name:'Dst. Address',type:'ipaddr',id:'u105',width:100}," +
            "{name:'Gateway',type:'ipaddr',id:'u10d',width:100},{name:'Distance',type:'number',id:'u108',width:40}]}," +
            "{title:'Routes',type:'map',inherit:'route',typevalue:2,c:[{name:'Distance',type:'number',id:'u108',width:40}," +
            "{name:'BGP',type:'tab'},{name:'AS Path',type:'string',id:'s139'},{name:'Communities',type:'string',id:'s13a'},{name:'Local Pref.',type:'number',id:'u13b'}]}]}]"
        val route = uiInheritedMirrors(entries(text), routes, mapOf("ip/routes" to "ip/route")).getValue("ip/route")
        assertEquals(listOf(44L, 21L), route.handler)
        assertEquals(mapOf(".kind" to "2"), route.only)
        assertEquals(10000, route.most)
    }

    @Test
    fun theWindowsOfTheKindsOfInterfacesReadTheTableOfAllOfThemEachTheRowsOfItsKind() = runTest {
        val interfaces = Router(
            mapOf(
                "" to (members("interface") to emptyList()),
                "interface" to (members("wireguard", "print set get") to listOf("name", "type", "actual-mtu", "running", "disabled", "comment")),
                "interface/wireguard" to (members("peers", "print set add get") to listOf("name", "mtu", "listen-port", "private-key", "public-key", "running", "disabled", "comment")),
            ),
        )
        val text = "[{name:'Interfaces',c:[{name:'Interface',title:'Interface',type:'map',path:[20,0],generic:'iface',typeon:'type',c:[" +
            "{name:'type',type:'number',id:'u10001',nonpublic:1,ro:1},{name:'General',type:'tab'},{name:'Name',type:'string',id:'s10006',width:100}," +
            "{name:'Type',type:'objtype',width:120},{name:'Actual MTU',type:'number',id:'u10069',ro:1,width:70},{name:'Running',type:'flag',id:'b10004',hint:'R'}]}]}," +
            "{name:'WireGuard',c:[{name:'Interface',title:'WireGuard',type:'map',inherit:'iface',typevalue:70,c:[{name:'General',type:'tab',combine:1}," +
            "{name:'MTU',type:'number',id:'u10064',override:1,width:50},{name:'Listen Port',type:'number',id:'u3eb',width:55}," +
            "{name:'Private Key',type:'secret',id:'s3e9',width:160},{name:'Public Key',type:'string',id:'s3ea',ro:1,width:160}]}]}]"
        val mirrors = uiInheritedMirrors(entries(text), interfaces, mapOf("/interfaces" to "interface", "/wireguard" to "interface/wireguard"))
        val all = mirrors.getValue("interface")
        assertEquals(listOf(20L, 0L), all.handler)
        assertEquals(0x10001, all.fields.single { it.name == "type" }.key)
        assertTrue(all.only.isEmpty())
        val wireguard = mirrors.getValue("interface/wireguard")
        assertEquals(listOf(20L, 0L), wireguard.handler)
        assertEquals(mapOf(".kind" to "70"), wireguard.only)
        assertEquals(0x3E9, wireguard.fields.single { it.name == "private-key" }.key)
        assertTrue(listOf("name", "mtu", "listen-port", "public-key", "running", "comment", "disabled").all { name -> wireguard.fields.any { it.name == name } })
    }

    private val nat = Router(
        mapOf(
            "" to (members("ip") to emptyList()),
            "ip" to (members("firewall") to emptyList()),
            "ip/firewall" to (members("nat") to emptyList()),
            "ip/firewall/nat" to (members("", "print set add get remove") to listOf("chain", "action", "to-addresses", "to-ports", "same-not-by-dst", "managed", "comment", "disabled")),
        ),
    )

    private val natText = "[{name:'NAT',group:'IP',c:[{name:'NAT',title:'NAT',type:'map',path:[20,5],c:[" +
        "{name:'General',type:'tab'},{name:'Chain',type:'string',id:'s27',width:60},{name:'Action',type:'tab'}," +
        "{name:'Action',type:'enm',id:'u28',values:{type:'static',map:{20:'src-nat',22:'dst-nat'}},width:80}," +
        "{type:'deck',panes:[{vals:[20,22],c:[{name:'To Addresses',type:'opt',id:'b3ee',c:[{type:'network',id:'u3e8',maskid:'u3e9',range:1}]}," +
        "{name:'To Ports',type:'opt',id:'b3ef',c:[{type:'numberrange',id:'u3ea',highid:'u3eb'}]},{name:'Not by Dst.',type:'bool',id:'b3ed'}]}],selon:'Action'}," +
        "{name:'managed',type:'flag',hasid:'uff001e',hint:'Y'}]}]}]"

    private suspend fun natMirror(text: String = natText) =
        assertNotNull(uiPacks(entries(text), nat, mapOf("ip/nat" to "ip/firewall/nat"), natively = true).single().paths.getValue("ip/firewall/nat").mirror)

    @Test
    fun theMirrorOfATableTakesEachPartOfATupleThatNamesItsPartsBeforeTheWordTheyShare() = runTest {
        val connections = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("firewall") to emptyList()),
                "ip/firewall" to (members("connection") to emptyList()),
                "ip/firewall/connection" to (members("", "print get remove") to listOf("protocol", "orig-bytes", "repl-bytes", "limit-at")),
            ),
        )
        val text = "[{name:'Connections',group:'IP',c:[{name:'Connection',title:'Connections',type:'map',path:[20,32],maxobjs:10000,ro:1,c:[" +
            "{name:'Protocol',type:'enm',id:'u1',values:{type:'static',map:{6:'tcp',17:'udp'}},width:60}," +
            "{name:'Orig./Repl. Bytes',type:'tuple',width:100,c:[{type:'bigbytes',id:'q20'},{type:'bigbytes',id:'q24'}]}," +
            "{name:'Limit At',type:'tuple',sep:'/',c:[{type:'bitrate',id:'u30'},{type:'bitrate',id:'u31'}]}]}]}]"
        val mirror = assertNotNull(uiPacks(entries(text), connections, mapOf("ip/connections" to "ip/firewall/connection"), natively = true).single().paths.getValue("ip/firewall/connection").mirror)
        assertEquals(mapOf("orig-bytes" to 0x20, "repl-bytes" to 0x24), mirror.fields.filter { it.name.endsWith("-bytes") }.associate { it.name to it.key })
        // a tuple the console prints as one property stays one, which the window does not read, so the form of a row is left to the console
        assertTrue(mirror.fields.none { it.name.startsWith("limit-at") })
        assertTrue(mirror.partial)
        assertEquals(10000, mirror.most)
    }

    @Test
    fun theMirrorOfATableWhoseWindowShowsSoManyRowsAtMostReadsNoMoreOfThem() = runTest {
        assertEquals(null, natMirror().most)
        assertEquals(10000, natMirror(natText.replace("path:[20,5],", "path:[20,5],maxobjs:10000,")).most)
    }

    @Test
    fun theMirrorOfATableTakesTheFieldsOfThePanesOfADeckAndAFlagOfAFieldTheRecordHolds() = runTest {
        val mirror = natMirror()
        assertTrue(listOf("chain", "action", "to-addresses", "to-ports", "managed").all { name -> mirror.fields.any { it.name == name } })
        assertEquals(PRESENCE, mirror.fields.single { it.name == "managed" }.kind)
        assertEquals(0xFF001E, mirror.fields.single { it.name == "managed" }.key)
        // the console calls Not by Dst. same-not-by-dst, so the window of a rule is left to the console
        assertTrue(mirror.partial)
    }

    @Test
    fun theMirrorMarksTextWhoseDropdownOffersTheRowsOfAnotherWindow() = runTest {
        assertFalse(natMirror().fields.single { it.name == "chain" }.offered)
        val listed = natMirror(natText.replace("{name:'Chain',type:'string',id:'s27',width:60}", "{name:'Chain',type:'string',id:'s27',width:60,values:{type:'dynamic',path:[20,6]}}"))
        assertTrue(listed.fields.single { it.name == "chain" }.offered)
    }

    @Test
    fun theMirrorOfAWindowWithAnAboutNodeReadsTheLinesTheRouterTellsOfARow() = runTest {
        assertTrue(natMirror().fields.none { it.name == ABOUT })
        val about = natMirror(natText.replace("{name:'managed',", "{type:'about'},{name:'managed',")).fields.single { it.name == ABOUT }
        assertEquals(0xFE001C to "S", about.key to about.letter)
    }

    @Test
    fun theMirrorKeepsTheOptionalFlagOfNumbersAndIntervals() = runTest {
        val peers = Router(
            mapOf(
                "" to (members("interface") to emptyList()),
                "interface" to (members("wireguard") to emptyList()),
                "interface/wireguard" to (members("peers") to emptyList()),
                "interface/wireguard/peers" to (members("", "print set add get remove") to listOf("name", "client-mtu", "client-keepalive", "current-endpoint-port")),
            ),
        )
        val text = "[{name:'WireGuard',c:[{name:'Wireguard Peer',title:'Peers',type:'map',path:[20,110],c:[" +
            "{name:'Name',type:'string',id:'sfe0010',width:100}," +
            "{name:'Client MTU',type:'number',id:'u409',opt:1,width:55}," +
            "{name:'Client Keepalive',type:'interval',id:'u404',opt:1,width:55}," +
            "{name:'Current Endpoint Port',type:'number',id:'u3f8',ro:1,width:55}]}]}]"
        val mirror = assertNotNull(uiPacks(entries(text), peers, mapOf("/wireguard" to "interface/wireguard"), natively = true).single().paths.getValue("interface/wireguard/peers").mirror)
        assertTrue(mirror.fields.single { it.name == "client-mtu" }.optional)
        assertTrue(mirror.fields.single { it.name == "client-keepalive" }.optional)
        assertFalse(mirror.fields.single { it.name == "current-endpoint-port" }.optional)
    }

    @Test
    fun aSettingsWindowLinksToItsHiddenTabsAndOtherEntriesTabsInBothModes() = runTest {
        val cloudSchema = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("cloud") to emptyList()),
                "ip/cloud" to (members("back-to-home-user back-to-home-file", "print set get force-update") to listOf("ddns-enabled", "dns-name")),
                "ip/cloud/back-to-home-user" to (members("", "print set add get remove") to listOf("name", "allow-lan", "disabled")),
                "ip/cloud/back-to-home-file" to (members("", "print set add get remove") to listOf("path", "downloads", "disabled")),
            ),
        )
        val cloudText = "[{name:'Cloud',group:'IP',c:[" +
            "{title:'Cloud',type:'item',path:[123,1],c:[" +
            "{name:'Cloud',type:'tab'},{name:'DDNS Enabled',type:'bool',id:'b64'},{name:'DNS Name',type:'string',id:'s70',ro:1}," +
            "{name:'BTH VPN WireGuard',type:'tab',on:'hasvpn'},{name:'VPN WireGuard Client Config',type:'multilinestring',id:'s89',on:'hasvpn',opt:1,ro:1}," +
            "{name:'Force Update',type:'doit',cmd:1}," +
            "{name:'Back To Home Users',type:'contextmenu',autostart:1,group:'IP',link:[],on:'hasvpn',open:'Cloud',tab:'Back To Home Users'}," +
            "{name:'Back To Home Files',type:'contextmenu',autostart:1,group:'IP',link:[],on:'hasvpn',open:'Cloud',tab:'Back To Home Files'}," +
            "{name:'hasvpn',type:'cond',hide:1,c:[{pred:{type:'syscap',value:68}}]}]}," +
            "{name:'Back To Home User',title:'Back To Home Users',type:'map',path:[156,1],hide:1,c:[{name:'Name',type:'string',id:'sfe0010',width:100},{name:'Allow LAN',type:'bool',id:'b3',width:50}]}," +
            "{name:'File Share',title:'Back To Home Files',type:'map',path:[156,2],hide:1,c:[{name:'Path',type:'string',id:'s1',width:100},{name:'Downloads',type:'number',id:'u8',ro:1,width:50}]}]}]"
        val withBth = RouterFacts(board = "hAP ax3", capabilities = listOf(0, 0, 1L shl 4))
        val withoutBth = RouterFacts(board = "CHR", capabilities = listOf(0, 0, 0))
        val known = mapOf("ip/cloud" to "ip/cloud")

        val consoleWith = uiPacks(entries(cloudText), cloudSchema, known, natively = false, facts = withBth).single()
        assertEquals(
            listOf("Back To Home Users" to "ip/cloud/back-to-home-user", "Back To Home Files" to "ip/cloud/back-to-home-file"),
            consoleWith.paths.getValue("ip/cloud").links.map { it.title to it.path },
        )
        val consoleWithout = uiPacks(entries(cloudText), cloudSchema, known, natively = true, facts = withoutBth).single()
        assertEquals(emptyList(), consoleWithout.paths.getValue("ip/cloud").links)
        val winboxWith = uiWindowPacks(entries(cloudText), withBth).single()
        val cloudPath = winboxWith.window.tabs.single().path
        assertEquals(
            listOf("Back To Home Users" to "native/156/1/cloud/back-to-home-users", "Back To Home Files" to "native/156/2/cloud/back-to-home-files"),
            winboxWith.paths.getValue(cloudPath).links.map { it.title to it.path },
        )
        val winboxWithout = uiWindowPacks(entries(cloudText), withoutBth).single()
        assertEquals(emptyList(), winboxWithout.paths.getValue(winboxWithout.window.tabs.single().path).links)
    }

    // the Cloud entry of RouterOS 7.25 as the router gives it: Back To Home Users and Files are hidden tables of the entry with decks, unions and conditions
    private val cloud725 = "[" +
            "{name:'Cloud',group:'IP',pred:{type:'or',pred:[{type:'not',pred:{type:'board',re:0,value:'x86'}}," +
            "{type:'board',re:0,value:'CHR'}]},c:[{title:'Cloud',type:'item',path:[123,1],autorefresh:1000,c:[{name:'Cloud',type:'tab'}," +
            "{name:'DDNS Enabled',type:'enm',id:'b64',compact:1,radio:1,values:{type:'static',map:{0:'auto',1:'yes'}}}," +
            "{name:'DDNS Update Interval',type:'interval',id:'u7d',min:60,opt:1}," +
            "{name:'Update Time',type:'bool',id:'b73'}," +
            "{name:'Public Address',type:'ipaddr',id:'u71',opt:1,ro:1}," +
            "{name:'Public IPv6 Address',type:'ip6addr',id:'a7c',opt:1,ro:1}," +
            "{name:'DNS Name',type:'string',id:'s70',cols:20,ro:1}," +
            "{type:'separator'}," +
            "{name:'Use Local Address',type:'bool',id:'b74'}," +
            "{name:'BTH VPN',type:'tab',on:'hasvpn'}," +
            "{name:'Back To Home VPN',type:'enm',id:'u7e',compact:1,on:'hasvpn',radio:1,values:{type:'static',map:{1:'revoked and disabled',2:'enabled'}}}," +
            "{name:'VPN Prefer Relay Code',type:'string',id:'s92',on:'hasvpn',opt:1}," +
            "{name:'VPN DNS Name',type:'string',id:'s81',cols:20,on:'hasvpn',ro:1}," +
            "{name:'VPN Port',type:'number',id:'u82',on:'hasvpn',opt:1,ro:1}," +
            "{name:'VPN Status',type:'string',id:'s87',on:'hasvpn',ro:1}," +
            "{name:'VPN Relay IPv4 Status',type:'string',id:'s90',on:'hasvpn',ro:1}," +
            "{name:'VPN Relay IPv6 Status',type:'string',id:'s91',on:'hasvpn',ro:1}," +
            "{name:'VPN Relay RTTs',type:'multistring',id:'S8f',on:'hasvpn',opt:1,ro:1,c:[{type:'string'}]}," +
            "{name:'VPN Relay Codes',type:'multistring',id:'S8e',on:'hasvpn',opt:1,ro:1,c:[{type:'string'}]}," +
            "{name:'VPN Relay Addresses',type:'multiipaddr',id:'U8c',on:'hasvpn',opt:1,ro:1,c:[{type:'ipaddr'}]}," +
            "{name:'VPN Relay IPv6 Addresses',type:'multiip6addr',id:'A8d',on:'hasvpn',opt:1,ro:1,c:[{type:'ip6addr'}]}," +
            "{name:'VPN Private Key',type:'secret',id:'s83',on:'hasvpn',ro:1}," +
            "{name:'VPN Public Key',type:'string',id:'s84',on:'hasvpn',ro:1}," +
            "{name:'VPN Peer Private Key',type:'secret',id:'s85',on:'hasvpn',ro:1}," +
            "{name:'VPN Peer Public Key',type:'string',id:'s86',on:'hasvpn',ro:1}," +
            "{name:'VPN Interface',type:'enm',id:'u88',on:'hasvpn',opt:1,ro:1,values:{type:'dynamic',path:[20,0]}}," +
            "{name:'BTH VPN WireGuard',type:'tab',on:'hasvpn'}," +
            "{name:'VPN WireGuard Client Config',type:'multilinestring',id:'s89',lines:17,on:'hasvpn',opt:1,ro:1}," +
            "{name:'VPN WireGuard Client Config QRCode',type:'multilinestring',id:'s8a',lines:80,on:'hasvpn',opt:1,qr:1,ro:1}," +
            "{type:'statusbar',c:[{type:'string',id:'s65',ro:1}," +
            "{type:'string',id:'s72',ro:1}]}," +
            "{type:'about'}," +
            "{name:'Force Update',type:'doit',cmd:1}," +
            "{name:'Back To Home Users',type:'contextmenu',autostart:1,group:'IP',link:[],on:'hasvpn',open:'Cloud',tab:'Back To Home Users'}," +
            "{name:'Back To Home Files',type:'contextmenu',autostart:1,group:'IP',link:[],on:'hasvpn',open:'Cloud',tab:'Back To Home Files'}," +
            "{name:'hasvpn',type:'cond',hide:1,c:[{pred:{type:'syscap',value:68}}]}]}," +
            "{name:'Back To Home User',title:'Back To Home Users',type:'map',path:[156,1],autorefresh:1000,hide:1,nameval:'Name',prefix:'user',refreshfilter:65536,c:[{name:'id',type:'number',id:'ufe0001',nonpublic:1,ro:1}," +
            "{name:'User',type:'tab'}," +
            "{name:'Name',type:'string',id:'sfe0010',width:100}," +
            "{type:'separator'}," +
            "{name:'Allow LAN',type:'bool',id:'b3',width:50}," +
            "{name:'Expires',type:'union',on:'newe',single:1,width:80,c:[{type:'enm',id:'u2',def:4294967295,values:{type:'static',map:{4294967295:'never'}},c:[{type:'dateandtime'}]}," +
            "{type:'interval',id:'u8'}]}," +
            "{name:'Client DNS',type:'addr',id:'md',allow:'46',opt:1,req:1}," +
            "{name:'Client Allowed Address',type:'multi',id:'Me',opt:1,width:120,c:[{type:'addr',allow:'46/',req:1}]}," +
            "{name:'Client Address',type:'multi',id:'M6',ro:1,width:120,c:[{type:'addr',allow:'46/',req:1}]}," +
            "{type:'separator'}," +
            "{name:'Private key',type:'secret',id:'s4',on:'newe',opt:1}," +
            "{name:'Public key',type:'string',id:'s5',on:'newe'}," +
            "{name:'File Access',type:'tab'}," +
            "{name:'File Access Mode',type:'enm',id:'ua',compact:1,radio:1,values:{type:'static',map:['','disabled','read-only','full']}}," +
            "{type:'deck',panes:[{on:'oldfileman',c:[{name:'Old File Access Path',title:'File Access Path',type:'string',id:'sb',on:'files',values:{type:'dynamic',path:[72],pred:{type:'slot',pred:{type:'number',value:[5]},slot:'type'}}}]}," +
            "{on:'newfileman',c:[{name:'File Access Path',type:'string',id:'sb',on:'files',values:{type:'dynamic',path:[72,5],pred:{type:'slot',pred:{type:'number',value:[5]},slot:'type'}}}]}]}," +
            "{name:'File Access Token',type:'secret',id:'sc',on:'files',ro:1}," +
            "{name:'Config',type:'tab',on:'notnew'}," +
            "{name:'Client Config',type:'multilinestring',id:'s3ec',lines:12,on:'notnew',opt:1,ro:1}," +
            "{name:'Client QR',type:'multilinestring',id:'s3eb',lines:86,on:'notnew',opt:1,qr:1,ro:1}," +
            "{type:'enable'}," +
            "{type:'comment'}," +
            "{name:'active',type:'flag',id:'b7',band:1,hint:'A'}," +
            "{name:'newfileman',type:'cond',hide:1,c:[{pred:{type:'supportmsgid'}}]}," +
            "{name:'oldfileman',type:'cond',hide:1,c:[{pred:{type:'not',pred:{type:'supportmsgid'}}}]}," +
            "{name:'newe',type:'cond',makero:1,c:[{on:'id',pred:{type:'number',value:[0]}}]}," +
            "{name:'notnew',type:'cond',hidedynamicly:1,c:[{on:'id',pred:{type:'not',pred:{type:'number',value:[0]}}}]}," +
            "{name:'files',type:'cond',hidedynamicly:1,c:[{on:'File Access Mode',pred:{type:'not',pred:{type:'number',value:[1]}}}]}," +
            "{name:'newfileman',type:'cond',hide:1,c:[{pred:{type:'supportmsgid'}}]}," +
            "{name:'oldfileman',type:'cond',hide:1,c:[{pred:{type:'not',pred:{type:'supportmsgid'}}}]}]}," +
            "{name:'File Share',title:'Back To Home Files',type:'map',path:[156,2],autorefresh:2000,hide:1,c:[{name:'id',type:'number',id:'ufe0001',nonpublic:1,ro:1}," +
            "{name:'Old Path',title:'Path',type:'string',id:'s1',on:'oldfileman',values:{type:'dynamic',path:[72]},width:100}," +
            "{name:'Path',type:'string',id:'s1',on:'newfileman',values:{type:'dynamic',path:[72,5]},width:100}," +
            "{type:'separator'}," +
            "{name:'Expires',type:'union',single:1,width:80,c:[{type:'enm',id:'u7',def:4294967295,values:{type:'static',map:{4294967295:'never'}},c:[{type:'dateandtime'}]}," +
            "{type:'interval',id:'ua'}]}," +
            "{name:'Allow Uploads',type:'bool',id:'b9',width:50}," +
            "{name:'File Share Key',type:'string',id:'s2',ro:1,width:120}," +
            "{name:'File Share Url',type:'string',id:'s3',ro:1,url:1}," +
            "{name:'File Direct Url',type:'string',id:'s6',ro:1,url:1}," +
            "{name:'Downloads',type:'number',id:'u8',ro:1}," +
            "{type:'enable'}," +
            "{type:'about'}," +
            "{type:'invalid'}," +
            "{type:'comment'}," +
            "{type:'dynamic'}," +
            "{name:'newfileman',type:'cond',hide:1,c:[{pred:{type:'supportmsgid'}}]}," +
            "{name:'oldfileman',type:'cond',hide:1,c:[{pred:{type:'not',pred:{type:'supportmsgid'}}}]}]}]}" +
        "]"

    @Test
    fun theCloudEntryOf725LinksBackToHomeUsersAndFilesInBothModes() = runTest {
        val withBth = RouterFacts(board = "hAP ax3", capabilities = listOf(0, 0, 1L shl 4))
        val winbox = uiWindowPacks(entries(cloud725), withBth).single { it.menu.last() == "Cloud" }
        val links = winbox.paths.getValue(winbox.window.tabs.first().path).links
        assertEquals(listOf("Back To Home Users", "Back To Home Files"), links.map { it.title })
        for (link in links) assertNotNull(winbox.paths[link.path], link.path)
        val schema = Router(
            mapOf(
                "" to (members("ip") to emptyList()),
                "ip" to (members("cloud") to emptyList()),
                "ip/cloud" to (members("advanced back-to-home-file back-to-home-user", "print set get force-update reset") to
                    listOf("ddns-enabled", "ddns-update-interval", "update-time", "public-address", "dns-name", "back-to-home-vpn", "vpn-wireguard-client-config", "vpn-wireguard-client-config-qrcode")),
                "ip/cloud/back-to-home-user" to (members("", "print set add get remove show-client-config") to
                    listOf("name", "allow-lan", "expires", "client-dns", "client-allowed-address", "client-address", "private-key", "public-key", "file-access", "file-access-path", "disabled")),
                "ip/cloud/back-to-home-file" to (members("", "print set add get remove") to listOf("path", "expires", "allow-uploads", "file-share-key", "file-share-url", "direct-url", "downloads", "disabled")),
            ),
        )
        val console = uiPacks(entries(cloud725), schema, mapOf("ip/cloud" to "ip/cloud"), facts = withBth).single { it.menu.last() == "Cloud" }
        val merged = routerFirst(bundledPacks().values, listOf(console)).single { it.menu == listOf("IP", "Cloud") }
        assertEquals(
            listOf("Back To Home Users" to "ip/cloud/back-to-home-user", "Back To Home Files" to "ip/cloud/back-to-home-file"),
            merged.paths.getValue("ip/cloud").links.map { it.title to it.path },
        )
        assertEquals(listOf("Cloud", "Back To Home Users", "Back To Home Files", "Advanced"), merged.withTablesAsTabs().window.tabs.map { it.title })
    }
}
