package com.vasmarfas.networkhelm.opnsense

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.addScript
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class OpnsenseSessionTest {

    private class Api(private val answers: Map<String, String>) : OpnsenseCall {
        val calls = mutableListOf<Triple<String, String, JsonObject?>>()

        override suspend fun call(method: String, path: String, body: JsonObject?): JsonElement {
            calls += Triple(method, path, body)
            val answer = answers["$method $path"] ?: throw DeviceException(ErrorCategory.MissingItem, "this OPNsense has no /api/$path")
            return Json.parseToJsonElement(answer)
        }
    }

    private val device = DeviceInfo(Platform.Opnsense, "OPNsense.localdomain", "24.7", "amd64", "", emptySet(), setOf("read", "write"))

    private val template = """{"alias":{"enabled":"1","name":"","type":{"host":{"value":"Host(s)","selected":0},"network":{"value":"Network(s)","selected":0}},""" +
        """"proto":{"IPv4":{"value":"IPv4","selected":0},"IPv6":{"value":"IPv6","selected":0}},"interface":{"":{"value":"None","selected":1},"lan":{"value":"LAN","selected":0}},""" +
        """"content":{"":{"value":"","selected":1},"bogons":{"value":"bogons","selected":0}},"description":""}}"""

    private fun session(answers: Map<String, String>) = Api(answers).let { it to OpnsenseSession(it, device) }

    @Test
    fun partialRemovalAndFailedApplyKeepThePendingChange() = runTest {
        val answers = mutableMapOf(
            "POST firewall/alias/del_item/u1" to """{"result":"deleted"}""",
            "POST firewall/alias/reconfigure" to """{"status":"failed"}""",
        )
        val (api, session) = session(answers)
        val aliases = MenuPath.parse("firewall/alias")
        session.remove(aliases, emptyList())
        assertFailsWith<DeviceException> { session.remove(aliases, listOf("gone")) }
        assertEquals(0, session.safeMode.actions.first())
        assertFailsWith<DeviceException> { session.remove(aliases, listOf("u1", "u1", "gone")) }
        assertEquals(1, api.calls.count { it.second.endsWith("/u1") })
        assertEquals(1, session.safeMode.actions.first())
        assertFailsWith<DeviceException> { session.safeMode.enter() }
        assertEquals(1, session.safeMode.actions.first())
        answers["POST firewall/alias/reconfigure"] = """{"status":"OK\n\n"}"""
        assertTrue(session.safeMode.enter())
        assertEquals(0, session.safeMode.actions.first())
    }

    @Test
    fun interruptedRenumberingStillNeedsApplying() = runTest {
        val (_, session) = session(
            mapOf(
                "GET firewall/filter/get" to """{"filter":{"rules":{"rule":{"r1":{"sequence":"10"},"r2":{"sequence":"11"},"r3":{"sequence":"30"}}}}}""",
                "POST firewall/filter/set_rule/r3" to """{"result":"saved"}""",
            ),
        )
        assertFailsWith<DeviceException> { session.move(MenuPath.parse("firewall/filter"), listOf("r3"), "r2") }
        assertEquals(1, session.safeMode.actions.first())
    }

    @Test
    fun anEditDuringApplyStillNeedsApplying() = runTest {
        val release = CompletableDeferred<Unit>()
        val session = OpnsenseSession(OpnsenseCall { _, path, _ ->
            if (path == "firewall/alias/reconfigure") {
                release.await()
                Json.parseToJsonElement("""{"status":"ok"}""")
            } else Json.parseToJsonElement("""{"result":"deleted"}""")
        }, device)
        val aliases = MenuPath.parse("firewall/alias")
        session.remove(aliases, listOf("u1"))
        val apply = async(start = CoroutineStart.UNDISPATCHED) { session.safeMode.enter() }
        val edit = async(start = CoroutineStart.UNDISPATCHED) { session.remove(aliases, listOf("u2")) }
        release.complete(Unit)
        assertTrue(apply.await())
        edit.await()
        assertEquals(1, session.safeMode.actions.first())
    }

    @Test
    fun theMenuAsksOneRowOfTheLogAndNothingOfTheFirmware() = runTest {
        val (api, session) = session(mapOf("POST diagnostics/log/core/system" to """{"rows":[],"total":0}"""))
        assertTrue(session.has(MenuPath.parse("log/system")))
        assertTrue(session.has(MenuPath.parse("system/firmware")))
        assertFalse(session.has(MenuPath.parse("services/kea-leases")))
        assertEquals(listOf("diagnostics/log/core/system", "kea/leases4/search"), api.calls.map { it.second })
        assertEquals("1", api.calls.first().third?.get("rowCount")?.jsonPrimitive?.content)
    }

    @Test
    fun aModelListTakesItsFieldsAndChoicesFromTheTemplateOfANewElement() = runTest {
        val (_, session) = session(mapOf("GET firewall/alias/get_item" to template))
        val schema = session.describe(MenuPath.parse("firewall/alias"))
        assertEquals(NodeKind.List, schema.kind)
        assertEquals(listOf("print", "add", "set", "remove"), schema.commands)
        assertEquals(ValueType.YesNo, schema.argument("disabled")?.type)
        assertNull(schema.argument("enabled"))
        assertEquals(ValueType.Enumeration(multiple = false), schema.argument("type")?.type)
        assertEquals(listOf("host", "network"), schema.argument("type")?.choices)
        assertEquals(ValueType.Enumeration(multiple = true), schema.argument("proto")?.type)
        assertEquals(listOf("lan"), schema.argument("interface")?.choices)
        assertTrue(schema.argument("interface")?.optional == true)
        assertEquals(ValueType.Many(ValueType.Text(), "\n"), schema.argument("content")?.type)
        assertEquals(ValueType.Text(), schema.argument("description")?.type)
        assertEquals(listOf("interfaces", "firewall", "routes", "unbound", "wireguard", "dnsmasq", "kea", "system", "services", "diagnostics", "log"), session.describe(MenuPath.Root).children)
        assertFailsWith<DeviceException> { session.describe(MenuPath.parse("system/rd-test")) }
    }

    @Test
    fun aBodyGoesAsAFormWithTheNamesNested() {
        val body = Json.parseToJsonElement("""{"alias":{"name":"rd_test","content":"192.0.2.1\n192.0.2.2","description":"тест & 100%"},"sort":{},"rowCount":-1}""")
        assertEquals(
            "alias[name]=rd_test&alias[content]=192.0.2.1%0A192.0.2.2&alias[description]=%D1%82%D0%B5%D1%81%D1%82%20%26%20100%25&rowCount=-1",
            form(body as JsonObject),
        )
    }

    @Test
    fun rowsComeByTheirUuidAndAnElementWithTheKeysOfItsChosenOptions() = runTest {
        val (_, session) = session(
            mapOf(
                "POST firewall/alias/search_item" to """{"rows":[{"uuid":"u1","enabled":"1","name":"rd-test","type":"Host(s)","content":"192.0.2.1"}],"rowCount":1,"total":1,"current":1}""",
                "GET firewall/alias/get_item/u1" to """{"alias":{"name":"rd-test","type":{"host":{"value":"Host(s)","selected":1},"network":{"value":"Network(s)","selected":0}},""" +
                    """"interface":{"":{"value":"None","selected":1},"lan":{"value":"LAN","selected":0}},""" +
                    """"content":{"bogons":{"value":"bogons","selected":0},"192.0.2.1":{"value":"192.0.2.1","selected":1},"192.0.2.2":{"value":"192.0.2.2","selected":1}}}}""",
                "GET diagnostics/interface/search_arp" to """{"total":1,"rowCount":1,"current":1,"rows":[{"mac":"b8:69:f4:12:34:56","ip":"192.0.2.10","intf":"vtnet0"}]}""",
                "GET interfaces/overview/interfaces_info" to """{"total":3,"rowCount":3,"current":1,"rows":[""" +
                    """{"identifier":"lan","device":"vtnet0","enabled":true,"ipv4":[{"ipaddr":"192.0.2.1/24"}],"ipv6":[{"ipaddr":"::1/128"},{"ipaddr":"fe80::1/64"}]},""" +
                    """{"identifier":"","device":"enc0","enabled":null,"ipv4":[]},{"identifier":"","device":"pflog0","enabled":null,"ipv4":[]}]}""",
            ),
        )
        val snapshot = session.watch(MenuPath.parse("firewall/alias")).first() as ListEvent.Snapshot
        assertEquals("u1", snapshot.items.single().id)
        assertEquals("rd-test", snapshot.items.single()["name"])
        assertEquals("false", snapshot.items.single()["disabled"])
        assertFalse("uuid" in snapshot.items.single().values || "enabled" in snapshot.items.single().values)
        val alias = session.get(MenuPath.parse("firewall/alias"), "u1")
        assertEquals("host", alias?.get("type"))
        // the form of one element polls that element alone
        val api = Api(mapOf("GET firewall/alias/get_item/u1" to """{"alias":{"name":"rd-test","type":{"host":{"value":"Host(s)","selected":1}}}}"""))
        val form = OpnsenseSession(api, device)
        val one = form.watch(MenuPath.parse("firewall/alias"), Filter.Equals(".id", "u1")).first() as ListEvent.Snapshot
        assertEquals(listOf("u1" to "host"), one.items.map { it.id to it["type"] })
        assertEquals(listOf("firewall/alias/get_item/u1"), api.calls.map { it.second })
        val gone = form.watch(MenuPath.parse("firewall/alias"), Filter.Equals(".id", "u2")).first() as ListEvent.Snapshot
        assertTrue(gone.items.isEmpty())
        assertEquals("", alias?.get("interface"))
        assertEquals("192.0.2.1\n192.0.2.2", alias?.get("content"))
        val arp = session.watch(MenuPath.parse("diagnostics/arp")).first() as ListEvent.Snapshot
        assertEquals("0", arp.items.single().id)
        assertEquals("192.0.2.10", arp.items.single()["ip"])
        val interfaces = (session.watch(MenuPath.parse("interfaces/overview")).first() as ListEvent.Snapshot).items
        assertEquals(listOf("lan", "1", "2"), interfaces.map { it.id })
        assertEquals(listOf("192.0.2.1/24", "::1/128,fe80::1/64"), listOf(interfaces[0]["ipv4"], interfaces[0]["ipv6"]))
        assertEquals(listOf("false", "true", "true"), interfaces.map { it["disabled"] })
    }

    @Test
    fun theRulesComeFromTheWholeModelInTheOrderOfTheirSequence() = runTest {
        val model = """{"filter":{"rules":{"rule":{""" +
            """"r2":{"enabled":"0","sequence":"20","action":{"pass":{"value":"Pass","selected":0},"block":{"value":"Block","selected":1}},"description":"rd-test 2"},""" +
            """"r1":{"enabled":"1","sequence":"10","action":{"pass":{"value":"Pass","selected":1},"block":{"value":"Block","selected":0}},"description":"rd-test 1"}""" +
            """}},"snatrules":{"rule":[]}}}"""
        val (_, session) = session(mapOf("GET firewall/filter/get" to model, "GET firewall/source_nat/get" to model))
        val rules = session.watch(MenuPath.parse("firewall/filter")).first() as ListEvent.Snapshot
        assertEquals(listOf("r1", "r2"), rules.items.map { it.id })
        assertEquals(listOf("pass", "block"), rules.items.map { it["action"] })
        assertEquals(listOf("false", "true"), rules.items.map { it["disabled"] })
        assertEquals(0, session.count(MenuPath.parse("firewall/source-nat")))
    }

    @Test
    fun onlyTheFieldsTouchedGoUnderTheKeyOfTheElement() = runTest {
        val (api, session) = session(
            mapOf(
                "POST firewall/alias/set_item/u1" to """{"result":"saved"}""",
                "POST firewall/alias/add_item" to """{"result":"saved","uuid":"u2"}""",
                "POST firewall/alias/del_item/u2" to """{"result":"deleted"}""",
            ),
        )
        session.set(MenuPath.parse("firewall/alias"), "u1", mapOf("description" to "rd-test", "content" to null))
        assertEquals("POST firewall/alias/set_item/u1", api.calls.single().let { "${it.first} ${it.second}" })
        assertEquals<JsonElement?>(Json.parseToJsonElement("""{"alias":{"description":"rd-test","content":""}}"""), api.calls.single().third)
        session.set(MenuPath.parse("firewall/alias"), "u1", mapOf("disabled" to "yes"))
        assertEquals<JsonElement?>(Json.parseToJsonElement("""{"alias":{"enabled":"0"}}"""), api.calls.last().third)
        assertEquals("u2", session.add(MenuPath.parse("firewall/alias"), mapOf("name" to "rd_test", "type" to "host", "content" to "192.0.2.1")))
        session.remove(MenuPath.parse("firewall/alias"), listOf("u2"))
        assertEquals(listOf("firewall/alias/set_item/u1", "firewall/alias/set_item/u1", "firewall/alias/add_item", "firewall/alias/del_item/u2"), api.calls.map { it.second })
        assertEquals(4, session.safeMode.actions.first())
        assertEquals(
            "POST /api/firewall/alias/set_item/u1 alias[description]=rd-test&alias[enabled]=1",
            opnsenseCall(MenuPath.parse("firewall/alias"), EditKind.Set, listOf("u1"), mapOf("disabled" to "false", "description" to "rd-test")),
        )
    }

    @Test
    fun anEditIsCopiedAsCurlWithTheKeyFromTheEnvironmentAndTheScriptAppliesIt() {
        val session = OpnsenseSession(Api(emptyMap()), device, address = "https://192.0.2.1")
        val aliases = MenuPath.parse("firewall/alias")
        val key = "curl -sS -u \"\$OPNSENSE_KEY:\$OPNSENSE_SECRET\" -H 'Content-Type: application/json'"
        val added = "$key -d '{\"alias\":{\"name\":\"rd_test\",\"content\":\"192.0.2.7\"}}' 'https://192.0.2.1/api/firewall/alias/add_item'"
        assertEquals(added, session.hostCommand(aliases, EditKind.Add, emptyList(), mapOf("name" to "rd_test", "content" to "192.0.2.7")))
        assertEquals("$key -d '{\"alias\":{\"enabled\":\"0\"}}' 'https://192.0.2.1/api/firewall/alias/set_item/u1'", session.hostCommand(aliases, EditKind.Set, listOf("u1"), mapOf("disabled" to "yes")))
        assertEquals("$key -d '{}' 'https://192.0.2.1/api/firewall/alias/del_item/u1'", session.hostCommand(aliases, EditKind.Remove, listOf("u1"), emptyMap()))
        assertNull(session.hostCommand(MenuPath.parse("interfaces/overview"), EditKind.Set, listOf("lan"), mapOf("device" to "rd0")))
        val schema = MenuSchema(aliases, NodeKind.List, emptyList(), listOf("add", "print"), listOf(Argument("name", ValueType.Text()), Argument("content", ValueType.Text())))
        assertEquals(
            "#!/bin/sh\nset -e\n$added\n$key -d '{}' 'https://192.0.2.1/api/firewall/alias/reconfigure'",
            addScript(Platform.Opnsense, aliases, schema, listOf(Item("u2", mapOf("name" to "rd_test", "content" to "192.0.2.7"))), session::hostCommand, session::hostApply),
        )
    }

    @Test
    fun aFieldThatDoesNotPassIsNamedWithTheMessageOfOpnsense() = runTest {
        val (_, session) = session(mapOf("POST firewall/alias/add_item" to """{"result":"failed","validations":{"alias.name":"The name must be unique."}}"""))
        val failure = assertFailsWith<DeviceException> { session.add(MenuPath.parse("firewall/alias"), mapOf("name" to "rd_test")) }
        assertEquals(ErrorCategory.ArgumentValue, failure.category)
        assertEquals("name: The name must be unique.", failure.message)
        assertEquals(0, session.safeMode.actions.first())
    }

    @Test
    fun aRefusedConfirmationLeavesTheRollbackTimerRunning() = runTest {
        val answers = mutableMapOf(
            "POST firewall/filter/add_rule" to """{"result":"saved","uuid":"r1"}""",
            "POST firewall/filter/savepoint" to """{"status":"ok","revision":"123"}""",
            "POST firewall/filter/apply/123" to """{"status":"OK"}""",
            "POST firewall/filter/cancel_rollback/123" to """{"result":"failed"}""",
        )
        val (_, session) = session(answers)
        session.add(MenuPath.parse("firewall/filter"), mapOf("description" to "rd-test"))
        assertTrue(session.safeMode.enter())
        assertFailsWith<DeviceException> { session.safeMode.commit() }
        assertTrue(session.safeMode.active.first())
        answers["POST firewall/filter/cancel_rollback/123"] = """{"status":"ok"}"""
        session.safeMode.commit()
        assertFalse(session.safeMode.active.first())
    }

    @Test
    fun applyGoesFromASavepointForTheFirewallAndAtOnceForTheRest() = runTest {
        val (api, session) = session(
            mapOf(
                "POST firewall/filter/add_rule" to """{"result":"saved","uuid":"r1"}""",
                "POST firewall/alias/add_item" to """{"result":"saved","uuid":"a1"}""",
                "POST firewall/filter/savepoint" to """{"status":"ok","retention":"60","revision":"1729700000.5"}""",
                "POST firewall/filter/apply/1729700000.5" to """{"status":"OK"}""",
                "POST firewall/alias/reconfigure" to """{"status":"ok"}""",
                "POST firewall/filter/cancel_rollback/1729700000.5" to """{"status":"ok"}""",
            ),
        )
        session.add(MenuPath.parse("firewall/filter"), mapOf("description" to "rd-test"))
        session.add(MenuPath.parse("firewall/alias"), mapOf("name" to "rd_test"))
        assertTrue(session.safeMode.enter())
        assertTrue(session.safeMode.active.first())
        assertEquals(0, session.safeMode.actions.first())
        session.safeMode.commit()
        assertFalse(session.safeMode.active.first())
        assertEquals(
            listOf(
                "firewall/filter/savepoint", "firewall/filter/add_rule", "firewall/alias/add_item", "firewall/filter/apply/1729700000.5",
                "firewall/alias/reconfigure", "firewall/filter/cancel_rollback/1729700000.5",
            ),
            api.calls.map { it.second },
        )
    }

    @Test
    fun aRollbackGoesBackToTheSavepointBeforeTheEdits() = runTest {
        val (api, session) = session(
            mapOf(
                "POST firewall/filter/savepoint" to """{"status":"ok","retention":"60","revision":"1729700000.5"}""",
                "POST firewall/filter/add_rule" to """{"result":"saved","uuid":"r1"}""",
                "POST firewall/filter/apply/1729700000.5" to """{"status":"OK"}""",
                "POST firewall/filter/revert/1729700000.5" to """{"status":"ok"}""",
                "POST firewall/filter/cancel_rollback/1729700000.5" to """{"status":"ok"}""",
            ),
        )
        val rules = MenuPath.parse("firewall/filter")
        session.add(rules, mapOf("description" to "rd-test"))
        assertTrue(session.safeMode.enter())
        session.safeMode.rollback()
        assertFalse(session.safeMode.active.first())
        session.add(rules, mapOf("description" to "rd-test"))
        assertEquals(
            listOf(
                "firewall/filter/savepoint", "firewall/filter/add_rule", "firewall/filter/apply/1729700000.5", "firewall/filter/revert/1729700000.5",
                "firewall/filter/cancel_rollback/1729700000.5", "firewall/filter/savepoint", "firewall/filter/add_rule",
            ),
            api.calls.map { it.second },
        )
    }

    @Test
    fun rulesAndSourceNatGoBackTogetherToOneSavepoint() = runTest {
        val (api, session) = session(
            mapOf(
                "POST firewall/filter/savepoint" to """{"status":"ok","retention":"60","revision":"1729700000.5"}""",
                "POST firewall/source_nat/savepoint" to """{"status":"ok","retention":"60","revision":"1729700010.5"}""",
                "POST firewall/filter/add_rule" to """{"result":"saved","uuid":"r1"}""",
                "POST firewall/source_nat/add_rule" to """{"result":"saved","uuid":"s1"}""",
                "POST firewall/filter/apply/1729700000.5" to """{"status":"OK"}""",
                "POST firewall/source_nat/apply" to """{"status":"OK"}""",
                "POST firewall/source_nat/apply/1729700010.5" to """{"status":"OK"}""",
                "POST firewall/filter/revert/1729700000.5" to """{"status":"ok"}""",
                "POST firewall/source_nat/revert/1729700010.5" to """{"status":"ok"}""",
                "POST firewall/filter/cancel_rollback/1729700000.5" to """{"status":"ok"}""",
                "POST firewall/source_nat/cancel_rollback/1729700010.5" to """{"status":"ok"}""",
            ),
        )
        session.add(MenuPath.parse("firewall/filter"), mapOf("description" to "rd-test"))
        session.add(MenuPath.parse("firewall/source-nat"), mapOf("description" to "rd-test"))
        assertTrue(session.safeMode.enter())
        assertTrue(session.safeMode.active.first())
        session.safeMode.rollback()
        assertFalse(session.safeMode.active.first())
        assertEquals(
            listOf(
                "firewall/filter/savepoint", "firewall/filter/add_rule", "firewall/source_nat/add_rule", "firewall/filter/apply/1729700000.5",
                "firewall/source_nat/apply", "firewall/filter/revert/1729700000.5", "firewall/filter/cancel_rollback/1729700000.5",
            ),
            api.calls.map { it.second },
        )
    }

    @Test
    fun anApplyThatWentThroughCanBeKeptThoughTheNextOneFailed() = runTest {
        val (api, session) = session(
            mapOf(
                "POST firewall/filter/savepoint" to """{"status":"ok","retention":"60","revision":"1729700000.5"}""",
                "POST firewall/filter/add_rule" to """{"result":"saved","uuid":"r1"}""",
                "POST firewall/filter/apply/1729700000.5" to """{"status":"OK"}""",
                "POST firewall/filter/cancel_rollback/1729700000.5" to """{"status":"ok"}""",
                "POST firewall/alias/add_item" to """{"result":"saved","uuid":"a1"}""",
            ),
        )
        session.add(MenuPath.parse("firewall/filter"), mapOf("description" to "rd-test"))
        session.add(MenuPath.parse("firewall/alias"), mapOf("name" to "rd_test"))
        assertFailsWith<DeviceException> { session.safeMode.enter() }
        assertTrue(session.safeMode.active.first())
        assertEquals(1, session.safeMode.actions.first())
        session.safeMode.commit()
        assertEquals("firewall/filter/cancel_rollback/1729700000.5", api.calls.last().second)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun anApplyNobodyKeptIsForgottenWithItsMinute() = runTest {
        val api = Api(
            mapOf(
                "POST firewall/filter/savepoint" to """{"status":"ok","retention":"60","revision":"1729700000.5"}""",
                "POST firewall/filter/add_rule" to """{"result":"saved","uuid":"r1"}""",
                "POST firewall/filter/apply/1729700000.5" to """{"status":"OK"}""",
                "POST firewall/filter/revert/1729700000.5" to """{"status":"ok"}""",
                "POST firewall/filter/cancel_rollback/1729700000.5" to """{"status":"ok"}""",
                "POST firewall/alias/add_item" to """{"result":"saved","uuid":"a1"}""",
                "POST firewall/alias/reconfigure" to """{"status":"ok"}""",
            ),
        )
        val session = OpnsenseSession(api, device, time = testScheduler.timeSource)
        session.add(MenuPath.parse("firewall/filter"), mapOf("description" to "rd-test"))
        assertTrue(session.safeMode.enter())
        delay(59.seconds)
        assertTrue(session.safeMode.active.first())
        // an edit of the firewall within the minute goes back with the apply
        session.add(MenuPath.parse("firewall/filter"), mapOf("description" to "rd-test"))
        delay(1.seconds)
        assertFalse(session.safeMode.active.first())
        session.add(MenuPath.parse("firewall/alias"), mapOf("name" to "rd_test"))
        assertEquals(1, session.safeMode.actions.first())
        val before = api.calls.size
        assertTrue(session.safeMode.enter())
        assertFalse(session.safeMode.active.first())
        session.safeMode.rollback()
        assertEquals(listOf("firewall/alias/reconfigure"), api.calls.drop(before).map { it.second })
    }

    @Test
    fun applyGoesAtOnceWhereTheFirewallHasNoSavepoint() = runTest {
        val (api, session) = session(
            mapOf(
                "POST firewall/filter/add_rule" to """{"result":"saved","uuid":"r1"}""",
                "POST firewall/filter/apply" to """{"status":"OK\n\n"}""",
            ),
        )
        session.add(MenuPath.parse("firewall/filter"), mapOf("description" to "rd-test"))
        assertTrue(session.safeMode.enter())
        assertFalse(session.safeMode.active.first())
        assertEquals(0, session.safeMode.actions.first())
        assertEquals(listOf("firewall/filter/savepoint", "firewall/filter/add_rule", "firewall/filter/apply"), api.calls.map { it.second })
    }

    @Test
    fun rulesMoveByTheirSequence() = runTest {
        val model = """{"filter":{"rules":{"rule":{""" +
            """"r1":{"enabled":"1","sequence":"10","description":"rd-test 1"},"r2":{"enabled":"1","sequence":"11","description":"rd-test 2"},""" +
            """"r3":{"enabled":"1","sequence":"30","description":"rd-test 3"}}}}}"""
        val saved = """{"result":"saved"}"""
        val (api, session) = session(
            mapOf(
                "GET firewall/filter/get" to model,
                "GET firewall/filter/get_rule" to """{"rule":{"enabled":"1","sequence":"1","description":""}}""",
                "POST firewall/filter/set_rule/r1" to saved,
                "POST firewall/filter/set_rule/r2" to saved,
                "POST firewall/filter/set_rule/r3" to saved,
            ),
        )
        val rules = MenuPath.parse("firewall/filter")
        assertTrue("move" in session.describe(rules).commands)
        session.move(rules, listOf("r3"), "r2")
        session.move(rules, listOf("r3"), "r1")
        session.move(rules, listOf("r1"), null)
        assertEquals(
            listOf("savepoint" to "", "r3" to "20", "r2" to "30", "r3" to "5", "r1" to "40"),
            api.calls.filter { it.first == "POST" }.map { (_, path, body) -> path.substringAfterLast('/') to body?.get("rule")?.let { (it as JsonObject)["sequence"]?.jsonPrimitive?.content }.orEmpty() },
        )
        assertEquals(3, session.safeMode.actions.first())
        assertFailsWith<DeviceException> { session.move(rules, listOf("r2"), "r9") }
        assertFailsWith<DeviceException> { session.move(MenuPath.parse("firewall/alias"), listOf("a1"), null) }
        assertEquals("# firewall/filter: r3 before r1 by their sequence", opnsenseCall(rules, EditKind.Move, listOf("r3"), emptyMap(), "r1"))
    }

    @Test
    fun theLogsShowNewestLastAndTheFirewallLogGrowsByDigest() = runTest {
        fun packet(digest: String, time: String, port: String) =
            """{"interface":"vtnet0","action":"pass","dir":"in","protoname":"tcp","src":"192.168.1.2","srcport":"$port","dst":"192.168.1.1","dstport":"443",""" +
                """"tcpflags":"S","__timestamp__":"$time","__digest__":"$digest","label":"anti-lockout rule"}"""
        val (api, session) = session(
            mapOf(
                "POST diagnostics/log/core/system" to """{"rows":[{"timestamp":"2026-10-25T03:05:05","severity":"Notice","process_name":"dhcp6c","pid":"80736","line":" Sending Solicit on vtnet1"},""" +
                    """{"timestamp":"2026-10-25T02:07:50","severity":"Error","process_name":"dhcp6c","pid":"80736","line":" Sending Solicit on vtnet1"}]}""",
                "GET diagnostics/firewall/log?limit=100" to "[${packet("b2", "2026-10-25T04:05:43", "57940")},${packet("b1", "2026-10-25T04:05:32", "33394")}]",
                "GET diagnostics/firewall/log?limit=100&digest=b2" to "[${packet("b3", "2026-10-25T04:05:54", "41000")},${packet("b2", "2026-10-25T04:05:43", "57940")}]",
                "GET interfaces/overview/interfaces_info" to """[{"identifier":"lan","device":"vtnet0","description":"LAN"}]""",
            ),
        )
        val system = session.get(MenuPath.parse("log/system"), null)
        assertEquals(listOf("2026-10-25 02:07:50", "Error", "dhcp6c", "Sending Solicit on vtnet1"), listOf("time", "severity", "program", "message").map { system?.get(it) })
        assertEquals(500, api.calls.first().third?.get("rowCount")?.jsonPrimitive?.content?.toInt())

        val log = MenuPath.parse("log/firewall")
        val first = (session.watch(log).first() as ListEvent.Snapshot).items
        assertEquals(listOf("b1", "b2"), first.map { it.id })
        assertEquals(listOf("2026-10-25 04:05:43", "pass", "LAN", "in", "tcp", "192.168.1.2:57940", "192.168.1.1:443", "S", "anti-lockout rule"), listOf("time", "action", "interface", "direction", "protocol", "source", "destination", "flags", "rule").map { first[1][it] })
        assertEquals(listOf("b1", "b2", "b3"), (session.watch(log).first() as ListEvent.Snapshot).items.map { it.id })
    }

    @Test
    fun theSwitchesOfABridgeAreFlags() = runTest {
        val (_, session) = session(
            mapOf(
                "GET interfaces/bridge_settings/get_item" to """{"bridge":{"deviceName":"","description":"","linklocal":"0","stp":"1","maxage":"20"}}""",
            ),
        )
        val schema = session.describe(MenuPath.parse("interfaces/bridge"))
        assertEquals(listOf(ValueType.Flag, ValueType.Flag, ValueType.Text()), listOf("linklocal", "stp", "maxage").map { schema.argument(it)?.type })
    }

    @Test
    fun dnsmasqListsSaveThroughTheSettingsAndApplyThroughTheService() = runTest {
        val (api, session) = session(
            mapOf(
                "GET dnsmasq/settings/get_host" to """{"host":{"host":"","domain":"","local":"0","ip":{"":{"value":"","selected":1}},"hwaddr":{"":{"value":"","selected":1}},"ignore":"0",""" +
                    """"set_tag":{"":{"value":"None","selected":1},"t1":{"value":"voip","selected":0}},"descr":""}}""",
                "GET dnsmasq/settings/get_host/h1" to """{"host":{"host":"nas","domain":"lan.example","local":"0","ip":{"192.0.2.10":{"value":"192.0.2.10","selected":1}},""" +
                    """"hwaddr":{"02:00:00:aa:bb:cc":{"value":"02:00:00:aa:bb:cc","selected":1}},"ignore":"1","set_tag":{"":{"value":"None","selected":0},"t1":{"value":"voip","selected":1}},"descr":"rd-test"}}""",
                "POST dnsmasq/settings/add_host" to """{"result":"saved","uuid":"h1"}""",
                "POST dnsmasq/settings/set_host/h1" to """{"result":"saved"}""",
                "POST dnsmasq/settings/del_host/h1" to """{"result":"deleted"}""",
                "POST dnsmasq/service/reconfigure" to """{"status":"ok"}""",
            ),
        )
        val hosts = MenuPath.parse("dnsmasq/host")
        val schema = session.describe(hosts)
        assertEquals(listOf("print", "add", "set", "remove"), schema.commands)
        assertEquals(listOf(ValueType.Flag, ValueType.Flag, ValueType.Text()), listOf("local", "ignore", "ip").map { schema.argument(it)?.type })
        assertEquals(mapOf("t1" to "voip"), schema.argument("set_tag")?.labels)
        val host = session.get(hosts, "h1")
        assertEquals(listOf("192.0.2.10", "02:00:00:aa:bb:cc", "1", "t1"), listOf("ip", "hwaddr", "ignore", "set_tag").map { host?.get(it) })
        assertEquals("h1", session.add(hosts, mapOf("host" to "nas", "ip" to "192.0.2.10")))
        session.set(hosts, "h1", mapOf("ignore" to "0"))
        session.remove(hosts, listOf("h1"))
        assertEquals(3, session.safeMode.actions.first())
        assertTrue(session.safeMode.enter())
        assertEquals(0, session.safeMode.actions.first())
        assertEquals(
            listOf(
                "dnsmasq/settings/get_host", "dnsmasq/settings/get_host/h1", "dnsmasq/settings/add_host", "dnsmasq/settings/set_host/h1", "dnsmasq/settings/del_host/h1",
                "dnsmasq/service/reconfigure",
            ),
            api.calls.map { it.second },
        )
        assertEquals<JsonElement?>(Json.parseToJsonElement("""{"host":{"host":"nas","ip":"192.0.2.10"}}"""), api.calls[2].third)
    }

    @Test
    fun keaKeepsItsNestedOptionsFlatWithDotsAndSendsThemNested() = runTest {
        val allocator = """"allocator":{"":{"value":"","selected":1},"iterative":{"value":"iterative","selected":0},"random":{"value":"random","selected":0}}"""
        val (api, session) = session(
            mapOf(
                "GET kea/dhcpv4/get_subnet" to """{"subnet4":{"subnet":"","option_data_autocollect":"1","option_data":{"routers":{"":{"value":"","selected":1}},"domain_name":""},"option":[],""" +
                    """"match-client-id":"1",$allocator,"pools":"","description":""}}""",
                "GET kea/dhcpv4/get_subnet/s1" to """{"subnet4":{"subnet":"10.0.0.0/24","option_data_autocollect":"1","option_data":{"routers":{"10.0.0.1":{"value":"10.0.0.1","selected":1}},""" +
                    """"domain_name":""},"option":[],"match-client-id":"0",$allocator,"pools":"10.0.0.100-10.0.0.150","description":"rd-test"}}""",
                "GET kea/dhcpv4/get_reservation" to """{"reservation":{"subnet":{"s1":{"value":"10.0.0.0/24","selected":0}},"ip_address":"","hw_address":"","hostname":"","description":""}}""",
                "POST kea/dhcpv4/set_subnet/s1" to """{"result":"saved"}""",
                "POST kea/service/reconfigure" to """{"status":"ok"}""",
            ),
        )
        val subnets = MenuPath.parse("kea/subnet")
        val schema = session.describe(subnets)
        assertEquals(listOf(ValueType.Text(), ValueType.Flag, ValueType.Flag), listOf("option_data.routers", "option_data_autocollect", "match-client-id").map { schema.argument(it)?.type })
        assertEquals(listOf("iterative", "random"), schema.argument("allocator")?.choices)
        val subnet = session.get(subnets, "s1")
        assertEquals(
            listOf("10.0.0.0/24", "10.0.0.1", "", "", "0"),
            listOf("subnet", "option_data.routers", "option_data.domain_name", "option", "match-client-id").map { subnet?.get(it) },
        )
        session.set(subnets, "s1", mapOf("option_data.routers" to "10.0.0.2", "option_data.domain_name" to "lan.example", "description" to "rd-test changed"))
        assertEquals<JsonElement?>(
            Json.parseToJsonElement("""{"subnet4":{"option_data":{"routers":"10.0.0.2","domain_name":"lan.example"},"description":"rd-test changed"}}"""),
            api.calls.last().third,
        )
        assertEquals(mapOf("s1" to "10.0.0.0/24"), session.describe(MenuPath.parse("kea/reservation")).argument("subnet")?.labels)
        assertTrue(session.safeMode.enter())
        assertEquals("kea/service/reconfigure", api.calls.last().second)
    }

    @Test
    fun usersAndGroupsUseTheBareVerbsAndAGroupReadsItsMembersFromAList() = runTest {
        val (api, session) = session(
            mapOf(
                "GET auth/group/get" to """{"group":{"gid":"2000","name":"","scope":"user","priv":{"page-all":{"value":"All pages","selected":0}},""" +
                    """"member":[{"value":"root","selected":0},{"value":"rd","selected":0}]}}""",
                "GET auth/group/get/g1" to """{"group":{"gid":"2000","name":"rd-test","scope":"user","priv":{"page-all":{"value":"All pages","selected":1}},""" +
                    """"member":[{"value":"root","selected":0},{"value":"rd","selected":1}]}}""",
                "POST auth/user/search" to """{"rows":[{"uuid":"u1","uid":"0","name":"root","disabled":"0","password":"hash","%password":"","apikeys":"key|hash","otp_seed":"seed",""" +
                    """"group_memberships":"1999","%group_memberships":"admins","descr":"System Administrator"}],"rowCount":1,"total":1,"current":1}""",
                "POST auth/user/add" to """{"result":"saved","uuid":"u2"}""",
                "POST auth/user/set/u2" to """{"result":"saved"}""",
                "POST auth/user/del/u2" to """{"result":"deleted"}""",
            ),
        )
        val groups = MenuPath.parse("system/groups")
        val schema = session.describe(groups)
        assertEquals(ValueType.Enumeration(multiple = true), schema.argument("member")?.type)
        assertEquals(mapOf("0" to "root", "1" to "rd"), schema.argument("member")?.labels)
        assertEquals(mapOf("page-all" to "All pages"), schema.argument("priv")?.labels)
        assertTrue(schema.argument("gid")?.readOnly == true)
        val group = session.get(groups, "g1")
        assertEquals(listOf("1", "page-all"), listOf("member", "priv").map { group?.get(it) })

        val users = MenuPath.parse("system/users")
        val root = (session.watch(users).first() as ListEvent.Snapshot).items.single()
        assertEquals(listOf("u1", "false", "admins", "System Administrator"), listOf(root.id, root["disabled"], root["%group_memberships"], root["descr"]))
        assertFalse(listOf("password", "%password", "apikeys", "otp_seed").any { it in root.values })
        assertEquals("u2", session.add(users, mapOf("name" to "rd-test", "password" to "x", "disabled" to "no")))
        session.set(users, "u2", mapOf("disabled" to "yes"))
        session.remove(users, listOf("u2"))
        assertEquals<JsonElement?>(Json.parseToJsonElement("""{"user":{"name":"rd-test","password":"x","disabled":"0"}}"""), api.calls.first { it.second == "auth/user/add" }.third)
        assertEquals<JsonElement?>(Json.parseToJsonElement("""{"user":{"disabled":"1"}}"""), api.calls.first { it.second == "auth/user/set/u2" }.third)
        assertEquals(0, session.safeMode.actions.first())
    }

    @Test
    fun certificatesAreAReadOnlyListWithDatesAndWithoutKeys() = runTest {
        val (_, session) = session(
            mapOf(
                "POST trust/cert/search" to """{"rows":[{"uuid":"c1","descr":"Web GUI TLS certificate","name":"/CN=OPNsense","caref":"","crt":"LS0t","prv":"LS0t",""" +
                    """"crt_payload":"-----BEGIN CERTIFICATE-----","prv_payload":"-----BEGIN PRIVATE KEY-----","valid_from":"1793444859","valid_to":"1827153373","in_use":"1"}],""" +
                    """"rowCount":1,"total":1,"current":1}""",
            ),
        )
        val certificates = MenuPath.parse("system/certificates")
        assertEquals(listOf("print"), session.describe(certificates).commands)
        val certificate = (session.watch(certificates).first() as ListEvent.Snapshot).items.single()
        assertEquals(listOf("2026-10-31 11:07:39", "2027-11-25 14:36:13"), listOf("valid_from", "valid_to").map { certificate[it] })
        assertFalse(listOf("crt", "prv", "crt_payload", "prv_payload").any { it in certificate.values })
        assertFailsWith<DeviceException> { session.set(certificates, "c1", mapOf("descr" to "rd-test")) }
    }

    @Test
    fun theLeasesOfKeaAndDnsmasqEndAtADateNotInSecondsOfUnix() = runTest {
        val lease = """{"rows":[{"address":"10.10.0.101","hwaddr":"00:00:5e:00:53:65","expire":"1793439812"}],"rowCount":1,"total":1,"current":1}"""
        val (_, session) = session(mapOf("POST kea/leases4/search" to lease, "POST dnsmasq/leases/search" to lease))
        for (path in listOf("services/kea-leases", "services/dnsmasq-leases")) {
            val row = (session.watch(MenuPath.parse(path)).first() as ListEvent.Snapshot).items.single()
            assertEquals("2026-10-31 09:43:32", row["expire"], path)
        }
    }

    @Test
    fun theSystemListsKeepTheNamesOfTheirControllers() = runTest {
        val (api, session) = session(
            mapOf(
                "POST cron/settings/search_jobs" to """{"rows":[{"uuid":"j1","origin":"cron","enabled":"0","minutes":"0","hours":"3","command":"firmware poll",""" +
                    """"%command":"Firmware update check","description":"rd-test"}],"rowCount":1,"total":1,"current":1}""",
                "POST cron/settings/set_job/j1" to """{"result":"saved"}""",
                "POST core/tunables/set_item/t1" to """{"result":"saved"}""",
                "POST cron/service/reconfigure" to """{"status":"ok"}""",
                "POST core/tunables/reconfigure" to """{"status":"ok"}""",
                "POST routing/settings/search_gateway" to """{"total":1,"rowCount":1,"current":1,"rows":[{"interface":"wan","name":"WAN_DHCP6","gateway":"fe80::2",""" +
                    """"uuid":"WAN_DHCP6","disabled":false,"status":"Online","delay":"~"}]}""",
            ),
        )
        val cron = MenuPath.parse("system/cron")
        val job = (session.watch(cron).first() as ListEvent.Snapshot).items.single()
        assertEquals(listOf("j1", "true", "Firmware update check"), listOf(job.id, job["disabled"], job["%command"]))
        session.set(cron, "j1", mapOf("disabled" to "no", "hours" to "4"))
        session.set(MenuPath.parse("system/tunables"), "t1", mapOf("value" to "1"))
        assertEquals<JsonElement?>(Json.parseToJsonElement("""{"job":{"hours":"4","enabled":"1"}}"""), api.calls.first { it.second == "cron/settings/set_job/j1" }.third)
        assertEquals<JsonElement?>(Json.parseToJsonElement("""{"sysctl":{"value":"1"}}"""), api.calls.first { it.second == "core/tunables/set_item/t1" }.third)
        assertTrue(session.safeMode.enter())
        assertEquals(listOf("cron/service/reconfigure", "core/tunables/reconfigure"), api.calls.map { it.second }.filter { it.endsWith("reconfigure") })
        val gateway = (session.watch(MenuPath.parse("system/gateways")).first() as ListEvent.Snapshot).items.single()
        assertEquals(listOf("WAN_DHCP6", "false", "Online"), listOf(gateway.id, gateway["disabled"], gateway["status"]))
    }

    @Test
    fun resourcesAndFirmwareAreSettingsMadeOfSeveralAnswers() = runTest {
        val (_, session) = session(
            mapOf(
                "GET diagnostics/system/systemResources" to """{"memory":{"total":"2102894592","total_frmt":"2005","used":508536950,"used_frmt":"484"}}""",
                "GET diagnostics/system/systemTime" to """{"uptime":"00:02:28","datetime":"Sat Oct 31 11:02:58 UTC 2026","loadavg":"0.24, 0.09, 0.03"}""",
                "GET diagnostics/system/systemDisk" to """{"devices":[{"device":"/dev/ufs/OPNsense_Nano","type":"ufs","blocks":"2.8G","used":"2.1G","available":"503M","used_pct":81,""" +
                    """"mountpoint":"/"},{"device":"tmpfs","type":"tmpfs","blocks":"1.0G","used":"176K","available":"1.0G","used_pct":0,"mountpoint":"/var/log"}]}""",
                "GET diagnostics/cpu_usage/getCPUType" to """["Intel(R) Core(TM) i7 (2 cores, 2 threads)"]""",
                "GET core/firmware/status" to """{"product":{"product_version":"26.7","product_latest":"26.7","product_check":null,"product_license":[]},""" +
                    """"status_msg":"Check first.","status":"none"}""",
            ),
        )
        assertEquals(
            listOf("gateways", "cron", "tunables", "users", "groups", "certificates", "resources", "firmware"),
            session.describe(MenuPath.parse("system")).children,
        )
        val resources = MenuPath.parse("system/resources")
        val schema = session.describe(resources)
        assertEquals(NodeKind.Settings, schema.kind)
        assertEquals(listOf("print"), schema.commands)
        assertTrue(schema.arguments.all { it.readOnly })
        val item = (session.watch(resources).first() as ListEvent.Snapshot).items.single()
        assertEquals(
            listOf("OPNsense.localdomain", "24.7", "Intel(R) Core(TM) i7 (2 cores, 2 threads)", "00:02:28", "2102894592", "508536950", "/: 2.1G/2.8G (81%)\n/var/log: 176K/1.0G (0%)"),
            listOf("hostname", "version", "cpu", "uptime", "memory_total", "memory_used", "disks").map { item[it] },
        )
        assertNull(item["boottime"])
        val firmware = session.get(MenuPath.parse("system/firmware"), null)
        assertEquals(listOf("26.7", "", "none"), listOf("product_version", "product_check", "status").map { firmware?.get(it) })
        val path = MenuPath.parse("system/resource")
        val bar = (session.watch(path).first() as ListEvent.Snapshot).items.single()
        assertTrue(session.has(path))
        assertEquals(bar, session.get(path, null))
        val description = session.describe(path)
        assertEquals(NodeKind.Settings, description.kind)
        assertEquals(listOf("print"), description.commands)
        assertTrue(description.arguments.all { it.readOnly })
        assertEquals(bar.values.keys, description.arguments.map { it.name }.toSet())
        assertEquals(
            mapOf("uptime" to "00:02:28", "load" to "0.24, 0.09, 0.03", "total-memory" to "2102894592", "free-memory" to "1594357642"),
            bar.values,
        )
    }

    private class Silent : ByteStream {
        private val closed = CompletableDeferred<Unit>()

        override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            closed.await()
            return -1
        }

        override suspend fun write(bytes: ByteArray) = Unit

        override fun close() {
            closed.complete(Unit)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aRouterThatGoesSilentEndsTheRequestInsteadOfHoldingItForever() = runTest {
        val silent = HttpsOpnsense("192.0.2.1", "rd-test-key", "rd-test-secret") { Silent() }
        assertEquals(ErrorCategory.ConnectionLost, assertFailsWith<DeviceException> { silent.call("POST", "firewall/filter/apply", JsonObject(emptyMap())) }.category)
        assertEquals(180_000, testScheduler.currentTime)
    }
}
