package com.example.carriex.diagnostics

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Bounded off-main-thread journal; no Android dependency so transport tests can use it. */
class DiagnosticLogger(directory: File, enabled: Boolean = true, limit: Long = 2_000_000) : AutoCloseable {
    private val journal = DiagnosticJournal(directory, limit)
    private val gate = Any()
    private val recent = ArrayDeque<String>()
    private var generation = 0L
    @Volatile var enabled = enabled; private set
    private val dropped = AtomicLong()
    private val worker = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(512),
        { task -> Thread(task, "carriex-diagnostics").apply { isDaemon = true } },
        { _, _ -> dropped.incrementAndGet() })
    private val date = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val failure get() = journal.failure
    val droppedCount get() = dropped.get()
    init { worker.execute { synchronized(gate) { journal.contents().lineSequence().filter(String::isNotBlank).toList().takeLast(200).forEach(recent::addLast) } } }

    fun enable(value: Boolean) = synchronized(gate) {
        enabled = value; generation++; worker.queue.clear()
    }

    fun event(component: String, action: String, fields: List<Pair<String, Any?>> = emptyList(), level: String = "INFO") {
        if(!enabled) return
        val timestamp = System.currentTimeMillis()
        val token = synchronized(gate) { generation }
        val safe = fields.take(20).joinToString(" ") { (key, value) -> "${DiagnosticPrivacy.label(key)}=${DiagnosticPrivacy.field(key,value)}" }
        worker.execute { synchronized(gate) {
            if(enabled && token == generation) append("${date.format(Date(timestamp))} ${DiagnosticPrivacy.label(level)} ${DiagnosticPrivacy.label(component)} ${DiagnosticPrivacy.label(action)} $safe".trimEnd())
        } }
    }

    fun failure(component: String, action: String, error: Throwable, fields: List<Pair<String,Any?>> = emptyList(), immediate: Boolean = false) {
        val safe = fields + listOf("exception" to DiagnosticPrivacy.label(error.javaClass.name))
        if(!immediate) event(component,action,safe,"ERROR")
        // Throwable messages, toString(), suppressed messages and stack rendering can contain secrets.
        val frames = mutableListOf<Pair<String, String>>()
        var cause: Throwable? = error
        val seen = mutableSetOf<Throwable>()
        while(cause != null && seen.add(cause) && seen.size <= 4) {
            frames += "cause" to DiagnosticPrivacy.label(cause.javaClass.name)
            cause.stackTrace.take(12).forEach { frame -> frames += "frames" to
                "${DiagnosticPrivacy.label(frame.className)}.${DiagnosticPrivacy.label(frame.methodName)}.${frame.lineNumber}" }
            cause = cause.cause
        }
        if(immediate) synchronized(gate) {
            if(enabled) {
                append("${date.format(Date())} ERROR ${DiagnosticPrivacy.label(component)} ${DiagnosticPrivacy.label(action)} ${safe.joinToString(" ") { "${DiagnosticPrivacy.label(it.first)}=${DiagnosticPrivacy.field(it.first,it.second)}" }}")
                frames.forEach { (key,value) -> append("${date.format(Date())} ERROR CRASH STACK $key=${DiagnosticPrivacy.field(key,value)}") }
            }
        } else frames.forEach { event(component, "STACK", listOf(it), "ERROR") }
    }

    private fun append(line: String) {
        journal.append(line)
        recent.addLast(line)
        while(recent.size > 200) recent.removeFirst()
    }
    fun live(): List<String> = synchronized(gate) { recent.toList() }
    fun snapshot(): String {
        awaitIdle()
        return synchronized(gate) { journal.contents() }
    }
    fun clear() = synchronized(gate) { generation++; worker.queue.clear(); journal.clear(); recent.clear() }
    fun awaitIdle(): Boolean {
        val latch = CountDownLatch(1)
        worker.execute { latch.countDown() }
        return latch.await(5, TimeUnit.SECONDS)
    }
    override fun close() { worker.shutdown(); worker.awaitTermination(5, TimeUnit.SECONDS) }
}
