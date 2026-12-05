package com.example.carriex.transport

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.WebSocket
import okio.Buffer
import okio.ByteString
import org.json.JSONObject
import java.io.IOException
import java.nio.ByteBuffer
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Per-connection queue. The scheduler is the only writer of WebSocket data frames. */
internal class CoverSession(private val socket: WebSocket) {
    private class Outbound(val record: ByteArray, var offset: Int = 0)

    private val outbound = ArrayDeque<Outbound>()
    private val responses = mutableMapOf<String, CompletableFuture<JSONObject>>()
    private val decoder = CoverFrames.Decoder()
    private var queuedBytes = 0
    private var closed = false
    @Volatile private var lastFrame = System.nanoTime()
    @Volatile private var lastReceivedData = lastFrame
    @Volatile private var lastSentData = lastFrame

    fun request(request: Request): Response {
        val id = requestId()
        val path = request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: "")
        val record = requestRecord(id, request.method, path, request.body?.let { body ->
            if (body.contentLength() > CoverFrames.MAX_RECORD_BYTES) throw IOException("Chat request is too large")
            Buffer().also(body::writeTo).readUtf8()
        })
        val response = CompletableFuture<JSONObject>()
        synchronized(this) {
            if (responses.size >= MAX_QUEUED || !enqueue(record)) throw IOException("Chat connection is busy or unavailable")
            responses[id] = response
        }
        val payload = try { awaitResponse(response) } finally { synchronized(this) { responses.remove(id) } }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(payload.getInt("status")).message("").body(payload.getString("body").toResponseBody())
            .apply { if (payload.has("retry_after")) header("Retry-After", payload.getString("retry_after")) }
            .build()
    }

    @Synchronized
    fun offerMessage(body: String): Boolean = enqueue(requestRecord(requestId(), "POST", "/send", body))

    private fun enqueue(record: ByteArray): Boolean {
        if (closed || outbound.size >= MAX_QUEUED || queuedBytes + record.size > CoverFrames.MAX_RECORD_BYTES) return false
        outbound.addLast(Outbound(record))
        queuedBytes += record.size
        return true
    }

    private fun requestRecord(id: String, method: String, path: String, body: String?): ByteArray = JSONObject()
        .put("type", "request").put("id", id).put("method", method).put("path", path)
        .apply { if (body != null) put("body", body) }.toString().toByteArray(Charsets.UTF_8)

    private fun requestId(): String = UUID.randomUUID().toString().replace("-", "")

    private fun awaitResponse(response: CompletableFuture<JSONObject>): JSONObject {
        val start = System.nanoTime()
        try {
            while (true) {
                try { return response.get(1, TimeUnit.SECONDS) }
                catch (_: TimeoutException) {
                    val now = System.nanoTime()
                    val lastProgress = maxOf(start, lastReceivedData, lastSentData)
                    if (now - lastProgress >= RESPONSE_IDLE_NANOS || now - start >= RESPONSE_LIMIT_NANOS) {
                        socket.cancel()
                        throw IOException("Timed out waiting for a protected chat response")
                    }
                }
            }
        } catch (e: ExecutionException) {
            throw IOException("Protected chat connection was interrupted", e.cause)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Protected chat request was interrupted", e)
        }
    }

    @Synchronized
    fun tick() {
        if (closed) return
        if (System.nanoTime() - lastFrame >= FRAME_IDLE_NANOS || socket.queueSize() >= 4L * CoverFrames.FRAME_BYTES) {
            socket.cancel()
            return
        }
        val next = outbound.peekFirst()
        val frame = if (next == null) CoverFrames.cover() else CoverFrames.fragment(next.record, next.offset)
        if (!socket.send(frame)) {
            socket.cancel()
            return
        }
        if (next != null) {
            lastSentData = System.nanoTime()
            next.offset += CoverFrames.PAYLOAD_BYTES
            if (next.offset >= next.record.size) {
                outbound.removeFirst()
                queuedBytes -= next.record.size
            }
        }
    }

    fun receive(frame: ByteString): JSONObject? {
        val record = decoder.accept(frame)
        lastFrame = System.nanoTime()
        if (frame[0] != 0.toByte()) lastReceivedData = lastFrame
        if (record == null) return null
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(record)).toString()
        val payload = JSONObject(text)
        if (payload.getString("type") != "response") return payload
        synchronized(this) { responses[payload.getString("id")] }?.complete(payload)
        return null
    }

    @Synchronized
    fun close() {
        closed = true
        val failure = IOException("Protected chat connection closed")
        responses.values.forEach { it.completeExceptionally(failure) }
        responses.clear()
        outbound.clear()
        queuedBytes = 0
    }

    private companion object {
        const val MAX_QUEUED = 16
        val FRAME_IDLE_NANOS = TimeUnit.SECONDS.toNanos(10)
        val RESPONSE_IDLE_NANOS = TimeUnit.SECONDS.toNanos(15)
        val RESPONSE_LIMIT_NANOS = TimeUnit.MINUTES.toNanos(15)
    }
}
