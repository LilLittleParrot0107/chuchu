package com.jossephus.chuchu.service.hostwire

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject

data class HostPortListener(
    val family: Int,
    val addr: String,
    val port: Int,
    val pid: Int,
    val process: String,
    val user: String,
) {
    val isWebLikely: Boolean
        get() {
            val proc = process.trim().lowercase()
            if (proc.isNotEmpty() && NON_WEB_PROCESSES.any { proc == it || proc.startsWith(it) }) {
                return false
            }
            if (proc.isNotEmpty() && WEB_PROCESSES.any { matchesProcess(proc, it) }) {
                return true
            }
            return port == 80 ||
                port == 443 ||
                port in 3000..3099 ||
                port in 4000..4999 ||
                port in 5000..5999 ||
                port in 8000..8999 ||
                port in 9000..9099
        }
}

private val NON_WEB_PROCESSES =
    listOf(
        "sshd",
        "postgres",
        "mysqld",
        "mariadbd",
        "redis",
        "mongod",
        "dnsmasq",
        "systemd-resolve",
        "cupsd",
        "pulseaudio",
        "pipewire",
        "xorg",
        "dockerd",
        "containerd",
    )

private val WEB_PROCESSES =
    listOf(
        "node",
        "vite",
        "next",
        "bun",
        "deno",
        "python",
        "uvicorn",
        "gunicorn",
        "ruby",
        "rails",
        "puma",
        "go",
        "nginx",
        "caddy",
        "traefik",
        "http",
        "flask",
        "django",
        "webpack",
        "esbuild",
        "parcel",
        "hugo",
        "jekyll",
        "java",
        "dotnet",
        "php",
    )

private fun matchesProcess(proc: String, keyword: String): Boolean {
    if (proc == keyword) return true
    if (!proc.startsWith(keyword)) return false
    if (keyword == "go") {
        val next = proc[keyword.length]
        return !next.isLetter()
    }
    return true
}

class HostPortsService(
    private val link: HostLink,
) {
    suspend fun list(): List<HostPortListener> {
        val res = link.call("ports", "list")
        val listeners = res.optJSONArray("listeners") ?: return emptyList()
        return parseListeners(listeners)
    }

    suspend fun probe(port: Int): Boolean {
        val res = link.call("ports", "probe", JSONObject().put("port", port))
        for (key in listOf("open", "listening", "reachable", "ok")) {
            if (res.has(key) && !res.isNull(key)) {
                return res.optBoolean(key, false)
            }
        }
        return false
    }

    fun watch(intervalMs: Int = 2000): Flow<List<HostPortListener>> = flow {
        val stream =
            link.openStream(
                "ports",
                "watch",
                JSONObject().put("interval_ms", intervalMs.coerceAtLeast(500)),
            )
        var current = LinkedHashMap<ListenerKey, HostPortListener>()
        var initialized = false
        var sawEnd = false
        try {
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Msg -> {
                        val json = event.json
                        val full = json.optJSONArray("listeners")
                        if (full != null) {
                            val next = LinkedHashMap<ListenerKey, HostPortListener>()
                            for (listener in parseListeners(full)) {
                                next[listener.key()] = listener
                            }
                            current = next
                            initialized = true
                            emit(current.values.toList())
                            continue
                        }

                        val opened = json.optJSONArray("opened")
                        val closed = json.optJSONArray("closed")
                        if (opened != null || closed != null) {
                            var changed = !initialized
                            if (closed != null) {
                                for (listener in parseListeners(closed)) {
                                    if (current.remove(listener.key()) != null) {
                                        changed = true
                                    } else if (listener.pid == 0) {
                                        val iter = current.entries.iterator()
                                        while (iter.hasNext()) {
                                            val existing = iter.next().value
                                            if (existing.family == listener.family &&
                                                existing.addr == listener.addr &&
                                                existing.port == listener.port
                                            ) {
                                                iter.remove()
                                                changed = true
                                            }
                                        }
                                    }
                                }
                            }
                            if (opened != null) {
                                for (listener in parseListeners(opened)) {
                                    val prev = current.put(listener.key(), listener)
                                    if (prev != listener) {
                                        changed = true
                                    }
                                }
                            }
                            initialized = true
                            if (changed) {
                                emit(current.values.toList())
                            }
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
                throw HostWireException("eof", "ports.watch stream ended without END frame", retryable = true)
            }
        } finally {
            if (!sawEnd) stream.close()
        }
    }

    private data class ListenerKey(
        val family: Int,
        val addr: String,
        val port: Int,
        val pid: Int,
    )

    private fun HostPortListener.key(): ListenerKey = ListenerKey(family, addr, port, pid)

    internal companion object {
        fun parseListeners(array: JSONArray): List<HostPortListener> {
            val out = ArrayList<HostPortListener>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                out.add(parseListener(obj))
            }
            return out
        }

        private fun parseListener(obj: JSONObject): HostPortListener {
            val family = obj.optInt("family", 0)
            val addr = obj.optString("addr", obj.optString("address", ""))
            val port = obj.optInt("port", 0)
            val pid = obj.optInt("pid", 0)
            val process = obj.optString("process", obj.optString("comm", ""))
            val user = obj.optString("user", "")
            return HostPortListener(
                family = family,
                addr = addr,
                port = port,
                pid = pid,
                process = process,
                user = user,
            )
        }
    }
}
