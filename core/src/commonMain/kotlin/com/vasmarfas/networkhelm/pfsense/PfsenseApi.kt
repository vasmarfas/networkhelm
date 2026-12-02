package com.vasmarfas.networkhelm.pfsense

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.transport.ByteStream
import com.vasmarfas.networkhelm.transport.KeptConnections
import com.vasmarfas.networkhelm.transport.urlEncoded
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

fun interface PfsenseCall {
    suspend fun call(method: String, path: String, query: Map<String, String>, body: JsonObject?): JsonElement
}

// nginx of pfSense waits 180 seconds for the answer of PHP, the rest is for it to come over a slow link
private val REQUEST_TIME = 4.minutes

// nginx keeps an idle connection for 75 seconds by default
private val KEPT_IDLE = 30.seconds
private const val KEPT_MOST = 4

class HttpsPfsense(host: String, user: String, secret: String, open: suspend () -> ByteStream) : PfsenseCall {
    private val authorization = if (user.isEmpty()) "X-API-Key" to secret else "Authorization" to "Basic " + Base64.encode("$user:$secret".encodeToByteArray())
    private val connections = KeptConnections(host, open, KEPT_MOST, KEPT_IDLE)

    override suspend fun call(method: String, path: String, query: Map<String, String>, body: JsonObject?): JsonElement {
        val headers = buildMap {
            put(authorization.first, authorization.second)
            put("Accept", "application/json")
            if (body != null) put("Content-Type", "application/json")
        }
        val target = "/api/v2/$path" + if (query.isEmpty()) "" else query.entries.joinToString("&", "?") { (name, value) -> "${urlEncoded(name)}=${urlEncoded(value)}" }
        val response = connections.exchange(method, target, headers, body?.toString()?.encodeToByteArray() ?: ByteArray(0), method == "GET", REQUEST_TIME)
        val envelope = try {
            Json.parseToJsonElement(response.body.decodeToString()) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: throw DeviceException(if (response.status == 404) ErrorCategory.MissingItem else ErrorCategory.Api, "/api/v2/$path answered ${response.status} without the JSON of the API")
        val message = (envelope["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val code = (envelope["code"] as? JsonPrimitive)?.intOrNull ?: response.status
        return when (code) {
            200 -> envelope["data"] ?: envelope
            401, 403 -> throw DeviceException(ErrorCategory.PermissionDenied, message.ifEmpty { "pfSense refused the key or its user may not call /api/v2/$path" })
            404 -> throw DeviceException(ErrorCategory.MissingItem, message.ifEmpty { "this pfSense has no /api/v2/$path" })
            400, 406, 409, 422 -> throw DeviceException(ErrorCategory.ArgumentValue, message.ifEmpty { "/api/v2/$path answered $code" })
            else -> throw DeviceException(ErrorCategory.General, message.ifEmpty { "/api/v2/$path answered $code" })
        }
    }
}
