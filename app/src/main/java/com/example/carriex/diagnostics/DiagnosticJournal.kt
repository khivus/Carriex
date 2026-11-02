package com.example.carriex.diagnostics

import java.io.File
import java.io.RandomAccessFile

/** IgnorantShuffle-style two-file journal, with hard UTF-8 byte bounds. */
class DiagnosticJournal(private val directory: File, private val limit: Long = 2_000_000) {
    private val current = File(directory, "events.log")
    private val previous = File(directory, "events.previous.log")
    @Volatile var failure: String? = null; private set
    init { require(limit in 256..16_000_000) }

    @Synchronized fun append(line: String) {
        try {
            check(directory.isDirectory || directory.mkdirs())
            val bytes = line.replace('\r', ' ').replace('\n', ' ').take(8192).toByteArray(Charsets.UTF_8)
            var end = minOf(bytes.size, minOf(8192, limit.toInt() - 1))
            while(end > 0 && end < bytes.size && (bytes[end].toInt() and 0xc0) == 0x80) end--
            if(current.length() + end + 1 > limit) {
                check(!previous.exists() || previous.delete())
                check(!current.exists() || current.renameTo(previous))
            }
            java.io.FileOutputStream(current, true).use { output -> output.write(bytes, 0, end); output.write(10) }
            failure = null
        } catch(e: Exception) { failure = e.javaClass.simpleName }
    }

    private fun read(file: File): String {
        if(!file.exists()) return ""
        return RandomAccessFile(file, "r").use { input ->
            val size = minOf(input.length(), limit).toInt()
            input.seek(input.length() - size)
            val bytes = ByteArray(size); input.readFully(bytes)
            bytes.toString(Charsets.UTF_8)
        }
    }

    @Synchronized fun contents(): String = try {
        read(previous) + read(current)
    } catch(e: Exception) { failure = e.javaClass.simpleName; "" }

    @Synchronized fun clear() {
        try {
            check(!previous.exists() || previous.delete())
            check(!current.exists() || current.delete())
            failure = null
        } catch(e: Exception) { failure = e.javaClass.simpleName }
    }
}
