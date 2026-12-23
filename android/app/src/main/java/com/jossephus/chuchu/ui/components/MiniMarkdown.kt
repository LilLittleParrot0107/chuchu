package com.jossephus.chuchu.ui.components

import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.theme.ChatTone
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuShapes
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.rememberGlyphFallback
import kotlinx.coroutines.delay

/**
 * MiniMarkdownText — render tap bi doi markdown bang AnnotatedString, KHONG
 * them dependency nao. Sinh ra vi TaskDetailDialog truoc day dua nguyen van
 * markdown vao BasicText -> nguoi doc thay so '**', '#', '`' xuyen tac.
 *
 * Phu dung phan markdown agent thuong tra loi: heading #..####, **bold**,
 * *italic*, `code`, fence ba-dau-nhay (khoi mono), list gach-ngoang hoac so,
 * blockquote >, ngang --- , link [t](u), va BANG | a | b | (25/8 — agent hay
 * tra loi so sanh dang bang). Link bam duoc o moi noi: [nhan](url), URL tran,
 * trong `code`, trong khoi ```, ke ca trong **dam** va *nghieng* (16/9).
 * Nhan nhung gi khong hieu la chu thuong — khong mat chu.
 *
 * 16/9 toi (prototype kohi-chat-typography, user chot "duyet roi"): doc theo
 * KHOI thay vi mot dong chay lien — doan thut dong dau 2ch, muc danh sach thut
 * le treo (dong thu 2 thang duoi chu), fence co NEN + nhan ngon ngu, quote co
 * vach mau trai, checkbox ☑/☐ that, tieu de co vach trai, hr la duong ke manh,
 * link gach chan. Nho vay tin dai nhin ra cau truc thay vi mot nui chu.
 */

/** Tap style gom mot lan o compose, truen cho builder thuan Kotlin ben duoi. */
internal class MdStyles(
    val code: SpanStyle,
    val bold: SpanStyle,
    val italic: SpanStyle,
    val link: SpanStyle,
    val quote: SpanStyle,
    val muted: SpanStyle,
    val h1: SpanStyle,
    val h2: SpanStyle,
    val h3: SpanStyle,
    val strike: SpanStyle = SpanStyle(textDecoration = TextDecoration.LineThrough),
)

// ─────────────────────────── block parser ───────────────────────────

/** Mot khoi markdown: doan text thuong, hoac bang | a | b | co separator. */
internal sealed class MdBlock {
    data class Text(val lines: List<String>) : MdBlock()
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock()
}

/** Dong separator cua bang GFM: | --- | :---: | (cho phep 2+ gach). */
internal fun isTableSeparator(line: String): Boolean {
    val t = line.trim().trim('|')
    if (!t.contains('-')) return false
    return t.split('|').all { c -> c.trim().matches(Regex(":?-{2,}:?")) }
}

internal fun splitRow(line: String): List<String> =
    line.trim().trim('|').split('|').map { it.trim() }

/**
 * Tach markdown thanh cac block. Bang duoc nhan khi mot dong bat dau bang
 * '|' va DONG KE TIEN la separator — tranh nham voi text co ky tu '|'.
 * Code fence duoc track de khong bao gio nham bang trong fence.
 */
internal fun splitBlocks(md: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    var textBuf = mutableListOf<String>()
    var inFence = false
    val lines = md.lines()
    var i = 0

    fun flush() {
        if (textBuf.isNotEmpty()) {
            blocks += MdBlock.Text(textBuf.toList())
            textBuf = mutableListOf()
        }
    }

    while (i < lines.size) {
        val line = lines[i].trimEnd()
        if (line.trimStart().startsWith("```")) inFence = !inFence
        val t = line.trim()
        if (!inFence && t.startsWith("|") && i + 1 < lines.size && isTableSeparator(lines[i + 1])) {
            flush()
            val header = splitRow(t)
            i += 2 // header + separator
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trim().startsWith("|") && !lines[i].trimStart().startsWith("```")) {
                rows += splitRow(lines[i])
                i += 1
            }
            blocks += MdBlock.Table(header = header, rows = rows)
            continue
        }
        textBuf += line
        i += 1
    }
    flush()
    return blocks
}

// ─────────────────────────── styles ───────────────────────────

@Composable
private fun rememberMdStyles(tone: ChatTone?): MdStyles {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // Styles phai duoc remember: tao moi moi recompose lam key cua
    // remember(markdown, styles) thay doi lien tuc -> parse lai toan bo text.
    // tone: mau rieng cua tung loai agent (16/9, phuong an 2B) — null = mac dinh theme.
    return remember(colors, type, tone) {
        MdStyles(
            code = SpanStyle(
                fontFamily = type.body.fontFamily,
                background = tone?.codeBg ?: colors.border.copy(alpha = 0.3f),
                color = tone?.code ?: Color.Unspecified,
            ),
            bold = SpanStyle(fontWeight = FontWeight.Bold, color = tone?.bold ?: Color.Unspecified),
            italic = SpanStyle(fontStyle = FontStyle.Italic),
            // Gach chan manh: dau hieu "bam duoc" (user chot 16/9, prototype
            // kohi-chat-typography). Truoc day chi doi mau nen link chim vao cau.
            link = SpanStyle(
                color = tone?.link ?: colors.accent,
                textDecoration = TextDecoration.Underline,
            ),
            quote = SpanStyle(color = colors.textSecondary, fontStyle = FontStyle.Italic),
            muted = SpanStyle(color = tone?.meta ?: colors.textMuted),
            h1 = SpanStyle(fontWeight = FontWeight.Bold, fontSize = type.body.fontSize * 1.25f),
            h2 = SpanStyle(fontWeight = FontWeight.Bold, fontSize = type.body.fontSize * 1.12f),
            h3 = SpanStyle(fontWeight = FontWeight.Bold),
            strike = SpanStyle(
                textDecoration = TextDecoration.LineThrough,
                color = colors.textMuted,
            ),
        )
    }
}

@Composable
fun MiniMarkdownText(
    markdown: String,
    fontSize: TextUnit = TextUnit.Unspecified,
    /** Mau theo loai agent cua phien (claude/opencode/agy) — null = mau theme. */
    tone: ChatTone? = null,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val styles = rememberMdStyles(tone)
    val resolvedFontSize = if (fontSize != TextUnit.Unspecified) fontSize else type.body.fontSize
    // Cỡ chữ theo caller (màn CHAT truyền cỡ chữ terminal trong Settings); dãn dòng để TỰ NHIÊN
    // của font (ascent+descent) — đúng cách terminal vẽ, user 16/9: 1,6 "thưa quá", terminal "đạt".
    val textStyle = type.body.copy(
        color = tone?.body ?: colors.textPrimary,
        fontSize = resolvedFontSize,
        lineHeight = TextUnit.Unspecified,
    )
    // Bề rộng 1 ký tự mono ≈ 0,6em (JetBrains Mono/Fira/Geist đều vậy). Thụt lề tính
    // theo cỡ chữ người dùng chọn trong Settings chứ không phải hằng số dp.
    val density = LocalDensity.current
    val chDp = with(density) { (resolvedFontSize * 0.6f).toDp() }

    Column {
        val blocks = remember(markdown) { splitBlocks(markdown) }
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Table -> MarkdownTable(
                    block = block,
                    styles = styles,
                    fontSize = resolvedFontSize,
                )
                is MdBlock.Text -> MdTextBlock(
                    lines = block.lines,
                    styles = styles,
                    textStyle = textStyle,
                    chDp = chDp,
                )
            }
        }
    }
}

// ─────────────────────────── units ───────────────────────────

/**
 * Mot dong markdown da phan loai. Truoc day ca khoi text la MOT AnnotatedString
 * nen khong the thut le doan, khong the treo le muc danh sach (AnnotatedString
 * khong co padding/le doan). Tach thanh don vi roi moi ve — parser thuan Kotlin
 * nen test duoc khong can compose harness.
 */
internal sealed class MdUnit {
    data class Para(val text: String) : MdUnit()
    data class Heading(val level: Int, val text: String) : MdUnit()
    /** Gach-ngoang; `checked != null` = muc checkbox `- [ ]` / `- [x]`. */
    data class Bullet(val text: String, val depth: Int, val checked: Boolean? = null) : MdUnit()
    /** Danh sách số; marker giữ nguyên như agent ghi ("1.", "2)"). */
    data class Numbered(val marker: String, val text: String, val depth: Int) : MdUnit()
    data class Quote(val text: String) : MdUnit()
    data class Fence(val lang: String, val lines: List<String>) : MdUnit()
    object Rule : MdUnit()
}

private val HEADING_RE = Regex("^(#{1,6})\\s+(.*)$")
private val CHECKBOX_RE = Regex("^([-*])\\s+\\[([ xX])\\]\\s*(.*)$")
private val BULLET_RE = Regex("^([-*])\\s+(.*)$")
private val NUMBERED_RE = Regex("^(\\d+[.)])\\s+(.*)$")

/** Sâu hơn 3 cấp thì trên điện thoại vừa thụt vừa hẹp, không còn đọc được. */
private const val MD_MAX_DEPTH = 3

/**
 * Tach dong thanh don vi. Fence giu NGUYEN van tung dong (thut le code la
 * nghia) va khong cho dong ben trong bi hieu nham la list/bang. Fence khong
 * dong van hien — agent doi khi cat cut giua chung.
 * Cac dong doan lien tiep duoc noi thanh 1 Para va quote lien tiep thanh 1 Quote
 * de khong tach khe 8dp / dut vach quote o giua cung mot doan.
 */
internal fun parseMdUnits(lines: List<String>): List<MdUnit> {
    val units = mutableListOf<MdUnit>()
    var fenceLines: MutableList<String>? = null
    var fenceLang = ""
    var paraBuf: MutableList<String>? = null
    var quoteBuf: MutableList<String>? = null

    fun flushText() {
        paraBuf?.takeIf { it.isNotEmpty() }?.let { units += MdUnit.Para(it.joinToString("\n")) }
        quoteBuf?.takeIf { it.isNotEmpty() }?.let { units += MdUnit.Quote(it.joinToString("\n")) }
        paraBuf = null
        quoteBuf = null
    }

    for (raw in lines) {
        val line = raw.trimEnd()
        val t = line.trim()
        if (fenceLines != null) {
            if (t.startsWith("```")) {
                units += MdUnit.Fence(fenceLang, fenceLines!!.toList())
                fenceLines = null
            } else {
                fenceLines!!.add(line)
            }
            continue
        }
        if (t.startsWith("```")) {
            flushText()
            fenceLines = mutableListOf()
            fenceLang = t.removePrefix("```").trim()
            continue
        }
        if (t.isEmpty()) {
            flushText()
            continue
        }
        val depth = ((line.length - line.trimStart().length) / 2).coerceIn(0, MD_MAX_DEPTH)
        val heading = HEADING_RE.find(t)
        when {
            heading != null -> {
                flushText()
                units += MdUnit.Heading(
                    level = heading.groupValues[1].length.coerceAtMost(3),
                    text = heading.groupValues[2],
                )
            }
            t.startsWith(">") -> {
                paraBuf?.takeIf { it.isNotEmpty() }?.let { units += MdUnit.Para(it.joinToString("\n")) }
                paraBuf = null
                val qLine = t.removePrefix(">").trim()
                if (quoteBuf == null) quoteBuf = mutableListOf()
                quoteBuf!!.add(qLine)
            }
            t.matches(HR_RE) -> {
                flushText()
                units += MdUnit.Rule
            }
            else -> {
                val checkbox = CHECKBOX_RE.find(t)
                val bullet = BULLET_RE.find(t)
                val numbered = NUMBERED_RE.find(t)
                when {
                    checkbox != null -> {
                        flushText()
                        units += MdUnit.Bullet(
                            text = checkbox.groupValues[3],
                            depth = depth,
                            checked = checkbox.groupValues[2].equals("x", ignoreCase = true),
                        )
                    }
                    bullet != null -> {
                        flushText()
                        units += MdUnit.Bullet(text = bullet.groupValues[2], depth = depth)
                    }
                    numbered != null -> {
                        flushText()
                        units += MdUnit.Numbered(
                            marker = numbered.groupValues[1],
                            text = numbered.groupValues[2],
                            depth = depth,
                        )
                    }
                    else -> {
                        quoteBuf?.takeIf { it.isNotEmpty() }?.let { units += MdUnit.Quote(it.joinToString("\n")) }
                        quoteBuf = null
                        if (paraBuf == null) paraBuf = mutableListOf()
                        paraBuf!!.add(t)
                    }
                }
            }
        }
    }
    flushText()
    if (fenceLines != null) units += MdUnit.Fence(fenceLang, fenceLines!!.toList())
    return units
}

// ─────────────────────────── unit renderer ───────────────────────────

@Composable
private fun MdTextBlock(
    lines: List<String>,
    styles: MdStyles,
    textStyle: TextStyle,
    chDp: Dp,
) {
    val colors = ChuColors.current
    val units = remember(lines) { parseMdUnits(lines) }
    Column {
        units.forEach { unit ->
            when (unit) {
                is MdUnit.Para -> BasicText(
                    // Font dự phòng cho ký hiệu font mono không có (20/10).
                    text = rememberGlyphFallback(remember(unit.text, styles) { inlineAnnotated(unit.text, styles) }),
                    // 27/10: bỏ thụt dòng đầu 2ch. Nó từng THAY cho dòng trống ngăn đoạn,
                    // nhưng đoạn đã có padding đáy 8dp — hai cách ngăn chồng nhau làm mỗi
                    // đoạn vừa có khe vừa lệch dòng đầu, đọc lởm chởm (render thật 27/10).
                    style = textStyle,
                    modifier = Modifier.padding(bottom = 8.dp),
                )

                is MdUnit.Heading -> {
                    val span = when (unit.level) {
                        1 -> styles.h1
                        2 -> styles.h2
                        else -> styles.h3
                    }
                    val annotated = remember(unit.text, styles, span) {
                        buildAnnotatedString { withStyle(span) { appendInline(unit.text, styles) } }
                    }
                    val barW = 3.dp
                    val withBar = unit.level <= 2
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (withBar) 10.dp else 8.dp, bottom = if (withBar) 6.dp else 4.dp)
                            .then(
                                if (withBar) {
                                    Modifier.drawBehind {
                                        drawRect(
                                            color = colors.accentSecondary,
                                            size = Size(barW.toPx(), size.height.toFloat()),
                                        )
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(start = if (withBar) 11.dp else 0.dp),
                    ) {
                        BasicText(text = rememberGlyphFallback(annotated), style = textStyle)
                    }
                }

                is MdUnit.Bullet -> MdListItem(
                    marker = when (unit.checked) {
                        null -> "−"
                        true -> "☑"
                        false -> "☐"
                    },
                    markerColor = when (unit.checked) {
                        null -> colors.accent
                        true -> colors.success
                        false -> colors.textMuted
                    },
                    contentColor = if (unit.checked == true) colors.textSecondary else textStyle.color,
                    text = unit.text,
                    depth = unit.depth,
                    styles = styles,
                    textStyle = textStyle,
                    chDp = chDp,
                )

                is MdUnit.Numbered -> MdListItem(
                    marker = unit.marker,
                    markerColor = colors.accent,
                    contentColor = textStyle.color,
                    text = unit.text,
                    depth = unit.depth,
                    styles = styles,
                    textStyle = textStyle,
                    chDp = chDp,
                )

                is MdUnit.Quote -> {
                    val barW = 3.dp
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .drawBehind {
                                drawRect(
                                    color = colors.accentSecondary.copy(alpha = 0.7f),
                                    size = Size(barW.toPx(), size.height.toFloat()),
                                )
                            }
                            .padding(start = 10.dp),
                    ) {
                        val quoteAnnotated = remember(unit.text, styles) {
                            buildAnnotatedString { withStyle(styles.quote) { appendInline(unit.text, styles) } }
                        }
                        BasicText(
                            text = rememberGlyphFallback(quoteAnnotated),
                            style = textStyle,
                        )
                    }
                }

                is MdUnit.Fence -> MdFence(fence = unit, styles = styles, textStyle = textStyle)

                MdUnit.Rule -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp)
                        .height(1.dp)
                        .background(colors.border),
                )
            }
        }
    }
}

/**
 * Muc danh sach: marker o cot rieng, chu thut le treo — dong thu 2 (khi xuong
 * dong) thang duoi chu dong 1 chu khong dinh le trai nhu truoc.
 */
@Composable
private fun MdListItem(
    marker: String,
    markerColor: Color,
    contentColor: Color,
    text: String,
    depth: Int,
    styles: MdStyles,
    textStyle: TextStyle,
    chDp: Dp,
) {
    val itemAnnotated = remember(text, styles) { inlineAnnotated(text, styles) }
    val markerCols = maxOf(2.6f, marker.length + 0.8f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = chDp * (2 * depth), bottom = 4.dp),
    ) {
        ChuText(
            text = marker,
            style = textStyle,
            color = markerColor,
            maxLines = 1,
            modifier = Modifier.width(chDp * markerCols),
        )
        BasicText(
            text = rememberGlyphFallback(itemAnnotated),
            style = textStyle.copy(color = contentColor),
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Khoi ``` thanh mot panel co nen + vien + nhan ngon ngu + nut COPY + cuon ngang
 * giu nguyen thut le code.
 */
@Composable
private fun MdFence(fence: MdUnit.Fence, styles: MdStyles, textStyle: TextStyle) {
    val colors = ChuColors.current
    val clipboard = LocalClipboardManager.current
    var copied by remember(fence.lines) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }
    val bg = styles.code.background
    val codeOnly = SpanStyle(fontFamily = textStyle.fontFamily, color = styles.code.color ?: textStyle.color)
    val rawCode = remember(fence.lines) { fence.lines.joinToString("\n") }
    val codeAnnotated = remember(fence.lines, styles) {
        buildAnnotatedString {
            fence.lines.forEachIndexed { i, line ->
                if (i > 0) append('\n')
                withStyle(codeOnly) { appendPlainLinkified(line, styles) }
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(ChuShapes.Tag)
            .background(bg)
            .border(1.dp, colors.border.copy(alpha = 0.5f), ChuShapes.Tag)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ChuText(
                text = fence.lang,
                style = textStyle.copy(fontSize = textStyle.fontSize * 0.82f),
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ChuText(
                text = if (copied) "✓" else "COPY",
                style = ChuTypography.current.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (copied) colors.success else colors.textMuted,
                maxLines = 1,
                modifier = Modifier
                    .noRippleClickable {
                        clipboard.setText(AnnotatedString(rawCode))
                        copied = true
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        // Link trong khoi code van bam duoc (16/9), cuon ngang de khong vo indent.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            BasicText(
                text = rememberGlyphFallback(codeAnnotated),
                style = textStyle,
                softWrap = false,
            )
        }
    }
}

// ─────────────────────────── table renderer ───────────────────────────

@Composable
private fun MarkdownTable(
    block: MdBlock.Table,
    styles: MdStyles,
    fontSize: TextUnit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val colCount = block.header.size.coerceAtLeast(1)
    val cellFont = if (fontSize != TextUnit.Unspecified) fontSize * 0.9f else type.labelSmall.fontSize
    val cellStyle = type.labelSmall.copy(fontSize = cellFont, lineHeight = TextUnit.Unspecified)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(ChuShapes.Tag)
            .border(1.dp, colors.border, ChuShapes.Tag)
            .horizontalScroll(rememberScrollState()),
    ) {
        Column {
            // Header — nen surfaceVariant, chu dam
            Row(modifier = Modifier.background(colors.surfaceVariant)) {
                block.header.forEach { h ->
                    val hAnnotated = remember(h, styles) { inlineAnnotated(h, styles) }
                    BasicText(
                        text = rememberGlyphFallback(hAnnotated),
                        style = cellStyle.copy(color = colors.textPrimary, fontWeight = FontWeight.Bold),
                        modifier = Modifier
                            .widthIn(min = 72.dp, max = 220.dp)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            block.rows.forEachIndexed { index, row ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.border.copy(alpha = 0.4f)),
                )
                Row(
                    modifier = Modifier.background(
                        if (index % 2 == 1) colors.surfaceVariant.copy(alpha = 0.4f) else Color.Transparent,
                    ),
                ) {
                    val cells = clampTableRow(row, colCount)
                    cells.forEach { cell ->
                        val cAnnotated = remember(cell, styles) { inlineAnnotated(cell, styles) }
                        BasicText(
                            text = rememberGlyphFallback(cAnnotated),
                            style = cellStyle.copy(color = colors.textSecondary),
                            modifier = Modifier
                                .widthIn(min = 72.dp, max = 220.dp)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

internal fun clampTableRow(row: List<String>, colCount: Int): List<String> {
    if (colCount <= 0) return emptyList()
    return when {
        row.size == colCount -> row
        row.size > colCount -> row.take(colCount)
        else -> row + List(colCount - row.size) { "" }
    }
}

// ─────────────────────────── inline builder ───────────────────────────

/** Cell/table can AnnotatedString dung inline style — goi helper nay. */
internal fun inlineAnnotated(text: String, s: MdStyles): AnnotatedString = buildAnnotatedString {
    appendInline(text, s)
}

internal fun fenceAnnotated(lines: List<String>, s: MdStyles): AnnotatedString = buildAnnotatedString {
    lines.forEachIndexed { i, line ->
        if (i > 0) append('\n')
        withStyle(s.code) { appendPlainLinkified(line, s) }
    }
}

private val HR_RE = Regex("(-{3,}|\\*{3,}|_{3,})")

private val INLINE_MD = Regex(
    "`[^`\\n]+`"                         // `code`
    + "|\\*\\*\\*[^*\\n]+\\*\\*\\*"      // ***bold-italic*** — phai truoc bold
    + "|\\*\\*[^*\\n]+\\*\\*"            // **bold**
    + "|~~[^~\\n]+~~"                    // ~~strikethrough~~
    + "|\\*[^*\\n]+\\*"                  // *italic*
    + "|\\[[^\\]\\n]+\\]\\([^)\\n]+\\)"  // [label](url)
)

/**
 * Link BẤM ĐƯỢC (16/9, user: "link bên Queue phải bấm vào được"): `[nhãn](url)` và URL trần
 * đều thành [LinkAnnotation.Url] — BasicText của Compose 1.7 tự mở qua LocalUriHandler, không
 * cần ClickableText. Dùng cho markdown lẫn chữ thường ([LinkifiedText]).
 */
private val BARE_URL = Regex("""(?:https?://|www\.)[^\s<>"'`]+""")

private fun trimUrlTail(u: String): String {
    var s = u
    while (s.isNotEmpty()) {
        val c = s.last()
        val drop = when (c) {
            '.', ',', ';', ':', '!', '?', '\'', '"' -> true
            ')' -> s.count { it == '(' } < s.count { it == ')' }
            ']' -> s.count { it == '[' } < s.count { it == ']' }
            else -> false
        }
        if (!drop) break
        s = s.dropLast(1)
    }
    return s
}

private fun AnnotatedString.Builder.appendLinked(label: String, url: String, s: MdStyles) {
    val target = if (url.startsWith("www.")) "https://$url" else url
    withLink(LinkAnnotation.Url(target, TextLinkStyles(style = s.link))) { append(label) }
}

/** Chữ thường: chỉ bắt URL trần, không parse markdown. */
private fun AnnotatedString.Builder.appendPlainLinkified(text: String, s: MdStyles) {
    var i = 0
    for (m in BARE_URL.findAll(text)) {
        val url = trimUrlTail(m.value)
        if (url.length < 8) continue
        if (m.range.first > i) append(text.substring(i, m.range.first))
        appendLinked(url, url, s)
        i = m.range.first + url.length
    }
    if (i < text.length) append(text.substring(i))
}

@Composable
fun LinkifiedText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val styles = rememberMdStyles(tone = null)
    val built = remember(text, styles) { buildAnnotatedString { appendPlainLinkified(text, styles) } }
    BasicText(text = rememberGlyphFallback(built), style = style.copy(color = color), modifier = modifier)
}

/** Xu ly inline trong MOT dong: code > bold-italic > bold > strike > italic > link. */
private fun AnnotatedString.Builder.appendInline(text: String, s: MdStyles) {
    var i = 0
    for (m in INLINE_MD.findAll(text)) {
        if (m.range.first > i) appendPlainLinkified(text.substring(i, m.range.first), s)
        val tok = m.value
        when {
            tok.startsWith("`") -> withStyle(s.code) { appendPlainLinkified(tok.trim('`'), s) }
            // Nội dung trong **đậm**/*nghiêng* vẫn phải linkify + nhận [label](url).
            tok.startsWith("***") -> withStyle(s.bold.copy(fontStyle = FontStyle.Italic)) {
                appendInlineLinks(tok.removeSurrounding("***"), s)
            }
            tok.startsWith("**") -> withStyle(s.bold) {
                appendInlineLinks(tok.removeSurrounding("**"), s)
            }
            tok.startsWith("~~") -> withStyle(s.strike) {
                appendInlineLinks(tok.removeSurrounding("~~"), s)
            }
            tok.startsWith("*") -> withStyle(s.italic) {
                appendInlineLinks(tok.removeSurrounding("*"), s)
            }
            tok.startsWith("[") -> {
                val label = tok.substringAfter('[').substringBefore(']')
                val url = tok.substringAfter("](", "").substringBeforeLast(')').trim()
                if (url.isNotBlank()) appendLinked(label, url, s) else withStyle(s.link) { append(label) }
            }
        }
        i = m.range.last + 1
    }
    if (i < text.length) appendPlainLinkified(text.substring(i), s)
}

private val INLINE_LINK_RE = Regex("\\[[^\\]\\n]+\\]\\([^)\\n]+\\)")

private fun AnnotatedString.Builder.appendInlineLinks(text: String, s: MdStyles) {
    var i = 0
    for (m in INLINE_LINK_RE.findAll(text)) {
        if (m.range.first > i) appendPlainLinkified(text.substring(i, m.range.first), s)
        val tok = m.value
        val label = tok.substringAfter('[').substringBefore(']')
        val url = tok.substringAfter("](", "").substringBeforeLast(')').trim()
        if (url.isNotBlank()) appendLinked(label, url, s) else withStyle(s.link) { append(label) }
        i = m.range.last + 1
    }
    if (i < text.length) appendPlainLinkified(text.substring(i), s)
}
