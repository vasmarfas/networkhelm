package com.vasmarfas.networkhelm.app

import eu.anifantakis.lib.ksafe.KSafe
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class FolderSecretsTest {

    // the key lies in the file beside the values, so that no test asks the keyring of the computer it runs on
    @BeforeTest
    fun keepTheKeyInTheFile() {
        System.setProperty("ksafe.jvm.keyVault", "software")
    }

    @AfterTest
    fun leaveTheKeyToTheSystem() {
        System.clearProperty("ksafe.jvm.keyVault")
    }

    // the changed file goes to a folder of its own: the store writes its file in the background too and would undo a change made under it
    @Test
    fun aSecretTheStoreCannotDecryptIsNotAMissingOne() = runTest {
        val folder = createTempDirectory("networkhelm-secrets").toFile()
        val secrets = secretsIn(folder)
        secrets.put("password/192.0.2.1/admin", "rd-test")
        val file = folder.walk().single { it.isFile }
        val whole = file.readText(Charsets.ISO_8859_1)

        // as behind a keyring that stays locked, the values are there and their key is not
        val away = createTempDirectory("networkhelm-secrets").toFile()
        val keyless = whole.replace("ksafe_key_", "ksafe_off_").also { assertNotEquals(whole, it) }
        away.resolve(file.relativeTo(folder)).apply { parentFile.mkdirs() }.writeText(keyless, Charsets.ISO_8859_1)
        val locked = secretsIn(away)
        val failure = assertFailsWith<IllegalStateException> { locked.get("password/192.0.2.1/admin") }
        assertEquals("the protected store of this device is locked or its key is on another computer: unlock it and start the app again", failure.message)
        assertNull(locked.get("password/192.0.2.2/admin"))

        assertEquals("rd-test", secrets.get("password/192.0.2.1/admin"))
    }

    private fun secretsIn(folder: File) = FolderSecrets(folder) { KSafe(fileName = "routers", baseDir = folder) }
}
