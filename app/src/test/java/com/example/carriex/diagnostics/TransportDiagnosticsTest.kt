package com.example.carriex.diagnostics

import com.example.carriex.auth.ServerAuthentication
import com.example.carriex.model.Message
import com.example.carriex.transport.ServerTransport
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class TransportDiagnosticsTest {
    @Test fun actualHttpRejectionRecordsStatusButNotRequestResponseOrCredentials() {
        val dir = Files.createTempDirectory("carriex-http-log-").toFile()
        val original = AppLog.logger
        val logger = DiagnosticLogger(dir)
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","12")
            .setBody("{\"error\":\"pending messages from this sender exceeds their limits\",\"private\":\"SECRET_RESPONSE\"}"))
        server.start(java.net.InetAddress.getByName("127.0.0.1"),0)
        val auth = object : ServerAuthentication {
            override val userId = "a".repeat(64)
            override fun token() = "SECRET_AUTH_TOKEN"
            override fun invalidate(token: String) {}
        }
        AppLog.configure(logger)
        val transport = ServerTransport(server.url("/").newBuilder().host("127.0.0.1").build().toString(),auth,
            requireCoverTransport = false)
        try {
            val result = transport.sendMessageResult(Message(auth.userId,"b".repeat(64),"SECRET_CIPHERTEXT".toByteArray(),Message.MessageType.DATA))
            assertFalse(result.accepted); assertTrue(result.retryable)
            val text = logger.snapshot()
            assertTrue(text.contains("status=429")); assertTrue(text.contains("endpoint=send"))
            for(secret in listOf("SECRET_AUTH_TOKEN","SECRET_CIPHERTEXT","SECRET_RESPONSE",auth.userId,"127.0.0.1")) assertFalse(text.contains(secret))
        } finally { transport.close(); AppLog.configure(original); logger.close(); server.shutdown(); dir.deleteRecursively() }
    }
}
