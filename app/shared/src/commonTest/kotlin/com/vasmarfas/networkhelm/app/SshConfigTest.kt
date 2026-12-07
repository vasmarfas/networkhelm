package com.vasmarfas.networkhelm.app

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SshConfigTest {
    private suspend fun config(text: String, files: Map<String, String> = emptyMap()) = SshConfig.read(text) { listOfNotNull(files[it]) }

    @Test
    fun theFirstValueOfAnOptionWinsOverTheBlocksThatMatch() = runTest {
        val config = config(
            """
            Host db
              User root
              User other
            Host *
              User rd-test
              Port 2022
            """.trimIndent(),
        )
        assertEquals(listOf("root", "2022"), config.host("db").let { listOf(it.user, "${it.port}") })
        assertEquals("rd-test", config.host("web").user)
        // Host * on top takes the user of every host, as it does in OpenSSH
        assertEquals("rd-test", config("Host *\n  User rd-test\nHost db\n  User root").host("db").user)
    }

    @Test
    fun masksAndNegatedNamesChooseTheBlocksAndAreNoHosts() = runTest {
        val config = config(
            """
            Host w* !wiki
              Port 2200
            Host web wiki
              HostName %h.lab.example
            Host db?
              User rd-test
            """.trimIndent(),
        )
        assertEquals(listOf("web", "wiki"), config.aliases)
        assertEquals(2200, config.host("web").port)
        assertNull(config.host("wiki").port)
        assertEquals("wiki.lab.example", config.host("wiki").hostName)
        assertEquals("rd-test", config.host("DB1").user)
    }

    @Test
    fun anIncludeInsideAHostBlockAppliesOnlyWhereTheBlockDoes() = runTest {
        val config = config(
            """
            Include common
            Host lab
              Include lab.d/*
              HostName 192.0.2.70
            Host other
              HostName 192.0.2.71
            """.trimIndent(),
            mapOf("common" to "Host bastion\n  HostName 192.0.2.50", "lab.d/*" to "User rd-test\nPort 2201"),
        )
        assertEquals(listOf("bastion", "lab", "other"), config.aliases)
        assertEquals(listOf("192.0.2.70", "rd-test", "2201"), config.host("lab").let { listOf(it.hostName, it.user, "${it.port}") })
        assertEquals(listOf("192.0.2.71", "", "null"), config.host("other").let { listOf(it.hostName, it.user, "${it.port}") })
    }

    @Test
    fun matchBlocksAreLeftOutAndAnIncludeLoopEnds() = runTest {
        val config = config(
            "Include loop\nMatch host db\n  User nobody\nHost db\n  HostName 192.0.2.9",
            mapOf("loop" to "Include loop\nHost loop\n  HostName 192.0.2.99"),
        )
        assertEquals("", config.host("db").user)
        assertEquals(listOf("loop", "db"), config.aliases)
    }

    @Test
    fun quotesEqualSignsAndCommentsAreReadAsOpenSshReadsThem() = runTest {
        val config = config(
            "\uFEFF# keys\nHost=db # the database\n  HostName = \"192.0.2.5\"\n  Port=2022\n  IdentityFile \"~/.ssh/my key\" # the second\n  proxyjump none",
        )
        val db = config.host("db")
        assertEquals(listOf("db"), config.aliases)
        assertEquals(listOf("192.0.2.5", "2022", "~/.ssh/my key"), listOf(db.hostName, "${db.port}", db.identity))
        assertEquals(emptyList<String>(), db.jump)
    }

    @Test
    fun theHopsOfProxyJumpBecomeRoutersOfTheirOwnBeforeTheHostBehindThem() = runTest {
        val config = config(
            """
            Host bastion
              HostName 192.0.2.50
              Port 2222
              IdentityFile ~/.ssh/id_rd_test
            Host db
              HostName 10.0.0.9
              ProxyJump bastion
            Host internal
              HostName 10.0.0.10
              User root
              ProxyJump ssh://admin@192.0.2.60:2201,inner
            Host inner
              HostName 10.0.0.5
            Host six
              HostName 2001:db8::6
              Port 2206
              ProxyJump [2001:db8::1]:22
            Host a
              ProxyJump b
            Host b
              ProxyJump a
            Host *
              User rd-test
            """.trimIndent(),
        )
        val found = sshImport(config, "local")
        assertEquals(
            listOf(
                SavedRouter("192.0.2.50:2222", "rd-test", Access.Ssh, comment = "bastion"),
                SavedRouter("10.0.0.9", "rd-test", Access.Ssh, comment = "db", via = "192.0.2.50:2222"),
                SavedRouter("192.0.2.60:2201", "admin", Access.Ssh),
                // a hop of a chain without a ProxyJump of its own is reached through the hop before it, as with ssh -J
                SavedRouter("10.0.0.5", "rd-test", Access.Ssh, comment = "inner", via = "192.0.2.60:2201"),
                SavedRouter("10.0.0.10", "root", Access.Ssh, comment = "internal", via = "10.0.0.5"),
                SavedRouter("2001:db8::1", "rd-test", Access.Ssh),
                SavedRouter("[2001:db8::6]:2206", "rd-test", Access.Ssh, comment = "six", via = "2001:db8::1"),
            ),
            found.routers,
        )
        assertEquals(mapOf(("192.0.2.50:2222" to "rd-test") to "~/.ssh/id_rd_test"), found.identities)
        assertEquals(2, found.skipped)
    }

    @Test
    fun aHostWithoutAUserTakesTheAccountOfThisComputer() = runTest {
        val found = sshImport(config("Host db\n  HostName 192.0.2.9"), "local")
        assertEquals(listOf(SavedRouter("192.0.2.9", "local", Access.Ssh, comment = "db")), found.routers)
    }
}
