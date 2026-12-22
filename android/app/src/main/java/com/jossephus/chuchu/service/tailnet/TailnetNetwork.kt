package com.jossephus.chuchu.service.tailnet

import com.jossephus.chuchu.service.ssh.SocketDialer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.URL
import java.util.Collections
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import okhttp3.Call
import okhttp3.Dns
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.internal.http.HttpMethod

object TailnetHttp {
    @Volatile private var network: TailnetNetwork? = null
    private val defaultClient: OkHttpClient by lazy { OkHttpClient() }

    fun init(net: TailnetNetwork) {
        network = net
    }

    fun client(): OkHttpClient = network?.httpClient ?: defaultClient

    fun open(url: URL): HttpURLConnection =
        network?.openConnection(url) ?: OkHttpUrlConnection(url, defaultClient)
}

class TailnetNetwork internal constructor(private val tailnet: TailnetManager) : SocketDialer {
    fun lookup(hostname: String): List<InetAddress> {
        val ip = tailnet.route(hostname) ?: return InetAddress.getAllByName(hostname).toList()
        return listOf(InetAddress.getByAddress(hostname, InetAddress.getByName(ip).address))
    }

    val socketFactory: SocketFactory = TailnetSocketFactory(tailnet)

    @Volatile private var httpClientInitialized = false

    val httpClient: OkHttpClient by lazy {
        httpClientInitialized = true
        OkHttpClient.Builder()
            .dns(
                object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> =
                        this@TailnetNetwork.lookup(hostname)
                },
            )
            .socketFactory(socketFactory)
            .build()
    }

    fun evictConnections() {
        if (httpClientInitialized) {
            runCatching { httpClient.connectionPool.evictAll() }
        }
    }

    override fun dial(host: String, port: Int): Int? {
        val ip = tailnet.route(host) ?: return null
        return tailnet.connect(ip, port)
    }

    fun openConnection(url: URL): HttpURLConnection = OkHttpUrlConnection(url, httpClient)
}

/**
 * Minimal [HttpURLConnection] adapter backed by [OkHttpClient] so callers can keep using
 * standard `HttpURLConnection` APIs while routing both HTTPS (`ts.net`) and plain
 * HTTP (`100.x.y.z`) through [TailnetNetwork] without needing the removed OkHttp 3 `OkUrlFactory`.
 * Large streaming uploads should use [TailnetHttp.client] directly (see `InboxUploader`).
 */
private class OkHttpUrlConnection(
    url: URL,
    private val baseClient: OkHttpClient,
) : HttpURLConnection(url) {
    private val reqHeaders = Headers.Builder()
    private var bodyOut: ByteArrayOutputStream? = null
    @Volatile private var call: Call? = null
    @Volatile private var response: Response? = null
    @Volatile private var disconnected = false
    private var executed = false

    override fun setRequestProperty(key: String, value: String?) {
        if (value == null) reqHeaders.removeAll(key) else reqHeaders[key] = value
    }

    override fun addRequestProperty(key: String, value: String?) {
        if (value != null) reqHeaders.add(key, value)
    }

    override fun getRequestProperty(key: String?): String? =
        if (key == null) null else reqHeaders[key]

    override fun getRequestProperties(): Map<String, List<String>> =
        Collections.unmodifiableMap(reqHeaders.build().toMultimap())

    override fun getOutputStream(): OutputStream {
        doOutput = true
        if (method == "GET") method = "POST"
        return bodyOut ?: ByteArrayOutputStream().also { bodyOut = it }
    }

    @Synchronized
    private fun execute(): Response {
        response?.let { return it }
        if (disconnected) throw IOException("Disconnected")
        if (executed) throw IOException("Request already executed or disconnected")
        executed = true

        val headers = reqHeaders.build()
        val effectiveMethod = method
        val bodyBytes = bodyOut?.toByteArray()
        val mediaType = headers["Content-Type"]?.toMediaTypeOrNull()
        val body =
            when {
                bodyBytes != null -> bodyBytes.toRequestBody(mediaType)
                doOutput || HttpMethod.requiresRequestBody(effectiveMethod) ->
                    ByteArray(0).toRequestBody(mediaType)
                else -> null
            }

        val req =
            Request.Builder()
                .url(url)
                .headers(headers)
                .method(effectiveMethod, body)
                .build()

        val client =
            baseClient.newBuilder()
                .connectTimeout(connectTimeout.coerceAtLeast(0).toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(readTimeout.coerceAtLeast(0).toLong(), TimeUnit.MILLISECONDS)
                .followRedirects(instanceFollowRedirects)
                .followSslRedirects(instanceFollowRedirects)
                .build()

        val newCall = client.newCall(req)
        call = newCall
        if (disconnected) {
            newCall.cancel()
            throw IOException("Disconnected")
        }
        val r = newCall.execute()
        if (disconnected) {
            r.close()
            throw IOException("Disconnected")
        }
        if (r.code == 304 || r.code == 204) {
            r.body?.close()
        }
        response = r
        if (disconnected) {
            response = null
            r.close()
            throw IOException("Disconnected")
        }
        return r
    }

    override fun connect() {
        execute()
    }

    override fun getResponseCode(): Int = execute().code

    override fun getResponseMessage(): String = execute().message

    override fun getInputStream(): InputStream {
        val r = execute()
        if (r.code >= 400) {
            throw IOException("HTTP ${r.code} ${r.message}")
        }
        return r.body?.byteStream() ?: ByteArrayInputStream(ByteArray(0))
    }

    override fun getErrorStream(): InputStream? {
        val r = response ?: return null
        return if (r.code >= 400) r.body?.byteStream() else null
    }

    override fun getHeaderField(name: String?): String? {
        val r = execute()
        return if (name == null) "HTTP/1.1 ${r.code} ${r.message}" else r.header(name)
    }

    override fun getHeaderField(n: Int): String? {
        val r = execute()
        if (n == 0) return "HTTP/1.1 ${r.code} ${r.message}"
        val idx = n - 1
        return if (idx in 0 until r.headers.size) r.headers.value(idx) else null
    }

    override fun getHeaderFieldKey(n: Int): String? {
        val r = execute()
        if (n == 0) return null
        val idx = n - 1
        return if (idx in 0 until r.headers.size) r.headers.name(idx) else null
    }

    override fun getHeaderFields(): Map<String, List<String>> {
        val r = execute()
        val map = LinkedHashMap<String?, List<String>>()
        map[null] = listOf("HTTP/1.1 ${r.code} ${r.message}")
        map.putAll(r.headers.toMultimap())
        return Collections.unmodifiableMap(map)
    }

    override fun getContentLengthLong(): Long {
        val r = execute()
        return r.header("Content-Length")?.toLongOrNull() ?: r.body?.contentLength() ?: -1L
    }

    override fun disconnect() {
        disconnected = true
        call?.cancel()
        response?.close()
    }

    override fun usingProxy(): Boolean = false
}

private class TailnetSocketFactory(private val tailnet: TailnetManager) : SocketFactory() {
    override fun createSocket(): Socket = TailnetRoutedSocket(tailnet)

    override fun createSocket(host: String, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        createSocket().apply {
            bind(InetSocketAddress(localHost, localPort))
            connect(InetSocketAddress(host, port))
        }

    override fun createSocket(host: InetAddress, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        createSocket().apply {
            bind(InetSocketAddress(localAddress, localPort))
            connect(InetSocketAddress(address, port))
        }
}

private class TailnetRoutedSocket(private val tailnet: TailnetManager) : Socket() {
    override fun connect(endpoint: SocketAddress?, timeout: Int) {
        val target = endpoint as? InetSocketAddress
        val ip = target?.address?.hostAddress?.let(tailnet::route)
        if (ip == null) {
            super.connect(endpoint, timeout)
            return
        }
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        if (!isBound) bind(InetSocketAddress(loopback, 0))
        val proxyPort =
            try {
                tailnet.proxy(ip, target.port, localPort)
            } catch (e: IOException) {
                close()
                throw e
            }
        super.connect(InetSocketAddress(loopback, proxyPort), timeout)
    }
}
