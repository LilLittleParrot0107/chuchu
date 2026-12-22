package com.jossephus.chuchu.service.hostwire

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import org.json.JSONObject

data class UploadResult(
    val path: String,
    val size: Long,
)

class HostTransferService(
    private val link: HostLink,
) {
    suspend fun upload(
        sessionKey: String,
        fileName: String,
        file: File,
        onProgress: (Long) -> Unit = {},
    ): UploadResult {
        val totalSize = file.length()
        val sha256 = sha256Of(file)
        return uploadPrepared(sessionKey, fileName, file, totalSize, sha256, onProgress)
    }

    suspend fun upload(
        sessionKey: String,
        fileName: String,
        input: InputStream,
        length: Long,
        cacheDir: File,
        onProgress: (Long) -> Unit = {},
    ): UploadResult {
        val tmp = File.createTempFile("hostwire-upload-", ".tmp", cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(COPY_BUFFER_BYTES)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) {
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        written += n
                    }
                }
            }
            val effectiveSize = if (length >= 0L && length == written) length else written
            val sha256 = digest.digest().toHexString()
            return uploadPrepared(sessionKey, fileName, tmp, effectiveSize, sha256, onProgress)
        } finally {
            tmp.delete()
        }
    }

    private suspend fun uploadPrepared(
        sessionKey: String,
        fileName: String,
        sourceFile: File,
        totalSize: Long,
        sha256: String,
        onProgress: (Long) -> Unit,
    ): UploadResult {
        val reserve =
            link.call(
                "transfer",
                "reserve",
                JSONObject()
                    .put("key", sessionKey)
                    .put("name", fileName),
            )
        val targetPath = reserve.getString("path")

        val stream =
            link.openStream(
                "transfer",
                "put",
                JSONObject()
                    .put("path", targetPath)
                    .put("size", totalSize)
                    .put("sha256", sha256),
            )

        var sawEnd = false
        try {
            var have = -1L
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Msg -> {
                        have = event.json.optLong("have", 0L)
                        break
                    }
                    is HostStreamEvent.End -> {
                        sawEnd = true
                        HostLink.checkEndError(event.json)
                        throw HostWireException("protocol", "transfer.put ended before MSG {have}")
                    }
                    is HostStreamEvent.Data, is HostStreamEvent.MsgArray -> Unit
                }
            }
            if (have < 0L) {
                throw HostWireException("eof", "transfer.put closed before MSG {have}", retryable = true)
            }

            val chunkSize = minOf(link.limits.maxData, HostWireCodec.MAX_DATA)
            var sent = have.coerceIn(0L, totalSize)
            if (sent > 0L) onProgress(sent)

            FileInputStream(sourceFile).use { fis ->
                if (sent > 0L) {
                    fis.channel.position(sent)
                }
                val buf = ByteArray(chunkSize)
                while (sent < totalSize) {
                    val n = fis.read(buf, 0, minOf(buf.size.toLong(), totalSize - sent).toInt())
                    if (n <= 0) {
                        stream.reset("changed", "File size changed during upload")
                        throw IOException("File size changed during upload")
                    }
                    val payload = if (n == buf.size) buf else buf.copyOfRange(0, n)
                    stream.sendData(payload)
                    sent += n
                    onProgress(sent)
                }
            }

            stream.end()

            var resultPath = targetPath
            var resultSize = totalSize
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.End -> {
                        sawEnd = true
                        HostLink.checkEndError(event.json)
                        resultPath = event.json.optString("path", targetPath)
                        resultSize = event.json.optLong("size", totalSize)
                        return UploadResult(resultPath, resultSize)
                    }
                    is HostStreamEvent.Msg, is HostStreamEvent.MsgArray, is HostStreamEvent.Data -> Unit
                }
            }
            if (!sawEnd) {
                throw HostWireException("eof", "transfer.put stream ended without END frame", retryable = true)
            }
            return UploadResult(resultPath, resultSize)
        } finally {
            if (!sawEnd) stream.close()
        }
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val n = fis.read(buf)
                if (n < 0) break
                if (n > 0) digest.update(buf, 0, n)
            }
        }
        return digest.digest().toHexString()
    }

    private fun ByteArray.toHexString(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    companion object {
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private val HEX = "0123456789abcdef".toCharArray()
    }
}
