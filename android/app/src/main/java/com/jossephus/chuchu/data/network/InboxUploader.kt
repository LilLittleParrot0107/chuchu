package com.jossephus.chuchu.data.network

import android.net.Uri
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink

/**
 * Day file vao inbox qua dufs — HTTP PUT tren tailnet (14/9, user chot "duong dufs luon mo").
 *
 * Vi sao khong SFTP: SFTP qua libssh2 hoi dap tung goi 32 KB qua RTT, lai chay tren
 * dung luong cua vong doc terminal; PUT la MOT luong TCP, cua so tu noi, khong can tab
 * SSH dang noi va khong chen vao terminal. Do 14/9 tren tailnet: 42 MB/s.
 *
 * Khong co tai khoan, khong co o nhap gi: tailscale serve chi cho node trong tailnet
 * (toan thiet bi cua user), dufs cho ghi DUY NHAT vao /inbox va khong cho xoa.
 * SFTP van la duong du phong khi PUT khong thanh (xem TerminalScreen).
 */
class InboxUploader(
    /** Goc URL cua inbox tren portal, vi du `https://host/home/inbox` (khong co dau / cuoi). */
    private val baseUrl: String,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 60_000,
) {
    sealed class Result {
        /** [name] is the actual remote name; it may carry a timestamp suffix. */
        data class Ok(val name: String) : Result()
        data class Failed(val message: String) : Result()
    }

    /**
     * PUT [input] len `[baseUrl]/[fileName]`. [length] > 0 thi gui Content-Length co dinh
     * (dufs ghi thang), khong biet thi chunked. [onProgress] nhan so byte da gui, goi moi 256 KB.
     */
    fun put(fileName: String, input: InputStream, length: Long, onProgress: (Long) -> Unit = {}): Result {
        val safeName = sanitizeName(fileName)
        val uploadName = if (remoteExists(safeName)) uniqueName(safeName) else safeName
        val url = "${normalizedBase()}/${Uri.encode(uploadName)}"
        return try {
            val mediaType = "application/octet-stream".toMediaType()
            val body = object : RequestBody() {
                override fun contentType(): MediaType = mediaType
                override fun contentLength(): Long = if (length > 0) length else -1L
                override fun writeTo(sink: BufferedSink) {
                    val buf = ByteArray(BUFFER)
                    var sent = 0L
                    var sinceReport = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        sink.write(buf, 0, n)
                        sent += n
                        sinceReport += n
                        if (sinceReport >= REPORT_EVERY) {
                            sinceReport = 0
                            onProgress(sent)
                        }
                    }
                    sink.flush()
                    onProgress(sent)
                }
            }
            val client = TailnetHttp.client().newBuilder()
                .connectTimeout(connectTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(readTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .writeTimeout(readTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
            val request = Request.Builder()
                .url(url)
                .put(body)
                .build()
            client.newCall(request).execute().use { resp ->
                if (resp.isSuccessful) Result.Ok(uploadName)
                else Result.Failed("dufs PUT ${resp.code}${resp.message.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""}")
            }
        } catch (e: SocketTimeoutException) {
            Result.Failed("PUT timed out — check Tailscale")
        } catch (e: IOException) {
            Result.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Dufs returns 403 when a PUT would overwrite an existing file unless the
     * server is started with --allow-delete.  A HEAD is cheap and lets us
     * avoid uploading the whole file only to throw it away (the old behaviour
     * made uploads feel slow at the very end, then fell back to SFTP).
     */
    private fun remoteExists(name: String): Boolean {
        return try {
            val conn = TailnetHttp.open(URL("${normalizedBase()}/${Uri.encode(name)}")).apply {
                requestMethod = "HEAD"
                connectTimeout = connectTimeoutMs
                readTimeout = connectTimeoutMs
                instanceFollowRedirects = false
                useCaches = false
            }
            try {
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun sanitizeName(raw: String): String {
        var name = raw.trim().replace(Regex("[/\\\\\u0000]"), "_").trim()
        if (name.isEmpty() || name == "." || name == "..") name = "file"
        if (name.length > 180) {
            val ext = name.substringAfterLast('.', "").take(16)
            name = name.take(180 - ext.length - 1).trimEnd('.') + if (ext.isBlank()) "" else ".$ext"
        }
        return name
    }

    private fun uniqueName(name: String): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        return "${stem}_${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())}$ext"
    }

    private fun normalizedBase(): String {
        val value = baseUrl.trim().trimEnd('/')
        val scheme = value.indexOf("://")
        if (scheme < 0) return value.replace(Regex("/{2,}"), "/")
        val prefix = value.substring(0, scheme + 3)
        val rest = value.substring(scheme + 3).replace(Regex("/{2,}"), "/")
        return prefix + rest
    }

    private companion object {
        const val BUFFER = 256 * 1024
        const val REPORT_EVERY = 256 * 1024L
    }
}
