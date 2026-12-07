package com.example.carriex.transport

import com.example.carriex.auth.ServerAuthentication
import com.example.carriex.model.Message
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class ProtectedTransportTest {
    private val auth = object : ServerAuthentication {
        override val userId = "a".repeat(64)
        override fun token() = "test-token"
        override fun invalidate(token: String) = Unit
    }

    @Test fun idleAndActiveFramesUseTheSameSizeAndCadence() {
        MockWebServer().use { server ->
            val frames = LinkedBlockingQueue<Pair<Long, ByteString>>()
            val requests = LinkedBlockingQueue<JSONObject>()
            val decoder = CoverFrames.Decoder()
            server.enqueue(MockResponse().setHeader("Sec-WebSocket-Protocol", CoverFrames.PROTOCOL)
                .withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        frames.add(System.nanoTime() to bytes)
                        val record = decoder.accept(bytes) ?: return
                        val request = JSONObject(record.toString(Charsets.UTF_8))
                        requests.add(request)
                        val response = JSONObject().put("type", "response").put("id", request.getString("id"))
                            .put("status", 429).put("retry_after", "30").put("body", "{\"error\":\"Try again\"}")
                        webSocket.send(CoverFrames.fragment(response.toString().toByteArray(Charsets.UTF_8), 0))
                    }
                }))
            val url = server.url("/").newBuilder().host("127.0.0.1").build().toString()
            val transport = ServerTransport(url, auth)
            try {
                transport.connectWebSocket(auth.userId) { }
                val before = List(3) { frames.poll(4, TimeUnit.SECONDS) ?: error("Missing idle frame") }
                assertTrue(before.all { it.second[0] == 0.toByte() })
                val message = Message(auth.userId, "b".repeat(64), ByteArray(1600), Message.MessageType.DATA)
                val send = transport.sendMessageResult(message)
                assertFalse(send.accepted)
                assertTrue(send.retryable)
                assertEquals(30_000L, send.retryAfterMillis)
                assertEquals("Try again", send.detail)
                val request = requests.poll(1, TimeUnit.SECONDS) ?: error("Missing protected request")
                assertEquals("POST", request.getString("method"))
                assertEquals("/send", request.getString("path"))
                assertEquals(message.id, JSONObject(request.getString("body")).getString("id"))
                val later = buildList {
                    do {
                        val slot = frames.poll(3, TimeUnit.SECONDS) ?: error("Missing active frame")
                        add(slot)
                    } while (slot.second[0] != 2.toByte())
                }
                assertTrue(later.count { it.second[0] == 1.toByte() } > 1)
                val all = before + later
                assertTrue(all.all { it.second.size == CoverFrames.FRAME_BYTES })
                assertTrue(all.zipWithNext().all { (a, b) ->
                    TimeUnit.NANOSECONDS.toMillis(b.first - a.first) in 125..1200
                })
                val upgrade = server.takeRequest(1, TimeUnit.SECONDS) ?: error("Missing upgrade")
                assertEquals("/ws/cover/${auth.userId}", upgrade.path)
                assertEquals(CoverFrames.PROTOCOL, upgrade.getHeader("Sec-WebSocket-Protocol"))
                assertEquals(1, server.requestCount)
            } finally { transport.close() }
        }
    }

    @Test fun reportsThePreviousRelayVersionAsOutdatedBeforeAuthentication() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""
                {"status":"alive","version":"0.7.0","compatibility":{"protocol":3,
                "min_app_version_code":10,"recommended_app_version_code":11,"max_app_version_code":13}}
            """.trimIndent()))
            val authentication = object : ServerAuthentication by auth {
                override fun token(): String = error("An incompatible server must not trigger authentication")
            }
            val url = server.url("/").newBuilder().host("127.0.0.1").build().toString()
            val transport = ServerTransport(url, authentication)
            try {
                assertFalse(transport.testServerActive())
                assertEquals(ServerCompatibility("0.7.0", ServerCompatibility.Level.INCOMPATIBLE,
                    ServerCompatibility.Action.UPDATE_SERVER), transport.serverCompatibility)
                assertNull(transport.connectionError)
                assertEquals("/health", server.takeRequest(1, TimeUnit.SECONDS)?.path)
                assertEquals(1, server.requestCount)
            } finally { transport.close() }
        }
    }

    @Test fun failedHealthCheckLeavesCompatibilityUnknown() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503).setBody("""{"status":"alive"}"""))
            val url = server.url("/").newBuilder().host("127.0.0.1").build().toString()
            val transport = ServerTransport(url, auth)
            try {
                assertFalse(transport.testServerActive())
                assertNull(transport.serverCompatibility)
                assertNotNull(transport.connectionError)
                assertEquals(1, server.requestCount)
            } finally { transport.close() }
        }
    }
}
