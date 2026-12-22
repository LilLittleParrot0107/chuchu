package com.jossephus.chuchu.data.network

import com.jossephus.chuchu.data.model.dbtop.DbtopJson
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import kotlinx.serialization.KSerializer
import java.net.HttpURLConnection
import java.net.URL

/**
 * Client cho một file JSON nhỏ phục vụ qua dufs (spending.json, flow.json…) — cùng khuôn với
 * DbtopClient: GET có điều kiện ETag/If-Modified-Since, 304 thì giữ bản cũ. File chỉ vài KB
 * nhưng poll mỗi 20s nên vẫn đáng đi đường 304 thay vì tải lại. Trước 22/9 là SpendingClient
 * cứng cho spending.json; thêm flow.json thì chung một lớp, truyền serializer.
 */
class JsonFileClient<T>(
    private val endpointUrl: String,
    private val serializer: KSerializer<T>,
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 5_000,
    /** Mặc định decode thẳng bằng serializer; explorer.json truyền bản chịu lỗi từng phần. */
    private val decode: (String) -> T = { DbtopJson.decodeFromString(serializer, it) },
) {
    private var cachedEtag: String? = null
    private var cachedLastModified: String? = null

    sealed interface FetchResult<out T> {
        /** `raw`: body vừa tải — để ai cần lưu cache ra đĩa thì lưu. */
        data class Fresh<T>(val state: T, val raw: String = "") : FetchResult<T>
        data object Unchanged : FetchResult<Nothing>
        data object Failed : FetchResult<Nothing>
    }

    /** Lý do lần `fetch()` gần nhất thất bại — rỗng nếu lần đó thành công. */
    var lastError: String = ""
        private set

    fun fetch(): FetchResult<T> {
        lastError = ""
        val target = endpointUrl.trim()
        if (target.isBlank()) return FetchResult.Failed
        return runCatching<FetchResult<T>> {
            val conn = TailnetHttp.open(URL(target)).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                cachedEtag?.takeIf { it.isNotBlank() }?.let { setRequestProperty("If-None-Match", it) }
                cachedLastModified?.takeIf { it.isNotBlank() }?.let { setRequestProperty("If-Modified-Since", it) }
            }
            try {
                when (conn.responseCode) {
                    HttpURLConnection.HTTP_NOT_MODIFIED -> FetchResult.Unchanged
                    HttpURLConnection.HTTP_OK -> {
                        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        val parsed = decode(body)
                        // Ghi validator SAU khi decode xong — cùng lý do với DbtopClient.
                        conn.getHeaderField("ETag")?.let { cachedEtag = it }
                        conn.getHeaderField("Last-Modified")?.let { cachedLastModified = it }
                        FetchResult.Fresh(parsed, body)
                    }
                    else -> {
                        // 26/10: giữ lại LÝ DO. Trước đây mọi lỗi thành `Failed`
                        // không phân biệt được 404 / mạng / decode, nên app im lặng
                        // và không ai biết vì sao (WATCH trống nhiều ngày).
                        lastError = "http ${conn.responseCode}"
                        FetchResult.Failed
                    }
                }
            } catch (e: Exception) {
                // Decode sai schema cũng rơi vào đây — ghi rõ để lần sau đọc log là
                // biết ngay, thay vì đoán.
                lastError = e.javaClass.simpleName + ": " + (e.message ?: "").take(160)
                FetchResult.Failed
            } finally {
                // Khong disconnect(): giu keep-alive pool (cung ly do voi
                // DbtopClient/QueueClient — bai hoc 26/8).
                runCatching { conn.errorStream?.close() }
            }
        }.getOrElse { e ->
            // Lỗi trước khi có kết nối (URL sai, DNS, connect timeout) cũng phải có lý do.
            lastError = e.javaClass.simpleName + ": " + (e.message ?: "").take(160)
            FetchResult.Failed
        }
    }
}
