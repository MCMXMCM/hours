package com.matthewmccarty.neumes.core

import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * The editions' NCP1 payloads: the magic "NCP1", the decoded length as four big-endian bytes, and the payload
 * compressed as raw DEFLATE (what Apple's zlib algorithm writes, without zlib's header). Any other payload is stored
 * as it is.
 */
object ContentPayloadCodec {
    private val magic = "NCP1".toByteArray()
    private const val HEADER_BYTE_COUNT = 8

    fun decode(payload: ByteArray): ByteArray {
        if (payload.size < HEADER_BYTE_COUNT || (0 until 4).any { payload[it] != magic[it] }) return payload
        val expected = (0 until 4).fold(0) { value, index -> (value shl 8) or (payload[4 + index].toInt() and 0xff) }
        val inflater = Inflater(true)
        try {
            inflater.setInput(payload, HEADER_BYTE_COUNT, payload.size - HEADER_BYTE_COUNT)
            val decoded = ByteArray(expected)
            var count = 0
            while (count < expected) {
                val read = inflater.inflate(decoded, count, expected - count)
                if (read == 0 && (inflater.finished() || inflater.needsInput() || inflater.needsDictionary())) break
                count += read
            }
            if (count != expected || !inflater.finished() && inflater.inflate(ByteArray(1)) > 0) {
                throw ContentRepositoryException.InvalidContent("Compressed payload decoded to $count bytes; expected $expected.")
            }
            return decoded
        } catch (_: DataFormatException) {
            throw ContentRepositoryException.InvalidContent("A compressed content payload could not be decoded.")
        } finally {
            inflater.end()
        }
    }
}
