package com.jossephus.chuchu.ui.screens.Queue

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuShapes
import com.jossephus.chuchu.ui.theme.ChuTypography
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Một link media nhận diện được trong nội dung chat. */
internal data class ChatMediaLink(val url: String, val video: Boolean)

private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "avif")
private val VIDEO_EXT = setOf("mp4", "webm", "m4v", "mov", "mkv", "m3u8")
private val MEDIA_URL_RE = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
private const val MAX_MEDIA_PER_MESSAGE = 6
private const val MAX_IMAGE_BYTES = 25_000_000
private const val IMAGE_MAX_DIM = 1600
private const val IMAGE_CACHE_KB = 24 * 1024

/**
 * Tìm link ảnh/video trong text. Không HEAD request: chỉ nhận link có đuôi rõ
 * ràng, nên không làm chậm/làm mạng chạy khi cuộn chat. Link không đuôi vẫn
 * là link thường, bấm mở browser như cũ.
 */
internal fun extractChatMedia(text: String): List<ChatMediaLink> {
    val out = LinkedHashMap<String, ChatMediaLink>()
    for (m in MEDIA_URL_RE.findAll(text)) {
        val raw = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
        if (raw.isEmpty()) continue
        val path = runCatching { URL(raw).path }.getOrNull()?.lowercase() ?: continue
        val seg = path.substringAfterLast('/')
        val ext = if ('.' in seg) seg.substringAfterLast('.') else ""
        val link = when {
            ext in IMAGE_EXT -> ChatMediaLink(raw, video = false)
            ext in VIDEO_EXT -> ChatMediaLink(raw, video = true)
            else -> null
        } ?: continue
        out.putIfAbsent(link.url, link)
        if (out.size >= MAX_MEDIA_PER_MESSAGE) break
    }
    return out.values.toList()
}

/** Thumbnail/card media nằm ngay dưới nội dung tin. */
@Composable
internal fun ChatMediaStrip(text: String, modifier: Modifier = Modifier) {
    val links = remember(text) { extractChatMedia(text) }
    if (links.isEmpty()) return
    var viewer by remember { mutableStateOf<ChatMediaLink?>(null) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        links.forEach { link ->
            if (link.video) ChatVideoCard(link) { viewer = link }
            else ChatImageCard(link) { viewer = link }
        }
    }
    viewer?.let { link ->
        if (link.video) ChatVideoViewer(link) { viewer = null }
        else ChatImageViewer(link) { viewer = null }
    }
}

private sealed interface MediaLoadState {
    data object Loading : MediaLoadState
    data class Ready(val bitmap: ImageBitmap) : MediaLoadState
    data object Failed : MediaLoadState
}

@Composable
private fun ChatImageCard(link: ChatMediaLink, onOpen: () -> Unit) {
    val context = LocalContext.current
    val colors = ChuColors.current
    var retrySeq by remember(link.url) { mutableIntStateOf(0) }
    val state by produceState<MediaLoadState>(MediaLoadState.Loading, link.url, retrySeq) {
        value = MediaLoadState.Loading
        val bmp = loadChatImage(context, link.url)
        value = if (bmp != null) MediaLoadState.Ready(bmp) else MediaLoadState.Failed
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 100.dp, max = 260.dp)
            .background(colors.surfaceVariant)
            .border(1.dp, colors.border)
            .clickable(
                onClick = {
                    if (state is MediaLoadState.Failed) retrySeq++ else onOpen()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (val st = state) {
            is MediaLoadState.Ready -> Image(
                bitmap = st.bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 260.dp),
            )
            MediaLoadState.Loading -> ChuText("loading…", style = ChuTypography.current.labelSmall, color = colors.textMuted)
            MediaLoadState.Failed -> ChuText(
                "Failed to load · tap to retry",
                style = ChuTypography.current.labelSmall,
                color = colors.error,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

@Composable
private fun ChatVideoCard(link: ChatMediaLink, onOpen: () -> Unit) {
    val colors = ChuColors.current
    val name = remember(link.url) { runCatching { URL(link.url).path.substringAfterLast('/') }.getOrDefault("video") }
    val hasVideoExt = remember(name) {
        val ext = name.substringAfterLast('.', "").lowercase()
        ext in VIDEO_EXT
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .background(colors.surfaceVariant)
            .border(1.dp, colors.border)
            .clickable(onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            ChuText("▶", style = ChuTypography.current.title, color = colors.accent)
            ChuText(
                if (hasVideoExt) name else "VIDEO · $name",
                style = ChuTypography.current.labelSmall,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MediaCloseButton(onClose: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .noRippleClickable(onClick = onClose)
            .background(Color.Black.copy(alpha = 0.6f), ChuShapes.Tag) // ui_slop:allow-color
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        ChuText(
            "✕",
            style = ChuTypography.current.title,
            color = Color.White, // ui_slop:allow-color
            contentDescription = "Close",
        )
    }
}

@Composable
private fun ChatImageViewer(link: ChatMediaLink, onClose: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var retrySeq by remember(link.url) { mutableIntStateOf(0) }
    val state by produceState<MediaLoadState>(MediaLoadState.Loading, link.url, retrySeq) {
        value = MediaLoadState.Loading
        val bmp = loadChatImage(context, link.url)
        value = if (bmp != null) MediaLoadState.Ready(bmp) else MediaLoadState.Failed
    }
    var scale by remember(link.url) { mutableFloatStateOf(1f) }
    var offset by remember(link.url) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black) // ui_slop:allow-color
                .onSizeChanged { containerSize = it },
        ) {
            when (val st = state) {
                is MediaLoadState.Ready -> Image(
                    bitmap = st.bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        )
                        .pointerInput(link.url) {
                            detectTapGestures(
                                onTap = { if (scale <= 1.01f) onClose() },
                                onDoubleTap = {
                                    if (scale > 1.05f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                },
                            )
                        }
                        .transformable(rememberTransformableState { zoom, pan, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = nextScale
                            offset = if (nextScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                val maxX = (containerSize.width * (nextScale - 1f)) / 2f
                                val maxY = (containerSize.height * (nextScale - 1f)) / 2f
                                Offset(
                                    (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    (offset.y + pan.y).coerceIn(-maxY, maxY),
                                )
                            }
                        }),
                )
                MediaLoadState.Loading -> ChuText(
                    "loading image…",
                    style = ChuTypography.current.label,
                    color = Color.White, // ui_slop:allow-color
                    modifier = Modifier.align(Alignment.Center),
                )
                MediaLoadState.Failed -> Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ChuText(
                        "Failed to load image",
                        style = ChuTypography.current.body,
                        color = Color.White, // ui_slop:allow-color
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        KohiCompactAction("RETRY", onClick = { retrySeq++ }, minHeight = 36.dp)
                        KohiCompactAction("OPEN LINK", onClick = { runCatching { uriHandler.openUri(link.url) } }, minHeight = 36.dp)
                    }
                }
            }
            MediaCloseButton(
                onClose = onClose,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(12.dp),
            )
        }
    }
}

@Composable
private fun ChatVideoViewer(link: ChatMediaLink, onClose: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var failed by remember(link.url) { mutableStateOf(false) }
    val holder = remember(link.url) { object { var view: VideoView? = null; var ctrl: MediaController? = null } }
    DisposableEffect(lifecycleOwner, link.url) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                holder.ctrl?.hide()
                holder.view?.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            holder.ctrl?.hide()
            holder.view?.setMediaController(null)
            holder.view?.stopPlayback()
            holder.view = null
            holder.ctrl = null
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        Box(Modifier.fillMaxSize().background(Color.Black)) { // ui_slop:allow-color
            AndroidView(
                factory = { ctx ->
                    val ctrl = MediaController(ctx)
                    VideoView(ctx).apply {
                        ctrl.setAnchorView(this)
                        setMediaController(ctrl)
                        setVideoURI(Uri.parse(link.url))
                        setOnPreparedListener { it.isLooping = false; start() }
                        setOnErrorListener { _, _, _ -> failed = true; true }
                        holder.view = this
                        holder.ctrl = ctrl
                    }
                },
                update = { v ->
                    if (v.tag != link.url) {
                        v.tag = link.url
                        failed = false
                        v.setVideoURI(Uri.parse(link.url))
                    }
                },
                onRelease = { v ->
                    holder.ctrl?.hide()
                    v.setMediaController(null)
                    v.stopPlayback()
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (failed) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    ChuText("Cannot play this video", style = ChuTypography.current.body,
                        color = Color.White) // ui_slop:allow-color
                    ChuText("OPEN LINK", style = ChuTypography.current.label,
                        color = ChuColors.current.accent,
                        modifier = Modifier.padding(top = 12.dp).noRippleClickable {
                            runCatching { uriHandler.openUri(link.url) }
                        }.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
            MediaCloseButton(
                onClose = onClose,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(12.dp),
            )
        }
    }
}

// ── ảnh: RAM (tính theo KB, trần 24MB) → cacheDir (ghi atomic) → mạng (dedup + cancel) ──
private val chatImageCache = object : LruCache<String, ImageBitmap>(IMAGE_CACHE_KB) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
        ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
}
private val inFlightImages = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap?>>()

private fun mediaKey(url: String): String = try {
    MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        .joinToString("") { "%02x".format(it) }
} catch (_: Exception) {
    url.hashCode().toString(16)
}

private fun mediaDir(context: android.content.Context) = java.io.File(context.cacheDir, "chat_media")
private fun mediaFile(context: android.content.Context, url: String) = java.io.File(mediaDir(context), mediaKey(url))

private suspend fun loadChatImage(context: android.content.Context, url: String): ImageBitmap? =
    withContext(Dispatchers.IO) {
        chatImageCache.get(url)?.let { return@withContext it }
        val deferred = CompletableDeferred<ImageBitmap?>()
        val existing = inFlightImages.putIfAbsent(url, deferred)
        if (existing != null) return@withContext existing.await()
        try {
            val file = mediaFile(context, url)
            val fromDisk = if (file.isFile) {
                runCatching { file.readBytes() }.getOrNull()?.let { bytes ->
                    decodeSampled(bytes)?.asImageBitmap() ?: run { file.delete(); null }
                }
            } else null
            val bmp = fromDisk ?: fetchImageBytes(url)?.let { data ->
                val decoded = decodeSampled(data)?.asImageBitmap()
                if (decoded != null) {
                    runCatching {
                        val dir = file.parentFile
                        dir?.mkdirs()
                        val tmp = java.io.File(dir, "${file.name}.${Thread.currentThread().id}.tmp")
                        tmp.writeBytes(data)
                        if (!tmp.renameTo(file)) tmp.delete()
                        pruneMedia(context)
                    }
                }
                decoded
            }
            if (bmp != null) chatImageCache.put(url, bmp)
            deferred.complete(bmp)
            bmp
        } catch (e: Throwable) {
            deferred.complete(null)
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        } finally {
            inFlightImages.remove(url, deferred)
        }
    }

private suspend fun fetchImageBytes(url: String): ByteArray? = runCatching {
    val conn = TailnetHttp.open(URL(url)).apply {
        connectTimeout = 8_000
        readTimeout = 12_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "kohi-android")
    }
    val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
        runCatching { conn.disconnect() }
    }
    try {
        currentCoroutineContext().ensureActive()
        if (conn.responseCode !in 200..299) return null
        if (conn.contentLengthLong > MAX_IMAGE_BYTES) return null
        val out = ByteArrayOutputStream()
        conn.inputStream.use { input ->
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_IMAGE_BYTES) return null
                out.write(buf, 0, n)
            }
        }
        out.toByteArray()
    } finally {
        cancelHandle?.dispose()
        conn.disconnect()
    }
}.getOrNull()

private fun decodeSampled(bytes: ByteArray): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > IMAGE_MAX_DIM) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

private fun pruneMedia(context: android.content.Context) {
    runCatching {
        val dir = mediaDir(context)
        val files = dir.listFiles()?.filter { !it.name.endsWith(".tmp") }?.sortedBy { it.lastModified() } ?: return
        if (files.size <= 60) return
        files.take(files.size - 60).forEach { it.delete() }
    }
}
