package com.jossephus.chuchu.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.jossephus.chuchu.ui.theme.ChuColorPalette
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.LocalChuColors
import com.jossephus.chuchu.ui.theme.ensureContrast
import com.jossephus.chuchu.ui.theme.isLightColor
import com.jossephus.chuchu.ui.theme.mix

/**
 * Dashboard "nhuộm theme" (user chốt 27/10 giữa 4 hướng, xem preview/dash-looks).
 *
 * Gốc của "xám xi măng": palette chung dựng `surface = background + 15% trắng` —
 * pha trắng làm mất sắc của theme (Banana Blueberry: nền tím #191323 → card xám
 * #3a3644), cộng foreground vốn xám (#cccccc) nên chữ, card, vạch cùng một dải xám.
 * Trong Dashboard: card cùng sắc với nền (sáng hơn 8%, không pha trắng), chữ sáng
 * hơn, và [LocalInDashboard] bỏ viền card. Vạch dưới hàng GIỮ (user 27/10:
 * "không có vạch ngang phân cách khó đọc").
 */
@Composable
fun DashboardTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalChuColors provides ChuColors.current.tintedForDashboard(),
        LocalInDashboard provides true,
        content = content,
    )
}

fun ChuColorPalette.tintedForDashboard(): ChuColorPalette {
    // Theme sáng: giữ nguyên palette để không làm sáng chữ sai chiều (cùng ngưỡng isLightColor với Theme/GhosttyTheme).
    if (background.isLightColor()) return this
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(background.toArgb(), hsl)
    // Giữ nguyên sắc trung tính cho theme đen OLED / xám thuần (hsl[1] ~ 0 có hue = 0 đỏ -> ám nâu đỏ).
    val sat = if (hsl[1] < 0.03f) 0f else maxOf(hsl[1], 0.22f)
    val surface = Color(ColorUtils.HSLToColor(floatArrayOf(hsl[0], sat, (hsl[2] + 0.08f).coerceAtMost(1f))))
    val primary = textPrimary.mix(Color.White, 0.5f) // ui_slop:allow-color
    return copy(
        surface = surface,
        surfaceVariant = Color(ColorUtils.HSLToColor(floatArrayOf(hsl[0], sat, (hsl[2] + 0.04f).coerceAtMost(1f)))),
        border = surface.mix(Color.White, 0.08f), // ui_slop:allow-color
        textPrimary = primary,
        textSecondary = ensureContrast(primary.mix(background, 0.22f), surface, 7f),
        textMuted = ensureContrast(primary.mix(background, 0.38f), surface, 5f),
    )
}
