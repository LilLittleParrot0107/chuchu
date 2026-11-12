package com.jossephus.chuchu.data.network

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Giá + % 24h của một coin trên CoinGecko. */
data class CgQuote(val usd: Double, val chg24: Double?)

/**
 * Giá CoinGecko cho tab WATCH (12/11, user: "giá ở WATCH chạy theo CoinGecko, cập nhật càng
 * sớm càng tốt; pos và hệ thống vẫn giá DeBank"). Điện thoại gọi thẳng API công khai — không
 * qua tailnet/qsrv, nên WATCH vẫn tươi khi Tailscale tắt. Một lệnh `simple/price` cho cả danh
 * sách (≤100 mã/lần), không cần khoá API ở nhịp 30s.
 */
object CoinGeckoQuotes {
    private const val API = "https://api.coingecko.com/api/v3/simple/price"

    sealed interface Result {
        data class Ok(val quotes: Map<String, CgQuote>) : Result
        /** 429: CoinGecko bóp nhịp — caller giãn lần sau. */
        data object RateLimited : Result
        data class Failed(val message: String) : Result
    }

    /** Chặn luồng — gọi từ Dispatchers.IO. */
    fun fetch(ids: Collection<String>): Result {
        val clean = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return Result.Ok(emptyMap())
        val out = HashMap<String, CgQuote>()
        for (chunk in clean.chunked(100)) {
            val url = API + "?ids=" + URLEncoder.encode(chunk.joinToString(","), "UTF-8") +
                "&vs_currencies=usd&include_24hr_change=true"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                if (code == 429) return Result.RateLimited
                if (code !in 200..299) return Result.Failed("CoinGecko HTTP $code")
                val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                for (id in o.keys()) {
                    val q = o.optJSONObject(id) ?: continue
                    val usd = q.optDouble("usd", Double.NaN)
                    if (!usd.isFinite() || usd <= 0.0) continue
                    val chg = q.optDouble("usd_24h_change", Double.NaN).takeIf { it.isFinite() }
                    out[id] = CgQuote(usd, chg)
                }
            } catch (e: Exception) {
                return Result.Failed(e.javaClass.simpleName)
            } finally {
                conn.disconnect()
            }
        }
        return Result.Ok(out)
    }
}
