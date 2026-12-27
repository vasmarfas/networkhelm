package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.discovery.mndpSightings
import com.vasmarfas.networkhelm.discovery.requestMndpRefresh
import com.vasmarfas.networkhelm.miknative.connectMacTelnetFrom
import com.vasmarfas.networkhelm.miknative.connectNativeHost
import com.vasmarfas.networkhelm.miknative.nativeSide
import com.vasmarfas.networkhelm.nettools.hostOps
import com.vasmarfas.networkhelm.openwrt.QuickJsForms
import com.vasmarfas.networkhelm.session.connectOpenWrtWithSsh
import com.vasmarfas.networkhelm.session.connectWithSsh
import com.vasmarfas.networkhelm.transport.TrustKind
import com.vasmarfas.networkhelm.transport.TrustStore
import com.vasmarfas.networkhelm.transport.Trusted
import com.vasmarfas.networkhelm.ui.sync.bookmarkedFolder
import com.vasmarfas.networkhelm.update.fetchReleaseList
import eu.anifantakis.lib.ksafe.KSafe
import platform.Foundation.NSUserDefaults

// the neighbours and MAC-Telnet go by broadcasts, which a device sends and hears only with the multicast entitlement
// of Apple; until Info.plist says the app has it, they stay hidden
fun iosServices(): Services {
    val broadcasts = hostOps()?.broadcasts == true
    val defaults = NSUserDefaults.standardUserDefaults
    val storage = ProfileFiles(IosFiles(), defaults::stringForKey, defaults::removeObjectForKey) {
        defaults.dictionaryRepresentation().keys.filterIsInstance<String>()
    }
    return Services(
        storage,
        DefaultsTrustStore(),
        neighbors = if (broadcasts) mndpSightings() else null,
        secrets = KSafeSecrets(KSafe(fileName = "routers")),
        refreshNeighbors = if (broadcasts) ::requestMndpRefresh else null,
        connectOpenWrt = { login, trust -> connectOpenWrtWithSsh(login, trust, ::QuickJsForms) },
        connectMacTelnet = if (broadcasts) {
            { mac, user, pass, own, encoding, radius, scope -> connectMacTelnetFrom(mac, own.orEmpty(), user, pass, encoding, scope, radius = radius, known = storage) }
        } else {
            null
        },
        typedMac = broadcasts,
        releases = ::fetchReleaseList,
        store = Store.Apple,
        syncFolder = ::bookmarkedFolder,
        connect = { login, trust, scope -> connectWithSsh(login, trust, scope, native = login.nativeSide(scope)) },
        connectTcp8291 = { host, port, user, pass, encoding, radius, scope -> connectNativeHost(host, port, user, pass, encoding, scope, radius, known = storage) },
        connectRomon = { host, port, user, pass, target, encoding, scope -> connectNativeHost(host, port, user, pass, encoding, scope, via = target) },
    )
}

// fingerprints of certificates and host keys are public, so UserDefaults is enough
private class DefaultsTrustStore : TrustStore {
    private val defaults = NSUserDefaults.standardUserDefaults

    override suspend fun get(host: String, port: Int, kind: TrustKind) = defaults.stringForKey(key(host, port, kind))

    override suspend fun put(host: String, port: Int, kind: TrustKind, fingerprint: String) = defaults.setObject(fingerprint, key(host, port, kind))

    override suspend fun all(): List<Trusted> = defaults.dictionaryRepresentation().mapNotNull { (key, value) ->
        val parts = (key as? String)?.split('/') ?: return@mapNotNull null
        val kind = TrustKind.entries.firstOrNull { it.name == parts.getOrNull(1) }
        val port = parts.getOrNull(3)?.toIntOrNull()
        if (parts.size == 4 && parts[0] == "trust" && kind != null && port != null && value is String) Trusted(parts[2], port, kind, value) else null
    }

    private fun key(host: String, port: Int, kind: TrustKind) = "trust/$kind/$host/$port"
}
