package com.traveldna.app.trip

import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.test.*
import com.traveldna.app.auth.ApiSession

class TripSocketTransportTest {
    @Test
    fun realAndroidEngineDeliversChangesOnOnePersistentConnection() = verifyConnection("/api/trips/trip/events", false)

    @Test
    fun notificationSocketUsesAuthorizationHeaderAndPersistsAcrossMessages() = verifyConnection("/api/notifications/live/events", true)

    private fun verifyConnection(path: String, inbox: Boolean) = runBlocking {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val sendNext = CountDownLatch(1)
            val finish = CountDownLatch(1)
            val executor = Executors.newSingleThreadExecutor()
            val serving = executor.submit {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val reader = socket.getInputStream().bufferedReader()
                    val request = reader.readLine()
                    assertTrue(request.startsWith("GET $path "))
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = reader.readLine() ?: error("Missing handshake")
                        if (line.isEmpty()) break
                        headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
                    }
                    assertEquals("Bearer fixture-token", headers["authorization"])
                    // Standard RFC 6455 handshake for this local interoperability fixture.
                    val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(
                        (headers.getValue("sec-websocket-key") + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
                    val output = socket.getOutputStream()
                    output.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                        "Sec-WebSocket-Accept: $accept\r\n\r\n").toByteArray())
                    fun changed() {
                        val payload = "{\"type\":\"changed\"}".toByteArray()
                        output.write(byteArrayOf(0x81.toByte(), payload.size.toByte()))
                        output.write(payload); output.flush()
                    }
                    changed()
                    check(sendNext.await(5, TimeUnit.SECONDS))
                    changed()
                    finish.await(5, TimeUnit.SECONDS)
                }
            }
            val api = TripsApi("http://127.0.0.1:${server.localPort}", session = object : ApiSession {
                override suspend fun accessToken() = "fixture-token"
                override suspend fun rejected(token: String) { error("Not expected in socket fixture") }
            })
            val changes = Channel<Unit>(3)
            val connection = async {
                if (inbox) api.connectNotifications { changes.trySend(Unit) } else api.connect("trip") { changes.trySend(Unit) }
            }
            try {
                withTimeout(3_000) { repeat(2) { changes.receive() } }
                delay(100)
                assertTrue(connection.isActive)
                sendNext.countDown()
                withTimeout(1_000) { changes.receive() }
                assertTrue(connection.isActive)
            } finally {
                sendNext.countDown(); finish.countDown()
                connection.cancel()
                api.close()
                try { serving.get(6, TimeUnit.SECONDS) } finally { executor.shutdownNow() }
            }
        }
    }
}
