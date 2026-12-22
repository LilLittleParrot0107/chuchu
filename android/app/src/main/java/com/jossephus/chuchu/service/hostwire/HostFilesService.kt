package com.jossephus.chuchu.service.hostwire

import java.io.ByteArrayOutputStream
import org.json.JSONObject

data class HostFileStat(
    val kind: String,
    val size: Long,
    val mtimeMs: Long,
    val mode: Int,
)

data class HostFileEntry(
    val name: String,
    val kind: String,
    val size: Long,
    val mtimeMs: Long,
    val mode: Int = 0,
    val path: String = "",
)

data class HostSearchResult(
    val entries: List<HostFileEntry>,
    val scanned: Int,
    val truncated: Boolean,
    val elapsedMs: Long,
    val skippedDirs: Int,
)

class HostFilesService(
    private val link: HostLink,
) {
    suspend fun stat(path: String): HostFileStat {
        val res = link.call("fs", "stat", JSONObject().put("path", path))
        return HostFileStat(
            kind = res.optString("kind", "other"),
            size = res.optLong("size", 0L),
            mtimeMs = res.optLong("mtime_ms", 0L),
            mode = res.optInt("mode", 0),
        )
    }

    suspend fun realPath(path: String): String {
        val res = link.call("fs", "real_path", JSONObject().put("path", path))
        return res.getString("path")
    }

    suspend fun list(path: String): List<HostFileEntry> {
        val stream = link.openStream("fs", "list", JSONObject().put("path", path))
        val out = mutableListOf<HostFileEntry>()
        var sawEnd = false
        try {
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Msg -> {
                        val arr = event.json.optJSONArray("entries") ?: continue
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            out.add(
                                HostFileEntry(
                                    name = obj.optString("name"),
                                    kind = obj.optString("kind", "other"),
                                    size = obj.optLong("size", 0L),
                                    mtimeMs = obj.optLong("mtime_ms", 0L),
                                    mode = obj.optInt("mode", 0),
                                    path = obj.optString("path", ""),
                                ),
                            )
                        }
                    }
                    is HostStreamEvent.End -> {
                        sawEnd = true
                        HostLink.checkEndError(event.json)
                    }
                    is HostStreamEvent.Data, is HostStreamEvent.MsgArray -> Unit
                }
            }
            if (!sawEnd) {
                throw HostWireException("eof", "fs.list stream ended without END frame", retryable = true)
            }
            return out
        } finally {
            if (!sawEnd) stream.close()
        }
    }

    suspend fun read(
        path: String,
        offset: Long = 0L,
        length: Int = DEFAULT_READ_LENGTH,
    ): ByteArray {
        val args =
            JSONObject()
                .put("path", path)
                .put("offset", offset)
                .put("length", length)
        val stream = link.openStream("fs", "read", args)
        val out = ByteArrayOutputStream(minOf(length, 64 * 1024))
        var sawEnd = false
        try {
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Data -> out.write(event.bytes)
                    is HostStreamEvent.End -> {
                        sawEnd = true
                        HostLink.checkEndError(event.json)
                    }
                    is HostStreamEvent.Msg, is HostStreamEvent.MsgArray -> Unit
                }
            }
            if (!sawEnd) {
                throw HostWireException("eof", "fs.read stream ended without END frame", retryable = true)
            }
            return out.toByteArray()
        } finally {
            if (!sawEnd) stream.close()
        }
    }

    suspend fun search(
        root: String,
        query: String,
        kind: String = "any",
        maxResults: Int = 200,
        modifiedWithinSeconds: Int? = null,
        hidden: Boolean = false,
    ): HostSearchResult {
        val args =
            JSONObject()
                .put("root", root)
                .put("query", query)
                .put("kind", kind)
                .put("max_results", maxResults)
        if (modifiedWithinSeconds != null && modifiedWithinSeconds > 0) {
            args.put("modified_within_s", modifiedWithinSeconds)
        }
        if (hidden) {
            args.put("hidden", true)
        }
        val stream = link.openStream("fs", "search", args)
        val entries = mutableListOf<HostFileEntry>()
        var scanned = 0
        var truncated = false
        var elapsedMs = 0L
        var skippedDirs = 0
        var sawEnd = false
        try {
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Msg -> {
                        val arr = event.json.optJSONArray("entries") ?: continue
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            entries.add(
                                HostFileEntry(
                                    name = obj.optString("name"),
                                    kind = obj.optString("kind", "other"),
                                    size = obj.optLong("size", 0L),
                                    mtimeMs = obj.optLong("mtime_ms", 0L),
                                    mode = obj.optInt("mode", 0),
                                    path = obj.optString("path", ""),
                                ),
                            )
                        }
                    }
                    is HostStreamEvent.End -> {
                        sawEnd = true
                        HostLink.checkEndError(event.json)
                        scanned = event.json.optInt("scanned", 0)
                        truncated = event.json.optBoolean("truncated", false)
                        elapsedMs = event.json.optLong("elapsed_ms", 0L)
                        skippedDirs = event.json.optInt("skipped_dirs", 0)
                    }
                    is HostStreamEvent.Data, is HostStreamEvent.MsgArray -> Unit
                }
            }
            if (!sawEnd) {
                throw HostWireException("eof", "fs.search stream ended without END frame", retryable = true)
            }
            return HostSearchResult(entries, scanned, truncated, elapsedMs, skippedDirs)
        } finally {
            if (!sawEnd) stream.close()
        }
    }

    companion object {
        const val DEFAULT_READ_LENGTH = 4 * 1024 * 1024
    }
}
