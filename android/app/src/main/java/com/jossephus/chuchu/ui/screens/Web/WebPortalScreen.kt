package com.jossephus.chuchu.ui.screens.Web

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.core.content.FileProvider
import com.jossephus.chuchu.ui.components.KohiBackHandler
import com.jossephus.chuchu.ui.components.noRippleClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.service.hostwire.FileWatchEvent
import com.jossephus.chuchu.service.hostwire.HostFileEntry
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.screens.Files.formatFileSize
import com.jossephus.chuchu.ui.screens.Queue.FileHit
import com.jossephus.chuchu.ui.screens.Queue.FileSearchResult
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class PortalEntry(
    val name: String,
    val isDir: Boolean,
    val size: Long,
    // dufs ?json trả mtime MILI giây (khác qsrv trả giây rồi app ×1000 ở FileHit).
    val mtimeMs: Long,
)

private val VIDEO_EXT = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "ts")
private val AUDIO_EXT = setOf("mp3", "m4a", "flac", "ogg", "wav", "opus")
private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
private val THUMB_IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp", "gif")
private val DOC_EXT = setOf("md", "txt", "pdf", "doc", "docx", "xls", "xlsx", "csv", "json", "html")
private val DAY_MONTH_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM", Locale.US)

private enum class FileSearchKind(val label: String) {
    ALL("All"),
    APK("APK"),
    VIDEO("Video"),
    DOCS("Docs"),
    DIR("Folder"),
    ;

    fun matches(hit: FileHit): Boolean = when (this) {
        ALL -> true
        DIR -> hit.isDir
        APK -> !hit.isDir && hit.name.substringAfterLast('.', "").equals("apk", ignoreCase = true)
        VIDEO -> !hit.isDir && hit.name.substringAfterLast('.', "").lowercase() in VIDEO_EXT
        DOCS -> !hit.isDir && hit.name.substringAfterLast('.', "").lowercase() in DOC_EXT
    }
}

private fun formatFileDayMonth(mtimeMs: Long): String {
    if (mtimeMs <= 0L) return ""
    return runCatching {
        Instant.ofEpochMilli(mtimeMs).atZone(ZoneId.systemDefault()).format(DAY_MONTH_FMT)
    }.getOrDefault("")
}

private object WebPortalCache {
    private val cache = android.util.LruCache<String, List<PortalEntry>>(50)
    private val thumbCache = android.util.LruCache<String, ImageBitmap>(32)

    fun get(hostCacheKey: String, url: String, path: String): List<PortalEntry>? =
        cache.get("$hostCacheKey:$url:$path")

    fun put(hostCacheKey: String, url: String, path: String, entries: List<PortalEntry>) {
        cache.put("$hostCacheKey:$url:$path", entries)
    }

    fun getThumb(hostCacheKey: String, hostPath: String, mtimeMs: Long, size: Long): ImageBitmap? =
        thumbCache.get("$hostCacheKey|$hostPath|$mtimeMs|$size")

    fun putThumb(hostCacheKey: String, hostPath: String, mtimeMs: Long, size: Long, bitmap: ImageBitmap) {
        thumbCache.put("$hostCacheKey|$hostPath|$mtimeMs|$size", bitmap)
    }
}

/**
 * Native browser for the dufs file portal — kohi-styled listing over dufs'
 * `?json` API instead of a WebView (which was just a worse Edge). Videos and
 * audio stream straight into the system player chooser, APKs go through the
 * system DownloadManager, everything else opens via ACTION_VIEW.
 */
@Composable
fun WebPortalScreen(
    url: String,
    onClose: () -> Unit,
    /** Nhúng vào trang FILES của Queue (23/9): màn ngoài đã đệm system bar, không đệm thêm. */
    embedded: Boolean = false,
    /**
     * qsrv /files/search (25/9, prototype duyệt). null = không có ô search.
     * Tham số: (query, scope) — scope rỗng = tìm toàn portal, khác rỗng = trong thư mục hiện tại.
     */
    onSearch: (suspend (String, String) -> FileSearchResult)? = null,
    hostList: (suspend (String) -> List<HostFileEntry>?)? = null,
    hostSearch: (suspend (String, String, Int?) -> FileSearchResult?)? = null,
    hostRead: (suspend (String) -> ByteArray?)? = null,
    hostThumb: (suspend (String, Int) -> ByteArray?)? = null,
    hostWatchFile: ((String) -> Flow<FileWatchEvent>)? = null,
    hostCacheKey: String = "",
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val baseUrl = remember(url) { url.trimEnd('/') }

    var path by remember { mutableStateOf("") } // "" = root, else "a/b"
    var usedHostLink by remember { mutableStateOf(false) }
    var entries by remember(hostCacheKey, baseUrl, path) {
        mutableStateOf(WebPortalCache.get(hostCacheKey, baseUrl, path) ?: emptyList())
    }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember(hostCacheKey, baseUrl, path) {
        mutableStateOf(entries.isEmpty())
    }
    var reloadTick by remember { mutableIntStateOf(0) }

    // Ô search: hỗ trợ scope (thư mục hiện tại vs toàn bộ), lọc nhanh theo loại file,
    // giữ nguyên thứ tự thông minh từ qsrv (khớp tên chính xác > tên > đường dẫn, mới nhất trước).
    var query by remember { mutableStateOf("") }
    var scopeToCurrent by remember { mutableStateOf(false) }
    var modifiedFilterSec by remember { mutableStateOf<Int?>(null) }
    var kindFilter by remember { mutableStateOf(FileSearchKind.ALL) }
    var searchHits by remember { mutableStateOf<List<FileHit>?>(null) }
    var searchStat by remember { mutableStateOf("") }
    var searchError by remember { mutableStateOf<String?>(null) }
    val activeScope = if (scopeToCurrent && path.isNotEmpty()) path else ""
    val searchFn = rememberUpdatedState(onSearch)
    val hostListFn = rememberUpdatedState(hostList)
    val hostSearchFn = rememberUpdatedState(hostSearch)
    val hostReadFn = rememberUpdatedState(hostRead)
    val hostThumbFn = rememberUpdatedState(hostThumb)
    var photosMode by remember { mutableStateOf(false) }
    LaunchedEffect(path, hostCacheKey) { photosMode = false }
    val imageEntries = remember(entries) {
        entries.filter { !it.isDir && it.name.substringAfterLast('.', "").lowercase() in THUMB_IMAGE_EXT }
    }
    val showPhotosToggle = usedHostLink && hostThumb != null && imageEntries.isNotEmpty()
    val showPhotosGrid = showPhotosToggle && photosMode
    val hostWatchFn = rememberUpdatedState(hostWatchFile)
    LaunchedEffect(usedHostLink) {
        if (!usedHostLink) modifiedFilterSec = null
    }
    LaunchedEffect(usedHostLink, path, hostCacheKey, hostWatchFile != null) {
        val watch = hostWatchFn.value ?: return@LaunchedEffect
        if (!usedHostLink) return@LaunchedEffect
        val watchedPath = if (path.isEmpty()) "~" else "~/$path"
        var lastRefreshMs = 0L
        var sawInitial = false
        try {
            watch(watchedPath).conflate().collect {
                if (!sawInitial) {
                    // fs.watch emits an initial snapshot immediately on subscribe; skip redundant fs.list.
                    sawInitial = true
                    return@collect
                }
                val now = System.currentTimeMillis()
                if (now - lastRefreshMs >= 300L) {
                    lastRefreshMs = now
                    reloadTick += 1
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Host may not support fs.watch; manual refresh remains available.
        }
    }
    val searchAvailable = onSearch != null || hostSearch != null
    LaunchedEffect(query, activeScope, modifiedFilterSec, usedHostLink) {
        val q = query.trim()
        val modSec = if (usedHostLink) modifiedFilterSec else null
        if (q.isEmpty() && modSec == null) {
            searchHits = null
            searchStat = ""
            searchError = null
            kindFilter = FileSearchKind.ALL
            return@LaunchedEffect
        }
        if (q.isNotEmpty()) delay(180) // gõ nhanh chỉ tìm một lần cho cụm chữ cuối
        val hSearch = if (usedHostLink) hostSearchFn.value else null
        val fn = searchFn.value
        if (hSearch == null && fn == null) return@LaunchedEffect
        if (hSearch == null && q.isEmpty()) {
            searchHits = null
            searchStat = ""
            searchError = null
            return@LaunchedEffect
        }
        searchStat = "searching…"
        val hostRoot = if (activeScope.isEmpty()) "~" else "~/$activeScope"
        val r = hSearch?.invoke(hostRoot, q, modSec)
            ?: if (modSec != null) return@LaunchedEffect else fn?.invoke(q, activeScope) ?: return@LaunchedEffect
        if (query.trim() != q || (if (usedHostLink) modifiedFilterSec else null) != modSec) return@LaunchedEffect
        searchError = r.error
        searchHits = r.hits
        val scopeSuffix = if (activeScope.isNotEmpty()) " · in /$activeScope" else ""
        val modSuffix = when (modSec) {
            3600 -> " · 1h"
            86400 -> " · today"
            else -> ""
        }
        searchStat = if (r.error != null) "" else "${r.total} kết quả · ${"%.0f".format(Locale.US, r.tookMs)}ms$scopeSuffix$modSuffix"
    }

    fun encodedPath(p: String): String =
        p.split('/').filter { it.isNotEmpty() }.joinToString("/") { Uri.encode(it) }

    // 30/9 review: effect key thiếu baseUrl — đổi URL portal không fetch lại.
    LaunchedEffect(hostCacheKey, baseUrl, path, reloadTick) {
        val cached = WebPortalCache.get(hostCacheKey, baseUrl, path)
        // 30/9 review: thư mục rỗng đã cache cũng dùng (bản cũ isNotEmpty nên vào
        // lại dir rỗng là fetch thừa + chớp loading).
        if (cached != null) {
            entries = cached
            loading = false
        } else {
            loading = true
        }
        error = null
        val hostPath = if (path.isEmpty()) "~" else "~/$path"
        val viaHost = hostListFn.value?.invoke(hostPath)
        if (viaHost != null) {
            val sorted = viaHost.map { entry ->
                PortalEntry(
                    name = entry.name,
                    isDir = entry.kind == "dir" || entry.kind == "directory",
                    size = entry.size,
                    mtimeMs = entry.mtimeMs,
                )
            }.sortedWith(
                compareByDescending<PortalEntry> { it.isDir }
                    .thenBy { it.name.lowercase() },
            )
            usedHostLink = true
            entries = sorted
            WebPortalCache.put(hostCacheKey, baseUrl, path, sorted)
            error = null
            loading = false
            return@LaunchedEffect
        }
        usedHostLink = false
        val listUrl = baseUrl + "/" + encodedPath(path) + "?json"
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val conn = TailnetHttp.open(URL(listUrl))
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val stream = conn.inputStream
                try {
                    stream.bufferedReader().readText()
                } finally {
                    stream.close()
                }
            }
        }
        result.fold(
            onSuccess = { body ->
                runCatching {
                    val paths = JSONObject(body).getJSONArray("paths")
                    val list = ArrayList<PortalEntry>(paths.length())
                    for (i in 0 until paths.length()) {
                        val o = paths.getJSONObject(i)
                        list += PortalEntry(
                            name = o.getString("name"),
                            isDir = o.getString("path_type").contains("Dir"),
                            size = o.optLong("size", 0L),
                            mtimeMs = o.optLong("mtime", 0L),
                        )
                    }
                    val sorted = list.sortedWith(
                        compareByDescending<PortalEntry> { it.isDir }
                            .thenBy { it.name.lowercase() },
                    )
                    entries = sorted
                    WebPortalCache.put(hostCacheKey, baseUrl, path, sorted)
                    error = null
                }.onFailure {
                    if (entries.isEmpty()) {
                        error = "bad listing: ${it.message}"
                    }
                }
            },
            onFailure = {
                if (entries.isEmpty()) {
                    error = it.message ?: "network error"
                }
            },
        )
        loading = false
    }

    fun goUp() {
        path = path.substringBeforeLast('/', "")
    }

    KohiBackHandler {
        when {
            query.isNotEmpty() || modifiedFilterSec != null -> {
                query = ""
                modifiedFilterSec = null
            }
            path.isNotEmpty() -> goUp()
            else -> onClose()
        }
    }

    /** Mở FILE theo đường dẫn tương đối trong vùng portal — dùng chung listing và kết quả search. */
    fun openFileAt(rel: String, name: String) {
        val ext = name.substringAfterLast('.', "").lowercase()
        val readFn = hostReadFn.value
        if (readFn != null && (usedHostLink || baseUrl.isBlank())) {
            val hostPath = if (rel.isEmpty()) "~" else "~/$rel"
            val mime = mimeTypeForExt(ext)
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = readFn(hostPath) ?: return@runCatching null
                        val dir = File(context.cacheDir, "host-files")
                        dir.mkdirs()
                        val outFile = File(dir, name.replace('/', '_'))
                        outFile.writeBytes(bytes)
                        outFile
                    }
                }
                res.fold(
                    onSuccess = { outFile ->
                        if (outFile == null) {
                            Toast.makeText(context, "failed to read $name", Toast.LENGTH_LONG).show()
                            return@fold
                        }
                        runCatching {
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                outFile,
                            )
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, mime)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(Intent.createChooser(intent, null))
                        }.onFailure {
                            Toast.makeText(context, "open failed: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                    },
                    onFailure = {
                        Toast.makeText(context, "read failed: ${it.message}", Toast.LENGTH_LONG).show()
                    },
                )
            }
            return
        }
        val fileUrl = baseUrl + "/" + encodedPath(rel)
        when {
            ext == "apk" -> {
                runCatching {
                    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val req = DownloadManager.Request(Uri.parse(fileUrl))
                        .setTitle(name)
                        .setNotificationVisibility(
                            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
                        )
                        .setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS,
                            name,
                        )
                    dm.enqueue(req)
                    Toast.makeText(context, "downloading $name…", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "download failed: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
            ext in VIDEO_EXT -> viewUrl(context, fileUrl, "video/*")
            ext in AUDIO_EXT -> viewUrl(context, fileUrl, "audio/*")
            ext in IMAGE_EXT -> viewUrl(context, fileUrl, "image/*")
            else -> viewUrl(context, fileUrl, null)
        }
    }

    fun openEntry(entry: PortalEntry) {
        val rel = if (path.isEmpty()) entry.name else "$path/${entry.name}"
        if (entry.isDir) {
            path = rel
            return
        }
        openFileAt(rel, entry.name)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .then(if (embedded) Modifier else Modifier.statusBarsPadding().navigationBarsPadding()),
    ) {
        // Ô search (25/9, prototype v2 duyệt): field cùng loại với ô filter của
        // FileBrowserScreen. Gõ → qsrv /files/search, thân màn thay bằng kết quả.
        // 30/9 (user chốt B): search lên CÙNG HÀNG refresh, path gọn thành dòng nhỏ.
        // Không search (WebPortal dùng ngoài Queue) thì giữ hàng path + refresh cũ.
        if (searchAvailable) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChuText("⌕", style = typography.label, color = colors.accent)
                ChuTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = "",
                    placeholder = "search files…",
                    singleLine = true,
                    showLabel = false,
                    autoFocus = false,
                    verticalPadding = 8.dp,
                    modifier = Modifier.weight(1f),
                )
                if (query.isNotEmpty() || modifiedFilterSec != null) {
                    ChuText(
                        "[×]",
                        style = typography.labelSmall,
                        color = colors.textMuted,
                        modifier = Modifier.noRippleClickable {
                            query = ""
                            modifiedFilterSec = null
                        },
                    )
                }
                ReloadButton(onReload = { reloadTick += 1 })
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChuText(
                    if (path.isEmpty()) "/" else "/$path",
                    style = typography.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (showPhotosToggle) {
                    ChuText(
                        "PHOTOS",
                        style = typography.labelSmall.copy(
                            fontWeight = if (photosMode) FontWeight.Bold else FontWeight.Normal,
                        ),
                        color = if (photosMode) colors.accent else colors.textMuted,
                        modifier = Modifier
                            .background(
                                if (photosMode) colors.accent.copy(alpha = 0.14f) else Color.Transparent,
                                RoundedCornerShape(3.dp),
                            )
                            .noRippleClickable { photosMode = !photosMode }
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
                if (usedHostLink && hostSearch != null) {
                    listOf(3600 to "1H", 86400 to "TODAY").forEach { (sec, chipLabel) ->
                        val active = modifiedFilterSec == sec
                        ChuText(
                            chipLabel,
                            style = typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            ),
                            color = if (active) colors.accent else colors.textMuted,
                            modifier = Modifier
                                .background(
                                    if (active) colors.accent.copy(alpha = 0.14f) else Color.Transparent,
                                    RoundedCornerShape(3.dp),
                                )
                                .noRippleClickable { modifiedFilterSec = if (active) null else sec }
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
                if (path.isNotEmpty()) {
                    ChuText(
                        if (scopeToCurrent) "[in folder]" else "[all /]",
                        style = typography.labelSmall.copy(fontWeight = if (scopeToCurrent) FontWeight.Bold else FontWeight.Normal),
                        color = if (scopeToCurrent) colors.accent else colors.textMuted,
                        modifier = Modifier.noRippleClickable { scopeToCurrent = !scopeToCurrent },
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Nút ← đã bỏ (user chốt 16/9): back hệ thống lên thư mục cha rồi đóng (BackHandler ở trên).
                ChuText(
                    "/" + path,
                    style = typography.label,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (showPhotosToggle) {
                    ChuText(
                        "PHOTOS",
                        style = typography.labelSmall.copy(
                            fontWeight = if (photosMode) FontWeight.Bold else FontWeight.Normal,
                        ),
                        color = if (photosMode) colors.accent else colors.textMuted,
                        modifier = Modifier
                            .background(
                                if (photosMode) colors.accent.copy(alpha = 0.14f) else Color.Transparent,
                                RoundedCornerShape(3.dp),
                            )
                            .noRippleClickable { photosMode = !photosMode }
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
                ReloadButton(onReload = { reloadTick += 1 })
            }
        }

        val hits = searchHits
        when {
            // Kết quả search: cùng khuôn hàng portal + chip lọc loại + bấm parentDir nhảy thẳng vào thư mục.
            hits != null -> {
                val filteredHits = remember(hits, kindFilter) {
                    if (kindFilter == FileSearchKind.ALL) hits else hits.filter { kindFilter.matches(it) }
                }
                if (searchStat.isNotBlank()) {
                    ChuText(
                        searchStat,
                        style = typography.labelSmall,
                        color = colors.textMuted,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                    )
                }
                if (hits.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FileSearchKind.entries.forEach { k ->
                            val cnt = if (k == FileSearchKind.ALL) hits.size else hits.count { k.matches(it) }
                            if (k != FileSearchKind.ALL && cnt == 0) return@forEach
                            val active = k == kindFilter
                            ChuText(
                                "${k.label} $cnt",
                                style = typography.labelSmall.copy(
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                ),
                                color = if (active) colors.accent else colors.textMuted,
                                modifier = Modifier
                                    .background(
                                        if (active) colors.accent.copy(alpha = 0.14f) else Color.Transparent,
                                        RoundedCornerShape(3.dp),
                                    )
                                    .noRippleClickable { kindFilter = k }
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                searchError?.let { msg ->
                    ChuText(
                        msg,
                        style = typography.label,
                        color = colors.error,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                    )
                }
                if (filteredHits.isEmpty() && searchError == null && searchStat != "searching…") {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        ChuText("no matching files", style = typography.label, color = colors.textMuted)
                        if (activeScope.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            ChuText(
                                "search all /",
                                style = typography.label.copy(fontWeight = FontWeight.Bold),
                                color = colors.accent,
                                modifier = Modifier.noRippleClickable { scopeToCurrent = false }.padding(6.dp),
                            )
                        }
                    }
                } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filteredHits, key = { it.path }) { hit ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (hit.isDir) {
                                        path = hit.path
                                        query = ""
                                    } else {
                                        openFileAt(hit.path, hit.name)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ChuText(
                                    glyphOf(hit.name, hit.isDir),
                                    style = typography.label,
                                    color = if (hit.isDir) colors.accent else colors.textMuted,
                                )
                                BasicText(
                                    text = highlightName(hit.name, query.trim(), colors.accent),
                                    style = typography.body.copy(color = colors.textPrimary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                // Chạm thư mục cha = nhảy thẳng vào thư mục chứa file đó (giữ nguyên chạm tên = mở file).
                                ChuText(
                                    if (hit.parentDir.isEmpty()) "/" else "${hit.parentDir}/",
                                    style = typography.labelSmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .widthIn(max = 115.dp)
                                        .noRippleClickable {
                                            path = hit.parentDir
                                            query = ""
                                        },
                                )
                                ChuText(
                                    if (hit.isDir) "" else formatFileSize(hit.size),
                                    style = typography.labelSmall,
                                    color = colors.textMuted,
                                )
                                ChuText(
                                    formatFileDayMonth(hit.mtimeMs),
                                    style = typography.labelSmall,
                                    color = colors.textMuted,
                                )
                            }
                        }
                    }
                }
                }
            loading && entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ChuText("loading…", style = typography.label, color = colors.textMuted)
            }
            error != null && entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ChuText(error ?: "", style = typography.label, color = colors.textMuted)
            }
            showPhotosGrid -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                gridItems(imageEntries, key = { it.name }) { entry ->
                    val rel = if (path.isEmpty()) entry.name else "$path/${entry.name}"
                    val hostPath = "~/$rel"
                    PhotoThumbTile(
                        name = entry.name,
                        hostPath = hostPath,
                        mtimeMs = entry.mtimeMs,
                        size = entry.size,
                        hostCacheKey = hostCacheKey,
                        fetchThumb = { p -> hostThumbFn.value?.invoke(p, 256) },
                        onClick = { openEntry(entry) },
                    )
                }
            }
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(entries, key = { it.name }) { entry ->
                    val glyph = glyphOf(entry.name, entry.isDir)
                    // 30/9 (user chốt B): hàng phẳng, BỎ vạch hairline.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openEntry(entry) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChuText(
                                glyph,
                                style = typography.label,
                                color = if (entry.isDir) colors.accent else colors.textMuted,
                            )
                            ChuText(
                                entry.name,
                                style = typography.body,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            ChuText(
                                if (entry.isDir) "" else formatFileSize(entry.size),
                                style = typography.labelSmall,
                                color = colors.textMuted,
                            )
                            ChuText(
                                formatFileDayMonth(entry.mtimeMs),
                                style = typography.labelSmall,
                                color = colors.textMuted,
                            )
                        }
                }
            }
        }
    }
}

/** Nút tải lại listing — dùng chung hàng search và hàng path. */
@Composable
private fun PhotoThumbTile(
    name: String,
    hostPath: String,
    mtimeMs: Long,
    size: Long,
    hostCacheKey: String,
    fetchThumb: suspend (String) -> ByteArray?,
    onClick: () -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    var bitmap by remember(hostCacheKey, hostPath, mtimeMs, size) {
        mutableStateOf(WebPortalCache.getThumb(hostCacheKey, hostPath, mtimeMs, size))
    }
    var failed by remember(hostCacheKey, hostPath, mtimeMs, size) { mutableStateOf(false) }
    LaunchedEffect(hostCacheKey, hostPath, mtimeMs, size) {
        val cached = WebPortalCache.getThumb(hostCacheKey, hostPath, mtimeMs, size)
        if (cached != null) {
            bitmap = cached
            failed = false
            return@LaunchedEffect
        }
        failed = false
        val decoded = withContext(Dispatchers.IO) {
            try {
                val bytes = fetchThumb(hostPath) ?: return@withContext null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
        if (decoded != null) {
            WebPortalCache.putThumb(hostCacheKey, hostPath, mtimeMs, size, decoded)
        }
        bitmap = decoded
        failed = decoded == null
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .background(colors.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            ChuText(
                if (failed) name.substringAfterLast('.', "").uppercase().ifBlank { "IMG" } else "…",
                style = typography.labelSmall,
                color = colors.textMuted,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            ChuText(
                name,
                style = typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReloadButton(onReload: () -> Unit) {
    ChuButton(
        onClick = onReload,
        variant = ChuButtonVariant.Outlined,
        bracketed = true,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
    ) {
        ChuText("↻", style = ChuTypography.current.label)
    }
}

/** Glyph của hàng file — dùng chung cho listing portal và hàng kết quả search. */
private fun glyphOf(name: String, isDir: Boolean): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when {
        isDir -> "/"
        ext in VIDEO_EXT -> "▶"
        ext in AUDIO_EXT -> "♪"
        ext in IMAGE_EXT -> "◻"
        ext == "apk" -> "⇩"
        else -> "·"
    }
}

private fun foldChar(ch: Char): Char {
    if (ch == 'đ' || ch == 'Đ') return 'd'
    val norm = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
    for (c in norm) {
        if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) {
            return c.lowercaseChar()
        }
    }
    return ch.lowercaseChar()
}

private fun foldQuery(s: String): String = buildString(s.length) {
    for (ch in s) append(foldChar(ch))
}

/**
 * Tô accent các từ của [query] xuất hiện trong [name] — hỗ trợ bỏ dấu tiếng Việt khớp qsrv.
 */
internal fun highlightName(name: String, query: String, accent: Color): AnnotatedString {
    val foldedName = foldQuery(name)
    val terms = foldQuery(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
    val marks = BooleanArray(name.length)
    for (t in terms) {
        var i = foldedName.indexOf(t)
        while (i >= 0) {
            for (j in i until (i + t.length).coerceAtMost(name.length)) marks[j] = true
            i = foldedName.indexOf(t, startIndex = i + 1)
        }
    }
    return buildAnnotatedString {
        var start = 0
        while (start < name.length) {
            val on = marks[start]
            var end = start
            while (end < name.length && marks[end] == on) end++
            val seg = name.substring(start, end)
            if (on) withStyle(SpanStyle(color = accent)) { append(seg) } else append(seg)
            start = end
        }
    }
}

private fun mimeTypeForExt(ext: String): String = when {
    ext == "apk" -> "application/vnd.android.package-archive"
    ext in VIDEO_EXT -> "video/*"
    ext in AUDIO_EXT -> "audio/*"
    ext in IMAGE_EXT -> "image/*"
    ext == "pdf" -> "application/pdf"
    ext == "txt" || ext == "md" || ext == "csv" || ext == "json" || ext == "html" -> "text/*"
    else -> "*/*"
}

private fun viewUrl(context: Context, url: String, mime: String?) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            if (mime != null) setDataAndType(Uri.parse(url), mime) else data = Uri.parse(url)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }.onFailure {
        Toast.makeText(context, "open failed: ${it.message}", Toast.LENGTH_LONG).show()
    }
}
