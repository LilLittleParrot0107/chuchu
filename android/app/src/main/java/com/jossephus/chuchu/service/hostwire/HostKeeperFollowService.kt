package com.jossephus.chuchu.service.hostwire

import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONObject

sealed interface FollowRecord {
    data class Entry(val endOffset: Long, val json: String) : FollowRecord
    data class Synced(val offset: Long) : FollowRecord
    data class Reset(val offset: Long) : FollowRecord
    data class Chunk(val offset: Long) : FollowRecord
    data class Error(val message: String) : FollowRecord
}

/**
 * HostWire client for `keeper.follow` (streaming tab-delimited JSONL tail of a session transcript)
 * and `keeper.blob` (fetching content-addressed attachment blobs by start offset and hash).
 */
class HostKeeperFollowService(
    private val link: HostLink,
) {
    fun follow(
        path: String,
        from: Long = 0L,
        tailBytes: Long = DEFAULT_TAIL_BYTES,
    ): Flow<FollowRecord> = flow {
        val args = JSONObject()
            .put("path", path)
            .put("from", from)
            .put("tail_bytes", tailBytes)
        val stream = link.openStream("keeper", "follow", args)
        val lineBuf = ByteArrayOutputStream(4096)
        var sawEnd = false
        try {
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Data -> {
                        val lines = drainLines(event.bytes, lineBuf)
                        for (line in lines) {
                            parseFollowLine(line)?.let { emit(it) }
                        }
                    }
                    is HostStreamEvent.End -> {
                        sawEnd = true
                        HostLink.checkEndError(event.json)
                        takeBufferedLine(lineBuf)?.let { line ->
                            parseFollowLine(line)?.let { emit(it) }
                        }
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

    suspend fun blob(path: String, start: Long, hash: String): ByteArray? {
        val args = JSONObject()
            .put("path", path)
            .put("start", start)
            .put("hash", hash)
        val stream = link.openStream("keeper", "blob", args)
        val lineBuf = ByteArrayOutputStream(4096)
        val out = ByteArrayOutputStream(16 * 1024)
        var sawEnd = false
        var sawDone = false
        var expectedLength: Long? = null
        try {
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Data -> {
                        if (sawDone) continue
                        val lines = drainLines(event.bytes, lineBuf)
                        for (line in lines) {
                            if (sawDone) break
                            when (val result = handleBlobLine(line, out)) {
                                is BlobLineResult.Done -> {
                                    sawDone = true
                                    expectedLength = result.length
                                }
                                BlobLineResult.NotFound -> return null
                                BlobLineResult.Continue -> Unit
                            }
                        }
                    }
                    is HostStreamEvent.End -> {
                        sawEnd = true
                        val err = HostLink.parseEndError(event.json)
                        if (err != null) {
                            if (err.code == "not_found") return null
                            throw err
                        }
                        if (!sawDone) {
                            takeBufferedLine(lineBuf)?.let { line ->
                                when (val result = handleBlobLine(line, out)) {
                                    is BlobLineResult.Done -> {
                                        sawDone = true
                                        expectedLength = result.length
                                    }
                                    BlobLineResult.NotFound -> return null
                                    BlobLineResult.Continue -> Unit
                                }
                            }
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
            if (!sawDone) {
                throw HostWireException(
                    code = "protocol",
                    message = "keeper.blob stream ended without D terminator",
                )
            }
            val expected = expectedLength
            if (expected != null && expected != out.size().toLong()) {
                throw HostWireException(
                    code = "protocol",
                    message = "keeper.blob length mismatch: expected $expected, got ${out.size()}",
                )
            }
            return out.toByteArray()
        } finally {
            if (!sawEnd) stream.close()
        }
    }

    private sealed interface BlobLineResult {
        data object Continue : BlobLineResult
        data class Done(val length: Long?) : BlobLineResult
        data object NotFound : BlobLineResult
    }

    private fun handleBlobLine(line: String, out: ByteArrayOutputStream): BlobLineResult {
        val tab = line.indexOf('\t')
        if (tab <= 0) return BlobLineResult.Continue
        val tag = line.substring(0, tab)
        val payload = line.substring(tab + 1)
        return when (tag) {
            "B" -> {
                val decoded = try {
                    Base64.getDecoder().decode(payload.trim())
                } catch (e: IllegalArgumentException) {
                    throw HostWireException(code = "protocol", message = "Invalid base64 in keeper.blob: ${e.message}")
                }
                if (decoded.isNotEmpty()) out.write(decoded)
                BlobLineResult.Continue
            }
            "D" -> BlobLineResult.Done(payload.trim().toLongOrNull())
            "E" -> {
                if (payload.trim() == "not_found") {
                    BlobLineResult.NotFound
                } else {
                    throw HostWireException(code = "keeper_error", message = payload)
                }
            }
            else -> BlobLineResult.Continue
        }
    }

    private fun drainLines(bytes: ByteArray, lineBuf: ByteArrayOutputStream): List<String> {
        val lines = ArrayList<String>()
        var start = 0
        for (i in bytes.indices) {
            if (bytes[i] == NEWLINE) {
                val len = i - start
                if (len > 0) lineBuf.write(bytes, start, len)
                takeBufferedLine(lineBuf)?.let { lines.add(it) }
                start = i + 1
            }
        }
        if (start < bytes.size) {
            lineBuf.write(bytes, start, bytes.size - start)
        }
        return lines
    }

    private fun takeBufferedLine(buf: ByteArrayOutputStream): String? {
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

        internal fun parseFollowLine(line: String): FollowRecord? {
            val tab = line.indexOf('\t')
            if (tab <= 0) return null
            val tag = line.substring(0, tab)
            val payload = line.substring(tab + 1)
            return when (tag) {
                "S" -> payload.trim().toLongOrNull()?.let { FollowRecord.Synced(it) }
                "R" -> payload.trim().toLongOrNull()?.let { FollowRecord.Reset(it) }
                "C" -> payload.trim().toLongOrNull()?.let { FollowRecord.Chunk(it) }
                "E" -> FollowRecord.Error(payload)
                else -> tag.trim().toLongOrNull()?.let { FollowRecord.Entry(it, payload) }
            }
        }
    }
}
