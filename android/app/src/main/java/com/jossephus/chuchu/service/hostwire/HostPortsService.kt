package com.jossephus.chuchu.service.hostwire

import org.json.JSONArray
import org.json.JSONObject

data class HostPortListener(
    val family: Int,
    val addr: String,
    val port: Int,
    val pid: Int,
    val process: String,
    val user: String,
)

class HostPortsService(
    private val link: HostLink,
) {
    suspend fun list(): List<HostPortListener> {
        val res = link.call("ports", "list")
        val listeners = res.optJSONArray("listeners") ?: return emptyList()
        return parseListeners(listeners)
    }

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
