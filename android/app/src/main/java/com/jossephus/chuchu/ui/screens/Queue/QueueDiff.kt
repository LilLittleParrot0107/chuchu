package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import org.json.JSONObject

/**
 * Diff thư mục của pane so với HEAD (6/11, học Paseo diff-stat-pill + git-diff-pane): agent
 * sửa code từ điện thoại thì anh soát được trước khi commit. qsrv `/diff` + `/diff/file`.
 */
data class DiffFile(
    val path: String,
    /** M sửa · A thêm · D xoá · R đổi tên · ? chưa track. */
    val status: String,
    val add: Int,
    val del: Int,
    val binary: Boolean = false,
    val old: String? = null,
)

data class WorkspaceDiff(
    val root: String,
    val branch: String,
    val add: Int,
    val del: Int,
    val files: List<DiffFile>,
    val count: Int = files.size,
    /** Nhánh upstream (origin/…); "" = chưa đặt. */
    val upstream: String = "",
    val ahead: Int? = null,
    val behind: Int? = null,
    val lastHash: String = "",
    val lastSubject: String = "",
    /** Epoch giây của commit cuối; 0 = repo chưa có commit. */
    val lastTs: Long = 0,
    val staged: Int = 0,
) {
    val isEmpty: Boolean get() = count == 0

    companion object {
        /** null = thư mục không phải repo git (không có gì để hiện). */
        fun parse(body: String): WorkspaceDiff? {
            val o = JSONObject(body)
            if (!o.optBoolean("git", false)) return null
            val arr = o.optJSONArray("files")
            val files = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                val f = arr!!.optJSONObject(i) ?: return@mapNotNull null
                DiffFile(
                    path = f.optString("path"),
                    status = f.optString("status", "M"),
                    add = f.optInt("add"),
                    del = f.optInt("del"),
                    binary = f.optBoolean("binary"),
                    old = f.optString("old").takeIf { it.isNotBlank() && it != "null" },
                )
            }
            return WorkspaceDiff(
                root = o.optString("root"),
                branch = o.optString("branch"),
                add = o.optInt("add"),
                del = o.optInt("del"),
                files = files,
                count = o.optInt("count", files.size),
                upstream = o.optString("upstream"),
                ahead = if (o.isNull("ahead") || !o.has("ahead")) null else o.optInt("ahead"),
                behind = if (o.isNull("behind") || !o.has("behind")) null else o.optInt("behind"),
                lastHash = o.optJSONObject("last")?.optString("hash").orEmpty(),
                lastSubject = o.optJSONObject("last")?.optString("subject").orEmpty(),
                lastTs = o.optJSONObject("last")?.optLong("ts") ?: 0L,
                staged = o.optInt("staged"),
            )
        }
    }
}

data class FileDiff(val path: String, val patch: String, val binary: Boolean, val truncated: Boolean) {
    companion object {
        fun parse(body: String): FileDiff {
            val o = JSONObject(body)
            return FileDiff(o.optString("path"), o.optString("patch"), o.optBoolean("binary"), o.optBoolean("truncated"))
        }
    }
}

/** Một dòng patch đã đánh số: [old]/[new] là số dòng file cũ/mới (null = không có bên đó). */
internal data class PatchRow(val kind: Char, val old: Int?, val new: Int?, val text: String)

/**
 * Patch unified → các dòng có số dòng (học Paseo diff-document: gutter số dòng). Bỏ header git
 * (diff/index/---/+++); dòng hunk `@@ -a,b +c,d @@ ctx` giữ làm vạch ngăn, kind '@'.
 */
private val HUNK_RE = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@ ?(.*)$""")

internal fun parsePatch(patch: String): List<PatchRow> {
    val out = ArrayList<PatchRow>()
    var o = 0
    var n = 0
    var inHunk = false
    for (line in patch.trimEnd('\n').lineSequence()) {
        val h = HUNK_RE.find(line)
        when {
            h != null -> {
                o = h.groupValues[1].toInt(); n = h.groupValues[2].toInt(); inHunk = true
                out += PatchRow('@', null, null, h.groupValues[3].trim())
            }
            !inHunk -> if (line.startsWith("Binary")) out += PatchRow(' ', null, null, line)
            line.startsWith("+") -> out += PatchRow('+', null, n++, line.substring(1))
            line.startsWith("-") -> out += PatchRow('-', o++, null, line.substring(1))
            line.startsWith("\\") -> Unit   // "\ No newline at end of file"
            line.isEmpty() && o == 0 && n == 0 -> Unit
            else -> out += PatchRow(' ', o++, n++, line.removePrefix(" "))
        }
    }
    return out
}

/**
 * Nhận xét trên một dòng của diff (7/11, học Paseo review comments): chạm dòng trong patch,
 * viết nhận xét, gom vài cái rồi gửi agent MỘT tin — agent biết đúng file, dòng, đoạn code.
 * [side] '+' dòng mới, '-' dòng bị xoá, ' ' dòng ngữ cảnh.
 */
data class ReviewComment(val path: String, val line: Int?, val side: Char, val code: String, val body: String)

internal fun buildReviewMessage(comments: List<ReviewComment>): String = buildString {
    append("Review on the uncommitted changes:\n")
    comments.forEachIndexed { i, c ->
        val where = c.path + (c.line?.let { ":$it" } ?: "") + when (c.side) {
            '+' -> " (added line)"
            '-' -> " (removed line)"
            else -> ""
        }
        append("\n").append(i + 1).append(". ").append(where).append("\n")
        val code = c.code.trim()
        if (code.isNotEmpty()) append("   `").append(code.take(160)).append("`\n")
        append("   ").append(c.body.trim().replace("\n", "\n   ")).append("\n")
    }
}

/** Thư mục cha gọn: hai cấp cuối mới phân biệt được file ("…/screens/Queue"), gốc repo thì lặp. */
internal fun shortDir(dir: String): String {
    val parts = dir.split('/').filter { it.isNotEmpty() }
    return if (parts.size <= 2) parts.joinToString("/") else "…/" + parts.takeLast(2).joinToString("/")
}

/** Pill cuối dải thư mục: `+388 −45 · 12`. Không có thay đổi thì không vẽ. */
@Composable
internal fun DiffPill(diff: WorkspaceDiff?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (diff == null || diff.isEmpty) return
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 32.dp)
            .border(1.dp, colors.border, BoxShape)
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CountText(diff.add, diff.del)
        ChuText(" · ${diff.count}", style = type.labelSmall, color = colors.textMuted, maxLines = 1)
    }
}

/** Sheet: danh sách file → chạm một file là xem patch của nó (BACK về danh sách). */
@Composable
internal fun DiffSheet(
    diff: WorkspaceDiff,
    open: DiffFile?,
    fileDiff: FileDiff?,
    loadingFile: Boolean,
    fileError: Boolean = false,
    onRetryFile: () -> Unit = {},
    onOpenFile: (DiffFile?) -> Unit,
    onDismiss: () -> Unit,
    comments: List<ReviewComment> = emptyList(),
    onAddComment: (ReviewComment) -> Unit = {},
    onRemoveComment: (ReviewComment) -> Unit = {},
    onSendReview: () -> Unit = {},
    fontSizeSp: Float = 0f,
) {
    KohiBottomSheet(onDismiss = onDismiss) {
        // Back khi đang xem một file = về danh sách, không đóng cả sheet.
        androidx.activity.compose.BackHandler(enabled = open != null) { onOpenFile(null) }
        DiffSheetBody(diff, open, fileDiff, loadingFile, onOpenFile, onDismiss,
            fileError = fileError, onRetryFile = onRetryFile,
            comments = comments, onAddComment = onAddComment, onRemoveComment = onRemoveComment,
            onSendReview = onSendReview, fontSizeSp = fontSizeSp)
    }
}

/** Thân sheet tách khỏi KohiBottomSheet để UiAuditRender vẽ được. */
@Composable
internal fun DiffSheetBody(
    diff: WorkspaceDiff,
    open: DiffFile?,
    fileDiff: FileDiff?,
    loadingFile: Boolean,
    onOpenFile: (DiffFile?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    fileError: Boolean = false,
    onRetryFile: () -> Unit = {},
    comments: List<ReviewComment> = emptyList(),
    onAddComment: (ReviewComment) -> Unit = {},
    onRemoveComment: (ReviewComment) -> Unit = {},
    onSendReview: () -> Unit = {},
    /** Chỉ cho UiAuditRender: mở sẵn ô nhận xét ở dòng thứ n của patch. */
    initialPick: Int? = null,
    fontSizeSp: Float = 0f,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val commentsByFile = remember(comments) { comments.groupBy { it.path } }
    var wrapLines by remember { mutableStateOf(true) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .fillMaxHeight(0.88f)
            .background(colors.surface)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (open == null) {
                ChuText("CHANGES", style = type.title.copy(fontWeight = FontWeight.Bold), color = colors.accent)
                ChuText(
                    diff.branch,
                    style = type.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (comments.isNotEmpty()) ReviewSend(comments.size, onSendReview)
                KohiCompactAction(label = "CLOSE", onClick = onDismiss, minHeight = 32.dp)
            } else {
                KohiCompactAction(label = "‹ BACK", onClick = { onOpenFile(null) }, minHeight = 32.dp)
                ChuText(
                    open.path.substringAfterLast('/'),
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                CountText(open.add, open.del)
                KohiCompactAction(
                    label = if (wrapLines) "WRAP" else "SCROLL",
                    onClick = { wrapLines = !wrapLines },
                    minHeight = 32.dp,
                )
                if (comments.isNotEmpty()) ReviewSend(comments.size, onSendReview)
                KohiCompactAction(label = "CLOSE", onClick = onDismiss, minHeight = 32.dp)
            }
        }
        if (open == null) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(diff.files, key = { it.path }) { f ->
                    DiffFileRow(f, commentsByFile[f.path]?.size ?: 0, onClick = { onOpenFile(f) })
                }
                if (diff.count > diff.files.size) {
                    item(key = "more") {
                        ChuText("+${diff.count - diff.files.size} more", style = type.labelSmall, color = colors.textMuted)
                    }
                }
            }
        } else {
            PatchView(
                open,
                fileDiff,
                loadingFile,
                fileError,
                onRetryFile,
                commentsByFile[open.path].orEmpty(),
                onAddComment,
                onRemoveComment,
                initialPick,
                fontSizeSp = fontSizeSp,
                wrapLines = wrapLines,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}

@Composable
internal fun CountText(add: Int, del: Int) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // Phần bằng 0 bỏ hẳn: "+30 −0" chỉ là chữ thừa.
    Row {
        if (add > 0 || del == 0) ChuText("+$add", style = type.labelSmall, color = colors.success, maxLines = 1)
        if (add > 0 && del > 0) ChuText(" ", style = type.labelSmall, maxLines = 1)
        if (del > 0) ChuText("−$del", style = type.labelSmall, color = colors.error, maxLines = 1)
    }
}

@Composable
private fun DiffFileRow(f: DiffFile, commentCount: Int, onClick: () -> Unit) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val dir = shortDir(f.path.substringBeforeLast('/', ""))
    val name = f.path.substringAfterLast('/')
    val statusColor = when (f.status) {
        "A" -> colors.success
        "?" -> colors.accent
        "D" -> colors.error
        else -> colors.textMuted
    }
    val titleText = if (f.status == "R" && !f.old.isNullOrBlank()) {
        "${f.old.substringAfterLast('/')} → $name"
    } else {
        name
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .noRippleClickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText(
            f.status,
            style = type.labelSmall,
            color = statusColor,
            modifier = Modifier.width(16.dp),
        )
        Column(Modifier.weight(1f)) {
            ChuText(titleText, style = type.label, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (dir.isNotEmpty()) {
                ChuText(
                    dir,
                    style = type.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (commentCount > 0) {
            ChuText("✎$commentCount", style = type.labelSmall, color = colors.accent)
            Spacer(Modifier.width(8.dp))
        }
        if (f.binary) ChuText("bin", style = type.labelSmall, color = colors.textMuted) else CountText(f.add, f.del)
    }
}

@Composable
private fun PatchView(
    open: DiffFile,
    fileDiff: FileDiff?,
    loading: Boolean,
    fileError: Boolean,
    onRetry: () -> Unit,
    comments: List<ReviewComment>,
    onAddComment: (ReviewComment) -> Unit,
    onRemoveComment: (ReviewComment) -> Unit,
    initialPick: Int?,
    fontSizeSp: Float = 0f,
    wrapLines: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // Dòng đang viết nhận xét (chỉ số trong rows); null = không mở ô nào.
    var pick by remember(open.path) { mutableStateOf(initialPick) }
    var draft by remember(open.path) { mutableStateOf("") }
    when {
        fileError && !loading -> Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            ChuText("Could not load file diff", style = type.labelSmall, color = colors.error)
            Spacer(Modifier.width(8.dp))
            KohiCompactAction(label = "RETRY", onClick = onRetry)
        }
        loading || fileDiff == null || fileDiff.path != open.path ->
            ChuText("loading…", style = type.labelSmall, color = colors.textMuted, modifier = modifier)
        fileDiff.binary ->
            ChuText("binary file", style = type.labelSmall, color = colors.textMuted, modifier = modifier)
        fileDiff.patch.isBlank() ->
            ChuText("no text diff", style = type.labelSmall, color = colors.textMuted, modifier = modifier)
        else -> {
            val codeSize = if (fontSizeSp > 0f) (fontSizeSp - 2f).coerceIn(11f, 16f).sp else type.labelSmall.fontSize
            val mono = type.labelSmall.copy(fontSize = codeSize, fontFeatureSettings = "tnum")
            val rows = remember(fileDiff.patch) { parsePatch(fileDiff.patch) }
            val width = remember(rows) { (rows.maxOfOrNull { maxOf(it.old ?: 0, it.new ?: 0) } ?: 0).toString().length }
            val commentMap = remember(comments) { comments.groupBy { Triple(it.line, it.side, it.code) } }
            val hScroll = rememberScrollState()
            // LazyColumn: patch 200KB là hàng nghìn dòng — dựng hết một lượt là giật.
            LazyColumn(modifier) {
                items(rows.size, key = { i -> i }) { i ->
                    val r = rows[i]
                    if (r.kind == '@') {
                        ChuText(
                            if (r.text.isBlank()) "⋯" else "⋯ ${r.text}",
                            style = mono,
                            color = colors.accentSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (i == 0) 0.dp else 6.dp)
                                .background(colors.surfaceVariant)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    } else {
                        val bg = when (r.kind) {
                            '+' -> colors.success.copy(alpha = 0.14f)
                            '-' -> colors.error.copy(alpha = 0.14f)
                            else -> colors.surface
                        }
                        val signColor = when (r.kind) {
                            '+' -> colors.success
                            '-' -> colors.error
                            else -> colors.textMuted
                        }
                        val lineNo = if (r.kind == '-') r.old else r.new
                        val here = commentMap[Triple(lineNo, r.kind, r.text)].orEmpty()
                        // Chạm dòng = mở ô nhận xét ngay dưới nó (chạm lại = đóng).
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(if (pick == i) colors.accent.copy(alpha = 0.18f) else bg)
                                .noRippleClickable { pick = if (pick == i) null else i; draft = "" },
                        ) {
                            ChuText(
                                ((if (r.kind == '-') r.old else r.new)?.toString() ?: "").padStart(width),
                                style = mono,
                                color = colors.textMuted,
                                maxLines = 1,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                            ChuText(
                                when (r.kind) {
                                    '+' -> "+"
                                    '-' -> "−"
                                    else -> " "
                                },
                                style = mono.copy(fontWeight = FontWeight.Bold),
                                color = signColor,
                                maxLines = 1,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                            if (wrapLines) {
                                ChuText(
                                    r.text.ifEmpty { " " },
                                    style = mono,
                                    color = if (r.kind == ' ') colors.textSecondary else colors.textPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                ChuText(
                                    r.text.ifEmpty { " " },
                                    style = mono,
                                    color = if (r.kind == ' ') colors.textSecondary else colors.textPrimary,
                                    softWrap = false,
                                    modifier = Modifier.weight(1f).horizontalScroll(hScroll),
                                )
                            }
                        }
                        here.forEach { c -> CommentNote(c, onRemove = { onRemoveComment(c) }) }
                        if (pick == i) {
                            CommentEditor(
                                line = lineNo,
                                draft = draft,
                                onDraft = { draft = it },
                                onCancel = { pick = null; draft = "" },
                                onAdd = {
                                    if (draft.isNotBlank()) {
                                        onAddComment(ReviewComment(open.path, lineNo, r.kind, r.text, draft.trim()))
                                        pick = null; draft = ""
                                    }
                                },
                            )
                        }
                    }
                }
                if (fileDiff.truncated) item { ChuText("… truncated", style = type.labelSmall, color = colors.textMuted) }
            }
        }
    }
}

@Composable
private fun ReviewSend(n: Int, onSend: () -> Unit) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    ChuText(
        "SEND · $n",
        style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = colors.onAccentFill,
        maxLines = 1,
        modifier = Modifier
            .background(colors.accent, BoxShape)
            .noRippleClickable(onClick = onSend)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** Nhận xét đã thêm — nằm ngay dưới dòng của nó, × để gỡ. */
@Composable
private fun CommentNote(c: ReviewComment, onRemove: () -> Unit) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, top = 3.dp, bottom = 3.dp)
            .background(colors.accent.copy(alpha = 0.12f), BoxShape)
            .padding(start = 8.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText("✎ " + c.body, style = type.labelSmall, color = colors.textPrimary, modifier = Modifier.weight(1f))
        ChuText(
            "×",
            style = type.label,
            color = colors.textMuted,
            modifier = Modifier
                .noRippleClickable(onClick = onRemove)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun CommentEditor(line: Int?, draft: String, onDraft: (String) -> Unit, onCancel: () -> Unit, onAdd: () -> Unit) {
    val colors = ChuColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, top = 4.dp, bottom = 6.dp)
            .background(colors.surfaceVariant, BoxShape)
            .padding(6.dp),
    ) {
        com.jossephus.chuchu.ui.components.ChuTextField(
            value = draft,
            onValueChange = onDraft,
            label = "",
            showLabel = false,
            placeholder = line?.let { "Comment on line $it…" } ?: "Comment…",
            autoFocus = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Spacer(Modifier.weight(1f))
            KohiCompactAction(label = "CANCEL", onClick = onCancel, minHeight = 32.dp)
            Spacer(Modifier.width(6.dp))
            KohiCompactAction(label = "ADD", onClick = onAdd, enabled = draft.isNotBlank(), minHeight = 32.dp)
        }
    }
}
