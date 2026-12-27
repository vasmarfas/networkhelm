package com.vasmarfas.networkhelm.ui.sync

import com.vasmarfas.networkhelm.app.Access
import com.vasmarfas.networkhelm.app.AppSettings
import com.vasmarfas.networkhelm.app.FileStorage
import com.vasmarfas.networkhelm.app.MemorySecrets
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.app.Snippet
import com.vasmarfas.networkhelm.app.Snippets
import com.vasmarfas.networkhelm.app.Version130
import com.vasmarfas.networkhelm.app.passwordKey
import com.vasmarfas.networkhelm.app.sshKeyKey
import com.vasmarfas.networkhelm.sync.DeviceContent
import com.vasmarfas.networkhelm.sync.DirectoryFolder
import com.vasmarfas.networkhelm.sync.FolderService
import com.vasmarfas.networkhelm.sync.Hlc
import com.vasmarfas.networkhelm.sync.Keys
import com.vasmarfas.networkhelm.sync.Record
import com.vasmarfas.networkhelm.sync.SyncLocal
import com.vasmarfas.networkhelm.sync.Synchronizer
import com.vasmarfas.networkhelm.sync.VAULT
import com.vasmarfas.networkhelm.sync.createVault
import com.vasmarfas.networkhelm.sync.newDevice
import com.vasmarfas.networkhelm.sync.readState
import com.vasmarfas.networkhelm.sync.recordId
import com.vasmarfas.networkhelm.sync.recordJson
import com.vasmarfas.networkhelm.sync.statePath
import com.vasmarfas.networkhelm.sync.writeState
import com.vasmarfas.networkhelm.transport.FileTrustStore
import com.vasmarfas.networkhelm.transport.TrustKind
import com.vasmarfas.networkhelm.transport.Trusted
import com.vasmarfas.networkhelm.ui.main.DockerTemplates
import com.vasmarfas.networkhelm.ui.main.SavedTab
import com.vasmarfas.networkhelm.ui.main.SavedTunnel
import com.vasmarfas.networkhelm.ui.main.SavedWindow
import com.vasmarfas.networkhelm.ui.main.SavedWorkspaces
import com.vasmarfas.networkhelm.ui.main.StackTemplate
import com.vasmarfas.networkhelm.ui.main.envNames
import com.vasmarfas.networkhelm.ui.table.CommentMode
import com.vasmarfas.networkhelm.ui.theme.ThemeFile
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PASSWORD = "router password 7Qp"
private val HERE = "3f".repeat(32)
private val THERE = "c4".repeat(32)
private val tabJson = Json { ignoreUnknownKeys = true }
private val tunnels = ListSerializer(SavedTunnel.serializer())

class SyncStoresTest {
    private val serviceFolder = createTempDirectory("networkhelm-service").toFile()
    private val service = FolderService(DirectoryFolder(serviceFolder))
    private lateinit var keys: Keys

    private suspend fun vault() {
        val (bytes, made) = createVault("correct horse battery staple", null, newDevice(), passes = 1, memory = 8192)
        service.writeIf(VAULT, bytes, null)
        keys = made
    }

    // a device of the vault with its stores in a data folder of its own, the folder of another copy of the app where two share one; a
    // device that does not trust keeps no fingerprints from one run to the next, as a page in a browser
    private inner class Device(val folder: File = createTempDirectory("networkhelm-device").toFile(), withSecrets: Boolean = false, trusts: Boolean = true) {
        val storage = FileStorage(folder)
        val secrets = MemorySecrets()
        val routers = SavedRouters(storage)
        val snippets = Snippets(storage)
        val settings = AppSettings(storage)
        val templates = DockerTemplates(storage)
        val trust = FileTrustStore(File(folder, "known-routers"))
        val trusted = TrustRecords(trust, storage)
        val files = RouterFiles(storage)
        private val stores = SyncStores(routers, snippets, settings, templates, trusted.takeIf { trusts }, files, secrets, storage, emptySet(), withSecrets)

        // what the user does while a round runs, after it read the stores and before the merged records go in
        var between: suspend () -> Unit = {}
        lateinit var sync: Synchronizer

        suspend fun start(legacy: Boolean = false): Device {
            settings.load()
            routers.load()
            snippets.load()
            templates.load()
            val local = object : SyncLocal by stores {
                override fun toState(records: List<Record>) = if (legacy) records else stores.toState(records)
                override fun fromState(records: List<Record>) = if (legacy) records else stores.fromState(records)

                override suspend fun apply(records: List<Record>) {
                    between()
                    stores.apply(records)
                }
            }
            sync = Synchronizer(service, keys, newDevice(), DeviceContent("test", "test", "1.4.0", 0), local, storage)
            return this
        }
    }

    @Test
    fun anOlderDeviceKeepsTheSwitchInItsStateWithoutOpeningItAsAnotherProtocol() = runTest {
        vault()
        val a = Device().start()
        val older = Device().start(legacy = true)
        val router = SavedRouter("192.0.2.19", "", Access.Snmp, comment = "uplink")
        val switch = router.copy(protocol = Access.SwOs)
        a.routers.save(router)
        a.sync.round()
        older.sync.round()
        assertEquals(listOf(router), older.routers.routers.value)
        a.sync.round()
        a.routers.save(switch)
        a.sync.round()
        older.sync.round()
        assertTrue(older.routers.routers.value.isEmpty())
        assertFalse(a.sync.round().wrote)
        assertFalse(older.sync.round().wrote)
        val b = Device().start()
        b.sync.round()
        assertEquals(listOf(switch), b.routers.routers.value)
        b.routers.save(switch.copy(comment = "switch"))
        b.sync.round()
        older.sync.round()
        a.sync.round()
        assertEquals(listOf(switch.copy(comment = "switch")), a.routers.routers.value)
        a.routers.save(router)
        a.sync.round()
        older.sync.round()
        b.sync.round()
        assertEquals(listOf(router), older.routers.routers.value)
        assertEquals(listOf(router), b.routers.routers.value)
        b.routers.save(switch)
        b.sync.round()
        older.sync.round()
        a.sync.round()
        assertEquals(listOf(switch), a.routers.routers.value)
        a.routers.remove(switch)
        a.sync.round()
        older.sync.round()
        b.sync.round()
        assertTrue(b.routers.routers.value.isEmpty())
        assertFalse(a.sync.round().wrote)
        assertTrue(Device().start().also { it.sync.round() }.routers.routers.value.isEmpty())
    }

    @Test
    fun switchingTheVaultFormatKeepsTheOriginalStampAndOneEntry() = runTest {
        vault()
        val switch = SavedRouter("192.0.2.12", "", Access.SwOs)
        val previous = Device().start(legacy = true)
        previous.routers.save(switch)
        previous.sync.round()
        val initial = previous.routers.records.all.single()
        val current = Device().start()
        current.sync.round()
        assertEquals(listOf(switch), current.routers.routers.value)
        assertEquals(initial, current.routers.records.all.single())
        assertFalse(current.sync.round().wrote)
        val next = Device().start()
        next.sync.round()
        assertEquals(listOf(switch), next.routers.routers.value)
        assertEquals(initial, next.routers.records.all.single())
    }

    @Test
    fun routersSnippetsSharedSettingsThemesAndTemplatesReachTheOtherDevice() = runTest {
        vault()
        val a = Device().start()
        val b = Device().start()
        a.routers.save(SavedRouter("192.0.2.1", "admin", group = "lab", comment = "core"))
        a.secrets.put(passwordKey("192.0.2.1", "admin"), PASSWORD)
        a.snippets.save(emptyList(), listOf(Snippet("Routes", "/ip route print")))
        a.settings.change { it.copy(hidePasswords = false, scale = 1.5f) }
        a.settings.keep(ThemeFile("Mine"))
        a.templates.put(StackTemplate("web", "services: {}"))
        a.sync.round()
        b.sync.round()

        assertEquals(a.routers.routers.value, b.routers.routers.value)
        assertEquals(listOf(Snippet("Routes", "/ip route print")), b.snippets.all.value)
        assertFalse(b.settings.current.hidePasswords)
        assertEquals(1f, b.settings.current.scale)
        assertEquals(listOf("Mine"), b.settings.themes.map { it.name })
        assertEquals(listOf(StackTemplate("web", "services: {}")), b.templates.all.value)
        assertNull(b.secrets.get(passwordKey("192.0.2.1", "admin")))
        // the list stays one that 1.3.0 reads
        val listed = assertNotNull(b.storage.read(SavedRouters.FILE))
        val older = Version130.listJson.decodeFromString(ListSerializer(Version130.SavedRouter.serializer()), listed)
        assertEquals(listOf(Version130.SavedRouter("192.0.2.1", "admin", group = "lab", comment = "core")), older)
    }

    // one command in two folders goes to the other device as two snippets, and a snippet moved to another folder leaves the old one
    @Test
    fun snippetsKeepTheirFoldersOnTheOtherDevice() = runTest {
        vault()
        val a = Device().start()
        val b = Device().start()
        val login = Snippet("Login", "start shell user root\\r", "AAA/cao")
        val routes = Snippet("Routes", "/ip route print")
        a.snippets.save(emptyList(), listOf(login, login.copy(folder = "AAA/xyz"), routes))
        a.sync.round()
        b.sync.round()
        assertEquals(3, b.snippets.all.value.size)
        assertEquals(setOf(login, login.copy(folder = "AAA/xyz"), routes), b.snippets.all.value.toSet())

        b.snippets.save(b.snippets.all.value, b.snippets.all.value.map { if (it.folder == "AAA/xyz") it.copy(folder = "BBB") else it })
        b.sync.round()
        a.sync.round()
        assertEquals(3, a.snippets.all.value.size)
        assertEquals(setOf(login, login.copy(folder = "BBB"), routes), a.snippets.all.value.toSet())
    }

    // a device with no file of settings yet takes the shared ones with its first round; a setting the user changes while a round runs
    // stays, and the next round brings the rest and takes the change to the other device
    @Test
    fun aSettingChangedWhileARoundRunsStaysAndTheRestComesWithTheNextRound() = runTest {
        vault()
        val a = Device().start()
        a.settings.change { it.copy(hidePasswords = false, checkUpdates = false) }
        a.sync.round()
        val b = Device().start()
        b.between = { b.settings.change { it.copy(confirmRemoval = false) } }
        b.sync.round()
        assertFalse(b.settings.current.confirmRemoval)
        assertTrue(b.settings.current.hidePasswords)
        b.between = {}
        b.sync.round()
        assertFalse(b.settings.current.confirmRemoval)
        assertFalse(b.settings.current.hidePasswords)
        assertFalse(b.settings.current.checkUpdates)
        a.sync.round()
        assertFalse(a.settings.current.confirmRemoval)
    }

    @Test
    fun aRouterRemovedOnOneDeviceGoesFromTheOther() = runTest {
        vault()
        val a = Device().start()
        val b = Device().start()
        a.routers.save(SavedRouter("192.0.2.1", "admin"))
        a.routers.save(SavedRouter("192.0.2.2", "admin"))
        a.sync.round()
        b.sync.round()
        b.routers.remove(SavedRouter("192.0.2.1", "admin"))
        b.sync.round()
        a.sync.round()
        assertEquals(listOf(SavedRouter("192.0.2.2", "admin")), a.routers.routers.value)
    }

    // the value goes from the protected store of one device to that of the other; files hold a keyed hash of it, the service its cipher
    @Test
    fun passwordsGoOnlyWhenLetAndNeverLieInAFileInTheClear() = runTest {
        vault()
        val a = Device(withSecrets = true).start()
        val b = Device(withSecrets = true).start()
        val kept = Device().start()
        a.routers.save(SavedRouter("192.0.2.1", "admin"))
        a.secrets.put(passwordKey("192.0.2.1", "admin"), PASSWORD)
        a.secrets.put(sshKeyKey("192.0.2.1", "admin"), "private key 2Hx")
        a.sync.round()
        b.sync.round()
        kept.sync.round()
        assertEquals(PASSWORD, b.secrets.get(passwordKey("192.0.2.1", "admin")))
        assertEquals("private key 2Hx", b.secrets.get(sshKeyKey("192.0.2.1", "admin")))
        assertNull(kept.secrets.get(passwordKey("192.0.2.1", "admin")))
        for (file in listOf(a.folder, b.folder, kept.folder, serviceFolder).flatMap { it.walk().filter(File::isFile).toList() }) {
            val text = file.readBytes().decodeToString()
            assertFalse(PASSWORD in text || "private key 2Hx" in text, file.path)
        }

        a.secrets.delete(passwordKey("192.0.2.1", "admin"))
        a.sync.round()
        b.sync.round()
        assertNull(b.secrets.get(passwordKey("192.0.2.1", "admin")))
        assertEquals("private key 2Hx", b.secrets.get(sshKeyKey("192.0.2.1", "admin")))
    }

    // a template goes to the other devices without the box of passwords and lies in a plain file: its .env keeps the names of the
    // variables, and none of their values
    @Test
    fun aTemplateKeepsTheNamesOfTheVariablesOfItsEnvAndNoneOfTheirValues() {
        val env = "# the database\nDB_USER=nh\nexport DB_PASSWORD = rd-test-secret\n\nPORT=8080\nDB_USER=again\nDEBUG\n"
        assertEquals("DB_USER=\nDB_PASSWORD=\nPORT=\nDEBUG=\n", envNames(env))
        assertEquals("", envNames(""))
    }

    // a secret this device cannot place, as one a newer version sends without its router, keeps its value in the state alone
    @Test
    fun aSecretWithoutItsRouterLiesInNoFileInTheClear() = runTest {
        vault()
        val b = Device(withSecrets = true).start()
        val other = newDevice()
        val orphan = Record("secret.password", recordId("lost"), Hlc(1_800_000_000_000, 0, "e"), data = JsonObject(mapOf("value" to JsonPrimitive("orphan value 7Qz"))))
        service.write(statePath(other), writeState(keys, other, 1, listOf(orphan)))
        b.sync.round()
        for (file in b.folder.walk().filter(File::isFile)) assertFalse("orphan value 7Qz" in file.readBytes().decodeToString(), file.path)
    }

    // a newer version added a field to a router: the file of the routers stays as this version and 1.3.0 read it, the records keep the
    // field and the stamp of the newer device, and matching the file stamps nothing anew
    @Test
    fun aFieldOfANewerVersionStaysInTheRecordsAndOutOfTheFile() = runTest {
        vault()
        val b = Device().start()
        val newer = newDevice()
        val data = recordJson.encodeToJsonElement(SavedRouter.serializer(), SavedRouter("192.0.2.9", "admin")).jsonObject + ("colour" to JsonPrimitive("red"))
        val record = Record("router", recordId("192.0.2.9", "admin"), Hlc(1_700_000_000_000, 0, "newer"), data = JsonObject(data))
        service.write(statePath(newer), writeState(keys, newer, 1, listOf(record)))
        b.sync.round()
        assertEquals(listOf(SavedRouter("192.0.2.9", "admin")), b.routers.routers.value)
        assertFalse("colour" in assertNotNull(b.storage.read(SavedRouters.FILE)))
        b.routers.load()
        val kept = b.routers.records.all.single()
        assertEquals(JsonPrimitive("red"), kept.data["colour"])
        assertEquals("newer", kept.hlc.device)
    }

    // a newer version added a protocol, a setting and a choice of another one: this version shows none of them, and removes none
    @Test
    fun whatANewerVersionAddedIsNeitherShownNorRemoved() = runTest {
        vault()
        val b = Device().start()
        val newer = newDevice()
        fun came(kind: String, id: String, vararg data: Pair<String, JsonElement>) = Record(kind, id, Hlc(1_700_000_000_000, 0, "newer"), data = JsonObject(mapOf(*data)))
        val added = listOf(
            came("router", recordId("192.0.2.9", "admin"), "address" to JsonPrimitive("192.0.2.9"), "user" to JsonPrimitive("admin"), "protocol" to JsonPrimitive("Telepathy")),
            came("theme", "Glass", "name" to JsonPrimitive("Glass"), "font" to JsonPrimitive("Runes")),
            came("setting", "hologram", "value" to JsonPrimitive(true)),
            came("setting", "comments", "value" to JsonPrimitive("Sideways")),
        )
        service.write(statePath(newer), writeState(keys, newer, 1, added + came("setting", "hidePasswords", "value" to JsonPrimitive(false))))
        repeat(2) { b.sync.round() }
        assertTrue(b.routers.routers.value.isEmpty() && b.settings.themes.isEmpty())
        assertEquals(CommentMode.Above, b.settings.current.comments)
        assertFalse(b.settings.current.hidePasswords)
        b.settings.change { it.copy(checkUpdates = false) }
        b.sync.round()
        val (id, stored) = service.list().map { it.path }.filter { it.startsWith("state/") && it != statePath(newer) }.map { it.substringAfter('/') to service.read(it) }.single()
        val state = readState(keys, id, assertNotNull(stored).bytes).content.records.associateBy { it.kind to it.id }
        for (record in added) assertEquals(record, state[record.kind to record.id])
    }

    // the version before the update could not read an entry and left it in the records only, where it named it
    @Test
    fun whatAVersionDidNotKnowComesIntoItsListsWithItsUpdate() = runTest {
        vault()
        val b = Device().start()
        b.routers.save(SavedRouter("192.0.2.8", "admin"))
        val alone = b.storage.read(SavedRouters.FILE).orEmpty()
        b.routers.save(SavedRouter("192.0.2.9", "admin"))
        b.settings.keep(ThemeFile("Glass"))
        b.sync.round()
        for ((file, text, id) in listOf(Triple("routers", alone, recordId("192.0.2.9", "admin")), Triple("themes", "[]", "Glass"))) {
            b.storage.write("$file.json", text)
            val records = Json.parseToJsonElement(b.storage.read("$file.records.json").orEmpty()).jsonObject
            b.storage.write("$file.records.json", JsonObject(records + ("unread" to JsonArray(listOf(JsonPrimitive(id))))).toString())
        }
        repeat(2) {
            val updated = Device(b.folder).start()
            updated.sync.round()
            assertEquals(listOf("192.0.2.8", "192.0.2.9"), updated.routers.routers.value.map { it.address })
            assertEquals(listOf("Glass"), updated.settings.themes.map { it.name })
        }
    }

    // a power cut or a hand takes the files of the lists on one device, not what is in them, and nothing goes on the others
    @Test
    fun aLostOrEmptyFileComesBackFromItsRecords() = runTest {
        vault()
        val a = Device().start()
        val b = Device().start()
        a.routers.save(SavedRouter("192.0.2.1", "admin", group = "lab"))
        a.routers.save(SavedRouter("192.0.2.2", "admin"))
        a.snippets.save(emptyList(), listOf(Snippet("Routes", "/ip route print")))
        a.templates.put(StackTemplate("web", "services: {}"))
        a.settings.keep(ThemeFile("Mine"))
        a.settings.change { it.copy(checkUpdates = false, rowSpacing = 4) }
        a.sync.round()
        b.sync.round()
        val files = listOf(SavedRouters.FILE, Snippets.FILE, "docker-templates.json", "themes.json", "settings.json").map { File(a.folder, it) }
        for (spoil in listOf<(File) -> Unit>({ it.delete() }, { it.writeText("") })) {
            files.forEach(spoil)
            val again = Device(a.folder).start()
            again.sync.round()
            b.sync.round()
            for (device in listOf(again, b)) {
                assertEquals(setOf("192.0.2.1", "192.0.2.2"), device.routers.routers.value.map { it.address }.toSet())
                assertEquals(listOf("Routes"), device.snippets.all.value.map { it.name })
                assertEquals(listOf("web"), device.templates.all.value.map { it.name })
                assertEquals(listOf("Mine"), device.settings.themes.map { it.name })
                assertFalse(device.settings.current.checkUpdates)
            }
            assertEquals(4, again.settings.current.rowSpacing)
            again.routers.save(SavedRouter("192.0.2.1", "admin", group = "lab"))
            assertNull(again.routers.failure)
        }
    }

    // the version a device had did not know the limit of the fleet: what it takes for removed stays, and its update brings only a default
    @Test
    fun aNewSettingChosenOnOneDeviceOutlivesTheVersionThatDidNotKnowItAndItsUpdate() = runTest {
        vault()
        val a = Device().start()
        a.settings.change { it.copy(fleetLimit = 80) }
        a.sync.round()
        val folder = createTempDirectory("networkhelm-older").toFile()
        val tombstone = Record("setting", "fleetLimit", Hlc(System.currentTimeMillis() + 60_000, 0, "older"), deleted = true)
        val older = newDevice()
        service.write(statePath(older), writeState(keys, older, 1, listOf(tombstone)))
        a.sync.round()
        assertEquals(80, a.settings.current.fleetLimit)
        assertFalse(a.sync.round().wrote)

        File(folder, "settings.json").writeText("{}")
        File(folder, "settings.records.json").writeText(JsonObject(mapOf("records" to recordJson.encodeToJsonElement(ListSerializer(Record.serializer()), listOf(tombstone)))).toString())
        val b = Device(folder).start()
        b.sync.round()
        a.sync.round()
        assertEquals(listOf(80, 80), listOf(a, b).map { it.settings.current.fleetLimit })
    }

    @Test
    fun theFilesOf130ReachTheOtherDeviceWhole() = runTest {
        vault()
        val folder = createTempDirectory("networkhelm-130").toFile()
        val routers = listOf(Version130.SavedRouter("192.0.2.1", "admin", group = "lab"), Version130.SavedRouter("192.0.2.3", "monitor", comment = "snmp"))
        File(folder, SavedRouters.FILE).writeText(Version130.listJson.encodeToString(ListSerializer(Version130.SavedRouter.serializer()), routers))
        val a = Device(folder).start()
        val b = Device().start()
        a.sync.round()
        b.sync.round()
        assertEquals(listOf(SavedRouter("192.0.2.3", "monitor", comment = "snmp"), SavedRouter("192.0.2.1", "admin", group = "lab")), b.routers.routers.value)
        val listed = assertNotNull(a.storage.read(SavedRouters.FILE))
        assertEquals(routers, Version130.listJson.decodeFromString(ListSerializer(Version130.SavedRouter.serializer()), listed))
        assertTrue(File(folder, "routers-1.3.json").isFile)
    }

    // the trust of one device spares the others the question; a line of another form stays in its file and goes nowhere, and a device
    // that keeps no fingerprints passes them on without taking them away
    @Test
    fun aFingerprintTrustedOnOneDeviceIsTrustedOnTheOthers() = runTest {
        vault()
        val a = Device().start()
        val browser = Device(trusts = false).start()
        val b = Device().start()
        a.trust.put("192.0.2.1", 8729, TrustKind.Tls, HERE)
        File(a.folder, "known-routers").appendText("Quic 192.0.2.7 443 $THERE\n")
        a.sync.round()
        browser.sync.round()
        browser.sync.round()
        b.sync.round()
        assertEquals(listOf(Trusted("192.0.2.1", 8729, TrustKind.Tls, HERE)), b.trust.all())
        assertTrue("Quic 192.0.2.7 443 $THERE" in File(a.folder, "known-routers").readText())
    }

    // both devices trusted a key for one address before the vault: the merge picks one, and the device whose key lost is asked while it
    // keeps its own, with no writes on and on. Insisting on its key turns the question to the other device; taking the other key ends it
    @Test
    fun twoFingerprintsOfOneAddressAreNotChosenSilently() = runTest {
        vault()
        val a = Device().start()
        val b = Device().start()
        a.trust.put("192.0.2.1", 8729, TrustKind.Tls, HERE)
        b.trust.put("192.0.2.1", 8729, TrustKind.Tls, THERE)
        a.sync.round()
        b.sync.round()
        a.sync.round()
        assertEquals(HERE, a.trust.get("192.0.2.1", 8729, TrustKind.Tls))
        assertEquals(THERE, b.trust.get("192.0.2.1", 8729, TrustKind.Tls))
        val (asked, other) = if (a.trusted.disputes.value.isEmpty()) b to a else a to b
        val dispute = asked.trusted.disputes.value.single()
        assertEquals(other.trust.get("192.0.2.1", 8729, TrustKind.Tls), dispute.there)
        assertTrue(other.trusted.disputes.value.isEmpty())
        assertFalse(a.sync.round().wrote)
        assertFalse(b.sync.round().wrote)

        asked.trusted.settle(dispute, take = false)
        asked.sync.round()
        other.sync.round()
        assertTrue(asked.trusted.disputes.value.isEmpty())
        val turned = other.trusted.disputes.value.single()
        assertEquals(asked.trust.get("192.0.2.1", 8729, TrustKind.Tls), turned.there)
        other.trusted.settle(turned, take = true)
        other.sync.round()
        asked.sync.round()
        assertEquals(asked.trust.get("192.0.2.1", 8729, TrustKind.Tls), other.trust.get("192.0.2.1", 8729, TrustKind.Tls))
        assertTrue(a.trusted.disputes.value.isEmpty() && b.trusted.disputes.value.isEmpty())
    }

    // the files of a router as its tab writes them: the named workspaces and the tunnels go to the other device, the workspace each
    // device shows and the layout without a name stay, a removal comes back and the tunnels of a device keep their order
    @Test
    fun namedWorkspacesAndTunnelsOfARouterReachTheOtherDevice() = runTest {
        vault()
        val a = Device().start()
        val b = Device().start()
        val window = SavedWindow("Firewall", listOf(SavedTab("Filter Rules", "ip/firewall/filter")), 0, 120f, 40f, 640f, 360f)
        a.files.opened("rd-test-id")
        a.storage.write("workspaces-rd-test-id.json", tabJson.encodeToString(SavedWorkspaces.serializer(), SavedWorkspaces("Firewall", mapOf("Firewall" to listOf(window), "Empty" to emptyList()))))
        a.storage.write("workspace-rd-test-id.json", "[]")
        a.storage.write("tunnels-rd-test-id.json", tabJson.encodeToString(tunnels, listOf(SavedTunnel(8080, "10.0.0.2", 80))))
        a.sync.round()
        b.sync.round()
        val came = tabJson.decodeFromString(SavedWorkspaces.serializer(), assertNotNull(b.storage.read("workspaces-rd-test-id.json")))
        assertEquals("", came.current)
        assertEquals(setOf("Firewall", "Empty"), came.layouts.keys)
        assertEquals(120f, came.layouts.getValue("Firewall").single().x)
        assertNull(b.storage.read("workspace-rd-test-id.json"))
        assertEquals(listOf(SavedTunnel(8080, "10.0.0.2", 80)), tabJson.decodeFromString(tunnels, assertNotNull(b.storage.read("tunnels-rd-test-id.json"))))

        b.storage.write("workspaces-rd-test-id.json", tabJson.encodeToString(SavedWorkspaces.serializer(), SavedWorkspaces("", mapOf("Firewall" to listOf(window)))))
        b.storage.write("tunnels-rd-test-id.json", tabJson.encodeToString(tunnels, listOf(SavedTunnel(2222, "10.0.0.3", 22), SavedTunnel(8080, "10.0.0.2", 80))))
        b.sync.round()
        a.sync.round()
        val back = tabJson.decodeFromString(SavedWorkspaces.serializer(), assertNotNull(a.storage.read("workspaces-rd-test-id.json")))
        assertEquals("Firewall", back.current)
        assertEquals(setOf("Firewall"), back.layouts.keys)
        assertEquals(listOf(SavedTunnel(8080, "10.0.0.2", 80), SavedTunnel(2222, "10.0.0.3", 22)), tabJson.decodeFromString(tunnels, assertNotNull(a.storage.read("tunnels-rd-test-id.json"))))
        assertFalse(a.sync.round().wrote)
    }

    // the copy that holds the lock of the folder runs the rounds and takes what the other copy saved there
    @Test
    fun ofTwoCopiesOnOneFolderOneSynchronisesAndTakesTheEditsOfTheOther() = runTest {
        vault()
        val folder = createTempDirectory("networkhelm-copies").toFile()
        val first = syncLock(folder)
        assertTrue(first())
        assertFalse(syncLock(folder)())
        val syncing = Device(folder).start()
        val other = Device(folder)
        other.routers.load()
        other.routers.save(SavedRouter("192.0.2.5", "admin"))
        syncing.sync.round()
        val b = Device().start()
        b.sync.round()
        assertEquals(listOf(SavedRouter("192.0.2.5", "admin")), b.routers.routers.value)
        assertTrue(first())
    }
}
