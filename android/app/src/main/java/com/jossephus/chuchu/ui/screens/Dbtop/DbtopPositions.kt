package com.jossephus.chuchu.ui.screens.Dbtop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.data.model.dbtop.DappRow
import com.jossephus.chuchu.data.model.dbtop.DbtopState
import com.jossephus.chuchu.data.model.dbtop.DeFiFormatter
import com.jossephus.chuchu.data.model.dbtop.OptionDetail
import com.jossephus.chuchu.data.model.dbtop.HealthRisk
import com.jossephus.chuchu.data.model.dbtop.healthRisk
import com.jossephus.chuchu.data.model.dbtop.TokenPosition
import com.jossephus.chuchu.ui.components.ChuCard
import com.jossephus.chuchu.ui.components.BlockBarLine
import com.jossephus.chuchu.ui.components.BlockSegmentBar
import kotlin.math.roundToInt
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.DAYS_PER_MONTH
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.KohiSelectableRow
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import java.util.Locale

/** Vị thế dưới ngưỡng này bị ẩn khỏi danh sách POS (user 4/10: đỡ rác).
 *  Display-only — tổng/risk phía state vẫn tính đủ mọi vị thế. */
internal const val MIN_POSITION_USD = 10.0

/** Lọc hiển thị: giữ vị thế có vốn >= [MIN_POSITION_USD] (đúng ngưỡng = giữ). */
internal fun visiblePositions(rows: List<DappRow>): List<DappRow> =
    rows.filter { it.cap >= MIN_POSITION_USD }

@Composable
internal fun PositionsView(
    rows: List<DappRow>,
    selectedKey: String?,
    showYield: Boolean,
    nowSec: Long,
    wallet: Double,
    onSelect: (DappRow) -> Unit,
) {
    if (rows.isEmpty()) {
        DashboardEmpty("NO POSITIONS")
        return
    }
    // Lớn trước nhỏ sau (29/9 user): vị thế xếp theo vốn giảm dần, ví nằm CUỐI.
    // 4/10: ẩn vị thế < $10 cho đỡ rác (ví vàng vẫn hiện).
    val ordered = remember(rows) { visiblePositions(rows).sortedByDescending { it.cap } }
    // 30/9 review: cặp sinh đôi giống hệt (cùng positionKey) đánh số thứ tự để key
    // list duy nhất mà selection theo positionKey vẫn dính cả cặp như cũ.
    val itemKeys = remember(ordered) {
        val seen = mutableMapOf<String, Int>()
        ordered.map { r ->
            val k = r.positionKey()
            val n = seen.getOrDefault(k, 0)
            seen[k] = n + 1
            if (n == 0) k else "$k#$n"
        }
    }
    // 17/10 (user: "các box khớp lề, đừng lởm chởm"): list inset 10dp NGANG = cùng
    // lưới với card summary (trên) và card insights (cột phải) — các mép hộp thẳng
    // hàng, hết kiểu hàng full-bleed chạm cạnh màn trong khi card bên phải lơ lửng.
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 10.dp),
    ) {
        items(ordered.size, key = { itemKeys[it] }) { index ->
            val row = ordered[index]
            DappPositionRow(
                row = row,
                selected = selectedKey == row.positionKey(),
                showYield = showYield && (row.expiry == null || row.expiry > nowSec),
                nowSec = nowSec,
                onClick = { onSelect(row) },
            )
        }
        // WALLET · IDLE nằm cuối danh sách vị trí (user chốt 30/9): tiền chưa
        // triển khai là một "vị trí" thật, nhưng không chọn/xem detail được.
        item(key = "wallet") {
            WalletIdleRow(wallet = wallet)
        }
    }
}

@Composable
private fun WalletIdleRow(wallet: Double) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // User chot 27/9 (ban A): dung CHUNG khuon KohiSelectableRow voi cac hang vi
    // the — rail 3dp + border + divider => cao dung 46dp, thang cot tuyet doi,
    // chi khac: khong bam duoc (onClick = null), glyph ◆ accent, va dong phu
    // la metric cua vi (0 do moi truong hop khac cung hien dang "+$X/D · Y% APR").
    // So dung formatUsdCompact va KHONG an theo nut NET WORTH (USD->VND->AN):
    // danh sach vi tri luon USD (luat 27/8), truoc day rieng Wallet doi theo nut.
    KohiSelectableRow(
        selected = false,
        tone = colors.accent,
        onClick = null,
        // 17/10: 13dp = rail 3 + chân chữ 10 — thẳng cột với card summary (10+1+12).
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 6.dp),
    ) {
        ChuText("◆", style = type.labelSmall, color = colors.accent)
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            ChuText(
                "Wallet",
                style = type.label,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 27/10: ví là tiền nhàn rỗi — "+$0.00/D · 0.0% APR" chỉ là hai số 0 vô nghĩa.
            ChuText(
                "idle",
                style = type.labelSmall,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        ChuText(
            DeFiFormatter.formatUsdCompact(wallet),
            style = type.label.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DappPositionRow(
    row: DappRow,
    selected: Boolean,
    showYield: Boolean,
    nowSec: Long,
    onClick: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val option = row.detail?.option != null || row.expiry != null
    val lending = row.health != null || row.debt != null
    val glyph = when {
        option -> "◈"
        lending -> "⬡"
        row.proto.contains("balancer", true) -> "⟡"
        else -> "◆"
    }
    val risk = healthRisk(row.health)
    val tone = when (risk) {
        HealthRisk.Critical -> colors.error
        HealthRisk.Warning -> colors.warning
        HealthRisk.Safe -> colors.success
        null -> when {
            option -> colors.warning
            lending -> colors.accentSecondary
            else -> colors.accent
        }
    }
    // So cu the nam O DAY vi thanh do gio la fill nen row (am hieu, khong
    // phai do thi chinh xac) — user chot 27/8.
    val metrics = remember(row, showYield, nowSec) {
        buildList {
            row.detail?.option?.let { opt ->
                val expiry = opt.expiry ?: 0L
                val daysLeft = if (expiry > nowSec) (expiry - nowSec) / 86400.0 else 0.0
                add(if (daysLeft > 0) String.format(Locale.US, "%.1fD LEFT", daysLeft) else "EXPIRED")
            }
            row.health?.takeIf { it > 0 }?.let { add("HF ${String.format(Locale.US, "%.2fx", it)}") }
            row.liqDrop?.takeIf { it > 0 && row.health != null }?.let {
                add(String.format(Locale.US, "-%.0f%% LIQ", it))
            }
            if (showYield && row.perday > 0) add("+${DeFiFormatter.formatUsd(row.perday)}/D")
            // Hàng lending đã có HF + LIQ + yield/ngày — thêm APR là tràn và bị cắt "· 2…"
            // trên màn 360dp (render thật 27/10). APR vẫn có trong panel chi tiết.
            if (showYield && row.apr != null && row.apr > 0 && !lending) add("${DeFiFormatter.formatPercent(row.apr, false)} APR")
            // Không có số nào: trước đây rơi về tên giao thức viết hoa ("Solana · USDC" /
            // "SOLANA") — lặp đúng chữ ngay trên. Nói thẳng là vị thế này không sinh lời.
            // Dữ liệu quá hạn (showYield = false) thì KHÔNG biết có lời hay không — "—".
        }.joinToString(" · ").ifBlank { if (showYield) "no yield" else "—" }
    }
    // Fill nen row: health uu tien (rui ro truoc), khong thi tien trinh option.
    val health = row.health
    val rowFill: Pair<Float, Color>? = when {
        // Độ RỘNG fill = health headroom (HF - 1.0), không phải full-row status:
        // HF 1.09 chỉ một mẩu đỏ, 1.20 nửa hàng cam, >=2 phủ xanh. Giữ nguyên
        // ngôn ngữ thị giác này — user chốt 27/8.
        health != null && health > 0 -> {
            val tier = when (risk) {
                HealthRisk.Critical -> colors.error
                HealthRisk.Warning -> colors.warning
                else -> colors.success
            }
            ((health - 1.0).toFloat().coerceIn(0f, 1f)) to tier
        }
        row.detail?.option != null ->
            optionElapsedFraction(row.detail.option, nowSec) to colors.warning
        else -> null
    }

    KohiSelectableRow(
        selected = selected,
        tone = tone,
        onClick = onClick,
        // 17/10: 13dp = rail 3 + chân chữ 10 — thẳng cột với card summary trên
        // (10 outer + 1 border + 12 inner = 23dp của mọi dòng dữ liệu dashboard).
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 6.dp),
        fillFraction = rowFill?.first,
        fillColor = rowFill?.second,
    ) {
        ChuText(glyph, style = type.labelSmall, color = tone)
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            ChuText(
                row.name,
                style = type.label.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ChuText(
                metrics,
                style = type.labelSmall,
                color = when (risk) {
                    HealthRisk.Critical, HealthRisk.Warning -> tone
                    else -> colors.textMuted
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        ChuText(
            DeFiFormatter.formatUsdCompact(row.cap),
            style = type.label.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Phan tram ky han da troi qua cua option (0..1) — dung chung row fill va bar detail. */
internal fun optionElapsedFraction(option: OptionDetail, nowSec: Long): Float {
    val expiry = option.expiry ?: 0L
    val sold = option.sold ?: 0L
    val totalSec = if (sold in 1 until expiry) (expiry - sold).toDouble() else (option.dte ?: 0.0) * 86400.0
    val elapsedSec = if (sold > 0 && totalSec > 0) (nowSec - sold).toDouble().coerceIn(0.0, totalSec) else 0.0
    return if (totalSec > 0) (elapsedSec / totalSec).toFloat().coerceIn(0f, 1f) else 0f
}

@Composable
internal fun OptionProgressBar(
    option: OptionDetail,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    nowSec: Long = System.currentTimeMillis() / 1000L,
    // Detail pane truyen bodySmall (12sp) cho khop ramp cua no; list/row
    // dung mac dinh labelSmall (11sp).
    labelStyle: TextStyle = ChuTypography.current.labelSmall,
) {
    val colors = ChuColors.current

    val expiry = option.expiry ?: 0L
    // option.dte trong state.json la TONG KY HAN cua option (expiry - sold),
    // KHONG phai so ngay con lai — tung bi do thang vao "D LEFT" nen option
    // con 2 ngay van hien 13.9D. Ngay con lai LUON tinh tu expiry vs now;
    // dte chi con la fallback cho tong ky han khi thieu sold.
    val daysLeft = if (expiry > nowSec) (expiry - nowSec) / 86400.0 else 0.0
    val sold = option.sold ?: 0L

    val totalSec = if (sold in 1 until expiry) (expiry - sold).toDouble() else (option.dte ?: 0.0) * 86400.0
    val elapsedSec = if (sold > 0 && totalSec > 0) (nowSec - sold).toDouble().coerceIn(0.0, totalSec) else 0.0
    val progressPct = if (totalSec > 0) (elapsedSec / totalSec).toFloat().coerceIn(0f, 1f) else 0f

    val prem = option.prem ?: 0.0
    val harvestedPrem = prem * progressPct.toDouble()

    // Safety buffer: khoang cach spot toi strike. KHONG hien "ITM lo $X" nua
    // (user chot 26/8): ban covered call/put co the chap luon itmUsd > 0 ma
    // khong co khoan lo hien thuc nao — premium da thu, giao hang tai strike
    // la ket qua tinh truoc. Chi khi nao co so LO THAT tu server thi moi
    // duoc phep hien lai.
    val spotPx = option.underlying?.px ?: 0.0
    val strikePx = option.strike ?: 0.0
    val isPut = option.type.equals("Put", ignoreCase = true)
    val bufferPct = if (spotPx > 0 && strikePx > 0) {
        if (isPut) ((spotPx - strikePx) / spotPx) * 100.0
        else ((strikePx - spotPx) / strikePx) * 100.0
    } else 0.0

    val barColor = if (daysLeft <= 1.0) colors.warning else colors.accent

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (compact) 3.dp else 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChuText(
                text = "${(progressPct * 100).toInt()}% ELAPSED",
                style = labelStyle.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                color = barColor,
            )
            ChuText(
                text = if (daysLeft > 0) String.format(Locale.US, "%.1fD LEFT", daysLeft) else "EXPIRED",
                style = labelStyle.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                color = if (daysLeft <= 1.0) colors.warning else colors.textSecondary,
            )
        }

        // Thanh ký tự khối, cùng ngôn ngữ với dải máy bên Queue (user chốt 3/9).
        BlockBarLine(progressPct.toDouble(), barColor, fontSize = if (compact) 8 else 9)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChuText(
                text = if (prem > 0) "+${DeFiFormatter.formatUsd(harvestedPrem)} / ${DeFiFormatter.formatUsd(prem)}" else "THETA DECAY",
                style = labelStyle.copy(fontFeatureSettings = "tnum"),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )

            // Badge buffer CHI o dang compact (row list): trong detail pane
            // MoneynessGauge da noi dieu nay roi — hien ca hai la trung lap.
            if (compact && bufferPct > 0) {
                ChuText(
                    text = "BUFFER +${String.format(Locale.US, "%.1f%%", bufferPct)}",
                    style = labelStyle.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                    color = colors.accentSecondary,
                )
            }
        }
    }
}

/**
 * Thanh health truc quan cho vi the lending, cung ngon ngu voi
 * OptionProgressBar: HF 1.0 = thanh ly (thanh can), HF >= 2.0 = day thanh.
 * Mau theo nguong that cua qd/dbtop: <1.15 do, <1.25 cam, con lai xanh.
 */
@Composable
internal fun LendingHealthBar(
    health: Double,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    liqDrop: Double? = null,
    labelStyle: TextStyle = ChuTypography.current.labelSmall,
) {
    val colors = ChuColors.current

    val fillPct = ((health - 1.0).toFloat()).coerceIn(0f, 1f)
    val tone = when (healthRisk(health)) {
        HealthRisk.Critical -> colors.error
        HealthRisk.Warning -> colors.warning
        else -> colors.success
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (compact) 3.dp else 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChuText(
                text = "HF ${String.format(Locale.US, "%.2fx", health)}",
                style = labelStyle.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                color = tone,
            )
            if (liqDrop != null && liqDrop > 0) {
                ChuText(
                    text = String.format(Locale.US, "-%.1f%% TO LIQ", liqDrop),
                    style = labelStyle.copy(fontFeatureSettings = "tnum"),
                    color = colors.textSecondary,
                )
            }
        }

        BlockBarLine(fillPct.toDouble(), tone, fontSize = if (compact) 8 else 9)
    }
}

/**
 * Detail pane kieu "the spec TUI" (de xuat 26/8, user duyet): label trai ngan
 * gon, gia tri phai mono thang cot, chia section RISK / YIELD / OPTION /
 * TOKENS, kem thanh co cau von va thuoc moneyness.
 *
 * Ramp chu 28/8 (review 3 mat, user giao toan quyen) — thay phep nhan 1.2x
 * tung de moi thu cung 13.2sp lem nhem: so NGUYEN theo thang chung cua app,
 * label 12 / gia tri 14 SemiBold / ten 16 Bold / section 11. Gia tri va label
 * dung CUNG font theme (bo ep FontFamily.Monospace — tron 2 font mono khac
 * nhau tren 1 dong la ly do "font xau"). Ky luat man hep: label <= 8 ky tu,
 * so dang compact, gia tri 1 dong cat "…" — khong wrap.
 */
@Composable
internal fun PositionDetailPane(
    row: DappRow,
    showYield: Boolean,
    onClose: () -> Unit,
    maxHeight: androidx.compose.ui.unit.Dp = 280.dp,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // Màu theo LOẠI (COLL/SUP/BOR/RWD) như cũ, nhưng token thứ 2, 3… cùng loại nhạt dần — trước đây
    // PONS và USDG cùng vàng nên dính thành một khối, không soi được tỷ lệ (user chốt phương án A 24/9).
    fun shade(base: Color, i: Int) = base.copy(alpha = base.alpha * TOKEN_SHADES[minOf(i, TOKEN_SHADES.lastIndex)])
    val tokens = buildList {
        row.detail?.collateral?.forEachIndexed { i, t -> add(Triple("COLL", shade(colors.accentSecondary, i), t)) }
        row.detail?.supply?.forEachIndexed { i, t -> add(Triple("SUP", shade(colors.accent, i), t)) }
        row.detail?.borrow?.forEachIndexed { i, t -> add(Triple("BOR", shade(colors.error, i), t)) }
        row.detail?.reward?.forEachIndexed { i, t -> add(Triple("RWD", shade(colors.success, i), t)) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .background(colors.surface)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                ChuText(
                    row.name.uppercase(),
                    style = type.title.copy(fontWeight = FontWeight.Bold),
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ChuText(
                    "${row.proto.ifBlank { "—" }.uppercase()} · ${DeFiFormatter.formatUsdCompact(row.cap)}",
                    style = type.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            KohiCompactAction(label = "CLOSE", onClick = onClose)
        }

        val hasRisk = row.health != null || row.debt != null || row.liqAt != null
        if (hasRisk) {
            DetailSection("RISK")
            row.health?.takeIf { it > 0.0 }?.let { hf ->
                LendingHealthBar(health = hf, liqDrop = row.liqDrop, labelStyle = type.bodySmall)
            }
            if (row.liqAt != null && row.liqAt > 0) {
                SpecRow(
                    label = "LIQ",
                    value = "${DeFiFormatter.formatTokenPrice(row.liqAt)} (${row.liqBase ?: "ASSET"})",
                    valueColor = when (healthRisk(row.health)) {
                        HealthRisk.Critical -> colors.error
                        HealthRisk.Warning -> colors.warning
                        else -> colors.textPrimary
                    },
                )
            }
            row.debt?.takeIf { it > 0 }?.let { SpecRow("DEBT", DeFiFormatter.formatUsd(it), colors.error) }
            row.coll?.takeIf { it > 0 }?.let { SpecRow("COLL", DeFiFormatter.formatUsd(it)) }
        }

        DetailSection("YIELD")
        if (showYield && row.perday > 0) {
            SpecRow("PER DAY", "+${DeFiFormatter.formatUsd(row.perday)}", colors.success)
        }
        if (showYield && row.apr != null) {
            SpecRow("APR", DeFiFormatter.formatPercent(row.apr, false))
        }
        if (!showYield && (row.perday != 0.0 || row.apr != null)) {
            SpecRow("YIELD", "HIDDEN (SCAN OFFLINE)", colors.textSecondary)
        }
        row.detail?.asLendingBreakdown()?.let { bd ->
            // Tung thanh phan mot dong rieng: chuoi MIX gop (~50 ky tu) la
            // dong duy nhat trong pane tung wrap roi bi cat lem (28/8).
            if (bd.stake != 0.0) SpecRow("STAKE", DeFiFormatter.formatPercent(bd.stake, false))
            if (bd.dust != 0.0) {
                // KEEP chỉ có nghĩa khi bị cắt (Neverland 50%); thưởng đo thẳng (Morpho/Merkl,
                // keep = 1) thì ẩn — user chốt 25/9.
                val keepTxt = if (bd.keep < 0.999) " · KEEP ${(bd.keep * 100).toInt()}%" else ""
                SpecRow(bd.reward_sym, "${DeFiFormatter.formatPercent(bd.dust, false)}$keepTxt")
            }
            if (bd.borrow_base != 0.0) {
                SpecRow("BORROW", "-${DeFiFormatter.formatPercent(Math.abs(bd.borrow_base), false)}", colors.error)
            }
        }

        row.detail?.option?.let { option ->
            DetailSection("OPTION")
            SpecRow("TYPE", option.type.uppercase(), colors.warning)
            option.strike?.let { SpecRow("STRIKE", DeFiFormatter.formatTokenPrice(it)) }
            option.prem?.let { SpecRow("PREM", "+${DeFiFormatter.formatUsd(it)}", colors.success) }
            MoneynessGauge(option)
            OptionProgressBar(option = option, compact = false, labelStyle = type.bodySmall)
        }

        if (tokens.isNotEmpty()) {
            // Nợ KHÔNG nằm chung thanh với tài sản: trước đây BOR là một đoạn đỏ trong
            // cùng thanh COLL/SUP nên đọc như "một phần của supply". Giờ tài sản một
            // thanh, nợ một thanh RIÊNG ngay dưới, cùng THANG (đầy thanh = tổng tài sản)
            // — độ dài nói thẳng nợ bằng bao nhiêu phần supply (user chốt 4/9).
            val assets = tokens.filter { it.first != "BOR" }
            val debts = tokens.filter { it.first == "BOR" }
            val assetUsd = assets.sumOf { Math.abs(it.third.usd) }
            val debtUsd = debts.sumOf { Math.abs(it.third.usd) }
            DetailSection("TOKENS")
            CompositionBar(assets.map { (_, color, t) -> color to Math.abs(t.usd) })
            assets.forEach { (kind, color, t) -> TokenRow(kind, color, t, sharePct(t.usd, assetUsd)) }
            if (debts.isNotEmpty()) {
                val pct = if (assetUsd > 0) (debtUsd / assetUsd * 100).roundToInt() else null
                DetailSection(if (pct != null) "BORROW · $pct% OF SUPPLY" else "BORROW")
                BlockBarLine(
                    fraction = if (assetUsd > 0) debtUsd / assetUsd else null,
                    color = colors.error,
                    modifier = Modifier.fillMaxWidth(),
                )
                debts.forEach { (kind, color, t) -> TokenRow(kind, color, t, sharePct(t.usd, assetUsd)) }
            }
        }
        if (row.detail?.option == null && tokens.isEmpty() && row.detail?.breakdown == null) {
            ChuText(
                "BREAKDOWN UNAVAILABLE IN THIS SNAPSHOT",
                style = type.bodySmall,
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Tieu de section gon: chu nho + duong ke keo het hang. */
@Composable
internal fun DetailSection(label: String) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChuText(
            label,
            // Section lui lai bang CO NHO + gian ky tu, khong tranh cham voi
            // gia tri (truoc day cung 13.2sp voi moi thu).
            style = type.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
            color = colors.textSecondary,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                // border tren surface chi ~1.27:1, nhan them alpha hairline la
                // tang hinh (do 28/8) — lay xam cua chu lam duong ke thay.
                .background(colors.textMuted.copy(alpha = 0.4f)),
        )
    }
}

/**
 * Hang spec 2 cot: label 12 thuong / gia tri 14 SemiBold cung font theme.
 * Gia tri LUON 1 dong cat "…" — bang spec khong duoc wrap (28/8); cot label
 * 72dp (92dp cu du thua ~37dp, chinh la thu doat cho khien gia tri gay dong).
 */
@Composable
internal fun SpecRow(
    label: String,
    value: String,
    valueColor: Color? = null,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ChuText(
            label,
            style = type.bodySmall,
            color = colors.textSecondary,
            maxLines = 1,
            modifier = Modifier.width(72.dp),
        )
        ChuText(
            value,
            style = type.body.copy(
                fontWeight = FontWeight.SemiBold,
                lineHeight = 18.sp,
                textAlign = TextAlign.End,
            ),
            color = valueColor ?: colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Thanh co cau von: moi mau mot phan doan theo ti trong USD — nhin mot giay
 * biet vi the nang o dau (COLL lam / SUP vang / BOR do / RWD xanh).
 */
@Composable
private fun CompositionBar(segments: List<Pair<Color, Double>>) {
    val total = segments.sumOf { it.second }
    if (total <= 0.0) return
    BlockSegmentBar(segments, modifier = Modifier.fillMaxWidth(), gap = 2.dp)
}

/**
 * Thuoc moneyness: khoang dem tu SPOT ve STRIKE. Day thanh = dem >= 30%,
 * can thanh = cham strike. KHONG hien so lo ITM (user chot 26/8).
 */
@Composable
private fun MoneynessGauge(option: OptionDetail) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val spot = option.underlying?.px ?: return
    val strike = option.strike ?: return
    if (spot <= 0 || strike <= 0) return
    val isPut = option.type.equals("Put", ignoreCase = true)
    val bufferPct = if (isPut) ((spot - strike) / spot) * 100.0 else ((strike - spot) / strike) * 100.0
    val fill = (bufferPct / 30.0).toFloat().coerceIn(0f, 1f)
    val tone = when {
        bufferPct <= 5.0 -> colors.warning
        else -> colors.success
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // 3 cot trong so + ellipsis: SpaceBetween voi chu to tung lam
            // ba nhan va cham nhau khi gia dai (bug 27/8). 12sp du cho
            // "STRIKE $79,475.57" trong cot ben tren man 360dp.
            val gaugeStyle = type.bodySmall
            ChuText(
                "STRIKE ${DeFiFormatter.formatTokenPrice(strike)}",
                style = gaugeStyle,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ChuText(
                if (bufferPct > 0) "+${String.format(Locale.US, "%.1f%%", bufferPct)}" else "AT STRIKE",
                style = gaugeStyle.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                color = tone,
                maxLines = 1,
                modifier = Modifier.weight(0.7f),
            )
            ChuText(
                "SPOT ${DeFiFormatter.formatTokenPrice(spot)}",
                style = gaugeStyle.copy(textAlign = TextAlign.End),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(colors.surfaceVariant, shape = RoundedCornerShape(2.dp)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = fill)
                    .fillMaxHeight()
                    .background(tone, shape = RoundedCornerShape(2.dp)),
            )
        }
    }
}

/** Hang token 3 cot: cham mau + loai + symbol | so luong | USD compact. */
@Composable
private fun TokenRow(kind: String, dotColor: Color, token: TokenPosition, pct: Int? = null) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText("●", style = type.labelSmall, color = dotColor)
        Spacer(Modifier.width(5.dp))
        ChuText(
            "$kind ${token.sym}",
            style = type.bodySmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (pct != null) {
            // Tỷ trọng trong tổng tài sản của vị thế — đọc tỷ lệ bằng số, khỏi ước bằng mắt.
            ChuText(
                "$pct%",
                style = type.bodySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                ),
                color = colors.textPrimary,
                maxLines = 1,
                modifier = Modifier.width(38.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        ChuText(
            formatAmountCompact(token.amt),
            style = type.bodySmall,
            color = colors.textSecondary,
            maxLines = 1,
        )
        Spacer(Modifier.width(10.dp))
        ChuText(
            DeFiFormatter.formatUsdCompact(token.usd),
            style = type.body.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
            maxLines = 1,
        )
    }
}

/** Độ đậm của token thứ 1, 2, 3+ cùng loại trong thanh TOKENS. */
private val TOKEN_SHADES = floatArrayOf(1f, 0.55f, 0.32f)

private fun sharePct(usd: Double, total: Double): Int? =
    if (total > 0) (Math.abs(usd) / total * 100).roundToInt() else null

/** So luong token gon cho man hep: 1.11M / 483.8k / 50,000 / 0.2000. */
private fun formatAmountCompact(amount: Double): String {
    val a = Math.abs(amount)
    return when {
        a >= 1_000_000 -> String.format(Locale.US, "%.2fM", amount / 1_000_000.0)
        a >= 10_000 -> String.format(Locale.US, "%.1fk", amount / 1_000.0)
        a >= 100 -> String.format(Locale.US, "%,.0f", amount)
        a >= 1 -> String.format(Locale.US, "%,.2f", amount)
        else -> String.format(Locale.US, "%.4f", amount)
    }
}

@Composable
internal fun YieldInsightPane(
    state: DbtopState,
    currentPerDay: Double?,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current

    val perday = currentPerDay ?: state.perday
    val monthlyProjectedRaw = state.mtd?.proj ?: (perday * DAYS_PER_MONTH)
    val monthlyProjected = if (monthlyProjectedRaw.isFinite() && !monthlyProjectedRaw.isNaN()) monthlyProjectedRaw else 0.0
    val mtdUsd = state.mtd?.usd
    val mtdDays = state.mtd?.days

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Card 1: 4 Chỉ số Lợi suất Cốt lõi (Grid 2x2 trong ChuCard)
        // 17/10: nội dung 12dp — chân chữ = pane 10 + border 1 + 12 = 23dp, thẳng
        // cột với card summary trên và hàng POS (cùng lưới số liệu dashboard).
        ChuCard(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 27/10: card này từng lặp hai số của KPI ngay trên (DAILY INCOME = YIELD/DAY,
                // AVG PORTFOLIO APR = GROSS APR). Chỉ giữ thứ KPI KHÔNG có: tháng này đã
                // kiếm bao nhiêu và cả tháng dự kiến bao nhiêu.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        ChuText(
                            if (mtdDays != null && mtdDays > 0) "THIS MONTH · ${String.format(Locale.US, "%.0fD", mtdDays)}" else "THIS MONTH",
                            style = typography.labelSmall,
                            color = colors.textMuted,
                        )
                        ChuText(
                            if (mtdUsd != null) "+${String.format(Locale.US, "$%,.2f", mtdUsd)}" else "—",
                            style = typography.title.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                            color = colors.success,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        ChuText("PROJECTED / MO", style = typography.labelSmall, color = colors.textMuted)
                        ChuText(
                            "~${String.format(Locale.US, "$%,.0f", monthlyProjected)}",
                            style = typography.title.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }

        // Card 2: Phân bổ Lợi suất theo Vị thế / Giao thức (Top Yield Contributors)
        val topYieldRows = remember(state.rows) {
            state.rows
                .filter { it.perday > 0 }
                .sortedByDescending { it.perday }
        }

        if (topYieldRows.isNotEmpty()) {
            ChuCard(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 17/10: 12dp nội dung — chân chữ 23dp thẳng cột với card trên.
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChuText(
                        "TOP YIELD CONTRIBUTORS",
                        style = typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.textSecondary,
                    )
                    topYieldRows.take(5).forEach { row ->
                        val sharePctRaw = if (perday > 0) (row.perday / perday) * 100.0 else 0.0
                        val sharePct = if (sharePctRaw.isFinite() && !sharePctRaw.isNaN()) sharePctRaw else 0.0
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                ChuText(
                                    row.name.ifBlank { row.proto },
                                    style = typography.body,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                // Tên đã có giao thức ("Morpho · USDG/wsNET") — bỏ "MORPHOBLUE ·"
                                // lặp lại, một nửa số chữ, khỏi gãy ba dòng.
                                ChuText(
                                    String.format(Locale.US, "%.0f%% of yield", sharePct),
                                    style = typography.labelSmall,
                                    color = colors.textMuted,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                ChuText(
                                    "+${String.format(Locale.US, "$%,.2f", row.perday)}/D",
                                    style = typography.body.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = colors.accent,
                                )
                                if (row.apr != null && row.apr > 0) {
                                    ChuText(
                                        String.format(Locale.US, "%.1f%% APR", row.apr),
                                        style = typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = colors.textMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Card 3: Thống kê & Tiến trình Option Lifecycle (Active Option Orders)
        val optionRows = remember(state.rows) {
            state.rows.filter { it.detail?.option != null }
        }
        val prem = state.prem
        val realized = state.realized

        if (optionRows.isNotEmpty() || prem != null || realized != null) {
            ChuCard(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChuText(
                            if (optionRows.isNotEmpty()) "ACTIVE OPTIONS (${optionRows.size})" else "OPTION PREMIUM & REALIZED",
                            style = typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.textSecondary,
                        )
                        if (optionRows.isNotEmpty()) {
                            val totalOptionCap = optionRows.sumOf { it.cap }
                            ChuText(
                                "CAP ${DeFiFormatter.formatUsdCompact(totalOptionCap)}",
                                style = typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.warning,
                            )
                        }
                    }

                    if (optionRows.isNotEmpty()) {
                        val totalOptionPerday = optionRows.sumOf { it.perday }
                        val totalOptionPrem = optionRows.sumOf { it.detail?.option?.prem ?: 0.0 }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                ChuText("DAILY THETA DECAY", style = typography.labelSmall, color = colors.textMuted)
                                ChuText(
                                    "+${String.format(Locale.US, "$%,.2f", totalOptionPerday)}/D",
                                    style = typography.body.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                                    color = colors.accent,
                                )
                            }
                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                ChuText("PENDING PREMIUM", style = typography.labelSmall, color = colors.textMuted)
                                ChuText(
                                    "+${String.format(Locale.US, "$%,.2f", totalOptionPrem)}",
                                    style = typography.body.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                                    color = colors.accentSecondary,
                                )
                            }
                        }

                        // Danh sách tiến trình từng lệnh Option
                        optionRows.forEach { optRow ->
                            val opt = optRow.detail?.option
                            if (opt != null) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colors.surfaceVariant, shape = RoundedCornerShape(4.dp))
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        ChuText(
                                            optRow.name,
                                            style = typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        ChuText(
                                            DeFiFormatter.formatUsdCompact(optRow.cap),
                                            style = typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = colors.textPrimary,
                                        )
                                    }
                                    OptionProgressBar(option = opt, compact = true)
                                }
                            }
                        }
                    }

                    // Thống kê Realized / 7D / 28D Premium lịch sử nếu có
                    // 7D/28D premium chỉ hiện khi có số — "$0.00" hai dòng không nói gì.
                    if (prem != null && (prem.d7 > 0.0 || prem.d28 > 0.0)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            ChuText("7D Premium", style = typography.labelSmall, color = colors.textMuted)
                            ChuText(
                                String.format(Locale.US, "$%,.2f", prem.d7),
                                style = typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.textPrimary,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            ChuText("28D Premium", style = typography.labelSmall, color = colors.textMuted)
                            ChuText(
                                String.format(Locale.US, "$%,.2f", prem.d28),
                                style = typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.textPrimary,
                            )
                        }
                    }
                    if (realized != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // 27/10 (ảnh máy thật, màn trong): nhãn dài đẩy số xuống dòng thành
                            // "$2,408.4" + "1". Nhãn co lại và tự cắt, số luôn một dòng.
                            ChuText(
                                "Realized · ${realized.orders} orders",
                                style = typography.labelSmall,
                                color = colors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            ChuText(
                                String.format(Locale.US, "$%,.2f", realized.premium),
                                style = typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.accent,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * POS ở màn rộng (màn trong fold): danh sách trái, cột phải là tấm chi tiết vị thế
 * đang chọn hoặc YieldInsightPane. Tách khỏi DbtopScreen để render test vẽ đúng
 * layout này thay vì tự dựng lại (27/10: bản tự dựng thiếu nền cột phải nên ảnh
 * preview không khớp máy).
 */
@Composable
internal fun PositionsWide(
    state: DbtopState,
    selectedRow: DappRow?,
    selectedKey: String?,
    currentPerDay: Double?,
    nowSec: Long,
    onSelect: (DappRow) -> Unit,
) {
    val colors = ChuColors.current
    Row(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1.1f).fillMaxHeight()) {
            PositionsView(
                rows = state.rows,
                selectedKey = selectedKey,
                showYield = currentPerDay != null,
                nowSec = nowSec,
                wallet = state.wallet,
                onSelect = onSelect,
            )
        }
        // 27/10 (ảnh máy thật): cả cột này từng tô nền surface + viền, rồi các card
        // bên trong lại thêm nền surface + viền — một mảng xám lớn, box lồng box. Cột
        // giờ nằm trên nền theme; chỉ các card (và tấm chi tiết vị thế) có khung.
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            if (selectedRow != null) {
                Box(Modifier.padding(10.dp).border(1.dp, colors.border)) {
                    PositionDetailPane(
                        row = selectedRow,
                        showYield = currentPerDay != null && (selectedRow.expiry == null || selectedRow.expiry > nowSec),
                        onClose = { onSelect(selectedRow) },
                        maxHeight = Dp.Infinity,
                    )
                }
            } else {
                YieldInsightPane(state = state, currentPerDay = currentPerDay)
            }
        }
    }
}
