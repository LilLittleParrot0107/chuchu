package com.jossephus.chuchu.service.update

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class UpdateInfo(
    val versionName: String,
    val tagName: String,
    val notes: String,
    val apkUrl: String,
    val expectedSha256: String? = null,
    val publishedAt: String = "",
)

/**
 * In-app updater backed by GitHub Releases JSON with optional SHA-256 verification
 * and [FileProvider]-based APK installation (`${applicationId}.fileprovider`,
 * mapped to `cacheDir` in `res/xml/file_paths.xml`).
 */
class AppUpdater(
    private val context: Context,
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    suspend fun checkLatest(apiUrl: String = DEFAULT_RELEASE_API): UpdateInfo? =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            val (json, shaAssetUrl) = httpClient.newCall(request).execute().use { resp ->
                if (resp.code == 404) return@withContext null
                if (!resp.isSuccessful) {
                    throw IOException("Update check failed: HTTP ${resp.code} ${resp.message}")
                }
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@withContext null
                val parsed = JSONObject(body)
                parsed to findSha256AssetUrl(parsed)
            }

            val base = parseReleaseJson(json) ?: return@withContext null
            val selectedApkName = json.optJSONArray("assets")
                ?.let { selectApkAsset(it)?.optString("name", "") }
                ?.takeIf { it.isNotBlank() }
            val resolvedSha = base.expectedSha256
                ?: shaAssetUrl?.let { url -> runCatching { fetchSha256Asset(url, selectedApkName) }.getOrNull() }
            if (resolvedSha != null && resolvedSha != base.expectedSha256) {
                base.copy(expectedSha256 = resolvedSha)
            } else {
                base
            }
        }

    fun isNewer(remoteVersion: String, currentVersion: String): Boolean =
        Companion.isNewer(remoteVersion, currentVersion)

    suspend fun downloadAndVerify(
        info: UpdateInfo,
        onProgress: (Int) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME).apply {
            if (!exists() && !mkdirs()) {
                throw IOException("Unable to create updates directory: $absolutePath")
            }
        }
        val fileName = sanitizeApkFileName(info.apkUrl, info.versionName)
        val destFile = File(updatesDir, fileName)
        val partFile = File(updatesDir, "$fileName.part")

        val request = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        val digest = MessageDigest.getInstance("SHA-256")
        try {
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("APK download failed: HTTP ${resp.code} ${resp.message}")
                }
                val body = resp.body ?: throw IOException("APK download returned empty body")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main.immediate) { onProgress(pct) }
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (partFile.length() == 0L) {
                throw IOException("Downloaded APK is empty")
            }

            val actualSha = digest.digest().toHexString()
            val expectedSha = normalizeSha256(info.expectedSha256)
            if (expectedSha != null) {
                if (!MessageDigest.isEqual(
                        actualSha.toByteArray(Charsets.US_ASCII),
                        expectedSha.toByteArray(Charsets.US_ASCII),
                    )
                ) {
                    partFile.delete()
                    destFile.delete()
                    throw IOException(
                        "APK SHA-256 mismatch: expected $expectedSha, got $actualSha",
                    )
                }
            }

            if (destFile.exists() && !destFile.delete()) {
                throw IOException("Unable to replace existing update file: ${destFile.absolutePath}")
            }
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                partFile.delete()
            }
            withContext(Dispatchers.Main.immediate) { onProgress(100) }
            destFile
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }

    fun buildInstallIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun fetchSha256Asset(url: String, apkName: String? = null): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body?.string().orEmpty()
            if (!apkName.isNullOrBlank()) {
                val matchLine = body.lineSequence().firstOrNull { it.contains(apkName, ignoreCase = true) }
                if (matchLine != null) {
                    extractSha256Hash(matchLine)?.let { return@use it }
                }
            }
            extractSha256Hash(body)
        }
    }

    companion object {
        const val DEFAULT_RELEASE_API =
            "https://api.github.com/repos/LilLittleParrot0107/chuchu/releases/latest"

        private const val UPDATES_DIR_NAME = "updates"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val USER_AGENT = "kohi-android"
        private const val COPY_BUFFER_BYTES = 16 * 1024

        private val HEX_64_REGEX = Regex("""\b([0-9a-fA-F]{64})\b""")
        private val BODY_SHA256_REGEX = Regex(
            pattern = """sha256\s*[:=]\s*([0-9a-fA-F]{64})\b""",
            options = setOf(RegexOption.IGNORE_CASE),
        )
        private val UNSAFE_FILE_CHARS = Regex("""[^A-Za-z0-9._-]""")

        fun defaultHttpClient(): OkHttpClient =
            TailnetHttp.client().newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

        fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
            val remote = parseSemverParts(remoteVersion)
            val current = parseSemverParts(currentVersion)
            val maxLen = maxOf(remote.size, current.size)
            for (i in 0 until maxLen) {
                val r = remote.getOrElse(i) { 0 }
                val c = current.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        internal fun parseReleaseJson(
            json: JSONObject,
            supportedAbis: List<String> = Build.SUPPORTED_ABIS?.filterNotNull().orEmpty(),
        ): UpdateInfo? {
            val tagName = json.optString("tag_name", "").trim()
            val versionName = tagName.removePrefix("v").removePrefix("V").trim()
            val notes = json.optString("body", "")
            val publishedAt = json.optString("published_at", "")
            val assets = json.optJSONArray("assets") ?: return null

            val selected = selectApkAsset(assets, supportedAbis) ?: return null
            val apkUrl = selected.optString("browser_download_url", "")
            if (apkUrl.isBlank()) return null

            val rawDigest = if (selected.has("digest") && !selected.isNull("digest")) {
                selected.optString("digest", "")
            } else {
                ""
            }
            val apkDigest = normalizeSha256(rawDigest)

            val expectedSha = apkDigest ?: extractSha256FromBody(notes)
            return UpdateInfo(
                versionName = versionName.ifBlank { tagName },
                tagName = tagName,
                notes = notes,
                apkUrl = apkUrl,
                expectedSha256 = expectedSha,
                publishedAt = publishedAt,
            )
        }

        internal fun findSha256AssetUrl(
            json: JSONObject,
            supportedAbis: List<String> = Build.SUPPORTED_ABIS?.filterNotNull().orEmpty(),
        ): String? {
            val assets = json.optJSONArray("assets") ?: return null
            val apkName = selectApkAsset(assets, supportedAbis)?.optString("name", "")?.takeIf { it.isNotBlank() }
            var fallbackUrl: String? = null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                val url = asset.optString("browser_download_url", "")
                if (url.isNotBlank() &&
                    (name.endsWith(".sha256", ignoreCase = true) ||
                        name.endsWith(".sha256sum", ignoreCase = true))
                ) {
                    if (apkName != null && name.equals("$apkName.sha256", ignoreCase = true)) {
                        return url
                    }
                    if (fallbackUrl == null) fallbackUrl = url
                }
            }
            return fallbackUrl
        }

        internal fun selectApkAsset(
            assets: org.json.JSONArray,
            supportedAbis: List<String> = Build.SUPPORTED_ABIS?.filterNotNull().orEmpty(),
        ): JSONObject? {
            var bestAsset: JSONObject? = null
            var bestScore = Int.MAX_VALUE
            val universalScore = supportedAbis.size
            val agnosticScore = supportedAbis.size + 1

            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                val url = asset.optString("browser_download_url", "")
                if (!name.endsWith(".apk", ignoreCase = true) || url.isBlank()) continue

                val lowerName = name.lowercase()
                val abiIdx = supportedAbis.indexOfFirst { abi -> apkMatchesAbi(lowerName, abi) }
                val score = when {
                    abiIdx >= 0 -> abiIdx
                    lowerName.contains("universal") -> universalScore
                    !mentionsKnownAbi(lowerName) -> agnosticScore
                    else -> continue
                }
                if (score < bestScore) {
                    bestScore = score
                    bestAsset = asset
                }
            }
            return bestAsset
        }

        private val KNOWN_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        private val X86_32_REGEX = Regex("""(^|[^a-z0-9])x86($|[^a-z0-9_])""")

        private fun mentionsKnownAbi(lowerName: String): Boolean =
            KNOWN_ABIS.any { abi -> apkMatchesAbi(lowerName, abi) }

        private fun apkMatchesAbi(lowerName: String, abi: String): Boolean {
            val lowerAbi = abi.lowercase().trim()
            if (lowerAbi.isEmpty()) return false
            if (lowerAbi == "x86") return X86_32_REGEX.containsMatchIn(lowerName)
            return lowerName.contains(lowerAbi)
        }

        internal fun extractSha256FromBody(body: String): String? =
            BODY_SHA256_REGEX.find(body)?.groupValues?.get(1)?.lowercase()

        internal fun extractSha256Hash(text: String): String? =
            HEX_64_REGEX.find(text)?.groupValues?.get(1)?.lowercase()

        internal fun normalizeSha256(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw.trim().removePrefix("sha256:").removePrefix("SHA256:").trim()
            return cleaned.takeIf { it.length == 64 && it.all(::isHexChar) }?.lowercase()
        }

        internal fun sanitizeApkFileName(apkUrl: String, versionName: String): String {
            val rawBase = apkUrl.substringBefore('?').substringBefore('#').substringAfterLast('/')
            val sanitized = rawBase.replace(UNSAFE_FILE_CHARS, "_").trim('_')
            if (sanitized.endsWith(".apk", ignoreCase = true) && sanitized.length > 4) {
                return sanitized
            }
            val safeVersion = versionName.replace(UNSAFE_FILE_CHARS, "_").trim('_').ifBlank { "latest" }
            return "kohi-$safeVersion.apk"
        }

        private fun parseSemverParts(raw: String): List<Int> {
            val clean = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('+')
                .substringBefore('-')
            if (clean.isEmpty()) return listOf(0)
            return clean.split('.').map { segment ->
                segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
        }

        private fun isHexChar(c: Char): Boolean =
            c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

        private fun ByteArray.toHexString(): String {
            val chars = CharArray(size * 2)
            val hex = "0123456789abcdef"
            for (i in indices) {
                val v = this[i].toInt() and 0xFF
                chars[i * 2] = hex[v ushr 4]
                chars[i * 2 + 1] = hex[v and 0x0F]
            }
            return String(chars)
        }
    }
}
