package com.jossephus.chuchu.ui.theme

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.jossephus.chuchu.R

/**
 * Font dự phòng cho ký tự mà font mono đang chọn **không có glyph** (20/10).
 *
 * Vì sao cần: bốn font mono bó trong app không cùng độ phủ. Fira Code và Hack
 * KHÔNG có dấu tiếng Việt (ệ, ạ, ữ…), JetBrains Mono không có khối ký hiệu
 * (⏵ U+23F5, ✓, các mũi tên lạ…). Compose không tự rơi sang font khác khi thiếu
 * glyph: nó dùng đúng family khai trong TextStyle, thiếu là ra ô vuông. Hệ quả
 * user thấy: đầu mỗi tin nhắn có một ký tự lỗi.
 *
 * Cách làm: hỏi thẳng font bằng [Paint.hasGlyph] (API 23+, không cần đọc cmap tay),
 * ký tự nào font chính không có thì bọc span đổi family cho đúng ký tự đó:
 *  1. Noto Sans Symbols 2 (đã bó sẵn) — phủ ký hiệu/khối hình/mũi tên;
 *  2. không có nốt thì [FontFamily.Default] — chuỗi fallback của hệ thống.
 *
 * Tra cứu được cache theo (fontRes, codePoint): mỗi ký tự chỉ hỏi font một lần
 * trong vòng đời process, nên chi phí trên mỗi lần vẽ text chỉ là tra HashMap.
 */
val ChuGlyphFallbackFontFamily: FontFamily = FontFamily(
    Font(R.font.noto_sans_symbols2_regular, FontWeight.Normal),
)

private val fontPaints = HashMap<Int, Paint?>()
private val glyphCoverage = HashMap<Long, Boolean>()

private fun paintFor(context: Context, fontRes: Int): Paint? {
    synchronized(fontPaints) {
        if (fontPaints.containsKey(fontRes)) return fontPaints[fontRes]
    }
    val typeface: Typeface? = runCatching { ResourcesCompat.getFont(context, fontRes) }.getOrNull()
    val paint = typeface?.let { Paint().apply { this.typeface = it } }
    synchronized(fontPaints) { fontPaints[fontRes] = paint }
    return paint
}

/** Font [fontRes] có glyph cho [codePoint] không. Không đọc được font thì coi như CÓ. */
private fun fontHas(context: Context, fontRes: Int, codePoint: Int): Boolean {
    val key = (fontRes.toLong() shl 32) or (codePoint.toLong() and 0xFFFF_FFFFL)
    synchronized(glyphCoverage) { glyphCoverage[key]?.let { return it } }
    val paint = paintFor(context, fontRes) ?: return true
    val has = runCatching { paint.hasGlyph(String(Character.toChars(codePoint))) }.getOrDefault(true)
    synchronized(glyphCoverage) {
        // Trần an toàn: chat dài có thể đẻ ra cả nghìn cặp (font, ký tự).
        if (glyphCoverage.size > 8192) glyphCoverage.clear()
        glyphCoverage[key] = has
    }
    return has
}

/** Chuỗi toàn ASCII thì chắc chắn font nào cũng có — khỏi quét. */
private fun mayNeedFallback(text: String): Boolean {
    for (ch in text) if (ch.code >= 0x00A0) return true
    return false
}

/**
 * Trả về text đã gắn span font dự phòng cho từng ký tự thiếu glyph, hoặc null nếu
 * không cần đổi gì (đường nhanh cho chuỗi ASCII thuần).
 */
fun glyphFallbackText(context: Context, option: ChuFontOption, text: String): AnnotatedString? {
    if (text.isEmpty() || !mayNeedFallback(text)) return null
    val primary = option.regularFontResId
    val runs = ArrayList<IntArray>()            // [start, end, familyIndex]
    val families = ArrayList<FontFamily>()
    var index = 0
    while (index < text.length) {
        val codePoint = text.codePointAt(index)
        val width = Character.charCount(codePoint)
        val fallback = when {
            fontHas(context, primary, codePoint) -> null
            fontHas(context, R.font.noto_sans_symbols2_regular, codePoint) -> ChuGlyphFallbackFontFamily
            else -> FontFamily.Default
        }
        if (fallback != null) {
            val last = runs.lastOrNull()
            // Gộp run liền kề cùng family: một tin nhắn nhiều emoji không đẻ ra
            // hàng trăm span.
            if (last != null && last[1] == index && families[last[2]] == fallback) {
                last[1] = index + width
            } else {
                families += fallback
                runs += intArrayOf(index, index + width, families.size - 1)
            }
        }
        index += width
    }
    if (runs.isEmpty()) return null
    return buildAnnotatedString {
        append(text)
        for (run in runs) {
            addStyle(SpanStyle(fontFamily = families[run[2]]), run[0], run[1])
        }
    }
}

/**
 * Bản của [glyphFallbackText] cho text ĐÃ dựng sẵn span (markdown/link): giữ nguyên
 * span cũ, chỉ chèn thêm span đổi font cho ký tự thiếu glyph.
 */
fun AnnotatedString.withGlyphFallback(context: Context, option: ChuFontOption): AnnotatedString {
    val extra = glyphFallbackText(context, option, text) ?: return this
    if (extra.spanStyles.isEmpty()) return this
    return buildAnnotatedString {
        append(this@withGlyphFallback)
        for (span in extra.spanStyles) addStyle(span.item, span.start, span.end)
    }
}

/** Như trên, cho AnnotatedString trong composition (cache theo text + font đang chọn). */
@Composable
fun rememberGlyphFallback(text: AnnotatedString): AnnotatedString {
    val context = LocalContext.current
    val option = LocalChuFont.current
    return remember(text, option) { text.withGlyphFallback(context, option) }
}
