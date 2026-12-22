package com.jossephus.chuchu.service.hostwire

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

class HostWireException(
    val code: String,
    override val message: String,
    val retryable: Boolean = false,
) : IOException(message)

enum class FrameKind(val id: Int) {
    HELLO(1),
    OPEN(2),
    MSG(3),
    DATA(4),
    CREDIT(5),
    END(6),
    RESET(7),
    ;

    val compressible: Boolean
        get() = this == MSG || this == DATA || this == END

    companion object {
        fun fromId(id: Int): FrameKind? = entries.firstOrNull { it.id == id }
    }
}

data class HostFrame(
    val kind: FrameKind,
    val flags: Int,
    val streamId: Int,
    val payload: ByteArray,
    val wirePayloadLen: Int = payload.size,
    val zctxSkipped: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HostFrame) return false
        return kind == other.kind &&
            flags == other.flags &&
            streamId == other.streamId &&
            wirePayloadLen == other.wirePayloadLen &&
            zctxSkipped == other.zctxSkipped &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = kind.hashCode()
        result = 31 * result + flags
        result = 31 * result + streamId
        result = 31 * result + wirePayloadLen
        result = 31 * result + zctxSkipped.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

/**
 * Per-stream continuous RFC 1950 zlib context using Z_SYNC_FLUSH (flag 0x40).
 * Not thread-safe: use one instance per stream direction.
 */
class StreamZlibContext {
    private var deflater: Deflater? = null
    private var inflater: Inflater? = null

    fun deflate(input: ByteArray): ByteArray {
        val d = deflater ?: Deflater(6, false).also { deflater = it }
        d.setInput(input)
        val out = ByteArrayOutputStream(maxOf(256, input.size))
        val buf = ByteArray(maxOf(1024, minOf(16 * 1024, input.size + 64)))
        while (true) {
            val n = d.deflate(buf, 0, buf.size, Deflater.SYNC_FLUSH)
            if (n > 0) out.write(buf, 0, n)
            if (d.needsInput() && n < buf.size) break
            if (n == 0 && d.needsInput()) break
        }
        return out.toByteArray()
    }

    fun inflate(input: ByteArray, maxInflated: Int = HostWireCodec.MAX_INFLATED): ByteArray {
        val inf = inflater ?: Inflater(false).also { inflater = it }
        inf.setInput(input)
        val out = ByteArrayOutputStream(maxOf(256, input.size * 2))
        val buf = ByteArray(8192)
        var total = 0
        while (!inf.needsInput() && !inf.finished()) {
            val n =
                try {
                    inf.inflate(buf)
                } catch (e: DataFormatException) {
                    throw HostWireException("protocol", "Invalid zctx zlib stream: ${e.message}")
                }
            if (n > 0) {
                total += n
                if (total > maxInflated) {
                    throw HostWireException("too_large", "Inflated zctx frame exceeds $maxInflated bytes")
                }
                out.write(buf, 0, n)
            } else if (inf.needsDictionary()) {
                throw HostWireException("protocol", "Unexpected zlib preset dictionary")
            } else {
                break
            }
        }
        return out.toByteArray()
    }

    fun close() {
        deflater?.end()
        deflater = null
        inflater?.end()
        inflater = null
    }
}

object HostWireCodec {
    /** 14-byte magic emitted by herdr-host before HELLO. */
    val MAGIC: ByteArray = byteArrayOf(
        0xFF.toByte(),
        'H'.code.toByte(), 'E'.code.toByte(), 'R'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte(),
        '-'.code.toByte(),
        'H'.code.toByte(), 'O'.code.toByte(), 'S'.code.toByte(), 'T'.code.toByte(),
        '/'.code.toByte(), '1'.code.toByte(), '\n'.code.toByte(),
    )

    const val MAX_NOISE_BYTES = 65_536
    const val HEADER_BYTES = 9 // len: u32le (4) + kindFlags: u8 (1) + streamId: u32le (4)
    const val MIN_FRAME_LEN = 5 // kindFlags (1) + streamId (4)

    const val KIND_MASK = 0x3F
    const val FLAGS_MASK = 0xC0
    const val FLAG_NONE = 0x00
    const val FLAG_DEFLATE_CTX = 0x40
    const val FLAG_DEFLATE = 0x80
    const val FLAG_INVALID = 0xC0

    const val MAX_PAYLOAD = 1 shl 20 // 1 MiB
    const val MAX_DATA = 32 * 1024
    const val MAX_DATA_ZCTX = 16 * 1024
    const val MAX_INFLATED = 64 shl 20 // 64 MiB
    const val DEFAULT_WINDOW = 1 shl 20 // 1 MiB

    const val STANDALONE_DEFLATE_THRESHOLD = 512
    const val ZCTX_DEFLATE_THRESHOLD = 64

    /**
     * Finds the byte index immediately AFTER [MAGIC] in [buf] within the first
     * [maxNoise] + MAGIC.size bytes. Returns -1 if not found yet.
     * Throws [HostWireException] if [buf] already exceeds [maxNoise] without finding [MAGIC].
     */
    fun findMagicEnd(buf: ByteArray, length: Int = buf.size, maxNoise: Int = MAX_NOISE_BYTES): Int {
        val searchLimit = minOf(length, maxNoise + MAGIC.size)
        var i = 0
        outer@ while (i + MAGIC.size <= searchLimit) {
            for (j in MAGIC.indices) {
                if (buf[i + j] != MAGIC[j]) {
                    i++
                    continue@outer
                }
            }
            return i + MAGIC.size
        }
        if (length > maxNoise + MAGIC.size) {
            throw HostWireException("protocol", "herdr-host magic not found within $maxNoise bytes")
        }
        return -1
    }

    /**
     * Encodes a hostwire/1 frame. When [zctx] is provided and [kind] is compressible and
     * `payload.size >= ZCTX_DEFLATE_THRESHOLD`, compresses using continuous Z_SYNC_FLUSH (0x40).
     * Otherwise, when [allowDeflate] is true and [kind] is compressible and
     * `payload.size >= STANDALONE_DEFLATE_THRESHOLD`, compresses using standalone zlib (0x80)
     * if the result is strictly smaller.
     */
    fun encode(
        kind: FrameKind,
        streamId: Int,
        payload: ByteArray,
        zctx: StreamZlibContext? = null,
        allowDeflate: Boolean = true,
    ): ByteArray {
        if (kind == FrameKind.DATA) {
            val maxDataLen = if (zctx != null) MAX_DATA_ZCTX else MAX_DATA
            if (payload.size > maxDataLen) {
                throw HostWireException("too_large", "DATA payload exceeds $maxDataLen bytes (${payload.size})")
            }
        }

        val wireFlags: Int
        val wirePayload: ByteArray

        if (kind.compressible && zctx != null && payload.size >= ZCTX_DEFLATE_THRESHOLD) {
            wireFlags = FLAG_DEFLATE_CTX
            wirePayload = zctx.deflate(payload)
        } else if (kind.compressible && allowDeflate && payload.size >= STANDALONE_DEFLATE_THRESHOLD) {
            val compressed = deflateStandalone(payload)
            if (compressed.size < payload.size) {
                wireFlags = FLAG_DEFLATE
                wirePayload = compressed
            } else {
                wireFlags = FLAG_NONE
                wirePayload = payload
            }
        } else {
            wireFlags = FLAG_NONE
            wirePayload = payload
        }

        if (wirePayload.size > MAX_PAYLOAD) {
            throw HostWireException("too_large", "Encoded payload exceeds $MAX_PAYLOAD bytes (${wirePayload.size})")
        }

        val frameLen = MIN_FRAME_LEN + wirePayload.size
        val out = ByteArray(4 + frameLen)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(frameLen)
        bb.put((kind.id or wireFlags).toByte())
        bb.putInt(streamId)
        if (wirePayload.isNotEmpty()) {
            bb.put(wirePayload)
        }
        return out
    }

    fun encodeCredit(streamId: Int, bytes: Int): ByteArray {
        require(bytes > 0) { "credit bytes must be positive" }
        val payload = ByteArray(4)
        ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes)
        return encode(FrameKind.CREDIT, streamId, payload, allowDeflate = false)
    }

    fun decodeCredit(payload: ByteArray): Int {
        if (payload.size != 4) {
            throw HostWireException("protocol", "CREDIT payload must be 4 bytes, got ${payload.size}")
        }
        return ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).int
    }

    /**
     * Parses a single frame from [buf] starting at offset 0 (using [length] valid bytes).
     * Returns `(frame, bytesConsumed)` or `null` if more bytes are needed.
     * Decompression is applied using [zctxLookup] for FLAG_DEFLATE_CTX frames.
     * When [skipMissingZctx] is true and a non-control stream (`streamId != 0`) has no active
     * zlib context (e.g., locally reset/closed while frames were in flight), returns a frame
     * with `zctxSkipped = true` instead of throwing.
     */
    fun decodeFrame(
        buf: ByteArray,
        length: Int = buf.size,
        skipMissingZctx: Boolean = true,
        zctxLookup: (Int) -> StreamZlibContext? = { null },
    ): Pair<HostFrame, Int>? {
        if (length < HEADER_BYTES) return null
        val bb = ByteBuffer.wrap(buf, 0, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        val frameLen = bb.int
        if (frameLen < MIN_FRAME_LEN) {
            throw HostWireException("protocol", "Invalid frame length: $frameLen")
        }
        val payloadLen = frameLen - MIN_FRAME_LEN
        if (payloadLen > MAX_PAYLOAD) {
            throw HostWireException("too_large", "Frame payload length $payloadLen exceeds $MAX_PAYLOAD")
        }
        val totalBytes = 4 + frameLen
        if (length < totalBytes) return null

        val kindFlags = bb.get().toInt() and 0xFF
        val streamId = bb.int
        val kindId = kindFlags and KIND_MASK
        val flags = kindFlags and FLAGS_MASK

        val kind =
            FrameKind.fromId(kindId)
                ?: throw HostWireException("protocol", "Unknown frame kind: $kindId")
        if (flags == FLAG_INVALID) {
            throw HostWireException("protocol", "Invalid compression flags: 0xC0")
        }
        if (flags != FLAG_NONE && !kind.compressible) {
            throw HostWireException("protocol", "Compression flag 0x${flags.toString(16)} not allowed on $kind")
        }

        val rawPayload =
            if (payloadLen == 0) ByteArray(0)
            else buf.copyOfRange(HEADER_BYTES, totalBytes)

        var zctxSkipped = false
        val payload =
            when (flags) {
                FLAG_NONE -> rawPayload
                FLAG_DEFLATE -> inflateStandalone(rawPayload)
                FLAG_DEFLATE_CTX -> {
                    if (streamId == 0) {
                        throw HostWireException(
                            "protocol",
                            "Received zctx frame on control stream 0",
                        )
                    }
                    val ctx = zctxLookup(streamId)
                    if (ctx != null) {
                        ctx.inflate(rawPayload)
                    } else if (skipMissingZctx) {
                        zctxSkipped = true
                        ByteArray(0)
                    } else {
                        throw HostWireException(
                            "protocol",
                            "Received zctx frame for stream $streamId without zlib context",
                        )
                    }
                }
                else -> throw HostWireException("protocol", "Unsupported compression flags: 0x${flags.toString(16)}")
            }

        return HostFrame(
            kind = kind,
            flags = flags,
            streamId = streamId,
            payload = payload,
            wirePayloadLen = payloadLen,
            zctxSkipped = zctxSkipped,
        ) to totalBytes
    }

    fun deflateStandalone(input: ByteArray): ByteArray {
        val deflater = Deflater(6, false)
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(maxOf(64, input.size / 2))
            val buf = ByteArray(8192)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n)
                else if (deflater.needsInput()) break
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    fun inflateStandalone(input: ByteArray, maxInflated: Int = MAX_INFLATED): ByteArray {
        val inflater = Inflater(false)
        try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream(maxOf(256, input.size * 2))
            val buf = ByteArray(8192)
            var total = 0
            while (!inflater.finished()) {
                val n =
                    try {
                        inflater.inflate(buf)
                    } catch (e: DataFormatException) {
                        throw HostWireException("protocol", "Invalid zlib payload: ${e.message}")
                    }
                if (n > 0) {
                    total += n
                    if (total > maxInflated) {
                        throw HostWireException("too_large", "Inflated frame exceeds $maxInflated bytes")
                    }
                    out.write(buf, 0, n)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    throw HostWireException("protocol", "Truncated or dictionary-requiring zlib payload")
                }
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}
