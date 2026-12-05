package com.example.carriex.transport

import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.security.SecureRandom

/** Fixed-size, randomly padded records for the negotiated cover transport. */
internal object CoverFrames {
    const val PROTOCOL = "carriex-cover-v1"
    const val FRAME_BYTES = 1024
    const val PAYLOAD_BYTES = FRAME_BYTES - 3
    const val MAX_RECORD_BYTES = 2_097_152
    const val SLOT_MILLIS = 200L

    private val random = SecureRandom()

    fun cover(): ByteString = paddedFrame().apply {
        this[0] = 0
        this[1] = 0
        this[2] = 0
    }.toByteString()

    /** Produces only the requested fragment, retaining no queue of padded frames. */
    fun fragment(record: ByteArray, offset: Int): ByteString {
        require(record.isNotEmpty() && record.size <= MAX_RECORD_BYTES) { "Invalid record size" }
        require(offset >= 0 && offset < record.size) { "Invalid fragment offset" }
        val length = minOf(PAYLOAD_BYTES, record.size - offset)
        return paddedFrame().apply {
            this[0] = if (offset + length == record.size) 2 else 1
            this[1] = (length ushr 8).toByte()
            this[2] = length.toByte()
            record.copyInto(this, 3, offset, offset + length)
        }.toByteString()
    }

    private fun paddedFrame() = ByteArray(FRAME_BYTES).also(random::nextBytes)

    /** One decoder belongs to one connection; cover frames do not interrupt a record. */
    class Decoder {
        private val pending = ByteArrayOutputStream()

        fun accept(frame: ByteString): ByteArray? {
            require(frame.size == FRAME_BYTES) { "Invalid frame size" }
            val kind = frame[0].toInt() and 0xff
            val length = ((frame[1].toInt() and 0xff) shl 8) or (frame[2].toInt() and 0xff)
            when (kind) {
                0 -> {
                    require(length == 0) { "Cover frame contains payload" }
                    return null
                }
                1 -> require(length == PAYLOAD_BYTES) { "Noncanonical continuation length" }
                2 -> require(length in 1..PAYLOAD_BYTES) { "Invalid final fragment length" }
                else -> throw IllegalArgumentException("Unknown frame kind")
            }
            require(length <= MAX_RECORD_BYTES - pending.size()) { "Record exceeds size limit" }
            pending.write(frame.substring(3, 3 + length).toByteArray())
            return if (kind == 2) pending.toByteArray().also { reset() } else null
        }

        fun reset() = pending.reset()
    }
}
