package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.stage
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.Base64Bytes
import com.vasmarfas.networkhelm.transport.TrustPolicy
import com.vasmarfas.networkhelm.transport.openTcp
import com.vasmarfas.networkhelm.transport.openTlsTrusted
import kotlinx.serialization.Serializable

enum class OpenWrtProtocol(val encrypted: Boolean, val defaultPort: Int) {
    Ssh(encrypted = true, defaultPort = 22),
    UbusSsl(encrypted = true, defaultPort = 443),
    Ubus(encrypted = false, defaultPort = 80),
}

@Serializable
class OpenWrtLogin(
    val host: String,
    val user: String,
    val password: String,
    val protocol: OpenWrtProtocol = OpenWrtProtocol.Ssh,
    val port: Int = protocol.defaultPort,
    @Serializable(with = Base64Bytes::class) val sshKey: ByteArray? = null,
    val sshAgent: Boolean = false,
    val sshPort: Int = 22,
    val sshPassphrase: String? = null,
)

suspend fun connectOpenWrt(ssh: SshSession, forms: ((Ubus) -> LuciForms)? = null): OpenWrtSession = try {
    stage(Stage.Device)
    val ubus = SshUbus(ssh)
    val objects = ubus.objects()
    val uci = if ("uci" in objects) RpcdUci(ubus) { uciSession(ubus) } else ShellUci(ssh)
    OpenWrtSession(ubus, uci, readFacts(ubus, ssh, objects), ssh, encrypted = true, forms?.invoke(Listed(SshUbus(ssh), objects)))
} catch (e: Exception) {
    throw e.toDeviceException()
}

suspend fun connectOpenWrt(login: OpenWrtLogin, trust: TrustPolicy, ssh: SshSession? = null, forms: ((Ubus) -> LuciForms)? = null): OpenWrtSession = try {
    stage(Stage.LoggingIn)
    val tls = login.protocol.encrypted
    val ubus = HttpUbus(login.host, login.user, login.password) { if (tls) openTlsTrusted(login.host, login.port, trust) else openTcp(login.host, login.port) }
    val facts = readFacts(ubus, null)
    OpenWrtSession(ubus, RpcdUci(ubus), facts, ssh, encrypted = tls, forms?.invoke(Listed(ubus, facts.objects)))
} catch (e: Exception) {
    throw e.toDeviceException()
}

suspend fun connectOpenWrt(user: String, password: String, web: UbusWeb, encrypted: Boolean): OpenWrtSession = try {
    stage(Stage.LoggingIn)
    val ubus = HttpUbus(user, password, web)
    OpenWrtSession(ubus, RpcdUci(ubus), readFacts(ubus, null), null, encrypted, null)
} catch (e: Exception) {
    throw e.toDeviceException()
}
