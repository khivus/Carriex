package com.example.carriex.transport

import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Test

class CoverFramesTest {
    @Test fun roundTripsBoundariesAndUnicodeWithInterleavedCover() {
        val decoder = CoverFrames.Decoder()
        val records = listOf(
            byteArrayOf(42),
            ByteArray(CoverFrames.PAYLOAD_BYTES) { it.toByte() },
            ByteArray(CoverFrames.PAYLOAD_BYTES * 2) { it.toByte() },
            "Hello, Привет 🌍".repeat(300).toByteArray(Charsets.UTF_8),
            ByteArray(CoverFrames.MAX_RECORD_BYTES) { it.toByte() }
        )
        for (record in records) {
            var offset = 0
            while (offset < record.size) {
                assertNull(decoder.accept(CoverFrames.cover()))
                val frame = CoverFrames.fragment(record, offset)
                assertEquals(CoverFrames.FRAME_BYTES, frame.size)
                val result = decoder.accept(frame)
                offset += minOf(CoverFrames.PAYLOAD_BYTES, record.size - offset)
                if (offset == record.size) assertArrayEquals(record, result) else assertNull(result)
            }
        }
    }

    @Test fun framesUseFreshRandomPadding() {
        val first = CoverFrames.cover()
        val second = CoverFrames.cover()
        assertEquals(0, first[0].toInt())
        assertEquals(0, first[1].toInt())
        assertEquals(0, first[2].toInt())
        assertFalse(first.substring(3) == second.substring(3))
        val record = byteArrayOf(7)
        val a = CoverFrames.fragment(record, 0)
        val b = CoverFrames.fragment(record, 0)
        assertEquals(2, a[0].toInt())
        assertEquals(1, a[2].toInt())
        assertEquals(7, a[3].toInt())
        assertFalse(a.substring(4) == b.substring(4))
    }

    @Test fun rejectsInvalidEncoderBounds() {
        invalid { CoverFrames.fragment(byteArrayOf(), 0) }
        invalid { CoverFrames.fragment(ByteArray(CoverFrames.MAX_RECORD_BYTES + 1), 0) }
        invalid { CoverFrames.fragment(byteArrayOf(1), -1) }
        invalid { CoverFrames.fragment(byteArrayOf(1), 1) }
    }

    @Test fun rejectsMalformedFrames() {
        for (size in listOf(0, 3, 1023, 1025)) {
            invalid { CoverFrames.Decoder().accept(ByteArray(size).toByteString()) }
        }
        for ((kind, length) in listOf(3 to 0, 255 to 0, 0 to 1, 0 to 65535,
            1 to 0, 1 to 1020, 1 to 1022, 2 to 0, 2 to 1022, 2 to 65535)) {
            invalid { CoverFrames.Decoder().accept(frame(kind, length)) }
        }
    }

    @Test fun rejectsOversizedAssemblyAndResetDiscardsPartialRecord() {
        val decoder = CoverFrames.Decoder()
        repeat(CoverFrames.MAX_RECORD_BYTES / CoverFrames.PAYLOAD_BYTES) {
            assertNull(decoder.accept(frame(1, CoverFrames.PAYLOAD_BYTES)))
        }
        val remainder = CoverFrames.MAX_RECORD_BYTES % CoverFrames.PAYLOAD_BYTES
        invalid { decoder.accept(frame(2, remainder + 1)) }
        invalid { decoder.accept(frame(1, CoverFrames.PAYLOAD_BYTES)) }
        decoder.reset()
        assertArrayEquals(byteArrayOf(0), decoder.accept(frame(2, 1)))
    }

    private fun frame(kind: Int, length: Int): ByteString = ByteArray(CoverFrames.FRAME_BYTES).apply {
        this[0] = kind.toByte()
        this[1] = (length ushr 8).toByte()
        this[2] = length.toByte()
    }.toByteString()

    private fun invalid(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) { }
    }
}
