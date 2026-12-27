package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.ssh.ExecResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LinuxProxySquidTest {

    private fun ok(output: String = "") = ExecResult(output, "", 0)

    private val device = DeviceInfo(Platform.Ssh, "rd-test", "Linux 6.8.4", "x86_64", "", emptySet(), setOf("read", "write"))

    private suspend fun SshHostSession.rows(path: String) = (watch(MenuPath.parse(path)).first() as ListEvent.Snapshot).items

    private val squid = MenuPath.parse("proxy/squid")
    private val access = MenuPath.parse("proxy/squid/access")
    private val user = MenuPath.parse("proxy/squid/user")

    // squid.conf of the package of Squid 5.7 on Debian 12 without its comments, in part, written by that package and not recorded
    private val conf = listOf(
        "acl localnet src 10.0.0.0/8\t\t# RFC 1918 local private network (LAN)", "acl localnet src 192.168.0.0/16\t\t# RFC 1918 local private network (LAN)",
        "acl SSL_ports port 443", "acl Safe_ports port 80\t\t# http", "acl Safe_ports port 443\t\t# https", "http_access deny !Safe_ports",
        "http_access deny CONNECT !SSL_ports", "http_access allow localhost manager", "http_access deny manager", "include /etc/squid/conf.d/*.conf",
        "http_access allow localhost", "http_access deny all", "http_port 3128", "coredump_dir /var/spool/squid",
    )

    private val file = "#\n# Recommended minimum configuration:\n#\n${conf.joinToString("\n")}\ncache_peer parent.example.net parent 3128 0 no-query login=nh-peer:rd-test-peer\n"

    // the read: the password of the peer masked by the host, its user apart, the users of basic_ncsa_auth by name
    private fun state(auth: Boolean) = "--nh-squid-- active enabled\n--nh-squid-version-- 5.7\n--nh-squid-helper-- /usr/lib/squid/basic_ncsa_auth\n" +
        "--nh-squid-parent-user-- nh-peer\n--nh-squid-conf--\n" +
        (if (auth) "auth_param basic program /usr/lib/squid/basic_ncsa_auth /etc/squid/passwords\n" else "") + conf.joinToString("\n") +
        "\ncache_peer parent.example.net parent 3128 0 no-query login=(hidden)\n" + (if (auth) "--nh-squid-users-- /etc/squid/passwords\nalice\nbob\n" else "")

    private fun host(state: String, vararg more: Pair<String, ExecResult>) = VpnHost(
        more.toList() + listOf(
            "for t in" to ok("squid\nsystemctl\napt-get\nss\n"), "id -u" to ok("0\n"), "c=/etc/squid/squid.conf" to ok(state), "cat /etc/squid/squid.conf" to ok(file),
            "umask 077; mkdir -p" to ok(), "rm -f" to ok(), "squid -k" to ok(), "[ -e " to ok(), "umask 077; t=" to ok(), "systemctl" to ok(),
        ),
    )

    @Test
    fun theSettingsRulesAclsAndUsersComeFromSquidConfAndTheFileOfBasicAuth() = runTest {
        val session = SshHostSession(host(state(auth = true)), device, linux = true)
        val row = session.rows("proxy/squid").single()
        assertEquals(listOf("active", "true", "5.7", "3128", "true", "2"), listOf("state", "autostart", "version", "http-port", "auth", "users").map { row[it] })
        assertEquals(
            listOf("deny !Safe_ports", "deny CONNECT !SSL_ports", "allow localhost manager", "deny manager", "allow localhost", "deny all"),
            session.rows("proxy/squid/access").map { "${it["action"]} ${it["acls"]}" },
        )
        val acl = session.rows("proxy/squid/acl").first()
        assertEquals(listOf("localnet", "src", "10.0.0.0/8"), listOf(acl["name"], acl["type"], acl["values"]))
        assertEquals(listOf("alice", "bob"), session.rows("proxy/squid/user").map { it.id })
    }

    @Test
    fun aNewRuleGoesBeforeDenyAllAndTheFileGoesThroughTheCheckOfSquid() = runTest {
        val host = host(state(auth = false))
        assertEquals("allow localnet", SshHostSession(host, device, linux = true).add(access, mapOf("action" to "allow", "acls" to "localnet")))
        val written = host.given.single().lines()
        assertEquals(listOf("http_access allow localhost", "http_access allow localnet", "http_access deny all"), written.filter { it.startsWith("http_access") }.takeLast(3))
        assertTrue("cache_peer parent.example.net parent 3128 0 no-query login=nh-peer:rd-test-peer" in written, "the peer keeps its password")
        assertTrue(host.ran.any { it.startsWith("umask 077; mkdir -p") && "squid -k parse -f /etc/squid/squid.conf" in it }, "${host.ran}")
        assertTrue("squid -k reconfigure -f /etc/squid/squid.conf" in host.ran, "${host.ran}")
    }

    // Squid asks for a login at the rule of the users and lets a user it knows in there, so what comes after it has no effect
    @Test
    fun aNewRuleGoesBeforeTheOneThatLetsTheUsersIn() = runTest {
        for (users in listOf("networkhelm_users", "people")) {
            val conf = file.replace("http_access deny all", "acl $users proxy_auth REQUIRED\nhttp_access allow $users\nhttp_access deny all")
            val host = host(state(auth = true), "cat /etc/squid/squid.conf" to ok(conf))
            assertEquals("deny Safe_ports", SshHostSession(host, device, linux = true).add(access, mapOf("action" to "deny", "acls" to "Safe_ports")))
            val rules = host.given.single().lines().filter { it.startsWith("http_access") }
            assertEquals(listOf("http_access deny Safe_ports", "http_access allow $users", "http_access deny all"), rules.takeLast(3))
        }
    }

    @Test
    fun aRuleMovedToTheTopLeavesTheIncludeWhereItStoodAmongTheRules() = runTest {
        val host = host(state(auth = false))
        SshHostSession(host, device, linux = true).move(access, listOf("allow localhost"), "deny !Safe_ports")
        assertEquals(
            listOf(
                "http_access allow localhost", "http_access deny !Safe_ports", "http_access deny CONNECT !SSL_ports", "http_access allow localhost manager",
                "include /etc/squid/conf.d/*.conf", "http_access deny manager", "http_access deny all",
            ),
            host.given.single().lines().filter { it.startsWith("http_access") || it.startsWith("include") },
        )
    }

    // by its number a rule would be the one that took its place once a rule above it was dragged or removed
    @Test
    fun aRuleKeepsItsIdWhereverItStandsAndOneThatIsGoneIsRefused() = runTest {
        val rules = file.replace("http_access deny manager", "http_access deny all\nhttp_access deny manager")
        val host = host(state(auth = false).replace("http_access deny manager", "http_access deny all\nhttp_access deny manager"), "cat /etc/squid/squid.conf" to ok(rules))
        val session = SshHostSession(host, device, linux = true)
        assertEquals(
            listOf("deny !Safe_ports", "deny CONNECT !SSL_ports", "allow localhost manager", "deny all", "deny manager", "allow localhost", "deny all#2"),
            session.rows("proxy/squid/access").map { it.id },
        )
        session.remove(access, listOf("deny all", "allow localhost manager"))
        assertEquals(listOf("deny !Safe_ports", "deny CONNECT !SSL_ports", "deny manager", "allow localhost", "deny all"), written(host, "http_access "))
        session.set(access, "deny all#2", mapOf("acls" to "localnet"))
        assertEquals(listOf("allow localhost", "deny localnet"), written(host, "http_access ").takeLast(2))
        assertEquals("Squid has no rule allow localnet", assertFailsWith<DeviceException> { session.remove(access, listOf("allow localnet")) }.message)

        val ports = session.rows("proxy/squid/acl").filter { it["name"] == "Safe_ports" }
        session.set(MenuPath.parse("proxy/squid/acl"), ports.last().id, mapOf("values" to "8443"))
        assertEquals(listOf("Safe_ports port 80\t\t# http", "Safe_ports port 8443\t\t# https"), written(host, "acl ").filter { it.startsWith("Safe_ports") })
    }

    private fun written(host: VpnHost, directive: String) = host.given.last().lines().filter { it.startsWith(directive) }.map { it.removePrefix(directive) }

    @Test
    fun basicAuthTurnedOnNamesTheHelperOfTheHostAndLetsItsUsersInBeforeDenyAll() = runTest {
        val host = host(state(auth = false))
        SshHostSession(host, device, linux = true).set(squid, "squid", mapOf("auth" to "yes"))
        assertTrue(host.ran.any { it.startsWith("[ -e '/etc/squid/passwords' ]") }, "${host.ran}")
        val written = host.given.single().lines()
        val first = written.indexOfFirst { it.startsWith("acl ") }
        assertEquals(listOf("auth_param basic program /usr/lib/squid/basic_ncsa_auth /etc/squid/passwords", "auth_param basic realm proxy"), written.subList(first - 2, first))
        assertTrue("authenticate_ttl 0 seconds" in written, "$written")
        assertEquals("acl networkhelm_users proxy_auth REQUIRED", written.last { it.startsWith("acl ") })
        assertEquals(listOf("http_access allow localhost", "http_access allow networkhelm_users", "http_access deny all"), written.filter { it.startsWith("http_access") }.takeLast(3))
    }

    @Test
    fun aUserGetsItsPasswordHashedFromTheInputAndNoCommandHoldsIt() = runTest {
        val host = host(state(auth = true))
        assertEquals("carol", SshHostSession(host, device, linux = true).add(user, mapOf("name" to "carol", "password" to "rd-test-carol")))
        assertEquals("rd-test-carol\n", host.given.first())
        assertTrue(host.ran.any { "openssl passwd -apr1 -stdin" in it && "u='carol'" in it }, "${host.ran}")
        assertTrue(host.sent.none { "rd-test-carol" in it }, "${host.sent}")
    }

    // Squid lets a login it knows in without a look at the file, from version 4 on after a reconfigure too unless authenticate_ttl is zero
    @Test
    fun aRemovedUserAndAnOldPasswordEndAtOnceInARunningSquid() = runTest {
        val changes = listOf<suspend SshHostSession.() -> Unit>(
            { remove(user, listOf("bob")) }, { set(user, "bob", mapOf("password" to "rd-test-new")) }, { add(user, mapOf("name" to "carol", "password" to "rd-test-carol")) },
        )
        for (change in changes) {
            val host = host(state(auth = true))
            SshHostSession(host, device, linux = true).change()
            assertEquals("squid -k reconfigure -f /etc/squid/squid.conf", host.ran.last())
            assertEquals("${file}authenticate_ttl 0 seconds\n", host.given.last())
            val forgets = host(state(auth = true).replace("coredump_dir", "authenticate_ttl 0 seconds\ncoredump_dir"))
            SshHostSession(forgets, device, linux = true).change()
            assertEquals("squid -k reconfigure -f /etc/squid/squid.conf", forgets.ran.last())
            assertTrue(forgets.given.none { "http_access" in it }, "squid.conf stays as it is")
            val stopped = host(state(auth = true).replace("active", "inactive"))
            SshHostSession(stopped, device, linux = true).change()
            assertTrue(stopped.ran.none { it.startsWith("squid -k") }, "${stopped.ran}")
        }
    }

    // what the summary of the host printed for an access log of four requests, one of them older than 30 days, in a file of gzip beside it
    @Test
    fun theClientsAndSitesOfTheAccessLogComeByTheirBytes() {
        val text = "client 192.168.1.10 2 6000 6000 6000\ndomain www.example.org 1 5000 5000 5000\ndomain example.com 2 1000 1300 1300\nclient 192.168.1.11 1 0 300 300\n"
        assertEquals(listOf("192.168.1.10" to "6000", "192.168.1.11" to "300"), parseTraffic(text, "client").map { it.id to it["month-bytes"] })
        assertEquals(listOf(listOf("www.example.org", "1", "5000"), listOf("example.com", "2", "1000")), parseTraffic(text, "domain").map { listOf(it["name"], it["requests"], it["day-bytes"]) })
    }

    @Test
    fun usersWaitForBasicAuthOfSquid() = runTest {
        val error = assertFailsWith<DeviceException> { SshHostSession(host(state(auth = false)), device, linux = true).add(user, mapOf("name" to "carol", "password" to "rd-test-carol")) }
        assertEquals("Squid takes no users of its own: no auth_param of it names basic_ncsa_auth", error.message)
    }

    @Test
    fun theParentGoesInAsCachePeerKeepsItsLoginAndEveryRequestGoesThroughIt() = runTest {
        val session = SshHostSession(host(state(auth = false)), device, linux = true)
        val row = session.rows("proxy/squid").single()
        assertEquals(listOf("parent.example.net:3128", "nh-peer", ""), listOf("parent", "parent-user", "parent-password").map { row[it] })
        val moved = host(state(auth = false))
        SshHostSession(moved, device, linux = true).set(squid, "squid", mapOf("parent" to "proxy.example.net:8080"))
        val written = moved.given.single().lines()
        assertTrue("cache_peer proxy.example.net parent 8080 0 no-query login=nh-peer:rd-test-peer" in written, "$written")
        assertEquals("never_direct allow all", written.last { it.isNotBlank() })
        val login = host(state(auth = false))
        SshHostSession(login, device, linux = true).set(squid, "squid", mapOf("parent-user" to "nh-new", "parent-password" to "rd-test-new"))
        assertTrue("cache_peer parent.example.net parent 3128 0 no-query login=nh-new:rd-test-new" in login.given.single().lines(), login.given.single())
        assertTrue(login.sent.none { "rd-test-new" in it }, "${login.sent}")
        val gone = host(state(auth = false), "cat /etc/squid/squid.conf" to ok(file + "never_direct allow all\n"))
        SshHostSession(gone, device, linux = true).set(squid, "squid", mapOf("parent" to null))
        assertTrue(gone.given.single().lines().none { it.startsWith("cache_peer") || it.startsWith("never_direct") }, gone.given.single())
    }

    // login=PASS hands the login of the client on, and %41 in a login is an A to Squid
    @Test
    fun aLoginOfAParentTheFormDoesNotKnowStaysAndAPercentSignGoesAsSquidReadsIt() = runTest {
        suspend fun peer(login: String, changes: Map<String, String>): String {
            val host = host(state(auth = false), "cat /etc/squid/squid.conf" to ok(file.replace("login=nh-peer:rd-test-peer", login)))
            SshHostSession(host, device, linux = true).set(squid, "squid", changes)
            return host.given.single().lines().single { it.startsWith("cache_peer") }.substringAfter("no-query ")
        }
        assertEquals("login=PASS", peer("login=PASS", mapOf("parent" to "proxy.example.net:8080")))
        assertEquals("login=nh%25peer:rd%2541%25%25", peer("login=PASS", mapOf("parent-user" to "nh%peer", "parent-password" to "rd%41%%")))
        assertEquals("login=nh%25peer:rd%25", peer("login=nh%25peer:rd%25", mapOf("parent" to "proxy.example.net:8080")))
        val read = SshHostSession(host(state(auth = false).replace("user-- nh-peer", "user-- nh%25peer")), device, linux = true)
        assertEquals("nh%peer", read.rows("proxy/squid").single()["parent-user"])
    }

    @Test
    fun sizesAndTimesGoWithTheirUnitsAndCacheOffDeniesEveryObject() = runTest {
        val host = host(state(auth = false))
        val changes = mapOf(
            "cache-mem" to "256 MB", "maximum-object-size-in-memory" to "512 KB", "connect-timeout" to "30 seconds", "shutdown-lifetime" to "3 seconds",
            "logfile-rotate" to "7", "cache" to "no",
        )
        SshHostSession(host, device, linux = true).set(squid, "squid", changes)
        val written = host.given.single().lines()
        for (line in listOf("cache_mem 256 MB", "maximum_object_size_in_memory 512 KB", "connect_timeout 30 seconds", "shutdown_lifetime 3 seconds", "logfile_rotate 7", "cache deny all")) {
            assertTrue(line in written, "$line in $written")
        }
        val session = SshHostSession(host(state(auth = false)), device, linux = true)
        val refusals = listOf(
            mapOf("cache-mem" to "256MB") to "cache-mem: 256MB is not a value it takes",
            mapOf("connect-timeout" to "30") to "connect-timeout: 30 is not a value it takes",
            mapOf("logfile-rotate" to "-1") to "logfile-rotate: -1 is not a value it takes",
            mapOf("parent" to "proxy.example.net") to "parent: proxy.example.net is not a value it takes",
            mapOf("parent-user" to "nh:peer") to "parent-user: nh:peer is not a value it takes",
            mapOf("parent-password" to "rd test") to "the password of the parent proxy may hold no space, quote or #",
        )
        for ((values, message) in refusals) assertEquals(message, assertFailsWith<DeviceException> { session.set(squid, "squid", values) }.message)
    }

    @Test
    fun aSquidThatDidNotStartSaysWhyWithoutThePasswordsOfItsJournal() = runTest {
        val journal = "FATAL: Bungled /etc/squid/squid.conf line 16: cache_peer parent.example.net parent 3128 0 no-query login=nh-peer:rd-test-peer"
        val host = host(state(auth = true), "systemctl start squid" to ExecResult(journal, "", 1))
        val error = assertFailsWith<DeviceException> { SshHostSession(host, device, linux = true).run(squid, "up", emptyMap()).toList() }
        assertTrue(error.message.orEmpty().startsWith("squid did not start: FATAL: Bungled"), error.message)
        assertTrue("rd-test-peer" !in error.message.orEmpty(), error.message)
    }

    // a Squid with no other port than a taken one ends, some time after its master and systemd called it active
    @Test
    fun aPortAnotherProgramHasIsRefusedAndANewOneIsWaitedFor() = runTest {
        val sockets = "tcp LISTEN 0 128 0.0.0.0:22 0.0.0.0:* users:((\"sshd\",pid=1,fd=3))\ntcp LISTEN 0 128 127.0.0.1:4500 0.0.0.0:* users:((\"xray\",pid=2,fd=3))\n" +
            "udp UNCONN 0 0 0.0.0.0:3130 0.0.0.0:* users:((\"dnsmasq\",pid=3,fd=3))\ntcp LISTEN 0 256 *:3129 *:* users:((\"squid\",pid=4,fd=12))\n"
        fun host() = host(state(auth = false), "ss -H -tulnp" to ok(sockets))
        for (taken in listOf("22", "3128, 4500", "192.0.2.1:22", "127.0.0.1:4500")) {
            val host = host()
            val error = assertFailsWith<DeviceException> { SshHostSession(host, device, linux = true).set(squid, "squid", mapOf("http-port" to taken)) }
            assertEquals("port ${taken.substringAfterLast(':').substringAfterLast(' ')} is taken on the host", error.message)
            assertTrue(host.given.isEmpty(), "squid.conf stays as it is")
        }
        val free = host()
        SshHostSession(free, device, linux = true).set(squid, "squid", mapOf("http-port" to "3128, 3129, 3130, 192.0.2.1:4500"))
        val wait = free.ran.last()
        assertTrue(wait.startsWith("squid -k reconfigure"), wait)
        assertTrue("grep -F ':3130 ' | grep -q squid && ss -H -tlnp | grep -F ' 192.0.2.1:4500 ' | grep -q squid" in wait, wait)
        assertTrue("':3128 '" !in wait, "the port it has is not waited for")
    }

    // the check of Squid passes an address the host does not have and a directory that cannot be made
    @Test
    fun aSettingSquidEndsOverBringsTheOldFileAndSquidBack() = runTest {
        val failures = listOf(
            Triple(mapOf("http-port" to "198.51.100.9:3128"), "squid -k reconfigure -f /etc/squid/squid.conf", "FATAL: Unable to open HTTP Socket"),
            Triple(mapOf("cache-dir" to "ufs /srv/none 100 16 256"), "squid -N -z -f /etc/squid/squid.conf", "FATAL: Failed to make swap directory /srv/none"),
        )
        for ((changes, command, reason) in failures) {
            val host = host(state(auth = false), command to ExecResult(reason, reason, 1))
            val error = assertFailsWith<DeviceException> { SshHostSession(host, device, linux = true).set(squid, "squid", changes) }
            assertTrue(reason in error.message.orEmpty(), error.message)
            assertEquals(file, host.given.last())
            assertTrue(host.ran.last().startsWith("systemctl restart squid"), "${host.ran}")
        }
    }
}
