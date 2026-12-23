package com.jossephus.chuchu.ui.screens.Web

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.jossephus.chuchu.service.hostwire.FileWatchEvent
import com.jossephus.chuchu.service.hostwire.HostFileEntry
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.components.KohiBackHandler
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.KohiNoticeBand
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.screens.Files.formatFileSize
import com.jossephus.chuchu.ui.screens.Queue.FileHit
import com.jossephus.chuchu.ui.screens.Queue.FileSearchResult
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuShapes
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

private data class PortalLightboxItem(
    val rel: String,
    val name: String,
)

private data class PortalLightboxState(
    val items: List<PortalLightboxItem>,
    val initialIndex: Int,
)

private val VIDEO_EXT = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "ts")
private val AUDIO_EXT = setOf("mp3", "m4a", "flac", "ogg", "wav", "opus")
private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
private val THUMB_IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp", "gif")
private val DOC_EXT = setOf("md", "txt", "pdf", "doc", "docx", "xls", "xlsx", "csv", "json", "html")
private val DAY_MONTH_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM", Locale.US)

private enum class FileSearchKind(val label: String) {
    ALL("All"),
    IMAGE("Image"),
    APK("APK"),
    VIDEO("Video"),
    DOCS("Docs"),
    DIR("Folder"),
    ;

    fun matches(hit: FileHit): Boolean = when (this) {
        ALL -> true
        DIR -> hit.isDir
        IMAGE -> !hit.isDir && hit.name.substringAfterLast('.', "").lowercase() in IMAGE_EXT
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
 * `?json` API instead of a WebView. Images open in a swipeable in-app lightbox,
 * videos and audio stream into the system player chooser, APKs go through the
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
    var refreshError by remember { mutableStateOf<String?>(null) }
    var loading by remember(hostCacheKey, baseUrl, path) {
        mutableStateOf(entries.isEmpty())
    }
    var reloadTick by remember { mutableIntStateOf(0) }
    var lightbox by remember { mutableStateOf<PortalLightboxState?>(null) }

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
    val allFolderImages = remember(entries, path) {
        entries.filter { !it.isDir && it.name.substringAfterLast('.', "").lowercase() in IMAGE_EXT }
            .map { entry ->
                val rel = if (path.isEmpty()) entry.name else "$path/${entry.name}"
                PortalLightboxItem(rel = rel, name = entry.name)
            }
    }
    val showPhotosToggle = hostThumb != null && imageEntries.isNotEmpty() && searchHits == null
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
    LaunchedEffect(query, activeScope, modifiedFilterSec, usedHostLink, reloadTick) {
        val q = query.trim()
        val modSec = if (usedHostLink) modifiedFilterSec else null
        if (q.isEmpty() && modSec == null) {
            searchHits = null
            searchStat = ""
            searchError = null
            kindFilter = FileSearchKind.ALL
            return@LaunchedEffect
        }
        if (q.isNotEmpty()) delay(180)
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
        searchStat = if (r.error != null) "" else "${r.total} results · ${"%.0f".format(Locale.US, r.tookMs)}ms$scopeSuffix$modSuffix"
    }

    fun encodedPath(p: String): String =
        p.split('/').filter { it.isNotEmpty() }.joinToString("/") { Uri.encode(it) }

    LaunchedEffect(hostCacheKey, baseUrl, path, reloadTick) {
        val cached = WebPortalCache.get(hostCacheKey, baseUrl, path)
        if (cached != null) {
            entries = cached
            loading = false
        } else {
            loading = true
        }
        error = null
        refreshError = null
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
            refreshError = null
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
                    refreshError = null
                }.onFailure {
                    val msg = "bad listing: ${it.message}"
                    if (entries.isEmpty()) error = msg else refreshError = msg
                }
            },
            onFailure = {
                val msg = it.message ?: "network error"
                if (entries.isEmpty()) error = msg else refreshError = msg
            },
        )
        loading = false
    }

    fun goToPath(nextPath: String) {
        path = nextPath
        modifiedFilterSec = null
    }

    fun goUp() {
        goToPath(path.substringBeforeLast('/', ""))
    }

    KohiBackHandler {
        when {
            lightbox != null -> lightbox = null
            showPhotosGrid -> photosMode = false
            query.isNotEmpty() || modifiedFilterSec != null -> {
                query = ""
                modifiedFilterSec = null
            }
            path.isNotEmpty() -> goUp()
            else -> onClose()
        }
    }

    suspend fun loadFileBytes(rel: String): ByteArray? {
        val readFn = hostReadFn.value
        if (readFn != null && (usedHostLink || baseUrl.isBlank())) {
            val hostPath = if (rel.isEmpty()) "~" else "~/$rel"
            return readFn(hostPath)
        }
        val fileUrl = baseUrl + "/" + encodedPath(rel)
        return withContext(Dispatchers.IO) {
            runCatching {
                val conn = TailnetHttp.open(URL(fileUrl))
                conn.connectTimeout = 8000
                conn.readTimeout = 15000
                conn.inputStream.use { it.readBytes() }
            }.getOrNull()
        }
    }

    fun shareFile(rel: String, name: String) {
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = mimeTypeForExt(ext)
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = loadFileBytes(rel) ?: return@runCatching null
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
                        Toast.makeText(context, "failed to load $name", Toast.LENGTH_LONG).show()
                        return@fold
                    }
                    runCatching {
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            outFile,
                        )
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = mime
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(Intent.createChooser(intent, null))
                    }.onFailure {
                        Toast.makeText(context, "share failed: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                },
                onFailure = {
                    Toast.makeText(context, "share failed: ${it.message}", Toast.LENGTH_LONG).show()
                },
            )
        }
    }

    fun openFileExternal(rel: String, name: String) {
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

    fun openFileAt(rel: String, name: String, imagePool: List<PortalLightboxItem>? = null) {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in IMAGE_EXT) {
            val pool = imagePool?.takeIf { it.isNotEmpty() } ?: listOf(PortalLightboxItem(rel, name))
            val startIdx = pool.indexOfFirst { it.rel == rel }.coerceAtLeast(0)
            lightbox = PortalLightboxState(items = pool, initialIndex = startIdx)
            return
        }
        openFileExternal(rel, name)
    }

    fun openEntry(entry: PortalEntry) {
        val rel = if (path.isEmpty()) entry.name else "$path/${entry.name}"
        if (entry.isDir) {
            goToPath(rel)
            return
        }
        openFileAt(rel, entry.name, imagePool = allFolderImages)
    }

    val hits = searchHits
    val showFilterChipsRow = showPhotosToggle || (searchAvailable && usedHostLink && hostSearch != null) || (searchAvailable && path.isNotEmpty())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .then(if (embedded) Modifier else Modifier.statusBarsPadding().navigationBarsPadding()),
    ) {
        // Row 1: Search bar + reload button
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
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 34.dp, minHeight = 34.dp)
                            .noRippleClickable {
                                query = ""
                                modifiedFilterSec = null
                            }
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ChuText("[×]", style = typography.labelSmall, color = colors.textMuted)
                    }
                }
                ReloadButton(onReload = { reloadTick += 1 })
            }
        }

        // Row 2: Clickable breadcrumb path (+ reload button when search is unavailable)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (searchAvailable) 10.dp else 10.dp,
                    vertical = if (searchAvailable) 2.dp else 6.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val segments = remember(path) { path.split('/').filter { it.isNotEmpty() } }
                ChuText(
                    "/",
                    style = typography.labelSmall.copy(fontWeight = if (segments.isEmpty()) FontWeight.Bold else FontWeight.Normal),
                    color = if (segments.isEmpty()) colors.accent else colors.textMuted,
                    modifier = Modifier
                        .noRippleClickable { goToPath("") }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                )
                segments.forEachIndexed { idx, seg ->
                    val target = segments.take(idx + 1).joinToString("/")
                    val isLast = idx == segments.lastIndex
                    ChuText("›", style = typography.labelSmall, color = colors.textMuted)
                    ChuText(
                        seg,
                        style = typography.labelSmall.copy(fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal),
                        color = if (isLast) colors.accent else colors.textSecondary,
                        modifier = Modifier
                            .noRippleClickable { goToPath(target) }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            }
            if (!searchAvailable) {
                ReloadButton(onReload = { reloadTick += 1 })
            }
        }

        // Row 3: Uppercase filter chips
        if (showFilterChipsRow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showPhotosToggle) {
                    PortalFilterChip(
                        label = "PHOTOS",
                        active = photosMode,
                        onClick = { photosMode = !photosMode },
                    )
                }
                if (searchAvailable && usedHostLink && hostSearch != null) {
                    listOf(3600 to "1H", 86400 to "TODAY").forEach { (sec, chipLabel) ->
                        val active = modifiedFilterSec == sec
                        PortalFilterChip(
                            label = chipLabel,
                            active = active,
                            onClick = { modifiedFilterSec = if (active) null else sec },
                        )
                    }
                }
                if (searchAvailable && path.isNotEmpty()) {
                    PortalFilterChip(
                        label = if (scopeToCurrent) "IN FOLDER" else "ALL /",
                        active = scopeToCurrent,
                        onClick = { scopeToCurrent = !scopeToCurrent },
                    )
                }
            }
        }

        refreshError?.let { msg ->
            KohiNoticeBand(
                text = "refresh failed · $msg",
                color = colors.warning,
                modifier = Modifier.clickable { reloadTick += 1 },
            )
        }

        when {
            hits != null -> {
                val filteredHits = remember(hits, kindFilter) {
                    if (kindFilter == FileSearchKind.ALL) hits else hits.filter { kindFilter.matches(it) }
                }
                val searchImagePool = remember(filteredHits) {
                    filteredHits.filter { !it.isDir && it.name.substringAfterLast('.', "").lowercase() in IMAGE_EXT }
                        .map { PortalLightboxItem(rel = it.path, name = it.name) }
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FileSearchKind.entries.forEach { k ->
                            val cnt = if (k == FileSearchKind.ALL) hits.size else hits.count { k.matches(it) }
                            if (k != FileSearchKind.ALL && cnt == 0) return@forEach
                            PortalFilterChip(
                                label = "${k.label.uppercase(Locale.US)} $cnt",
                                active = k == kindFilter,
                                onClick = { kindFilter = k },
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
                                            goToPath(hit.path)
                                            query = ""
                                        } else {
                                            openFileAt(hit.path, hit.name, imagePool = searchImagePool)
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
                                ChuText(
                                    text = highlightName(hit.name, query.trim(), colors.accent),
                                    style = typography.body,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                ChuText(
                                    if (hit.parentDir.isEmpty()) "/" else "${hit.parentDir}/",
                                    style = typography.labelSmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .widthIn(max = 115.dp)
                                        .noRippleClickable {
                                            goToPath(hit.parentDir)
                                            query = ""
                                        }
                                        .padding(vertical = 4.dp),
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
            error != null && entries.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            ) {
                ChuText(error ?: "failed to load", style = typography.label, color = colors.error)
                KohiCompactAction(
                    label = "RETRY",
                    onClick = { reloadTick += 1 },
                    minHeight = 32.dp,
                )
            }
            entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ChuText("empty folder", style = typography.label, color = colors.textMuted)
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

    lightbox?.let { lb ->
        PortalImageLightbox(
            items = lb.items,
            initialIndex = lb.initialIndex,
            loadBytes = ::loadFileBytes,
            onShare = { item -> shareFile(item.rel, item.name) },
            onOpenExternal = { item -> openFileExternal(item.rel, item.name) },
            onDismiss = { lightbox = null },
        )
    }
}

@Composable
private fun PortalFilterChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    Box(
        modifier = Modifier
            .heightIn(min = 32.dp)
            .background(
                if (active) colors.accent.copy(alpha = 0.14f) else colors.surface,
                ChuShapes.Tag,
            )
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        ChuText(
            label,
            style = typography.labelSmall.copy(
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            ),
            color = if (active) colors.accent else colors.textMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun PortalImageLightbox(
    items: List<PortalLightboxItem>,
    initialIndex: Int,
    loadBytes: suspend (String) -> ByteArray?,
    onShare: (PortalLightboxItem) -> Unit,
    onOpenExternal: (PortalLightboxItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))) {
        items.size
    }
    var zoomed by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // ui_slop:allow-color
                .background(Color.Black.copy(alpha = 0.96f))
                .safeDrawingPadding(),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !zoomed,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val item = items[page]
                PortalLightboxPage(
                    item = item,
                    isCurrent = page == pagerState.currentPage,
                    loadBytes = loadBytes,
                    onZoomChanged = { if (page == pagerState.currentPage) zoomed = it },
                    onOpenExternal = { onOpenExternal(item) },
                )
            }

            // Close pill at top-end with 44dp touch target
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                    .noRippleClickable(onClick = onDismiss)
                    // ui_slop:allow-color
                    .background(Color.Black.copy(alpha = 0.6f), ChuShapes.Tag)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                // ui_slop:allow-color
                ChuText("×", style = typography.title, color = Color.White)
            }

            val current = items.getOrNull(pagerState.currentPage)
            if (current != null) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        // ui_slop:allow-color
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChuText(
                            current.name,
                            style = typography.label,
                            // ui_slop:allow-color
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (items.size > 1) {
                            ChuText(
                                "${pagerState.currentPage + 1} / ${items.size}",
                                style = typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.textMuted,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    ) {
                        KohiCompactAction(
                            label = "SHARE",
                            onClick = { onShare(current) },
                            minHeight = 32.dp,
                        )
                        KohiCompactAction(
                            label = "OPEN",
                            onClick = { onOpenExternal(current) },
                            minHeight = 32.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PortalLightboxPage(
    item: PortalLightboxItem,
    isCurrent: Boolean,
    loadBytes: suspend (String) -> ByteArray?,
    onZoomChanged: (Boolean) -> Unit,
    onOpenExternal: () -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    var retryTick by remember(item.rel) { mutableIntStateOf(0) }
    var scale by remember(item.rel) { mutableFloatStateOf(1f) }
    var offset by remember(item.rel) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(isCurrent, scale) {
        if (isCurrent) onZoomChanged(scale > 1.01f)
    }

    val loadResult by produceState<Result<ImageBitmap>?>(initialValue = null, item.rel, retryTick) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = loadBytes(item.rel) ?: error("empty response")
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    ?: error("unsupported image")
            }
        }
    }

    val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
        if (nextScale <= 1.01f) {
            scale = 1f
            offset = Offset.Zero
        } else {
            val maxX = ((containerSize.width * (nextScale - 1f)) / 2f).coerceAtLeast(0f)
            val maxY = ((containerSize.height * (nextScale - 1f)) / 2f).coerceAtLeast(0f)
            scale = nextScale
            offset = Offset(
                x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                y = (offset.y + panChange.y).coerceIn(-maxY, maxY),
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(item.rel) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .transformable(state = transformableState),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loadResult == null -> ChuText("loading…", style = typography.label, color = colors.textMuted)
            loadResult?.isFailure == true -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ChuText(
                    loadResult?.exceptionOrNull()?.message ?: "failed to load image",
                    style = typography.label,
                    color = colors.error,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KohiCompactAction(label = "RETRY", onClick = { retryTick += 1 }, minHeight = 32.dp)
                    KohiCompactAction(label = "OPEN", onClick = onOpenExternal, minHeight = 32.dp)
                }
            }
            else -> {
                val bmp = loadResult!!.getOrThrow()
                Image(
                    bitmap = bmp,
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
            }
        }
    }
}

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
            .clip(ChuShapes.Tag)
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
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // ui_slop:allow-color
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                ChuText(
                    name,
                    style = typography.labelSmall,
                    // ui_slop:allow-color
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            ChuText(
                if (failed) name.substringAfterLast('.', "").uppercase().ifBlank { "IMG" } else "…",
                style = typography.labelSmall,
                color = colors.textMuted,
                maxLines = 1,
            )
        }
    }
}

/** Nút tải lại listing — dùng chung hàng search và hàng path. */
@Composable
private fun ReloadButton(onReload: () -> Unit) {
    ChuButton(
        onClick = onReload,
        variant = ChuButtonVariant.Outlined,
        bracketed = true,
        contentDescription = "Reload directory",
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
