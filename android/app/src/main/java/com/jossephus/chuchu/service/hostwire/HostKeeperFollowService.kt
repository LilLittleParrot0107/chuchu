package com.jossephus.chuchu.service.hostwire

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONObject

/**
 * HostWire client for `keeper.follow` (streaming JSONL tail of a session transcript)
 * and `keeper.blob` (fetching content-addressed attachment blobs by digest).
 */
class HostKeeperFollowService(
    private val link: HostLink,
) {
    fun follow(
        path: String,
        offset: Long = 0L,
        tailBytes: Long = DEFAULT_TAIL_BYTES,
    ): Flow<String> = flow {
        val args = JSONObject()
            .put("path", path)
            .put("offset", offset)
            .put("tail", tailBytes)
        val stream = link.openStream("keeper", "follow", args)
        val lineBuf = ByteArrayOutputStream(4096)
        var sawEnd = false
        try {
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Data -> {
                        val bytes = event.bytes
                        var start = 0
                        for (i in bytes.indices) {
                            if (bytes[i] == NEWLINE) {
                                val len = i - start
                                if (len > 0) lineBuf.write(bytes, start, len)
                                emitBufferedLine(lineBuf)?.let { emit(it) }
                                start = i + 1
                            }
                        }
                        if (start < bytes.size) {
                            lineBuf.write(bytes, start, bytes.size - start)
                        }
                    }
                    is HostStreamEvent.End -> {
                        sawEnd = true
                        HostLink.checkEndError(event.json)
                        emitBufferedLine(lineBuf)?.let { emit(it) }
                    }
                    is HostStreamEvent.Msg, is HostStreamEvent.MsgArray -> Unit
                }
            }
            if (!sawEnd) {
                throw HostWireException(
                    code = "eof",
                    message = "keeper.follow stream ended without END frame",
                    retryable = true,
                )
            }
        } finally {
            if (!sawEnd) stream.close()
        }
    }

    suspend fun blob(path: String, digest: String): ByteArray? {
        val args = JSONObject()
            .put("path", path)
            .put("digest", digest)
        val stream = link.openStream("keeper", "blob", args)
        val out = ByteArrayOutputStream(16 * 1024)
        var sawEnd = false
        try {
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Data -> out.write(event.bytes)
                    is HostStreamEvent.End -> {
                        sawEnd = true
                        val err = HostLink.parseEndError(event.json)
                        if (err != null) {
                            if (err.code == "not_found") return null
                            throw err
                        }
                    }
                    is HostStreamEvent.Msg, is HostStreamEvent.MsgArray -> Unit
                }
            }
            if (!sawEnd) {
                throw HostWireException(
                    code = "eof",
                    message = "keeper.blob stream ended without END frame",
                    retryable = true,
                )
            }
            return out.toByteArray()
        } finally {
            if (!sawEnd) stream.close()
        }
    }

    private fun emitBufferedLine(buf: ByteArrayOutputStream): String? {
        if (buf.size() == 0) return null
        val raw = buf.toByteArray()
        buf.reset()
        var end = raw.size
        if (end > 0 && raw[end - 1] == CR) end--
        if (end <= 0) return null
        val line = String(raw, 0, end, Charsets.UTF_8)
        return line.takeIf { it.isNotBlank() }
    }

    companion object {
        const val DEFAULT_TAIL_BYTES = 65536L
        private const val NEWLINE: Byte = 0x0A
        private const val CR: Byte = 0x0D
    }
}
