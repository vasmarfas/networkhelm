package com.vasmarfas.networkhelm.assistant

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals

class LocalModelTest {
    @Test
    fun localProfilesReadTheCatalogAndStreamOverHttp() = runBlocking {
        val requests = ConcurrentLinkedQueue<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/") { exchange ->
            exchange.use {
                val body = it.requestBody.readBytes().decodeToString()
                requests.add("${it.requestMethod} ${it.requestURI} ${it.requestHeaders.getFirst("Authorization")} ${"ping" in body}")
                val catalog = it.requestURI.path == "/v1/models"
                it.responseHeaders.add("Content-Type", if (catalog) "application/json" else "text/event-stream")
                it.sendResponseHeaders(200, 0)
                val reply = if (catalog) """{"data":[{"id":"local"}]}""" else
                    "data: {\"choices\":[{\"delta\":{\"content\":\"тест\"}}]}\n\ndata: [DONE]\n\n"
                it.responseBody.write(reply.encodeToByteArray())
            }
        }
        val client = ModelClient()
        server.start()
        try {
            for (provider in listOf(ModelProvider.LlamaCpp, ModelProvider.LmStudio, ModelProvider.Vllm)) {
                val settings = ModelSettings(provider, model = "local", endpoint = "http://127.0.0.1:${server.address.port}")
                assertEquals(listOf("local"), client.models(settings, "fixture"))
                val tokens = StringBuilder()
                val answer = client.chat(settings, "", "rules", listOf(ModelMessage(ModelRole.User, "ping"))) { tokens.append(it) }
                assertEquals("тест", answer)
                assertEquals(answer, tokens.toString())
                assertEquals("GET /v1/models Bearer fixture false", requests.poll())
                assertEquals("POST /v1/chat/completions null true", requests.poll())
            }
        } finally {
            client.close()
            server.stop(0)
        }
    }
}
