package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.transport.ByteStream
import com.vasmarfas.networkhelm.transport.HttpResponse
import com.vasmarfas.networkhelm.transport.KeptConnections
import com.vasmarfas.networkhelm.transport.httpLines
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

interface UbusWeb {
    suspend fun post(json: String): HttpResponse

    fun lines(target: String, headers: Map<String, String>): Flow<String>
}

// uhttpd serves three requests at once (max_requests) and keeps an idle connection for twenty seconds
class SocketUbusWeb(
    private val host: String,
    timeSource: TimeSource,
    private val open: suspend () -> ByteStream,
) : UbusWeb {
    constructor(host: String, open: suspend () -> ByteStream) : this(host, TimeSource.Monotonic, open)

    private val connections = KeptConnections(host, open, MAX_REQUESTS, MAX_IDLE, timeSource)

    override suspend fun post(json: String): HttpResponse =
        connections.exchange("POST", "/ubus", mapOf("Content-Type" to "application/json"), json.encodeToByteArray(), reads(json), REQUEST_TIME)

    override fun lines(target: String, headers: Map<String, String>) = httpLines(open, host, target, headers)

    private companion object {
        const val MAX_REQUESTS = 3
        val MAX_IDLE = 15.seconds

        // uhttpd gives a call of ubus 60 seconds (script_timeout), the rest is for the answer to come over a slow link
        val REQUEST_TIME = 2.minutes
    }
}

private fun reads(json: String): Boolean {
    val request = try {
        Json.parseToJsonElement(json) as? JsonObject
    } catch (e: IllegalArgumentException) {
        null
    } ?: return false
    fun text(value: JsonElement?) = (value as? JsonPrimitive)?.contentOrNull
    if (text(request["method"]) == "list") return true
    if (text(request["method"]) != "call") return false
    val params = request["params"] as? JsonArray ?: return false
    return text(params.getOrNull(2)) in readCalls[text(params.getOrNull(1))].orEmpty()
}

// what is not listed counts as a change: a repeat of it could do the work twice
private val readCalls = mapOf(
    "file" to setOf("read", "list", "stat"),
    "uci" to setOf("get", "state", "configs", "changes"),
    "session" to setOf("list", "access", "login"),
    "system" to setOf("board", "info"),
    "network" to setOf("get_proto_handlers"),
    "network.interface" to setOf("dump"),
    "network.device" to setOf("status"),
    "network.wireless" to setOf("status", "get_validate"),
    "service" to setOf("list"),
    "rc" to setOf("list"),
    "log" to setOf("read"),
    "dhcp" to setOf("ipv6leases"),
    "iwinfo" to setOf("info", "assoclist", "freqlist", "txpowerlist", "countrylist"),
    "luci" to setOf("getFeatures", "getVersion", "getHostHints", "getNetworkDevices", "getProcessList", "getConntrackList", "getUnixtime", "getLocaltime"),
    "luci-rpc" to setOf("getDHCPLeases", "getHostHints", "getNetworkDevices"),
    "luci.ddns" to setOf("get_services_status"),
    "luci.upnp" to setOf("get_status"),
    "luci.wireguard" to setOf("getWgInstances"),
    "rpc-sys" to setOf("packagelist"),
)
