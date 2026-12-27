@file:OptIn(ExperimentalWasmJsInterop::class)
@file:Suppress("REDUNDANT_CALL_OF_CONVERSION_METHOD")

package com.vasmarfas.networkhelm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.vasmarfas.networkhelm.App
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.gateway.GatewayClient
import com.vasmarfas.networkhelm.gateway.LoginForm
import com.vasmarfas.networkhelm.gateway.LoginPage
import com.vasmarfas.networkhelm.gateway.SetUpCode
import com.vasmarfas.networkhelm.gateway.Wire
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.openwrt.UbusWeb
import com.vasmarfas.networkhelm.openwrt.connectOpenWrt
import com.vasmarfas.networkhelm.transport.BrowserTrust
import com.vasmarfas.networkhelm.transport.HttpResponse
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.transport.browserHttp
import com.vasmarfas.networkhelm.ui.connect.GatewayAnswer
import com.vasmarfas.networkhelm.ui.connect.GatewayAway
import com.vasmarfas.networkhelm.ui.connect.GatewayLogin
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import com.vasmarfas.networkhelm.update.fetchReleaseList
import eu.anifantakis.lib.ksafe.KSafe
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.await
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.w3c.dom.WebSocket
import org.w3c.dom.events.Event
import org.w3c.dom.events.KeyboardEvent
import org.w3c.fetch.Headers
import org.w3c.fetch.RequestInit
import org.w3c.fetch.Response
import kotlin.js.Promise

private val json = Json { ignoreUnknownKeys = true }

@Composable
private fun BrowserSession(services: Services) {
    val scope = rememberCoroutineScope()
    val shell = remember(services) { Shell(services, scope) }
    if (shell.guideShown) DisposableEffect(shell) {
        val escape: (Event) -> Unit = { event ->
            if (event is KeyboardEvent && event.key == "Escape" && shell.guideShown) {
                event.stopPropagation()
                shell.guideStep = null
            }
        }
        window.addEventListener("keydown", escape)
        onDispose { window.removeEventListener("keydown", escape) }
    }
    App(shell)
}

@Composable
fun WebApp() {
    val scope = rememberCoroutineScope()
    var gateway by remember { mutableStateOf<GatewayClient?>(null) }
    var page by remember { mutableStateOf<LoginPage?>(null) }
    var router by remember { mutableStateOf<Services?>(null) }
    var away by remember { mutableStateOf(false) }
    suspend fun started(): Boolean {
        when (val served = served()) {
            Served.Router -> router = routerServices()
            Served.Standalone -> router = standaloneServices()
            Served.Session -> gateway = open(scope) ?: return false
            is Served.Login -> page = served.page
            null -> return false
        }
        return true
    }
    // the session outlives a gateway out of reach for a while, and only the gateway can tell whether a login takes a code
    suspend fun start() {
        while (!started()) {
            away = true
            delay(RETRY_MILLIS)
        }
        away = false
    }
    LaunchedEffect(Unit) { start() }
    val direct = router
    val opened = gateway
    val login = page
    when {
        direct != null -> BrowserSession(direct)
        opened != null -> key(opened) {
            LaunchedEffect(opened) {
                opened.ended.await()
                // run in the page scope: the effect is cancelled with the app once gateway is cleared
                scope.launch {
                    gateway = null
                    away = true
                    start()
                }
            }
            BrowserSession(remember(opened) { gatewayServices(opened, ::browserReleases) })
        }
        away -> NetworkHelmTheme { GatewayAway() }
        login != null -> NetworkHelmTheme {
            GatewayLogin(login) { user, password, code ->
                val answer = logIn(user, password, code)
                if (answer != GatewayAnswer.In) return@GatewayLogin answer
                gateway = open(scope) ?: return@GatewayLogin GatewayAnswer.Unreachable
                answer
            }
        }
    }
}

private const val RETRY_MILLIS = 2_000L
private const val ANSWER_MILLIS = 10_000L

// the JS engine reports a rejected fetch as Error, outside the Exception hierarchy
private suspend fun browserReleases(): String? = try {
    fetchReleaseList()
} catch (e: Error) {
    throw DeviceException(ErrorCategory.ConnectionLost, e.message.orEmpty(), e)
}

private sealed interface Served {
    data object Session : Served

    class Login(val page: LoginPage) : Served

    data object Router : Served

    data object Standalone : Served
}

// null where nothing answers, or a proxy answers for a gateway that is not there
private suspend fun served(): Served? = if (standalone()) Served.Standalone else try {
    withTimeoutOrNull(ANSWER_MILLIS) {
        val response = window.fetch("/login", requestInit(null, null, null)).answer()
        when (response.status.toInt()) {
            204 -> Served.Session
            404 -> Served.Router
            else -> Served.Login(json.decodeFromString(LoginPage.serializer(), response.text().answer().toString()))
        }
    }
} catch (e: DeviceException) {
    null
} catch (e: SerializationException) {
    null
}

private suspend fun routerServices(): Services {
    val host = window.location.hostname.removeSurrounding("[", "]")
    val encrypted = window.location.protocol == "https:"
    val protocol = if (encrypted) Access.OpenWrtUbusSsl else Access.OpenWrtUbus
    val port = window.location.port.toIntOrNull() ?: protocol.defaultPort
    val storage = BrowserStorage()
    val saved = SavedRouters(storage).also { it.load() }
    val local = saved.routers.value.firstOrNull { it.address == window.location.host && it.protocol == protocol }
        ?: SavedRouter(window.location.host, "root", protocol)
    if (saved.failure == null && saved.routers.value.isEmpty()) saved.save(local)
    return Services(
        storage,
        MemoryTrustStore(),
        neighbors = null,
        scan = null,
        syncLock = null,
        pageRouter = local,
        releases = ::browserReleases,
        connectOpenWrt = { login, _ ->
            if (login.host != host || login.port != port || login.protocol != protocol.openWrt) {
                throw DeviceException(ErrorCategory.Unsupported, "this page reaches only $host, the router that served it")
            }
            connectOpenWrt(login.user, login.password, FetchUbusWeb(), encrypted, port)
        },
        connectLogin = { _, _ -> throw DeviceException(ErrorCategory.Unsupported, "this page reaches only $host, the OpenWrt router that served it") },
        connect = { _, _, _ -> throw DeviceException(ErrorCategory.Unsupported, "this page reaches only $host, the OpenWrt router that served it") },
    )
}

private suspend fun standaloneServices(): Services {
    browserHttp = true
    val storage = BrowserStorage()
    val saved = SavedRouters(storage).also { it.load() }
    if (saved.failure == null) seedDemoRouters(storage, saved)
    // passwords and the keys of synchronisation lie in localStorage under a WebCrypto key that never leaves IndexedDB
    return Services(storage, BrowserTrust(), neighbors = null, secrets = KSafeSecrets(KSafe(fileName = "routers")), scan = null, standalone = true, releases = ::browserReleases).withDemo()
}

private class BrowserStorage : Storage {
    override suspend fun read(name: String): String? = localStorage.getItem("networkhelm.$name")

    override suspend fun write(name: String, text: String) = localStorage.setItem("networkhelm.$name", text)
}

private class FetchUbusWeb : UbusWeb {
    override suspend fun post(json: String): HttpResponse {
        val headers = Headers().apply { append("Content-Type", "application/json") }
        val response = window.fetch("/ubus", requestInit("POST", headers, json)).answer()
        return HttpResponse(response.status.toInt(), response.text().answer().toString().encodeToByteArray())
    }

    override fun lines(target: String, headers: Map<String, String>): Flow<String> = flow {
        val asked = Headers().apply { headers.forEach { (name, value) -> append(name, value) } }
        val controller = AbortController()
        try {
            val response = window.fetch(target, requestInit(null, asked, null, controller)).answer()
            val status = response.status.toInt()
            if (status != 200) throw DeviceException(if (status == 401 || status == 403) ErrorCategory.PermissionDenied else ErrorCategory.Api, "HTTP $status on $target")
            val reader = reader(response)
            val decoder = decoder()
            val pending = StringBuilder()
            while (true) {
                val chunk = read(reader).answer()
                if (done(chunk)) break
                pending.append(decode(decoder, chunk))
                while (true) {
                    val end = pending.indexOf("\n")
                    if (end < 0) break
                    emit(pending.substring(0, end).removeSuffix("\r"))
                    pending.deleteRange(0, end + 1)
                }
            }
        } finally {
            controller.abort()
        }
    }
}

// a promise the browser refuses comes out of await as a JsException in JavaScript and as a plain Exception in WebAssembly
private suspend fun <T : JsAny?> Promise<T>.answer(): T = try {
    await()
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    throw DeviceException(ErrorCategory.ConnectionLost, "the router does not answer: ${e.message}")
}

private fun standalone(): Boolean = js("(document.querySelector('meta[name=networkhelm-mode]') || {}).content === 'standalone'")

private fun reader(response: Response): JsAny = js("response.body.getReader()")

private fun read(reader: JsAny): Promise<JsAny> = js("reader.read()")

private fun done(chunk: JsAny): Boolean = js("chunk.done")

private fun decoder(): JsAny = js("new TextDecoder()")

private fun decode(decoder: JsAny, chunk: JsAny): String = js("decoder.decode(chunk.value, { stream: true })")

private external class AbortController : JsAny {
    fun abort()
}

// RequestInit() hands omitted members to fetch as null, which rejects a null cache or mode
private fun requestInit(method: String?, headers: Headers?, body: String?, controller: AbortController? = null): RequestInit =
    js("({ method: method == null ? undefined : method, headers: headers == null ? undefined : headers, body: body == null ? undefined : body, signal: controller == null ? undefined : controller.signal })")

private suspend fun logIn(user: String, password: String, code: String): GatewayAnswer = try {
    val body = json.encodeToString(LoginForm.serializer(), LoginForm(user, password, code))
    val response = window.fetch("/login", requestInit("POST", null, body)).answer()
    when (response.status.toInt()) {
        204 -> GatewayAnswer.In
        200 -> GatewayAnswer.SetUp(json.decodeFromString(SetUpCode.serializer(), response.text().answer().toString()).otpauth)
        else -> GatewayAnswer.Refused
    }
} catch (e: DeviceException) {
    GatewayAnswer.Unreachable
}

private suspend fun open(scope: CoroutineScope): GatewayClient? {
    val wire = BrowserWire(WebSocket("wss://${window.location.host}/session"))
    return try {
        wire.opened.await()
        GatewayClient(wire, scope).also { it.hello() }
    } catch (e: DeviceException) {
        null
    }
}

private class BrowserWire(private val socket: WebSocket) : Wire {
    private val incoming = Channel<String>(Channel.UNLIMITED)
    val opened = CompletableDeferred<Unit>()

    init {
        socket.onopen = { opened.complete(Unit) }
        socket.onmessage = { event -> (event.data as? JsString)?.let { incoming.trySend(it.toString()) } }
        socket.onclose = {
            incoming.close()
            opened.completeExceptionally(DeviceException(ErrorCategory.ConnectionLost, "the gateway closed the session"))
        }
    }

    override suspend fun send(text: String) = socket.send(text)

    override suspend fun receive(): String? = incoming.receiveCatching().getOrNull()

    override fun close() = socket.close()
}
