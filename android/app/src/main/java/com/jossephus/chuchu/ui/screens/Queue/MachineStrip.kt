package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.jossephus.chuchu.ui.components.BlockBar
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.rememberTicking
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.data.model.machine.MachineReadout
import com.jossephus.chuchu.data.model.machine.AgyAccount
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.screens.Files.MachineUiState
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import java.util.Locale

/** Quá ngưỡng này thì số coi như nguội — làm mờ, ghi tuổi thật, không vẽ như số sống. */
private const val STALE_AFTER_S = 15L

/**
 * Số liếc của dải máy: vạch màu + tuổi + danh sách ô. Ô nào vẽ do user chọn
 * (28/9, StripCells) — mặc định đúng 4 ô cũ RAM·CPU·CL5H·CLWK. Tách riêng vì hai
 * nơi dùng: dải preview trên compose box terminal và đầu trang MACHINE (25/9).
 */
private data class Glance(
    val ram: Double,
    val cpu: Double?,
    val h5: Int?,
    val wk: Int?,
    val ageS: Long,
    val stale: Boolean,
    val alpha: Float,
    val edge: Color,
)

/** Một ô trên dải: nhãn + giá trị + màu (luật màu từng nguồn giữ nguyên). */
private data class StripCell(val label: String, val value: String, val color: Color)

/**
 * Dựng ô theo danh sách user chọn. Nguồn thiếu số (quota chưa về, CPU nhịp đầu)
 * thì ô đó RỚT — dải không vẽ "—" giữ chỗ (khác placeholder lúc chưa có readout).
 */
@Composable
private fun stripCellsOf(readout: MachineReadout, ids: List<String>): List<StripCell> {
    val colors = ChuColors.current
    val s = readout.snapshot
    val agyCur = s.agy?.accounts?.firstOrNull { it.id == s.agy?.current }
    return ids.mapNotNull { id ->
        when (id) {
            StripCells.RAM -> StripCell("RAM", pct(s.memPct), tone(s.memPct, 70.0, 85.0, colors))
            StripCells.CPU -> readout.cpuPct?.let { StripCell("CPU", pct(it), tone(it, 70.0, 85.0, colors)) }
            StripCells.CL5H -> s.claude?.session?.usedPct?.let {
                StripCell("CL·5H", "${100 - it}%", leftTone((100 - it).toDouble(), colors))
            }
            StripCells.CLWK -> s.claude?.week?.usedPct?.let {
                StripCell("CL·WK", "${100 - it}%", leftTone((100 - it).toDouble(), colors))
            }
            StripCells.AGY5H -> agyCur?.pct5h?.let {
                StripCell("AGY·5H", "${it.toInt()}%", leftTone(it, colors))
            }
            StripCells.AGYWK -> agyCur?.pctWeek?.let {
                StripCell("AGY·WK", "${it.toInt()}%", leftTone(it, colors))
            }
            StripCells.OC5H -> s.opencode?.takeIf { it.ok }?.rolling?.let {
                StripCell("OC·5H", "${(100 - it.usedPct).toInt()}%", leftTone(100 - it.usedPct, colors))
            }
            StripCells.OCWK -> s.opencode?.takeIf { it.ok }?.weekly?.let {
                StripCell("OC·WK", "${(100 - it.usedPct).toInt()}%", leftTone(100 - it.usedPct, colors))
            }
            else -> null
        }
    }
}

@Composable
private fun glanceOf(readout: MachineReadout): Glance {
    val colors = ChuColors.current
    val s = readout.snapshot
    // Tuổi tính theo đồng hồ chạy 5s, không theo lúc compose: đường lỗi copy(error=…)
    // trùng giá trị thì StateFlow không emit, dải hiện "3s" alpha đầy mãi dù qsrv đã
    // chết (audit 4/9 #13).
    val now by rememberTicking()
    val ageS = (now / 1000 - s.ts).coerceAtLeast(0)
    val stale = ageS > STALE_AFTER_S
    val alpha = if (stale) 0.5f else 1f
    val ram = s.memPct
    val cpu = readout.cpuPct
    // CÒN LẠI, không phải đã dùng — xem ghi chú ở UsagePage.
    val h5 = s.claude?.session?.usedPct?.let { 100 - it }
    val wk = s.claude?.week?.usedPct?.let { 100 - it }
    // Vạch bên trái đổi màu theo cái căng nhất — thấy được bằng đuôi mắt mà
    // không phải đọc số.
    val edge = when {
        ram >= 85 || (cpu ?: 0.0) >= 85 -> colors.error
        ram >= 70 || (cpu ?: 0.0) >= 70 || (h5 ?: 100) <= 30 -> colors.warning
        else -> Color.Transparent
    }
    return Glance(ram, cpu, h5, wk, ageS, stale, alpha, edge)
}

/**
 * Trạng thái máy cho Queue.
 *
 * (25/9, user: "mang bảng usage/machine ra riêng"): bảng USAGE + MACHINE rời
 * khỏi đáy màn Queue sang tab MACHINE của pager — [asPage] = true. Dải preview
 * trên compose box terminal giữ nguyên. Dải ghim mở rộng (▾/▴ + panel đóng/mở
 * theo bàn phím) đi theo chỗ cũ — không còn nơi nào treo nó lên ô gõ nữa.
 */
/**
 * Bề rộng tối thiểu để USAGE và MACHINE nằm cạnh nhau: 2×240dp nội dung cộng toàn
 * bộ phần bao (gap 10 + vạch 1 + padding 20).
 */
internal const val MACHINE_TWO_COL_MIN_DP = 620f

@Composable
internal fun MachineStrip(
    state: MachineUiState,
    modifier: Modifier = Modifier,
    onUsageVisible: (Boolean) -> Unit = {},
    onRefreshUsage: () -> Unit = {},
    onSwitchAgyAccount: (String) -> Unit = {},
    /**
     * Chỉ xem nhanh: không caret, không bấm (dải trên compose box của terminal,
     * user chốt 4/9). Chưa có số thì vẫn vẽ hàng gạch "—" để compose box không
     * nhảy xuống 30dp lúc số về.
     */
    preview: Boolean = false,
    /**
     * Tab MACHINE của Queue (25/9): bảng USAGE + MACHINE luôn mở, xếp dọc,
     * cuộn được — không còn đóng/mở theo bàn phím, tab là bề mặt XEM.
     */
    asPage: Boolean = false,
    /**
     * Ô vẽ trên dải (28/9, user tự chọn trong CHAT SETTINGS). null = mặc định
     * RAM·CPU·CL5H·CLWK — chỗ gọi chưa luồn setting thì giữ nguyên như cũ.
     */
    cells: List<String>? = null,
) {
    val readout = state.readout
    // 30/9 review: báo "đang xem" TRƯỚC nhánh null — bản cũ return sớm khi chưa có số
    // nên không bao giờ xin quota, kẹt ở LOADING. Preview (terminal) không đi đường
    // này nên không kéo poll nền (giữ luật 3/9).
    if (asPage) {
        DisposableEffect(Unit) {
            onUsageVisible(true)
            onDispose { onUsageVisible(false) }
        }
    }
    if (readout == null) {
        when {
            asPage -> MachinePagePlaceholder(
                error = state.error,
                onRetry = onRefreshUsage,
                modifier = modifier,
            )
            preview -> PreviewPlaceholder(cells = cells ?: StripCells.DEFAULT, modifier = modifier)
        }
        return
    }
    val glance = glanceOf(readout)
    val strip = stripCellsOf(readout, cells ?: StripCells.DEFAULT)
    if (asPage) {
        MachineTabPage(
            readout = readout,
            glance = glance,
            cells = strip,
            onRefreshUsage = onRefreshUsage,
            onSwitchAgyAccount = onSwitchAgyAccount,
            modifier = modifier,
        )
        return
    }
    GlanceRow(glance = glance, cells = strip, modifier = modifier)
}

/**
 * Dải liếc + tuổi số + vạch màu trái. Ô nào vẽ do [cells] (user chọn, 28/9) —
 * nhiều ô thì phần ô cuộn ngang, tuổi số đứng yên bên phải. Không caret, không
 * bắt chạm (dải preview terminal + đầu trang MACHINE, user chốt 4/9).
 */
@Composable
private fun GlanceRow(
    glance: Glance,
    cells: List<StripCell>,
    modifier: Modifier = Modifier,
    /** Đầu trang MACHINE: bỏ nét kẻ trên — user 25/9, "khe trắng" dưới hàng tab. */
    topHairline: Boolean = true,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            // Sleek terminal (user 17/9): bỏ dải nền tối cộm — số vẫn nguyên,
            // phân tách bằng hairline trên như mock; vạch màu trái giữ vì nó
            // là tín hiệu liếc mắt, không phải trang trí.
            .background(colors.background)
            .then(
                if (topHairline) {
                    Modifier.drawBehind {
                        val stroke = 1.dp.toPx()
                        drawLine(
                            colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                            Offset(0f, stroke / 2),
                            Offset(size.width, stroke / 2),
                            stroke,
                        )
                    }
                } else {
                    Modifier
                },
            )
            .defaultMinSize(minHeight = 30.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(2.dp).height(30.dp).background(glance.edge))
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            cells.forEach { c -> Cell(c.label, c.value, c.color, glance.alpha) }
        }
        ChuText(
            if (glance.stale) age(glance.ageS) else "${glance.ageS}s",
            style = type.labelSmall,
            color = (if (glance.stale) colors.warning else colors.textMuted).copy(alpha = glance.alpha),
        )
    }
}

/**
 * Tab MACHINE (25/9): bảng USAGE + MACHINE xếp dọc, luôn mở hết. Hai trang
 * ngày trước (USAGE | MACHINE, vuốt qua lại) đổi thành hai mục — tab là chỗ
 * xem trọn bảng, không việc gì phải che một nửa sau một cú vuốt, và không
 * nhận vuốt ngang của pager ngoài.
 */
@Composable
private fun MachineTabPage(
    readout: MachineReadout,
    glance: Glance,
    cells: List<StripCell>,
    onRefreshUsage: () -> Unit,
    onSwitchAgyAccount: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val nowMs by rememberTicking()
    val nowSec = nowMs / 1000L
    BoxWithConstraints(modifier.fillMaxSize().background(colors.background)) {
        val wide = maxWidth >= MACHINE_TWO_COL_MIN_DP.dp
        Column(Modifier.fillMaxSize()) {
            GlanceRow(glance = glance, cells = cells, topHairline = false)
            if (wide) {
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = PAGE_PAD_DP.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        SectionLabel("USAGE")
                        UsagePage(readout, glance.alpha, nowSec)
                    }
                    // 30/9 (user): vạch mỏng ngăn USAGE | MACHINE.
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .width(1.dp)
                            .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        SectionLabel("MACHINE")
                        MachinePage(readout, glance.alpha)
                    }
                }
            } else {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = PAGE_PAD_DP.dp),
                ) {
                    SectionLabel("USAGE")
                    UsagePage(readout, glance.alpha, nowSec)
                    Spacer(Modifier.height(8.dp))
                    SectionLabel("MACHINE")
                    MachinePage(readout, glance.alpha)
                }
            }
            UsageFooterActions(
                readout = readout,
                nowSec = nowSec,
                onRefreshUsage = onRefreshUsage,
                onSwitchAgyAccount = onSwitchAgyAccount,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(end = 8.dp)
                    .defaultMinSize(minHeight = FOOTER_HEIGHT_DP.dp),
            )
        }
    }
}

/** Nhãn mục của tab MACHINE — chữ mờ + hairline kéo hết bề ngang. */
@Composable
private fun SectionLabel(text: String) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChuText(text, style = type.labelSmall.copy(letterSpacing = 0.6.sp), color = colors.textMuted)
        Box(Modifier.weight(1f).height(1.dp).background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)))
    }
}

/** Chưa có số lúc vừa mở tab MACHINE: ghi rõ lỗi/retry hoặc đang chờ thay vì màn trống. */
@Composable
private fun MachinePagePlaceholder(error: String?, onRetry: () -> Unit, modifier: Modifier) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Box(modifier.fillMaxSize().background(colors.background), contentAlignment = Alignment.Center) {
        if (!error.isNullOrBlank()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(24.dp),
            ) {
                ChuText(error, style = type.bodySmall, color = colors.error, maxLines = 3, overflow = TextOverflow.Ellipsis)
                KohiCompactAction("RETRY", onClick = onRetry, minHeight = 36.dp)
            }
        } else {
            ChuText("LOADING MACHINE…", style = type.label, color = colors.textMuted)
        }
    }
}

/** Hàng gạch cùng cỡ với dải thật, đồng bộ theo stripCells để không nhảy nhãn khi số về. */
@Composable
private fun PreviewPlaceholder(cells: List<String>, modifier: Modifier) {
    val colors = ChuColors.current
    Row(
        modifier = modifier.fillMaxWidth().background(colors.background)
            .drawBehind {
                val stroke = 1.dp.toPx()
                drawLine(
                    colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                    Offset(0f, stroke / 2),
                    Offset(size.width, stroke / 2),
                    stroke,
                )
            }
            .defaultMinSize(minHeight = 30.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(2.dp).height(30.dp))
        for (id in cells.ifEmpty { StripCells.DEFAULT }) Cell(StripCells.label(id), "—", colors.textMuted, 0.6f)
    }
}

@Composable
private fun Cell(label: String, value: String, valueColor: Color, alpha: Float) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        ChuText(label, style = type.labelSmall, color = colors.textMuted.copy(alpha = alpha))
        ChuText(
            value,
            style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = valueColor.copy(alpha = alpha),
        )
    }
}

@Composable
private fun UsageFooterActions(
    readout: MachineReadout,
    nowSec: Long,
    onRefreshUsage: () -> Unit,
    onSwitchAgyAccount: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val s = readout.snapshot
    val agy = s.agy
    val configuredAccs = agy?.accounts?.filter { it.configured } ?: emptyList()
    val curAcc = configuredAccs.firstOrNull { it.id == agy?.current }
    val switchTo = betterAgyAccount(configuredAccs, curAcc)

    val qts = readout.snapshot.claude?.dataTs ?: 0L
    val qAge = if (qts > 0) (nowSec - qts).coerceAtLeast(0L) else -1L
    var refreshTapped by remember { mutableStateOf(false) }
    var switchTapped by remember { mutableStateOf(false) }

    LaunchedEffect(refreshTapped) {
        if (refreshTapped) {
            kotlinx.coroutines.delay(6000)
            refreshTapped = false
        }
    }
    LaunchedEffect(switchTapped) {
        if (switchTapped) {
            kotlinx.coroutines.delay(3000)
            switchTapped = false
        }
    }

    val monoStyle = type.labelSmall.copy(
        fontFeatureSettings = "tnum",
        fontSize = 11.sp,
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (curAcc != null || switchTo != null) {
            when {
                switchTapped -> ChuText("switching…", style = monoStyle, color = colors.accent)
                switchTo != null -> {
                    val pct = switchTo.effectivePct?.toInt()
                    ChuText(
                        text = if (pct != null && pct >= 0) "→ ${switchTo.id} $pct%" else "→ ${switchTo.id}",
                        style = monoStyle,
                        color = colors.accent,
                        modifier = Modifier
                            .noRippleClickable {
                                switchTapped = true
                                onSwitchAgyAccount(switchTo.id)
                            }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                    )
                }
                else -> ChuText("${curAcc?.id ?: ""} ✓", style = monoStyle, color = colors.textMuted)
            }
            ChuText("·", style = monoStyle, color = colors.border)
        }

        ChuText(
            text = if (refreshTapped) "refreshing…" else "${quotaAge(qAge)} ⟳",
            style = monoStyle,
            color = colors.accent,
            modifier = Modifier
                .noRippleClickable(enabled = !refreshTapped) {
                    refreshTapped = true
                    onRefreshUsage()
                }
                .padding(horizontal = 8.dp, vertical = 9.dp),
        )
    }
}

/**
 * Tài khoản agy đáng chuyển sang, hoặc null nếu tài khoản hiện tại đã tốt nhất (hoặc chưa
 * có gì để so). "Tốt hơn" = quota khả dụng ([AgyAccount.effectivePct], cửa sổ thắt nút giữa
 * 5h và tuần) cao hơn hiện tại ít nhất [minGainPct] điểm — đổi tài khoản là reload phiên, không
 * đáng vì vài phần trăm. Không có tài khoản hiện tại thì lấy tài khoản khả dụng nhất.
 */
internal fun betterAgyAccount(configured: List<AgyAccount>, current: AgyAccount?, minGainPct: Double = 5.0): AgyAccount? {
    val best = configured.filter { it.effectivePct != null }.maxByOrNull { it.effectivePct!! } ?: return null
    if (current == null) return best
    if (best.id == current.id) return null
    val cur = current.effectivePct ?: -1.0
    return if (best.effectivePct!! >= cur + minGainPct) best else null
}

@Composable
private fun rowStyle() = ChuTypography.current.labelSmall.copy(
    fontFeatureSettings = "tnum",
    fontSize = PANEL_TEXT_SP.sp, lineHeight = (PANEL_TEXT_SP * 1.45f).sp)

@Composable
private fun MachinePage(readout: MachineReadout, alpha: Float) {
    val colors = ChuColors.current
    val s = readout.snapshot
    BlockBar("CPU", readout.cpuPct?.div(100.0), pct(readout.cpuPct), colors.accentSecondary,
        tail = s.tempCpu?.let { "$it°C" } ?: "", alpha = alpha, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(), fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
    BlockBar("RAM", s.memPct / 100.0, pct(s.memPct), colors.accent,
        tail = "${g(s.memUsedKb)}/${g(s.memTotalKb)}G", alpha = alpha, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(), fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
    s.gpu?.let {
        BlockBar("GPU", it.util / 100.0, "${it.util}%", colors.success, tail = "${it.temp}°C", alpha = alpha, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(), fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
        BlockBar("VRAM", it.memPct / 100.0, pct(it.memPct), colors.success,
            tail = "${gMb(it.memUsedMb)}/${gMb(it.memTotalMb)}G", alpha = alpha, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(), fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
    }
    BlockBar("DSK", s.diskPct / 100.0, pct(s.diskPct), colors.warning,
        tail = "${g(s.diskUsedKb)}/${g(s.diskTotalKb)}G", alpha = alpha, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(), fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
    val load = s.load.firstOrNull() ?: 0.0
    BlockBar("LOAD", load / s.ncpu.coerceAtLeast(1), String.format(Locale.US, "%.2f", load),
        colors.accentSecondary, tail = "${s.ncpu} core", alpha = alpha, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(), fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
    readout.topRam.take(2).forEach { p ->
        Row(rowMod().fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            ChuText(
                p.comm,
                style = rowStyle(),
                color = colors.textSecondary.copy(alpha = alpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ChuText("${g(p.rssKb)}G ×${p.n}", style = rowStyle().copy(textAlign = TextAlign.End),
                color = colors.textMuted.copy(alpha = alpha), maxLines = 1,
                modifier = Modifier.width(PANEL_RIGHT_W.dp))
        }
    }
}

@Composable
private fun UsagePage(readout: MachineReadout, alpha: Float, nowSec: Long) {
    val colors = ChuColors.current
    val s = readout.snapshot
    if (s.claude == null && s.agy == null && s.opencode == null) {
        ChuText("Loading quota…", style = rowStyle(), color = colors.textMuted)
        return
    }
    s.claude?.session?.let {
        val left = 100 - it.usedPct
        BlockBar("cl·5h", left / 100.0, "$left%", leftColor(left, colors),
            tail = resetIn(it.resetsEpoch, it.resetsAt ?: "", nowSec),
            alpha = alpha, labelColor = colors.accent, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(),
            fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
    }
    s.claude?.week?.let {
        val left = 100 - it.usedPct
        BlockBar("cl·1w", left / 100.0, "$left%", leftColor(left, colors),
            tail = resetIn(it.resetsEpoch, it.resetsAt ?: "", nowSec),
            alpha = alpha, labelColor = colors.accent, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(),
            fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
    }
    s.agy?.accounts?.filter { it.configured }?.forEach { a ->
        val num = a.id.removePrefix("acc")
        val mark = if (a.id == s.agy?.current) "▸" else " "
        a.pct5h?.let { pct5h ->
            BlockBar("${mark}agy$num·5h",
                pct5h / 100.0, "${pct5h.toInt()}%", leftColor(pct5h.toInt(), colors),
                tail = resetIn(a.reset5h, "", nowSec),
                alpha = alpha, labelColor = colors.success, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(),
                fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
        }
        a.pctWeek?.let { pctWeek ->
            BlockBar("${mark}agy$num·1w",
                pctWeek / 100.0, "${pctWeek.toInt()}%", leftColor(pctWeek.toInt(), colors),
                tail = resetIn(a.resetWeek, "", nowSec),
                alpha = alpha, labelColor = colors.success, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(),
                fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
        }
    }
    s.opencode?.takeIf { it.ok }?.let { oc ->
        listOf("oc·5h" to oc.rolling, "oc·1w" to oc.weekly).forEach { (name, w) ->
            w?.let {
                val left = (100 - it.usedPct).toInt()
                BlockBar(name, left / 100.0, "$left%", leftColor(left, colors),
                    tail = resetIn(it.resetsEpoch, it.resetsAt ?: "", nowSec),
                    alpha = alpha, labelColor = colors.accentSecondary, labelWidth = PANEL_LABEL_W, reserveTail = true, modifier = rowMod(),
                    fontSize = PANEL_BAR_SP, textSize = PANEL_TEXT_SP)
            }
        }
    }
}

/** Chiều cao MỖI hàng, khoá cứng qua [rowMod] — không còn "xấp xỉ" (13/9). */
// Chữ 13sp / bar 11sp / hàng 22dp — to hơn bản đầu ~20% (user chốt 3/9).
private const val ROW_HEIGHT_DP = 22
/** Đệm dọc quanh bảng trong tab MACHINE. */
private const val PAGE_PAD_DP = 6
/** Chân trang (nút làm mới / chuyển acc): vùng chạm tối thiểu 36dp. */
private const val FOOTER_HEIGHT_DP = 36
/** Cột số + đuôi của BlockBar, tính cả hai khoảng đệm: 6 + 46 + 4 + 92. */
private const val PANEL_RIGHT_W = 6 + 46 + 4 + 92

private fun rowMod(): Modifier = Modifier.height(ROW_HEIGHT_DP.dp)
private const val PANEL_TEXT_SP = 13
private const val PANEL_BAR_SP = 11
/** Đủ cho nhãn dài nhất "▸agy1·5h" / "▸agy1·1w" (8 ô monospace ở 13sp). */
private const val PANEL_LABEL_W = 64

private fun resetIn(epoch: Long?, fallback: String, nowSec: Long): String {
    if (epoch == null) return fallback
    val left = epoch - nowSec
    if (left <= 0) return "↺ now"
    val d = left / 86400
    val h = (left % 86400) / 3600
    val m = (left % 3600) / 60
    return when {
        d > 0 -> "↺${d}d${h}h"
        h > 0 -> "↺${h}h${m}m"
        else -> "↺${m}m"
    }
}

/** Tuổi của số quota, chữ ngắn để nằm gọn cạnh nút ⟳. */
private fun quotaAge(s: Long): String = when {
    s < 0 -> "no data"
    s < 90 -> "${s}s"
    s < 5400 -> "${s / 60}m"
    else -> "${s / 3600}h"
}

private fun pct(v: Double?): String = v?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—"


private fun gMb(mb: Long): String = String.format(Locale.US, "%.1f", mb / 1024.0)

/** Màu cho bốn số trên dải thu gọn. */
private fun tone(v: Double, warn: Double, crit: Double, c: com.jossephus.chuchu.ui.theme.ChuColorPalette): Color =
    when {
        v >= crit -> c.error
        v >= warn -> c.warning
        else -> c.textPrimary
    }

/** Thang màu chung cho MỌI dòng USAGE: càng CÒN ÍT càng gắt. */
private fun leftColor(leftPct: Int, c: com.jossephus.chuchu.ui.theme.ChuColorPalette): Color = when {
    leftPct <= 10 -> c.error
    leftPct <= 30 -> c.warning
    else -> c.accent
}

/** Như [leftColor] nhưng cho bốn số trên dải thu gọn (chữ, không phải thanh). */
private fun leftTone(leftPct: Double, c: com.jossephus.chuchu.ui.theme.ChuColorPalette): Color = when {
    leftPct <= 10 -> c.error
    leftPct <= 30 -> c.warning
    else -> c.textPrimary
}

/** ≥100 thì bỏ phần thập phân — "95.1/467.7G" vừa khít, "95.1/1024.3G" thì không. */
private fun g(kb: Long): String {
    val v = kb / 1048576.0
    return if (v >= 100) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)
}
private fun age(s: Long): String = when {
    s < 60 -> "${s}s"
    s < 3600 -> "${s / 60}m ago"
    else -> "${s / 3600}h ago"
}

