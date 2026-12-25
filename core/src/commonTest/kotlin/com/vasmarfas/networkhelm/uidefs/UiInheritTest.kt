package com.vasmarfas.networkhelm.uidefs

import com.vasmarfas.networkhelm.packs.conditionHolds
import com.vasmarfas.networkhelm.session.RouterFacts
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UiInheritTest {

    private fun entries(text: String) = uiNodes(parseJg(text))

    private val gadgets = "[{name:'Gadgets',c:[" +
        "{name:'Gadget',title:'Gadget',type:'map',path:[7,0],generic:'gen',typeon:'type',nameval:'Name',c:[" +
        "{name:'type',type:'number',id:'u10001',nonpublic:1,ro:1},{name:'General',type:'tab'},{name:'Name',type:'string',id:'s10006',width:100}," +
        "{name:'Type',type:'objtype',width:80},{name:'Size',type:'number',id:'u10064',nonpublic:1},{name:'Rate',type:'number',id:'u10069',ro:1,width:50}," +
        "{name:'Status',type:'tab',priority:4294967294},{name:'Downs',type:'number',id:'u10039',ro:1}]}," +
        "{title:'Round',type:'map',inherit:'gen',typevalue:1,c:[{name:'General',type:'tab',combine:1},{name:'Size',type:'number',id:'u10064',override:1}," +
        "{name:'Color',type:'string',id:'s3e9'},{name:'Round',type:'tab'},{name:'Radius',type:'number',id:'u3ff'}]}," +
        "{title:'Square',type:'map',inherit:'gen',typevalue:2,c:[{name:'Side',type:'number',id:'u400'}]}]}]"

    private fun fields(window: UiNode) = uiForm(window).tabs.map { tab -> tab.title to tab.items.filterNotNull().map { it.label } }

    @Test
    fun aWindowOfOneTypeIsTheGenericWindowWithItsOwnFieldsInTheirPlacesAndTheTabsByPriority() {
        val windows = inherited(entries(gadgets)).single().children
        val round = windows.single { it.label == "Round" }
        assertEquals(listOf("General" to listOf("Name", "Type", "Size", "Rate", "Color"), "Round" to listOf("Radius"), "Status" to listOf("Downs")), fields(round))
        assertEquals(1L, round.number("typevalue"))
        assertEquals(listOf(7L, 0L), round.handler())
        assertEquals(listOf("General" to listOf("Name", "Type", "Rate"), "Status" to listOf("Downs")), fields(windows.single { it.label == "Gadget" }))
        assertEquals(listOf("General" to listOf("Name", "Type", "Rate", "Side"), "Status" to listOf("Downs")), fields(windows.single { it.label == "Square" }))
    }

    @Test
    fun theWindowsOfTheTypesAreTabsOfTheirRowsAndARowOfTheGenericTableOpensTheFormOfItsType() = runTest {
        val pack = uiWindowPacks(entries(gadgets), null).single()
        assertEquals(listOf("Gadget" to "native/7/0/gadgets/gadget", "Round" to "native/7/0/gadgets/round", "Square" to "native/7/0/gadgets/square"), pack.window.tabs.map { it.title to it.path })
        val generic = pack.paths.getValue("native/7/0/gadgets/gadget")
        assertEquals(mapOf("1" to "native/7/0/gadgets/round", "2" to "native/7/0/gadgets/square"), generic.open?.paths)
        assertEquals(TYPE_FIELD, generic.open?.by)
        val round = pack.paths.getValue("native/7/0/gadgets/round")
        assertEquals(mapOf(TYPE_FIELD to listOf("1")), round.where)
        assertEquals(0x10001, round.native?.fields?.single { it.name == TYPE_FIELD }?.key)
        val type = round.native?.fields?.single { it.name == "type" }
        assertEquals(mapOf(1L to "Round", 2L to "Square"), type?.names)
        assertEquals(listOf("General", "Round", "Status"), pack.forms.getValue("native/7/0/gadgets/round").tabs.map { it.title })
    }

    @Test
    fun theMarksOfTheGenericWindowAreItsOwnAndANewRowOfAWindowOfATypeIsOfThatType() = runTest {
        val marked = gadgets.replace("typeon:'type',", "typeon:'type',hide:1,nonpublic:1,nonaddable:1,").replace("typevalue:2,", "typevalue:2,nonaddable:1,removable:1,")
        val pack = uiWindowPacks(entries(marked), null).single()
        assertEquals(listOf("Round", "Square"), pack.window.tabs.map { it.title })
        val round = assertNotNull(pack.paths.getValue("native/7/0/gadgets/round").native)
        assertEquals(true to true, round.add to round.remove)
        val type = round.fields.single { it.name == TYPE_FIELD }
        assertEquals("1" to true, type.default to type.writable)
        val square = assertNotNull(pack.paths.getValue("native/7/0/gadgets/square").native)
        assertEquals(false to true, square.add to square.remove)
    }

    @Test
    fun theTypeARowHasBesidesTheTypeOfItsWindowKeepsItsNameAndItsConditions() = runTest {
        val text = "[{name:'Routes',c:[{title:'All Routes',type:'map',path:[44,21],generic:'route',hide:1,nonpublic:1,typeon:'rtype',c:[" +
            "{name:'rtype',type:'number',id:'u81',nonpublic:1,ro:1},{name:'type',type:'number',id:'u112',nonpublic:1,ro:1},{name:'General',type:'tab'},{name:'Comment',type:'string',id:'s1'}]}," +
            "{title:'Routes',type:'map',inherit:'route',typevalue:2,c:[{name:'OSPF',type:'tab',on:'ospf'},{name:'Metric',type:'number',id:'u123',ro:1}," +
            "{name:'ospf',type:'cond',hidedynamicly:1,c:[{on:'type',pred:{type:'number',value:[6]}}]}]}]}]"
        val fields = assertNotNull(uiWindowPacks(entries(text), null).single().paths.getValue("native/44/21/routes/routes").native).fields.associateBy { it.name }
        assertEquals(0x81 to 0x112, fields.getValue(TYPE_FIELD).key to fields.getValue(".type").key)
        assertEquals(listOf(mapOf(".type" to "6")), fields.getValue("metric").depends)
    }

    @Test
    fun aWindowOfATypeInAnEntryWithoutANameOnlyOpensTheRowsOfItsTypeAndTheEntryIsNoPartOfTheMenu() = runTest {
        val more = gadgets.dropLast(1) + ",{title:'odd',c:[{title:'Oval',type:'map',inherit:'gen',typevalue:3,c:[{name:'Axis',type:'number',id:'u401'}]}]}]"
        val packs = uiWindowPacks(entries(more), null)
        val pack = packs.single()
        assertEquals(listOf("Gadget", "Round", "Square"), pack.window.tabs.map { it.title })
        assertEquals("native/7/0/gadgets/oval", pack.paths.getValue("native/7/0/gadgets/gadget").open?.paths?.get("3"))
        assertEquals(listOf("name", "type", "rate", "axis"), pack.forms.getValue("native/7/0/gadgets/oval").tabs.first().fields)
    }

    // a generic window of the generic one, as Interface of PPP: a type without a tab that New makes, one nobody makes, and a type in the first entry
    private val pipes = gadgets.dropLast(1) + ",{name:'Pipes',c:[" +
        "{title:'Gadget',type:'map',inherit:'gen',generic:'pipe',nonaddable:1,typeon:'type',typevalue:4294967295,c:[{name:'Status',type:'tab',combine:1},{name:'User',type:'string',id:'s5',ro:1}]}," +
        "{title:'Long Pipe',type:'map',hide:1,nonpublic:1,inherit:'pipe',prefix:'pipe-out',typevalue:5,c:[{name:'Dial',type:'tab'},{name:'Login',type:'string',id:'s6'},{name:'User',type:'string',nonpublic:1,override:1}]}," +
        "{title:'Bent Pipe',type:'map',hide:1,nonpublic:1,nonaddable:1,inherit:'pipe',typevalue:6,c:[{name:'Angle',type:'number',id:'u7'}]}]}]"

    @Test
    fun aGenericWindowOfAnotherOneShowsTheRowsOfItsTypesAndTheirHiddenWindowsOpenThem() = runTest {
        val (gadget, pipe) = uiWindowPacks(entries(pipes), null)
        assertEquals(listOf("Gadget"), pipe.window.tabs.map { it.title })
        val table = pipe.paths.getValue("native/7/0/pipes/gadget")
        assertEquals(mapOf(TYPE_FIELD to listOf("5", "6")), table.where)
        assertEquals(false, table.native?.add)
        assertEquals(mapOf("5" to "native/7/0/pipes/long-pipe"), table.open?.paths)
        assertEquals(setOf("1", "2", "5"), gadget.paths.getValue("native/7/0/gadgets/gadget").open?.paths?.keys)
        val type = gadget.paths.getValue("native/7/0/gadgets/gadget").native?.fields?.single { it.name == "type" }
        assertEquals(mapOf(1L to "Round", 2L to "Square", 5L to "Long Pipe", 6L to "Bent Pipe"), type?.names)
        val long = pipe.paths.getValue("native/7/0/pipes/long-pipe")
        assertEquals(true, long.native?.add)
        assertEquals("5", long.native?.fields?.single { it.name == TYPE_FIELD }?.default)
    }

    @Test
    fun aFieldWithoutAnIdTakesThePlaceOfTheInheritedOneOfItsName() = runTest {
        val form = uiWindowPacks(entries(pipes), null).last().forms
        assertEquals(listOf("General" to listOf("name", "type", "rate"), "Dial" to listOf("login"), "Status" to listOf("downs")), form.getValue("native/7/0/pipes/long-pipe").tabs.map { it.title to it.fields })
        assertEquals(listOf("downs", "user"), form.getValue("native/7/0/pipes/gadget").tabs.single { it.title == "Status" }.fields)
    }

    private val shapes = "[{name:'Shapes',c:[{name:'Shape',title:'Shape',type:'map',path:[8,0],nameval:'Name',c:[" +
        "{name:'General',type:'tab'},{name:'Name',type:'string',id:'s1'},{name:'caps',type:'number',id:'u2',nonpublic:1,ro:1}," +
        "{name:'combo',type:'number',id:'u3',def:4294967295,nonpublic:1,opt:1,ro:1},{name:'Combo Mode',type:'enm',id:'u3',on:'combo',values:{type:'static',map:['auto','copper']}}," +
        "{name:'Glow',type:'bool',id:'b4',on:'lit'},{name:'Size',type:'number',id:'u5',on:'sized'},{name:'Stats',type:'tab',on:'big'},{name:'Hits',type:'number',id:'u6',ro:1}," +
        "{name:'Blink',type:'doit',cmd:2},{name:'Count',type:'doit',cmd:3,on:'big'}," +
        "{name:'combo',type:'cond',hidedynamicly:1,c:[{on:'combo',pred:{type:'not',pred:{type:'number',value:[4294967295]}}}]}," +
        "{name:'lit',type:'cond',hide:1,c:[{on:'caps',pred:{type:'bitmap',mask:8,value:8}}]}," +
        "{name:'sized',type:'cond',makero:1,c:[{on:'caps',pred:{type:'bitmap',mask:4,value:4}}]}," +
        "{name:'big',type:'cond',hide:1,c:[{pred:{type:'not',pred:{type:'board',re:0,value:'x86'}}}]}]}]}]"

    @Test
    fun theConditionsOfAWindowAskTheRouterOnceAndTheFieldsOfTheFormByTheirTextsWithTheDefaultsOfFieldsTheRecordLacks() = runTest {
        suspend fun path(facts: RouterFacts) = uiWindowPacks(entries(shapes), facts).single()
        val chr = path(RouterFacts(board = "CHR", family = "x86"))
        val form = chr.forms.getValue("native/8/0/shapes/shape")
        assertEquals(listOf("General"), form.tabs.map { it.title })
        val fields = assertNotNull(chr.paths.getValue("native/8/0/shapes/shape").native).fields.associateBy { it.name }
        assertEquals(listOf(mapOf(".combo" to "!4294967295|")), fields.getValue("combo-mode").depends)
        assertEquals(listOf(mapOf(".caps" to "&8=8")), fields.getValue("glow").depends)
        assertEquals(emptyList(), fields.getValue("size").depends)
        assertEquals(listOf(mapOf(".caps" to "&4=4")), form.editWhen["size"])
        val actions = chr.paths.getValue("native/8/0/shapes/shape").actions
        assertEquals(listOf("Blink" to emptyList<String>()), actions.map { it.title to it.tabs })
        assertEquals(listOf(null to null), actions.map { it.beside to it.below })
        val board = path(RouterFacts(board = "RB951Ui-2HnD", family = "mipsbe"))
        assertEquals(listOf("General", "Stats"), board.forms.getValue("native/8/0/shapes/shape").tabs.map { it.title })
        assertEquals(listOf("Blink", "Count"), board.paths.getValue("native/8/0/shapes/shape").actions.map { it.title })
    }

    @Test
    fun aConditionHoldsForOneOfItsValuesNoneOfItsNegatedOnesOrTheBitsOfANumber() {
        assertTrue(conditionHolds("auto|", ""))
        assertTrue(conditionHolds("auto|copper", "copper"))
        assertFalse(conditionHolds("!4294967295|", ""))
        assertTrue(conditionHolds("!4294967295|", "0"))
        assertTrue(conditionHolds("&8=8", "12"))
        assertFalse(conditionHolds("&8=8", "4"))
        assertFalse(conditionHolds("&8=8", ""))
        assertTrue(conditionHolds("&8=0|", ""))
        assertTrue(conditionHolds("!&6=0|", "12"))
        assertFalse(conditionHolds("!&6=0|", "8"))
        assertFalse(conditionHolds("!&6=0|", ""))
    }
}
