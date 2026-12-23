package com.jossephus.chuchu.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/**
 * Loại agent của một pane — user chốt 16/9: "trong queue, màu chữ của session
 * đổi màu theo loại session". Nguồn: field `agent` qsrv chuyển nguyên từ herdr.
 *
 * Loại lạ/thiếu -> [OTHER] chứ KHÔNG đoán: giữ màu cũ, thà nhạt còn hơn gán bừa
 * (bài học 16/9: ghép transcript theo tên đoán bừa đã mở nhầm phiên người khác).
 */
enum class AgentKind {
    CLAUDE,
    OPENCODE,
    AGY,
    /** Codex CLI (23/9): herdr báo agent = "codex". */
    CODEX,
    /** DeepSeek Harness (19/10): dsh-TUI reports `agent=dsh-tui`; headless fallback is `dsh`. */
    DSH,
    OTHER;

    companion object {
        fun of(agent: String?): AgentKind = when (agent?.trim()?.lowercase()) {
            "claude" -> CLAUDE
            "opencode" -> OPENCODE
            "agy", "antigravity" -> AGY
            "codex" -> CODEX
            "dsh", "dsh-tui", "deepseek", "deepseek-harness", "deepseek-harness-tui" -> DSH
            else -> OTHER
        }
    }
}

/**
 * Màu tên session trên roster — phương án 1B user chốt 16/9: lấy từ palette app
 * (warning / accentSecondary / success) nên tự đổi theo theme thay vì ghim màu.
 */
@Composable
@ReadOnlyComposable
fun AgentKind.rosterColor(): Color {
    val colors = ChuColors.current
    val base = when (this) {
        AgentKind.CLAUDE -> colors.warning
        AgentKind.OPENCODE -> colors.accentSecondary
        AgentKind.AGY -> colors.success
        AgentKind.CODEX -> codexColor()
        AgentKind.DSH -> dshColor()
        AgentKind.OTHER -> colors.textPrimary
    }
    return if (colors.background.isLightColor()) ensureContrast(base, colors.background, 4.5f) else base
}

/**
 * DeepSeek Harness brand blue (19/10). Kept fixed rather than derived from the
 * theme so DSH is immediately recognizable next to Claude/opencode/agy/codex.
 */
fun dshColor(): Color = Color(0xFF4D6DFF)

/**
 * Họ màu của Codex (23/9): palette theme chỉ có ba màu họ (warning / accentSecondary / success) đã
 * chia cho ba con kia, nên Codex lấy TÔNG XA CẢ BA (cùng cách [distinctHue] của bọt anh) ở độ rực
 * của accent — tự đổi theo theme, không ghim mã màu. Bọt của anh né thêm cả tông này.
 */
@Composable
@ReadOnlyComposable
fun codexColor(): Color {
    val c = ChuColors.current
    val acc = rgbToHsl(c.accent.red, c.accent.green, c.accent.blue)
    val targetL = if (c.background.isLightColor()) acc[2].coerceIn(0.28f, 0.50f) else acc[2].coerceIn(0.45f, 0.75f)
    val rgb = hslToRgb(distinctHue(familyHues(c)), maxOf(acc[1], 0.45f), targetL)
    val raw = Color(rgb[0], rgb[1], rgb[2])
    return if (c.background.isLightColor()) ensureContrast(raw, c.background, 4.5f) else raw
}

/** Tông (0–360) của ba họ màu có sẵn trong theme: Claude, opencode, agy. */
private fun familyHues(c: ChuColorPalette): List<Float> =
    listOf(c.warning, c.accentSecondary, c.success).map { rgbToHsl(it.red, it.green, it.blue)[0] }

// ── Sắc riêng của từng phiên trong họ màu của loại agent (user chốt 22/9: băm tên, 8 nấc,
// tông ±20°, sáng −20% … +35% — user đổi từ ±20% sang lệch về phía sáng cho dễ phân biệt trên
// nền tối). Cùng tên = cùng sắc mọi nơi (roster, CHAT, DÒNG THỜI GIAN); đổi tên là đổi sắc,
// như herdr. Độ sáng kẹp [0.35, 0.93] để không chìm trên nền tối, không trắng bệch.
// Chi phí: một hashCode chuỗi mỗi lần vẽ tem — không đáng đo, khỏi cache.

const val SESSION_SHADE_STEPS = 8
const val SESSION_SHADE_HUE_DEG = 20f
const val SESSION_SHADE_LIGHT_DOWN = 0.20f
const val SESSION_SHADE_LIGHT_UP = 0.35f
const val SESSION_SHADE_L_MIN = 0.35f
const val SESSION_SHADE_L_MAX = 0.93f

/** Nấc 0..steps-1 của tên phiên; String.hashCode theo chuẩn JVM nên ổn định qua các lần mở app. */
fun sessionStep(name: String, steps: Int = SESSION_SHADE_STEPS): Int {
    val key = name.trim().lowercase()
    if (key.isEmpty() || steps <= 1) return steps / 2
    return Math.floorMod(key.hashCode(), steps)
}

/** rgb 0..1 → (h 0..360, s 0..1, l 0..1). */
fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
    val max = maxOf(r, g, b); val min = minOf(r, g, b); val l = (max + min) / 2f
    if (max == min) return floatArrayOf(0f, 0f, l)
    val d = max - min
    val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
    var h = when (max) {
        r -> (g - b) / d + (if (g < b) 6f else 0f)
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } * 60f
    if (h < 0f) h += 360f
    return floatArrayOf(h, s, l)
}

/** (h 0..360, s 0..1, l 0..1) → rgb 0..1. */
fun hslToRgb(h: Float, s: Float, l: Float): FloatArray {
    if (s == 0f) return floatArrayOf(l, l, l)
    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    fun ch(t0: Float): Float {
        var t = t0; if (t < 0f) t += 1f; if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
    val hk = ((h % 360f) + 360f) % 360f / 360f
    return floatArrayOf(ch(hk + 1f / 3f), ch(hk), ch(hk - 1f / 3f))
}

/** Sắc nấc [step] của màu gốc: tông ±[hueDeg], sáng −[lightDown] … +[lightUp], kẹp [lMin, lMax]. Thuần, test được. */
fun shadeRgb(
    r: Float, g: Float, b: Float, step: Int,
    steps: Int = SESSION_SHADE_STEPS, hueDeg: Float = SESSION_SHADE_HUE_DEG,
    lightDown: Float = SESSION_SHADE_LIGHT_DOWN, lightUp: Float = SESSION_SHADE_LIGHT_UP,
    lMin: Float = SESSION_SHADE_L_MIN, lMax: Float = SESSION_SHADE_L_MAX,
): FloatArray {
    val t = if (steps > 1) step.toFloat() / (steps - 1) * 2f - 1f else 0f
    val hsl = rgbToHsl(r, g, b)
    val dl = if (t < 0f) lightDown * t else lightUp * t
    return hslToRgb(hsl[0] + hueDeg * t, hsl[1], (hsl[2] + dl).coerceIn(lMin, lMax))
}

/** Khoảng cách góc tông (0..180). */
fun hueDistance(a: Float, b: Float): Float = kotlin.math.abs(((a - b) % 360f + 540f) % 360f - 180f)

/**
 * Tông xa nhất khỏi mọi họ màu agent (kể cả phần lệch ±[spread] của sắc phiên): duyệt mỗi 15°,
 * lấy tông có khoảng cách nhỏ nhất tới các họ là lớn nhất. Dùng cho màu phần của ANH (user 22/9:
 * "màu phần chat của t luôn khác") — theme đổi thì tự tính lại, không ghim số.
 */
fun distinctHue(familyHues: List<Float>, spread: Float = SESSION_SHADE_HUE_DEG): Float {
    if (familyHues.isEmpty()) return 300f
    var best = 0f; var bestGap = -1f
    var h = 0f
    while (h < 360f) {
        val gap = familyHues.minOf { hueDistance(h, it) } - spread
        if (gap > bestGap) { bestGap = gap; best = h }
        h += 15f
    }
    return best
}

/**
 * Màu nền bọt của ANH: tông xa cả ba họ agent, nhưng TỐI để chữ dễ đọc (user 22/9). Bản 1.62.7 đặt
 * sáng 0.30 rồi pha alpha 0.38 lên nền → độ sáng tổng ≈ bản cũ (0.15 so 0.13), chỉ đậm màu hơn, nên
 * user "chưa thấy tối đi mấy". Giờ tính THẲNG từ nền theme: nền tối thì bọt sáng hơn nền 8%, nền sáng
 * thì tối hơn nền 8%, bão hoà 0.40 — đủ nhận tông riêng, không rực. Vẽ đặc, không pha alpha nữa.
 */
@Composable
@ReadOnlyComposable
fun userColor(): Color {
    val c = ChuColors.current
    // Né cả tông Codex (tính từ ba họ kia) để bốn con + anh không đụng nhau.
    val fams = familyHues(c).let { it + distinctHue(it) }
    val bgL = rgbToHsl(c.background.red, c.background.green, c.background.blue)[2]
    val l = (if (bgL < 0.5f) bgL + USER_BUBBLE_LIFT else bgL - USER_BUBBLE_LIFT).coerceIn(0.04f, 0.96f)
    val rgb = hslToRgb(distinctHue(fams), USER_BUBBLE_SAT, l)
    return Color(rgb[0], rgb[1], rgb[2])
}

private const val USER_BUBBLE_LIFT = 0.08f
private const val USER_BUBBLE_SAT = 0.40f

fun sessionShade(base: Color, name: String): Color {
    val rgb = shadeRgb(base.red, base.green, base.blue, sessionStep(name))
    return Color(rgb[0], rgb[1], rgb[2], base.alpha)
}

/** Màu của MỘT phiên: họ màu theo loại ([rosterColor]) lệch theo tên phiên. Dùng thay rosterColor ở mọi chỗ có tên. */
@Composable
@ReadOnlyComposable
fun AgentKind.sessionColor(name: String): Color {
    val colors = ChuColors.current
    val shaded = sessionShade(rosterColor(), name)
    return if (colors.background.isLightColor()) ensureContrast(shaded, colors.background, 4.5f) else shaded
}

/**
 * Màu phần nội dung tin của agent — phương án 2B user chốt 16/9: đúng màu TỪNG
 * TOOL tự phát trong terminal, đo bằng `herdr pane read <pane> --ansi` ngày 16/9
 * (SGR 38;2;R;G;B), không phỏng đoán:
 *  - Claude Code: chữ = fg theme, `code` #B1B9F9, meta/tool/suy nghĩ #999999.
 *  - opencode: chữ = fg theme, **đậm** #EFC11A, `code` #97D67E (user chốt
 *    16/9 tối: hạ bão hòa từ #9EFF6E đo được vì neon quá rực trên nền app),
 *    link/nhãn
 *    #4E7CBF, meta #CBB9A6, nền khối code #2E2A61.
 *  - agy (Solarized): chữ #EEE8D5, suy nghĩ/meta #93A1A1, `code` #B58900,
 *    link #268BD2.
 *
 * null = giữ mặc định theme. Màu ghim theo tool là CHỦ Ý: đây là màu chính tool
 * đó phát ra (Claude Code phát #B1B9F9, agy phát Solarized…) chứ không phải màu
 * app tự chế, nên đổi theme app không được phép đổi chúng.
 */
@Immutable
data class ChatTone(
    val body: Color? = null,
    val bold: Color? = null,
    val code: Color? = null,
    val codeBg: Color? = null,
    val link: Color? = null,
    val meta: Color? = null,
    val toolName: Color? = null,
)

fun AgentKind.chatTone(): ChatTone = when (this) {
    AgentKind.CLAUDE -> ChatTone(
        code = Color(0xFFB1B9F9),
        meta = Color(0xFF999999),
    )

    AgentKind.OPENCODE -> ChatTone(
        bold = Color(0xFFEFC11A),
        code = Color(0xFF97D67E),
        codeBg = Color(0xFF2E2A61),
        link = Color(0xFF4E7CBF),
        meta = Color(0xFFCBB9A6),
        toolName = Color(0xFF4E7CBF),
    )

    AgentKind.AGY -> ChatTone(
        body = Color(0xFFEEE8D5),
        code = Color(0xFFB58900),
        link = Color(0xFF268BD2),
        meta = Color(0xFF93A1A1),
        toolName = Color(0xFF839496),
    )

    AgentKind.CODEX -> ChatTone(
        code = Color(0xFFA6E3A1),
        meta = Color(0xFF9AA0A6),
    )

    AgentKind.DSH -> ChatTone(
        bold = Color(0xFF7D9BFF),
        code = Color(0xFF8BC7FF),
        codeBg = Color(0xFF18244D),
        link = Color(0xFF6FA8FF),
        meta = Color(0xFF9AA4B2),
        toolName = Color(0xFF6FA8FF),
    )

    AgentKind.OTHER -> ChatTone()
}

/**
 * Theme-aware [chatTone]: dark themes keep exact measured terminal colors from
 * [chatTone], while light themes drop cream/dark-bg overrides and lift every
 * foreground span to AA contrast against [palette.background].
 */
fun AgentKind.chatTone(palette: ChuColorPalette): ChatTone {
    val raw = chatTone()
    if (!palette.background.isLightColor()) return raw
    val bg = palette.background
    return ChatTone(
        body = null,
        bold = raw.bold?.let { ensureContrast(it, bg, 4.5f) },
        code = raw.code?.let { ensureContrast(it, bg, 4.5f) },
        codeBg = null,
        link = raw.link?.let { ensureContrast(it, bg, 4.5f) },
        meta = raw.meta?.let { ensureContrast(it, bg, 4.5f) },
        toolName = raw.toolName?.let { ensureContrast(it, bg, 4.5f) },
    )
}
