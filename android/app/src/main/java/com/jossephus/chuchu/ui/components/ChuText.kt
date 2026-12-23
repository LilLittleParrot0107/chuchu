package com.jossephus.chuchu.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.LocalChuFont
import com.jossephus.chuchu.ui.theme.glyphFallbackText
import com.jossephus.chuchu.ui.theme.rememberGlyphFallback

@Composable
fun ChuText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = ChuTypography.current.body,
    color: Color = ChuColors.current.textPrimary,
    maxLines: Int = Int.MAX_VALUE,
    /** Giữ chỗ đủ số dòng dù chữ ngắn — thẻ cùng cỡ trong danh sách. */
    minLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    // Cho glyph trang trí (▌, ×, ·): TalkBack không nên đọc "vertical bar" —
    // caller đặt mô tả có nghĩa hoặc gắn vào phần tử cha.
    contentDescription: String? = null,
    onTextLayout: ((androidx.compose.ui.text.TextLayoutResult) -> Unit)? = null,
) {
    // Font dự phòng cho ký tự mà font mono đang chọn không có glyph (20/10): Fira
    // Code/Hack thiếu dấu tiếng Việt, JetBrains Mono thiếu khối ký hiệu — thiếu là
    // ra ô vuông giữa câu. Xem [glyphFallbackText]; chuỗi ASCII thuần trả null ngay.
    val context = LocalContext.current
    val fontOption = LocalChuFont.current
    val styled = remember(text, fontOption) { glyphFallbackText(context, fontOption, text) }
    BasicText(
        text = styled ?: AnnotatedString(text),
        modifier = if (contentDescription != null) {
            modifier.semantics { this.contentDescription = contentDescription }
        } else {
            modifier
        },
        style = style.copy(color = color),
        maxLines = maxLines,
        minLines = minLines,
        overflow = overflow,
        softWrap = softWrap,
        onTextLayout = onTextLayout,
    )
}

@Composable
fun ChuText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = ChuTypography.current.body,
    color: Color = ChuColors.current.textPrimary,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    contentDescription: String? = null,
    onTextLayout: ((androidx.compose.ui.text.TextLayoutResult) -> Unit)? = null,
) {
    val styled = rememberGlyphFallback(text)
    BasicText(
        text = styled,
        modifier = if (contentDescription != null) {
            modifier.semantics { this.contentDescription = contentDescription }
        } else {
            modifier
        },
        style = style.copy(color = color),
        maxLines = maxLines,
        minLines = minLines,
        overflow = overflow,
        softWrap = softWrap,
        onTextLayout = onTextLayout,
    )
}
