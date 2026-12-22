package com.jossephus.chuchu.service.hostwire

import org.json.JSONArray
import org.json.JSONObject

sealed interface VerifyTarget {
    val id: String

    data class Path(
        override val id: String,
        val path: String,
    ) : VerifyTarget

    data class Port(
        override val id: String,
        val port: Int,
    ) : VerifyTarget
}

data class VerifyResult(
    val id: String,
    val exists: Boolean? = null,
    val kind: String? = null,
    val size: Long? = null,
    val mtimeMs: Long? = null,
    val listening: Boolean? = null,
    val pid: Int? = null,
    val process: String? = null,
)

class HostVerifyService(
    private val link: HostLink,
) {
    suspend fun verify(targets: List<VerifyTarget>): Map<String, VerifyResult> {
        if (targets.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, VerifyResult>(targets.size)
        for (batch in targets.chunked(MAX_BATCH_SIZE)) {
            val items = JSONArray()
            for (target in batch) {
                val item = JSONObject().put("id", target.id)
                when (target) {
                    is VerifyTarget.Path -> item.put("path", target.path)
                    is VerifyTarget.Port -> item.put("port", target.port)
                }
                items.put(item)
            }
            val res = link.call("made", "verify", JSONObject().put("items", items))
            val results = res.optJSONArray("results") ?: continue
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val parsed = parseResult(obj) ?: continue
                out[parsed.id] = parsed
            }
        }
        return out
    }

    internal companion object {
        const val MAX_BATCH_SIZE = 200

        fun parseResult(obj: JSONObject): VerifyResult? {
            val id = obj.optString("id", "").takeIf { it.isNotEmpty() } ?: return null
            val exists = if (obj.has("exists") && !obj.isNull("exists")) obj.optBoolean("exists") else null
            val kind =
                if (obj.has("kind") && !obj.isNull("kind")) {
                    obj.optString("kind").takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            val size = if (obj.has("size") && !obj.isNull("size")) obj.optLong("size") else null
            val mtimeMs =
                when {
                    obj.has("mtime_ms") && !obj.isNull("mtime_ms") -> obj.optLong("mtime_ms")
                    obj.has("mtimeMs") && !obj.isNull("mtimeMs") -> obj.optLong("mtimeMs")
                    else -> null
                }
            val listening =
                if (obj.has("listening") && !obj.isNull("listening")) obj.optBoolean("listening") else null
            val pid = if (obj.has("pid") && !obj.isNull("pid")) obj.optInt("pid") else null
            val process =
                when {
                    obj.has("process") && !obj.isNull("process") ->
                        obj.optString("process").takeIf { it.isNotEmpty() }
                    obj.has("comm") && !obj.isNull("comm") ->
                        obj.optString("comm").takeIf { it.isNotEmpty() }
                    else -> null
                }
            return VerifyResult(
                id = id,
                exists = exists,
                kind = kind,
                size = size,
                mtimeMs = mtimeMs,
                listening = listening,
                pid = pid,
                process = process,
            )
        }
    }
}
