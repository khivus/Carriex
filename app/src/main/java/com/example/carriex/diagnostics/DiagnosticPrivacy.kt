package com.example.carriex.diagnostics

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Diagnostic events use named operations and scalars, never arbitrary payloads. */
object DiagnosticPrivacy {
    private val label = Regex("[A-Za-z][A-Za-z0-9_.$<>-]{0,179}")
    private val keys = setOf("server", "scope", "message", "group", "peer", "status", "ms", "count", "pending",
        "retry_ms", "quarantine", "kind", "endpoint", "method", "state", "attempt", "enabled", "manual", "preview",
        "phase", "progress", "granted", "battery_exempt", "interval_ms", "reason", "exception", "cause", "frames",
        "restored", "thread_id", "outcome", "version", "code", "dropped")
    fun label(value: String) = value.takeIf { it.matches(label) } ?: "UNKNOWN"
    fun field(key: String, value: Any?): String {
        if(key !in keys) return "[redacted]"
        if(key in setOf("server","scope","message","group","peer") &&
            (value !is String || !value.matches(Regex("ref\\.[0-9a-f]{12}")))) return "[redacted]"
        return when(value) {
            null -> "none"
            is Boolean, is Int, is Long, is Short, is Byte -> value.toString()
            is String -> value.takeIf { it.matches(label) } ?: "[redacted]"
            else -> "[redacted]"
        }
    }
    fun reference(value: String, salt: ByteArray): String = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(salt, "HmacSHA256"))
        doFinal(value.toByteArray(Charsets.UTF_8)).take(6).joinToString("") { "%02x".format(it) }
    }.let { "ref.$it" }

    fun errorKind(detail: String) = when {
        detail.contains("pending", true) && detail.contains("limit", true) -> "PENDING_LIMIT"
        detail.contains("request is waiting", true) -> "REQUEST_WAITING"
        detail.contains("storage", true) || detail.contains("capacity", true) -> "STORAGE"
        detail.contains("429") || detail.contains("rate", true) -> "RATE_LIMIT"
        detail.contains("authentication", true) || detail.contains("401") -> "AUTH"
        detail.contains("encrypt", true) || detail.contains("decrypt", true) || detail.contains("key", true) -> "CRYPTO"
        detail.contains("too long", true) || detail.contains("size", true) -> "SIZE"
        detail.contains("connect", true) || detail.contains("timeout", true) -> "CONNECTION"
        else -> "OTHER"
    }

    fun endpoint(segments: List<String>): String {
        val resource = segments.firstOrNull().orEmpty()
        if(resource !in setOf("health", "auth", "send", "messages", "statuses", "prekeys", "groups", "notifications", "diagnostics")) return "other"
        val action = segments.lastOrNull().orEmpty().takeIf { it in setOf("challenge", "verify", "ack", "policy", "read", "count", "claim", "status", "state", "events", "keys", "messages", "token") }
        return resource + if(action != null && segments.size > 1) ".$action" else ""
    }
}
