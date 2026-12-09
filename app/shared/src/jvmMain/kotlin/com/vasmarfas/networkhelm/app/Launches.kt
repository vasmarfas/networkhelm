package com.vasmarfas.networkhelm.app

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlin.concurrent.thread

// a start with a router to open hands it to the copy of the app that runs, which opens the tab, and ends. That copy listens on a port
// of the loopback, written with a key into the folder of the data, so that only this user reaches it
private const val INSTANCE = "instance"
private const val WAIT_MILLIS = 3000
private val ARGS = ListSerializer(String.serializer())

// MobaXterm starts a program it takes into a tab from MobaRTE, whose window then holds the window of the program. Such a copy stands
// alone as with --new, keeps no place of its window and ends with MobaRTE (EndWithTabHost)
val tabHost: ProcessHandle? = ProcessHandle.current().parent().orElse(null)?.takeIf { host -> host.info().command().map(::isTabHost).orElse(false) }

internal fun isTabHost(command: String) = command.substringAfterLast('\\').substringAfterLast('/').equals("MobaRTE.exe", ignoreCase = true)

// the routers this copy opens: the one of its own start, then those later starts hand over. Null when this start handed its router to
// the copy that runs, and ends
fun launches(args: List<String>, directory: File, inTab: Boolean = tabHost != null): ReceiveChannel<Launch>? {
    val launch = parseLaunch(args).let { if (inTab) it.copy(alone = true) else it }
    if (launch.opens && !launch.alone && handOver(directory, args)) return null
    val launches = Channel<Launch>(Channel.UNLIMITED)
    if (launch.opens) launches.trySend(launch)
    if (!launch.alone) {
        try {
            takeLaunches(directory, launches)
        } catch (e: IOException) {
            // a folder of the data that takes no file leaves later starts to open copies of their own
        }
    }
    return launches
}

private fun handOver(directory: File, args: List<String>): Boolean {
    val lines = File(directory, INSTANCE).takeIf { it.isFile }?.readLines() ?: return false
    val port = lines.getOrNull(0)?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return false
    val key = lines.getOrNull(1) ?: return false
    return try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), WAIT_MILLIS)
            socket.soTimeout = WAIT_MILLIS
            socket.getOutputStream().write("$key\n${Json.encodeToString(ARGS, args)}\n".encodeToByteArray())
            socket.getInputStream().bufferedReader().readLine() == "ok"
        }
    } catch (e: IOException) {
        // the copy that wrote the file is gone or does not answer, and this start opens the app itself
        false
    }
}

// the starts later copies hand over while this one runs. The file goes with this copy unless another one wrote its own since
private fun takeLaunches(directory: File, launches: SendChannel<Launch>) {
    val server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
    val key = UUID.randomUUID().toString()
    val file = File(directory, INSTANCE)
    directory.mkdirs()
    file.writeText("${server.localPort}\n$key\n")
    Runtime.getRuntime().addShutdownHook(thread(start = false) { if (file.isFile && file.readLines().getOrNull(1) == key) file.delete() })
    thread(isDaemon = true, name = "launches") {
        while (true) {
            try {
                server.accept().use { socket ->
                    socket.soTimeout = WAIT_MILLIS
                    val reader = socket.getInputStream().bufferedReader()
                    if (reader.readLine() != key) return@use
                    val args = Json.decodeFromString(ARGS, reader.readLine() ?: return@use)
                    launches.trySend(parseLaunch(args))
                    socket.getOutputStream().write("ok\n".encodeToByteArray())
                }
            } catch (e: IOException) {
                // a start that gave up waiting opens the app itself
            } catch (e: SerializationException) {
                // a start of another version may say it otherwise, and then it opens the app itself
            }
        }
    }
}
