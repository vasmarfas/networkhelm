package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.demo.demoRouter
import com.vasmarfas.networkhelm.model.Platform

fun Services.withDemo(): Services = Services(
    storage, trust, neighbors, secrets, refreshNeighbors, localNetwork, browserAccess, scan, sshAgent, sshHome,
    connectOpenWrt = { login, trust -> demoRouter(login.host) ?: connectOpenWrt(login, trust) },
    connectLogin = { login, trust -> demoRouter(login.host) ?: connectLogin(login, trust) },
    networkInterfaces = networkInterfaces,
    connectMacTelnet = connectMacTelnet,
    typedMac = typedMac,
    connectTcp8291 = connectTcp8291,
    connectRomon = connectRomon,
    readWinBoxBook = readWinBoxBook,
    releases = releases,
    installer = installer,
    store = store,
    playUpdates = playUpdates,
    connect = { login, trust, scope -> demoRouter(login.host) ?: connect(login, trust, scope) },
    standalone = standalone,
)

fun demoRouters(): List<SavedRouter> = demoHosts.map { (platform, host) ->
    val access = when (platform) {
        Platform.RouterOs -> Access.RestSsl
        Platform.SwOs -> Access.SwOs
        Platform.OpenWrt -> Access.OpenWrtUbusSsl
        Platform.Opnsense -> Access.Opnsense
        Platform.Pfsense -> Access.Pfsense
        Platform.Keenetic -> Access.KeeneticSsl
        Platform.Vyos -> Access.Vyos
        Platform.Ssh, Platform.Snmp, Platform.Upnp -> Access.Ssh
    }
    SavedRouter(host, "demo", access, DEMO_GROUP)
}

const val DEMO_GROUP = "Demo"

private const val DEMO_SEEDED = "demo-seeded"

// the page keeps the addresses of the demo routers it put in: one a later version adds comes to a browser that has the first ones,
// one the user removed stays away. The yes of an older page names none of them
suspend fun seedDemoRouters(storage: Storage, saved: SavedRouters) {
    val seeded = storage.read(DEMO_SEEDED)?.split(',').orEmpty().toSet()
    val demos = demoRouters()
    demos.filter { demo -> demo.address !in seeded && saved.routers.value.none { it.address == demo.address } }.forEach { saved.save(it) }
    storage.write(DEMO_SEEDED, demos.joinToString(",") { it.address })
}
