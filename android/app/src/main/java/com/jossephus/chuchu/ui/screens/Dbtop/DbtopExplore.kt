package com.jossephus.chuchu.ui.screens.Dbtop

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.data.model.dbtop.DeFiFormatter
import com.jossephus.chuchu.data.model.explorer.ExplorerGain
import com.jossephus.chuchu.data.model.explorer.ExplorerCoinDetail
import com.jossephus.chuchu.data.model.explorer.ExplorerProjectDetail
import com.jossephus.chuchu.data.model.explorer.ExplorerRadar
import com.jossephus.chuchu.data.model.explorer.ProjectEntry
import com.jossephus.chuchu.ui.layout.gridColumns
import com.jossephus.chuchu.ui.layout.windowSizeOf
import com.jossephus.chuchu.data.model.explorer.ProjectsPayload
import com.jossephus.chuchu.data.model.explorer.ExplorerState
import com.jossephus.chuchu.ui.components.ChuCard
import com.jossephus.chuchu.ui.components.noRippleClickable
import androidx.compose.ui.draw.drawBehind
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.RemoteLogo
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.components.KohiSelectableRow
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColorPalette
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypeScale
import com.jossephus.chuchu.ui.theme.ChuTypography
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * PROJECTS — màn duy nhất của tab PROJ (23/10).
 *
 * Tab này từng có 3 sub-tab: BUZZ (bài đăng X), FOLLOW (danh sách TÀI KHOẢN), PROJECTS.
 * Không cái nào trả lời câu hỏi của tab ("hôm nay có dự án nào mới?"), nên cả hai đã bị
 * xoá cùng pipeline `mkt/buzz`. Còn một bảng dự án do `mkt discover2` ghi ra
 * `out/projects.json`, gộp DefiLlama + X + DexScreener.
 *
 * Mỗi thẻ tự nói VÌ SAO nó ở đây (`signals`: "list 10d", "TVL +196%/7d", "6 endorsers")
 * — phần danh sách phẳng cũ không có, và đó là thứ làm bảng này đọc được.
 */
@Composable
internal fun ProjectsPane(
    payload: ProjectsPayload?,
    details: Map<String, ExplorerProjectDetail>,
    radar: List<ExplorerRadar> = emptyList(),
    filter: ProjectFilter = ProjectFilter.ALL,
    onFilter: (ProjectFilter) -> Unit = {},
) {
    if (payload == null) {
        DashboardEmpty("NO PROJECT DATA (SCAN PENDING)")
        return
    }
    val context = LocalContext.current
    var openEntry by remember { mutableStateOf<ProjectEntry?>(null) }
    val rows = remember(payload, filter) { payload.projects.filter { filter.accepts(it) } }

    // Số cột và chiều cao thẻ tính MỘT lần cho cả lưới, từ bề rộng PANE.
    // Bề rộng PANE chứ không phải bề rộng màn: `LocalConfiguration.screenWidthDp`
    // trả bề rộng cửa sổ hệ thống, nên trong test render ở 853dp nó vẫn đọc 411dp
    // và cho ra 1 cột. `BoxWithConstraints` đo đúng khung được cấp.
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // `maxWidth` ở đây là bề rộng PANE (đã trừ rail của shell) — đúng thứ cần.
    val cols = gridColumns(maxWidth - 20.dp, MIN_CARD_WIDTH_DP.dp, gap = 10.dp)
    // max(tỉ lệ, sàn): màn hẹp thì sàn cứu nội dung khỏi bị cắt; màn rộng thì tỉ lệ
    // cho thẻ thoáng hơn. Không có sàn thì màn 360dp (212dp) cắt mất footer.
    // KHÔNG đặt chiều cao nào cả — thẻ tự đo theo nội dung.
    //
    // Đo từ ảnh render ở pane 789dp: hằng số 234dp để lại **~29dp rỗng ở đáy mọi
    // thẻ**. Hai lý do: (a) 6 khối chỉ có 5 khoảng `spacedBy(8)` = 40dp chứ không
    // phải 48; (b) `heightIn(min = 2 dòng)` của tên chỉ dùng 1 dòng khi tên ngắn.
    // `heightIn(min=234)` cũng không cứu được vì nội dung thật chỉ ~205dp.
    //
    // Thẻ vẫn ĐỀU trong một hàng: LazyVerticalGrid cho mọi ô cùng hàng cao bằng ô
    // cao nhất hàng. Giữa các hàng thì khác nhau — đúng như mong muốn, vì thẻ có
    // tên 2 dòng cần chỗ hơn thẻ tên 1 dòng.

    // 27/10 (foldable): pane ≥ 600dp → danh sách trái, dossier phải — cùng khuôn POS.
    // Trước đây màn trong cũng bật tấm đáy rộng 676dp che hết lưới thẻ.
    val wide = windowSizeOf(maxWidth).isAtLeastMedium
    fun detailOf(e: ProjectEntry) = details[e.key] ?: e.mergedKeys.firstNotNullOfOrNull { details[it] }
    // Màn rộng luôn có một dự án đang mở: thẻ được bấm, không thì thẻ đầu của bộ lọc.
    val shown = if (wide) openEntry?.takeIf { it in rows } ?: rows.firstOrNull() else openEntry
    val listCols = if (wide) 1 else cols

    Column(Modifier.fillMaxSize()) {
        ProjectFilterBar(payload, filter, onFilter, radarCount = radar.size)
        if (filter == ProjectFilter.REWARDS) {
            RadarList(radar, onOpen = { openUrl(context, httpUrl(it)) })
            return@Column
        }
        Row(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(listCols),
            modifier = Modifier.weight(if (wide) 0.95f else 1f).fillMaxHeight(),
            contentPadding = PaddingValues(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(rows, key = { it.key }) { entry ->
                // 26/10 (user: "thẻ vẫn dài lêu nghêu, chưa fix"): `aspectRatio` một
                // mình KHÔNG ép được chiều cao trong LazyVerticalGrid — thẻ tự đo
                // theo nội dung; xem chú thích chiều cao ở trên.
                ProjectCard(
                    entry = entry,
                    detail = detailOf(entry),
                    selected = wide && entry == shown,
                    onClick = { openEntry = entry },
                )
            }
            if (rows.isEmpty()) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    EmptyPane("NO PROJECTS MATCH THIS FILTER")
                }
            }
        }
        if (wide) {
            Box(Modifier.weight(1.05f).fillMaxHeight().padding(top = 10.dp, end = 10.dp, bottom = 10.dp)) {
                shown?.let { entry ->
                    CompositionLocalProvider(LocalInlineSheet provides true) {
                        ProjectDossier(entry, detailOf(entry), onOpen = { openUrl(context, httpUrl(it)) }, onDismiss = {})
                    }
                }
            }
        }
        }
    }

    if (!wide) openEntry?.let { entry ->
        ProjectDossier(
            entry = entry,
            detail = detailOf(entry),
            onOpen = { target ->
                openUrl(context, httpUrl(target))
                openEntry = null
            },
            onDismiss = { openEntry = null },
        )
    }
    }
}

/**
 * Dossier của một dự án: tấm chi tiết nếu có dossier, không thì tấm "chưa có
 * dossier". Màn hẹp là bottom sheet; màn rộng vẽ tại chỗ ([LocalInlineSheet]).
 */
@Composable
private fun ProjectDossier(
    entry: ProjectEntry,
    detail: ExplorerProjectDetail?,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (detail != null) {
        ProjectDetailSheet(
            title = entry.name,
            subtitle = listOfNotNull(
                entry.category,
                entry.ageDays?.let { "list ${it.toInt()}d" },
            ).joinToString(" · "),
            detail = detail,
            url = entry.website,
            onDismiss = onDismiss,
        )
    } else {
        // 23/10 (user: "ấn vào thì lại không ra được tóm tắt"): đo trên payload
        // thật, chỉ 28/201 dự án có dossier — 173 cái còn lại bấm vào là nhảy
        // web hoặc không làm gì, người dùng tưởng app hỏng. Giờ mở MỘT tấm nói
        // rõ chưa có dossier và cho chọn: mở trang dự án, hoặc mở X.
        PendingDossierSheet(entry = entry, onOpen = onOpen, onDismiss = onDismiss)
    }
}

/**
 * Dự án CHƯA có dossier. Thay vì im lặng hoặc tự nhảy sang browser (làm người dùng
 * tưởng bấm hụt), sheet nói rõ tình trạng và đưa các đường đi có thật.
 */
@Composable
private fun PendingDossierSheet(
    entry: ProjectEntry,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val site = entry.website
    val x = entry.handleX
    val inline = LocalInlineSheet.current
    val card: @Composable () -> Unit = {
        ChuCard(
            modifier = Modifier
                .fillMaxWidth(if (inline) 1f else 0.9f)
                .clickable(enabled = false) {},
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChuText(
                    entry.name,
                    style = type.title.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                ChuText(
                    "Chưa có dossier cho dự án này. Dossier do agent viết, mỗi lượt "
                        + "làm được vài dự án nên phần lớn bảng còn chờ.",
                    style = type.labelSmall,
                    color = colors.textSecondary,
                )
                val why = entry.signals.joinToString(" · ")
                if (why.isNotBlank()) {
                    ChuText("Tín hiệu: $why", style = type.labelSmall, color = colors.textMuted)
                }
                if (!site.isNullOrBlank()) {
                    ChuText(
                        "↗ ${site}",
                        style = type.label.copy(fontWeight = FontWeight.Bold),
                        color = colors.accent,
                        modifier = Modifier.noRippleClickable { onOpen(site) },
                    )
                }
                if (!x.isNullOrBlank()) {
                    ChuText(
                        "↗ x.com/$x",
                        style = type.label.copy(fontWeight = FontWeight.Bold),
                        color = colors.accent,
                        modifier = Modifier.noRippleClickable { onOpen("https://x.com/$x") },
                    )
                }
                if (!inline) {
                    ChuText(
                        "đóng",
                        style = type.labelSmall,
                        color = colors.textMuted,
                        modifier = Modifier
                            .noRippleClickable(onClick = onDismiss)
                            .padding(top = 4.dp),
                    )
                }
            }
        }
    }
    if (inline) {
        card()
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) { card() }
    }
}

/** Bộ lọc của tab — ánh xạ vào `ageDays`/`growth7d`/`sources` thật của bảng. */
enum class ProjectFilter(val label: String) {
    // 27/10: nhãn tiếng Anh như mọi chrome khác của app (dossier mới là tiếng Việt).
    ALL("All"),
    FRESH("New"),
    GROWING("Rising"),
    UNLISTED("Unlisted"),
    /** 25/11: không lọc dự án — hiện radar chiến dịch thưởng mới (ExplorerState.radar). */
    REWARDS("Rewards"),
    ;

    fun accepts(e: ProjectEntry): Boolean = when (this) {
        ALL -> true
        FRESH -> (e.ageDays ?: Double.MAX_VALUE) <= 30.0
        GROWING -> (e.growth7d ?: 0.0) >= 25.0
        // "Chưa list" = DefiLlama không phải nguồn của nó, tức chưa có protocol.
        UNLISTED -> "defillama" !in e.sources
        REWARDS -> false
    }
}

@Composable
private fun ProjectFilterBar(
    payload: ProjectsPayload,
    filter: ProjectFilter,
    onFilter: (ProjectFilter) -> Unit,
    radarCount: Int = 0,
) {
    // 25/11: thêm chip Rewards → năm chip không vừa 360dp (chữ "Rewards" xuống dòng) → hàng vuốt ngang.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val colors = ChuColors.current
        val type = ChuTypography.current
        ProjectFilter.entries.forEach { f ->
            val count = if (f == ProjectFilter.REWARDS) radarCount else payload.projects.count { f.accepts(it) }
            // 24/10: số hiện ở MỌI chip (chip 0 vẫn "0") để biết bộ lọc nào còn nội dung.
            // 27/10: chip đang chọn phải TRÔNG khác — trước đây bốn chip y hệt nhau, không
            // biết đang lọc gì. Đang chọn = accent đậm + gạch chân; còn lại chữ mờ.
            val active = f == filter
            Row(
                modifier = Modifier
                    .noRippleClickable { onFilter(f) }
                    .then(if (active) Modifier.drawBehind {
                        drawRect(colors.accent, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 2f),
                            size = androidx.compose.ui.geometry.Size(size.width, 2f))
                    } else Modifier)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChuText(
                    f.label,
                    style = type.label.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Normal),
                    color = if (active) colors.accent else colors.textSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.width(5.dp))
                ChuText(
                    "$count",
                    style = type.labelSmall,
                    color = if (active) colors.accent else colors.textMuted,
                )
            }
        }
    }
}

/**
 * Chiều cao TỐI THIỂU của một thẻ, tính từ typography thật — không phải số đoán.
 *
 * Cộng dồn nội dung của thẻ đầy đủ:
 *   tên 2 dòng (heightIn 13sp×1.3×2)   34dp
 *   TVL: labelSmall 16 + title 22      38
 *   hairline + padding top 9            10
 *   hàng số: labelSmall 16 + label 18   34
 *   signals 2 dòng (labelSmall)         32
 *   hairline + footer labelSmall        17
 *   6 khoảng spacedBy(8)                48
 *   padding dọc 11 + 10                 21
 *   ──────────────────────────────────────
 *   tổng                               234dp
 *
 * Đây là sàn: thẻ không bao giờ thấp hơn, nếu không nội dung bị CẮT (Compose không
 * tự nới khung đã đặt `height`). Cao hơn thì được — lưới đều nhau vì mọi thẻ dùng
 * cùng một con số, tính một lần từ chiều rộng cột.
 */
/**
 * Bề rộng tối thiểu của một thẻ — **290dp, đo từ MÁY THẬT**.
 *
 * Lịch sử con số này là lịch sử của việc đoán:
 *   • 200dp → `(410−20)/200 = 1.95` → **1 cột** ở màn ngoài, tệ hơn `Fixed(2)` cũ.
 *   • 190dp → 2 cột ở màn ngoài nhưng **3 cột** ở pane 746dp.
 *   • 350dp → đẹp trên emulator (pane 746dp, 2 cột thẻ 358dp) nhưng **1 cột trên
 *     máy thật**, vì máy thật có `dpi=520` chứ không phải 420.
 *
 * Số đo từ `dbtop-size` trên Vivo X Fold 5 (mở ra):
 *   `w=612dp h=763dp wide=true dpi=520 density=3.25`
 * Pane là **612dp**, không phải 746dp. Ở đó:
 *   • 1 cột → thẻ 592dp: đúng cái ảnh người dùng gửi, thẻ rộng gần gấp đôi nội
 *     dung cần, summary một dòng ngắn nằm trơ giữa khung.
 *   • 2 cột → thẻ **291dp**: vừa cho tên + chain·category + tag + ba số + summary
 *     2 dòng. Đây là bố cục đúng.
 *
 * Vì vậy 290dp: dưới 291 một chút để 2 cột chắc chắn lọt. Màn ngoài (410dp) vẫn
 * 1 cột thẻ 390dp, và emulator 746dp cũng ra 2 cột thẻ 358dp — cùng một bố cục
 * ở cả ba bề rộng.
 */
internal const val MIN_CARD_WIDTH_DP = 290f

/**
 * Từ bề rộng này thì WATCH tách hai cột (token | gainer). 27/10: 720dp cũ dựa trên
 * màn trong 853dp; pane thật của vivo X Fold 5 là 612dp nên hai cột chưa bao giờ
 * bật. Ở 600dp mỗi cột ~300dp: dòng token vừa; dòng gainer bỏ tên dài và chữ "avg"
 * (xem `GainRow(narrow)`).
 */
internal const val WATCH_TWO_COL_MIN_DP = 600f


@Composable
private fun ProjectCard(
    entry: ProjectEntry,
    detail: ExplorerProjectDetail?,
    onClick: () -> Unit,
    /** Màn rộng: thẻ đang mở ở cột dossier — viền accent như hàng POS đang chọn. */
    selected: Boolean = false,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // Dựng theo design người dùng ĐÃ DUYỆT (`preview/project-ui-c-final.html`),
    // không phải bản rút gọn. Design đó có sáu phần, app trước đây chỉ có ba:
    //   1. logo + tên + "chain · category"      ← app thiếu chain·category
    //   2. tag WATCH / ENTRY / AVOID             ← app KHÔNG có tag nào
    //   3. bốn số TVL · 7D · AGE · AUD           ← app chỉ có TVL · 7D · AGE
    //   4. summary 2 dòng                        ← app KHÔNG có, dù data có sẵn
    //   5. tag AGENT (lý do)                     ← app KHÔNG có
    // AUD bỏ vì pipeline không có dữ liệu audit (0/51 dossier).
    ChuCard(
        modifier = Modifier
            .then(if (selected) Modifier.border(1.dp, colors.accent.copy(alpha = 0.6f)) else Modifier)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // 1 · logo + tên + chain · category
            Row(verticalAlignment = Alignment.CenterVertically) {
                RemoteLogo(url = entry.img, fallback = "◆", tint = colors.accent, size = 26.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    ChuText(
                        entry.name,
                        style = type.label.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 2 · tag hành động. `verdict` của dossier là nguồn: WATCH / ENTRY /
            // AVOID. Dự án chưa có dossier thì dùng `risky` để cảnh báo.
            val tag = when {
                entry.risky -> "AVOID" to colors.error
                detail?.verdict?.equals("ENTRY", true) == true -> "ENTRY" to colors.success
                detail?.verdict?.equals("WATCH", true) == true -> "WATCH" to colors.warning
                detail?.verdict?.equals("AVOID", true) == true -> "AVOID" to colors.error
                else -> null
            }
            // 26/10: tag nằm CÙNG HÀNG với dòng meta, không chiếm dòng riêng.
            //
            // Ba lần trước đều sai: (a) chừa 15dp rỗng cho mọi thẻ → khe trống trông
            // như lỗi render; (b) bỏ chừa → thẻ có dossier cao hơn, hàng so le;
            // (c) cố định 16dp → vẫn là khe rỗng, chỉ đổi kích thước. Gốc của vấn đề
            // là tag KHÔNG xứng đáng một dòng riêng: nó là nhãn ngắn, đặt cạnh
            // `chain · category` thì cả hai cùng một dòng, không thẻ nào hở.
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (tag != null) {
                    Box(
                        Modifier
                            .background(tag.second.copy(alpha = 0.14f), RoundedCornerShape(2.dp))
                            .border(1.dp, tag.second.copy(alpha = 0.55f), RoundedCornerShape(2.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        ChuText(
                            tag.first,
                            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = tag.second,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                val meta = buildList {
                    entry.chains.firstOrNull()?.let { add(it) }
                    entry.category?.takeIf { it.isNotBlank() }?.let { add(it) }
                }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    ChuText(
                        meta,
                        style = type.labelSmall,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 3 · bốn số, có đường kẻ trên/dưới như design duyệt
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StatCell("TVL", if (entry.tvl != null && entry.tvl > 0) {
                    DeFiFormatter.formatUsdCompact(entry.tvl)
                } else "—", colors.textPrimary, type)
                StatCell("7D", DeFiFormatter.formatPercent(entry.growth7d, decimals = 1),
                    pctColor(entry.growth7d, colors), type)
                StatCell("AGE", when {
                    entry.ageDays == null -> "—"
                    entry.ageDays < 1.0 -> "NEW"
                    else -> "${entry.ageDays.toInt()}D"
                }, colors.textPrimary, type)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
            )

            // 4 · summary 2 dòng — thứ design duyệt có mà app bỏ mất. Lấy `summary`
            // của dossier (51/51 có, dài 80–140 ký tự), không có thì dùng `signals`.
            // 27/10: dossier `fallback` (agent hỏng) có summary là câu đệm "đang được pipeline
            // theo dõi…" — hiện như tóm tắt thật là nói dối. Chỉ dùng summary của dossier `ok`.
            // Signals bỏ "list Nd" / "TVL +x%/7d": hai số đó đã nằm ngay trên (AGE, 7D).
            val goodDossier = detail?.takeIf { it.status != "fallback" }
            val prose = goodDossier?.summary?.takeIf { it.isNotBlank() && it.length > 12 }
                ?: entry.signals.filterNot { it == "đã biết" || it.isStatEcho() }.joinToString(" · ")
            // Cao cố định 2 dòng (2 × 14sp lineHeight = 28dp): thẻ không có summary
            // vẫn giữ chỗ, để mọi thẻ trong hàng cao bằng nhau.
            // Không có tóm tắt lẫn signal riêng: nói thẳng là chưa có, đừng để một "—"
            // trơ trọi trong khối hai dòng trông như thẻ hỏng.
            ChuText(
                prose.ifBlank { "no AI summary yet" },
                style = type.labelSmall.copy(lineHeight = 15.sp),
                color = if (prose.isBlank()) colors.textMuted else colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                // Luôn 2 dòng: thẻ có summary 1 dòng và thẻ có 2 dòng phải cao bằng
                // nhau, nếu không hàng so le (LazyVerticalGrid KHÔNG cân chiều cao ô).
                modifier = Modifier.height(30.dp),
            )

            // 5 · lý do của agent (action_why) — chỉ khi có, để không chiếm chỗ vô ích.
            // Dòng cuối LUÔN có nội dung thật, không bỏ trống: dự án chưa có dossier
            // thì nói nguồn đã xác nhận nó (`sources`), thay vì để một khe rỗng làm
            // thẻ thấp hơn các thẻ khác cùng hàng.
            val why = goodDossier?.why?.takeIf { it.isNotBlank() }
            val footer = when {
                why != null -> "WHY · $why"
                entry.sources.isNotEmpty() -> "SOURCE · " + entry.sources.joinToString(" + ") { src ->
                    when (src) {
                        "defillama" -> "DefiLlama"
                        "dexscreener" -> "DexScreener"
                        "known" -> "known"
                        "x" -> "X"
                        else -> src
                    }
                }
                else -> ""
            }
            ChuText(
                footer,
                style = type.labelSmall,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(16.dp),
            )
        }
    }
}

/** Signal chỉ nhắc lại một số đã có trên thẻ: "list 13d" (= AGE) hoặc "TVL +74%/7d" (= 7D). */
private val STAT_ECHO = Regex("""^(list \d+d|TVL [+-]?[\d.,]+%/7d)$""", RegexOption.IGNORE_CASE)
internal fun String.isStatEcho(): Boolean = STAT_ECHO.matches(trim())

/** Một ô số trong hàng ba số — nhãn nhỏ trên, giá trị đậm dưới. */
@Composable
private fun StatCell(label: String, value: String, color: Color, type: ChuTypeScale) {
    Column {
        ChuText(label, style = type.labelSmall, color = color.copy(alpha = 0.55f), maxLines = 1)
        ChuText(
            value,
            style = type.label.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFeatureSettings = "tnum",
            ),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
internal fun WatchlistMergedPane(
    items: List<WatchlistTokenItem>,
    explorer: ExplorerState?,
    moneyDisplay: MoneyDisplay = MoneyDisplay.USD,
    vndRate: Double = 0.0,
    compact: Boolean = false,
    merged: Boolean = false,
) {
    if (items.isEmpty() && explorer == null) {
        DashboardEmpty("NO TOKENS IN WATCHLIST")
        return
    }
    val type = ChuTypography.current
    val colors = ChuColors.current
    var gainSheet by remember { mutableStateOf<ExplorerGain?>(null) }
    val gains = explorer?.gain ?: emptyList()
    val heldBySym = remember(explorer?.held) {
        (explorer?.held ?: emptyList()).associateBy { it.sym.uppercase() }
    }
    val imgs = explorer?.imgs ?: emptyMap()

    // Một dòng token của m — dùng chung cho nhánh một cột và hai cột.
    @Composable
    fun TokenRow(token: WatchlistTokenItem) {
        val heldCoin = heldBySym[token.symbol.uppercase()]
        WatchlistTokenRow(
            token = token,
            img = imgs[token.symbol],
            // BTC chỉ để xem giá (6/10 user: riêng BTC không hiện số đang giữ).
            hold = if (token.symbol.equals("BTC", ignoreCase = true)) null
            else if (token.totalUsd > 0.0) formatMoney(token.totalUsd, moneyDisplay, vndRate, compact = true)
            else "—",
            onClick = heldCoin?.let { coin -> { gainSheet = coin } },
            compact = compact,
            showDivider = !merged,
        )
    }

    // 26/10 (user: "dashboard chưa tối ưu cho foldable"): ở màn trong (853dp) một
    // cột danh sách token trải hết 833dp cho 3 con số, còn gainers nằm dưới phải
    // cuộn mới thấy. Hai cột khi đủ chỗ: token trái, gainer phải.
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val twoCol = maxWidth >= WATCH_TWO_COL_MIN_DP.dp && !merged && !compact
    if (twoCol) {
        Row(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                items(items, key = { "tok:" + it.symbol }) { token -> TokenRow(token) }
                if (items.isEmpty()) item(key = "empty-tok") { EmptyPane("NO TOKENS IN WATCHLIST") }
            }
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                items(gains, key = { "gain:" + (it.asset ?: it.sym) }) { g ->
                    GainRow(gain = g, onClick = { gainSheet = g }, compact = compact, showDivider = true, narrow = true)
                }
                if (gains.isEmpty()) {
                    item(key = "gain-empty") {
                        EmptyPane(if (explorer == null) "NO EXPLORER DATA (SCAN PENDING)" else "NO GAINER DATA · CHECK PIPELINE")
                    }
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            items(items, key = { "tok:" + it.symbol }) { token -> TokenRow(token) }
            if (items.isEmpty()) {
                item(key = "empty-tok") { EmptyPane("NO TOKENS IN WATCHLIST") }
            }
            // 27/10 (user: "bỏ dòng gainer đi, nối hai thằng với nhau"): WATCH đầy đủ
            // nối thẳng gainer sau token, không nhãn — icon logo + dòng "#rank · vol" đã
            // đủ phân biệt. Bubble gộp giữ một vạch làm mốc giữa hai vùng.
            if (merged && gains.isNotEmpty() && items.isNotEmpty()) {
                item(key = "gain-sep") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .height(1.dp)
                            .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
                    )
                }
            }
            items(gains, key = { "gain:" + (it.asset ?: it.sym) }) { g ->
                GainRow(gain = g, onClick = { gainSheet = g }, compact = compact, showDivider = !merged)
            }
            if (gains.isEmpty()) {
                item(key = "empty-gain") {
                    EmptyPane(if (explorer == null) "NO EXPLORER DATA (SCAN PENDING)" else "NO GAINER DATA · CHECK PIPELINE")
                }
            }
        }
    }
    }

    gainSheet?.let { g ->
        GainerSheet(gain = g, detail = g.asset?.let { explorer?.coinDetails?.get(it) }, onDismiss = { gainSheet = null })
    }
}

@Composable
private fun GainRow(
    gain: ExplorerGain,
    onClick: () -> Unit,
    compact: Boolean = false,
    /** false = bỏ hairline dưới dòng (bubble gộp: chỉ còn một vạch phân vùng). */
    showDivider: Boolean = true,
    /** Cột ~300dp (WATCH hai cột): bỏ tên dài và chữ "avg" để dòng không bị cắt. */
    narrow: Boolean = false,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val line2 = if (compact) {
        null
    } else {
        buildString {
            append("#").append(gain.rank ?: "—")
            append(" · vol ").append(gain.vol24?.let { DeFiFormatter.formatUsdCompact(it) } ?: "—")
            // "×3.2" một mình không ai hiểu — là vol 24h gấp mấy lần trung bình 30 ngày.
            gain.volx?.let { append(" · ").append(String.format(Locale.US, "%.1f", it)).append(if (narrow) "×" else "× avg") }
        }
    }
    KohiSelectableRow(
        selected = false,
        tone = colors.accent,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = if (compact) 4.dp else 6.dp),
        divider = showDivider,
    ) {
        // 27/10 (user: "sao icon logo của token bên gainer của bubble lại không hiện"):
        // bubble từng vẽ ▲ thay logo (PA C 22/10) để nói "không phải token của mình".
        // Ranh giới đó đã có vạch phân vùng của danh sách gộp; logo dễ nhận hơn ▲.
        RemoteLogo(url = gain.img, fallback = "◆", tint = colors.accent)
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChuText(
                    gain.sym,
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                // 6/10 (user): GIỮ tên đầy đủ nhưng cách ticker ra — 4dp sát quá khó đọc.
                // Bubble compact: bỏ tên để hàng chỉ còn ticker + giá + %, đỡ chú thích.
                // Tên trùng ticker ("BULLA BULLA", "SOON SOON") là đọc một chữ hai lần.
                if (!compact && !narrow && gain.name.isNotBlank() && !gain.name.equals(gain.sym, ignoreCase = true)) {
                    Spacer(Modifier.width(8.dp))
                    ChuText(
                        gain.name,
                        style = type.labelSmall,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            line2?.let {
                ChuText(
                    it,
                    style = type.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.textMuted,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Column(horizontalAlignment = Alignment.End) {
            // 28/9 (user: gainer show cả giá, không chỉ %): giá lên đầu như TRENDING.
            ChuText(
                gain.px?.let { DeFiFormatter.formatTokenPrice(it) } ?: "—",
                style = type.label.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.textPrimary,
                maxLines = 1,
            )
            ChuText(
                gain.chg24?.let { DeFiFormatter.formatPercent(it, decimals = 1) } ?: "—",
                style = type.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold,
                ),
                color = pctColor(gain.chg24, colors),
                maxLines = 1,
            )
        }
    }
}

/**
 * One project = one dossier.  The app never uses a generic market sheet for a
 * project: facts come from the pipeline, prose comes from the daily researcher,
 * and every source is tappable.  If the dossier is missing/stale the sheet says
 * so instead of silently presenting old data as fresh.
 */
@Composable
internal fun ProjectDetailSheet(
    title: String,
    subtitle: String,
    detail: ExplorerProjectDetail?,
    url: String? = null,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val f = detail?.facts
    val tvl = f?.tvl
    val g7 = f?.g7
    val g30 = f?.g30
    val age = f?.age
    val audits = f?.audits
    val up14 = f?.up14
    val verdict = detail?.verdict?.takeIf { it != "UNKNOWN" }
    val checked = detail?.checkedAt?.let {
        SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(it * 1000L))
    }
    val statusNote = when (detail?.status) {
        "fallback" -> "FACTS ONLY · AGENT REFRESH PENDING"
        "stale" -> "STALE · LAST GOOD DOSSIER KEPT"
        else -> null
    }

    SheetFrame(
        title = title,
        subtitle = subtitle,
        badge = verdict,
        badgeColor = verdictColor(verdict, colors),
        onDismiss = onDismiss,
    ) {
        SheetGrid(
            listOfNotNull(
                "TVL" to DeFiFormatter.formatUsdCompact(tvl),
                "7D" to DeFiFormatter.formatPercent(g7, decimals = 1),
                "30D" to DeFiFormatter.formatPercent(g30, decimals = 1),
                "AGE" to (age?.let { "${kotlin.math.round(it).toInt()}D" } ?: "—"),
                "UP DAYS/14" to (up14?.let { "${kotlin.math.round(it * 14).toInt()}" } ?: "—"),
                "AUDITS" to (audits?.toString() ?: "—"),
            ),
        )
        if (statusNote != null) {
            ChuText(statusNote, style = type.labelSmall, color = colors.warning)
        }
        if (detail == null) {
            SheetSection("DAILY DOSSIER")
            ChuText(
                "Facts are live; the researcher dossier is refreshing. This project will never fall back to the generic market sheet.",
                style = type.bodySmall,
                color = colors.textSecondary,
            )
        } else {
            SheetSection("VERDICT")
            ChuText(
                buildString {
                    append(detail.verdict)
                    append(" · confidence ").append((detail.confidence * 100).toInt()).append("%")
                    if (checked != null) append(" · checked ").append(checked)
                },
                style = type.label.copy(fontWeight = FontWeight.Bold),
                color = verdictColor(detail.verdict, colors) ?: colors.textPrimary,
            )
            // 4/11: dossier viết lại — hành động (PLAY/EXIT) lên ngay dưới tóm tắt, rồi mới tới
            // luận điểm và rủi ro; WHAT IT DOES/TOKEN/YIELD là tham khảo nên xuống dưới.
            DetailText("SUMMARY", detail.summary)
            PlayBox(detail.play, detail.exit)
            DetailText("WHY NOW", detail.why)
            DetailBullets("BULL CASE", detail.bull)
            DetailBullets("RISKS", detail.risks)
            DetailText("WHAT IT DOES", detail.what)
            DetailText("TRACTION", detail.traction)
            DetailText("TOKEN / POINTS", detail.token)
            DetailText("YIELD", detail.yieldText)
            DetailText("COMPETITORS", detail.competitors)
            DetailBullets("CATALYSTS", detail.catalysts)
            if (detail.team.isNotBlank() || detail.backers.isNotBlank()) {
                SheetSection("TEAM / BACKERS")
                ChuText(
                    listOfNotNull(
                        detail.team.takeIf { it.isNotBlank() }?.let { "Team: $it" },
                        detail.backers.takeIf { it.isNotBlank() }?.let { "Backers: $it" },
                    ).joinToString("\n"),
                    style = type.bodySmall,
                    color = colors.textSecondary,
                )
            }
            if (detail.sources.isNotEmpty()) {
                SheetSection("SOURCES")
                detail.sources.forEach { source -> LinkLine(source.label, source.url) }
            }
        }
        url?.takeIf { it.isNotBlank() }?.let {
            SheetSection("LINKS")
            LinkLine(it, httpUrl(it))
        }
    }
}

@Composable
private fun DetailBullets(label: String, items: List<String>) {
    if (items.isEmpty()) return
    val colors = ChuColors.current
    val type = ChuTypography.current
    SheetSection(label)
    items.forEach { item ->
        ChuText("• $item", style = type.bodySmall, color = colors.textSecondary)
    }
}

@Composable
private fun DetailText(label: String, text: String) {
    if (text.isBlank()) return
    val colors = ChuColors.current
    val type = ChuTypography.current
    SheetSection(label)
    ChuText(text, style = type.bodySmall, color = colors.textSecondary)
}

/** PLAY (làm gì) + EXIT (khi nào rút) trong một khung nhấn — phần trader đọc đầu tiên. */
@Composable
private fun PlayBox(play: String, exit: String) {
    if (play.isBlank() && exit.isBlank()) return
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(colors.surfaceVariant, RoundedCornerShape(4.dp)),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(colors.accent))
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (play.isNotBlank()) {
                ChuText("PLAY", style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = colors.textMuted)
                ChuText(play, style = type.bodySmall, color = colors.textPrimary)
            }
            if (exit.isNotBlank()) {
                ChuText("EXIT IF", style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = colors.textMuted)
                ChuText(exit, style = type.bodySmall, color = colors.textSecondary)
            }
        }
    }
}

private fun verdictColor(verdict: String?, colors: ChuColorPalette): Color? = when (verdict) {
    "ENTRY" -> colors.success
    "AVOID" -> colors.error
    "WATCH" -> colors.warning
    else -> null
}

/**
 * Tấm chi tiết gainer. 27/10 làm lại (user gửi ảnh: "cách nó hiển thị xấu vl"): lưới năm
 * ô lệch 3+2, giá hiện tại không có, ba tiêu đề cam to (DRIVER / VÌ SAO / HỌ) mỗi cái
 * đỡ một câu, và DRIVER nói lại đúng điều dòng HỌ đã nói. Giờ: đầu tấm là logo + ticker
 * + giá + %24h (thứ cần nhất), một dòng số phụ, câu "vì sao" trong khung nhấn có link
 * nguồn, một dòng ngành, link CoinGecko nhỏ.
 */
@Composable
private fun GainerSheet(
    gain: ExplorerGain,
    detail: ExplorerCoinDetail?,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    KohiBottomSheet(onDismiss = onDismiss) {
        Box(Modifier.fillMaxWidth().heightIn(max = 640.dp).background(colors.surface)) {
            GainerDetail(gain = gain, detail = detail, onClose = onDismiss)
        }
    }
}

@Composable
internal fun GainerDetail(gain: ExplorerGain, detail: ExplorerCoinDetail? = null, onClose: () -> Unit) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val uriHandler = LocalUriHandler.current
    // LocalUriHandler, không mở browser thẳng: trong bubble, mở task khác làm Android
    // thu bubble và huỷ activity — BubbleShell cấp handler chỉ copy link.
    fun open(url: String) = runCatching { uriHandler.openUri(url) }
    val mono = type.label.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum")
    fun pct(v: Double?) = v?.let { DeFiFormatter.formatPercent(it, decimals = 1) } ?: "—"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteLogo(url = gain.img, fallback = "◆", tint = colors.accent, size = 26.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                ChuText(gain.sym, style = type.title.copy(fontWeight = FontWeight.Bold), color = colors.textPrimary, maxLines = 1)
                if (gain.name.isNotBlank() && !gain.name.equals(gain.sym, ignoreCase = true)) {
                    ChuText(gain.name, style = type.bodySmall, color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            KohiCompactAction(label = "CLOSE", onClick = onClose)
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                ChuText(
                    gain.px?.let { DeFiFormatter.formatTokenPrice(it) } ?: "—",
                    style = type.headline.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(10.dp))
                ChuText(pct(gain.chg24), style = mono.copy(fontWeight = FontWeight.Bold), color = pctColor(gain.chg24, colors),
                    modifier = Modifier.padding(bottom = 3.dp))
                Spacer(Modifier.width(4.dp))
                ChuText("24h", style = type.labelSmall, color = colors.textMuted, modifier = Modifier.padding(bottom = 4.dp))
            }
            Row {
                ChuText("7d ", style = type.labelSmall, color = colors.textMuted)
                ChuText(pct(gain.chg7d), style = type.labelSmall.copy(fontFeatureSettings = "tnum"), color = pctColor(gain.chg7d, colors))
                ChuText("  ·  30d ", style = type.labelSmall, color = colors.textMuted)
                ChuText(pct(gain.chg30d), style = type.labelSmall.copy(fontFeatureSettings = "tnum"), color = pctColor(gain.chg30d, colors))
            }
            ChuText(
                buildString {
                    append("#").append(gain.rank ?: "—")
                    gain.mcap?.let { append(" · mcap ").append(DeFiFormatter.formatUsdCompact(it)) }
                    gain.vol24?.let { append(" · vol ").append(DeFiFormatter.formatUsdCompact(it)) }
                    gain.volx?.let { append(String.format(Locale.US, " (%.1f× avg)", it)) }
                },
                style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (gain.why.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .background(colors.surfaceVariant, RoundedCornerShape(4.dp)),
            ) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(colors.accent))
                Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ChuText("WHY", style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = colors.textMuted)
                    ChuText(gain.why, style = type.body, color = colors.textPrimary)
                    gain.whyUrl?.takeIf { it.startsWith("http") }?.let { url ->
                        ChuText(
                            "source ↗",
                            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.accent,
                            modifier = Modifier.noRippleClickable { open(url) },
                        )
                    }
                }
            }
        }

        if (gain.family.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChuText("SECTOR", style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                    color = colors.textMuted, modifier = Modifier.width(64.dp))
                ChuText(gain.family, style = type.bodySmall, color = colors.textSecondary)
            }
        }

        // 4/11: dossier coin (model tự tìm tin) — câu WHY ở trên là headline của nó.
        if (detail != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val checked = detail.checkedAt?.let { SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(it * 1000L)) }
                ChuText(
                    buildString {
                        append(detail.verdict)
                        append(" · confidence ").append((detail.confidence * 100).toInt()).append("%")
                        if (checked != null) append(" · checked ").append(checked)
                    },
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = verdictColor(detail.verdict, colors) ?: colors.textPrimary,
                )
                PlayBox(detail.play, detail.exit)
                DetailText("WHY IT MOVED", detail.why)
                DetailText("MOMENTUM", detail.sustain)
                DetailText("WHAT IT IS", detail.summary)
                DetailBullets("BULL CASE", detail.bull)
                DetailBullets("RISKS", detail.risks)
                DetailText("TOKENOMICS", detail.token)
                DetailBullets("CATALYSTS", detail.catalysts)
                if (detail.sources.isNotEmpty()) {
                    SheetSection("SOURCES")
                    // open() qua LocalUriHandler (không LinkLine): trong bubble mở browser thẳng sẽ thu bubble.
                    detail.sources.forEach { source ->
                        ChuText(
                            "↗ " + source.label,
                            style = type.bodySmall,
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().noRippleClickable { open(source.url) }.padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }

        gain.asset?.let { asset ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ChuText(
                    "COINGECKO ↗",
                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                    color = colors.accent,
                    modifier = Modifier.noRippleClickable { open("https://www.coingecko.com/en/coins/$asset") },
                )
            }
        }
    }
}

/**
 * Khung sheet dùng chung cho dossier dự án và trạng thái chưa có dossier.
 */
@Composable
private fun SheetFrame(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    badge: String? = null,
    badgeColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // Màn rộng (PROJ list–detail, 27/10): cùng nội dung, vẽ thẳng vào cột phải
    // thay vì bật tấm đáy.
    val inline = LocalInlineSheet.current
    val body: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 560.dp riêng từng sheet, đừng gộp const chung.
                .then(if (inline) Modifier.fillMaxHeight() else Modifier.heightIn(max = 560.dp))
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChuText(
                            title,
                            style = type.title.copy(fontWeight = FontWeight.Bold),
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (badge != null) {
                            Spacer(Modifier.width(5.dp))
                            Box(
                                modifier = Modifier
                                    .background(badgeColor ?: colors.success, RoundedCornerShape(2.dp))
                                    .padding(horizontal = 3.dp),
                            ) {
                                ChuText(
                                    badge,
                                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = colors.onAccent,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    if (subtitle.isNotBlank()) {
                        ChuText(
                            subtitle,
                            style = type.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!inline) KohiCompactAction(label = "CLOSE", onClick = onDismiss)
            }
            content()
        }
    }
    if (inline) body() else KohiBottomSheet(onDismiss = onDismiss) { body() }
}

/** true = [SheetFrame] vẽ tại chỗ (cột chi tiết của màn rộng), không bật bottom sheet. */
internal val LocalInlineSheet = staticCompositionLocalOf { false }

@Composable
private fun SheetSection(label: String) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    ChuText(
        label,
        style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = colors.accent,
        modifier = Modifier.padding(top = 3.dp),
    )
}

@Composable
private fun SheetGrid(cells: List<Pair<String, String>>) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    if (cells.isEmpty()) return
    ChuCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            cells.chunked(3).forEach { rowCells ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowCells.forEach { (label, value) ->
                        Column(modifier = Modifier.weight(1f)) {
                            ChuText(label, style = type.labelSmall, color = colors.textMuted, maxLines = 1)
                            ChuText(
                                value,
                                style = type.label.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontFeatureSettings = "tnum",
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = colors.textPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                    repeat(3 - rowCells.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Dòng link bấm được trong tấm chi tiết (user 27/9: "link phải bấm đc"). */
@Composable
private fun LinkLine(label: String, url: String) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { openUrl(context, url) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChuText("↗", style = type.bodySmall, color = colors.accent)
        ChuText(
            label,
            style = type.bodySmall,
            color = colors.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Radar chiến dịch thưởng (25/11): mỗi hàng một sự kiện — NEW hoặc APR↑ (cũ → mới), chain · giao thức,
 * tên chiến dịch, APR tổng to bên phải, dòng dưới TVL · còn N ngày · token thưởng. Chạm = mở trang gửi.
 */
@Composable
private fun RadarList(items: List<ExplorerRadar>, onOpen: (String) -> Unit) {
    if (items.isEmpty()) {
        EmptyPane("NO NEW REWARD CAMPAIGNS IN 72H")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
        items(items, key = { it.id + ":" + it.kind + ":" + it.at }) { r -> RadarRow(r, onOpen) }
    }
}

@Composable
private fun RadarRow(r: ExplorerRadar, onOpen: (String) -> Unit) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val boost = r.kind == "boost"
    Column(
        Modifier
            .fillMaxWidth()
            .noRippleClickable { r.url?.let(onOpen) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChuText(
                if (boost) "APR↑" else "NEW",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (boost) colors.warning else colors.success,
            )
            Spacer(Modifier.width(8.dp))
            ChuText(
                listOfNotNull(r.chain, r.protocol?.takeIf { it.isNotBlank() }).joinToString(" · ").uppercase(),
                style = type.labelSmall,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ChuText(agoLabel(r.at), style = type.labelSmall, color = colors.textMuted)
        }
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChuText(
                r.name,
                style = type.label,
                color = if (r.live) colors.textPrimary else colors.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                ChuText(
                    String.format(Locale.US, "%.1f%%", r.apr ?: 0.0),
                    style = type.title.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
                    color = colors.success,
                )
                if (boost && r.prevApr != null) {
                    ChuText(String.format(Locale.US, "from %.1f%%", r.prevApr), style = type.labelSmall, color = colors.textMuted)
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        val bits = buildList {
            r.tvl?.let { add("TVL " + DeFiFormatter.formatUsdCompact(it)) }
            r.daysLeft?.let { add(String.format(Locale.US, "%.0fD LEFT", it)) }
            if (r.rewards.isNotEmpty()) add(r.rewards.joinToString("/"))
            if (r.unverified) add("UNVERIFIED")
            if (!r.live) add("ENDED")
        }
        ChuText(bits.joinToString(" · "), style = type.labelSmall, color = colors.textSecondary, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(ChuColors.current.border.copy(alpha = CHU_HAIRLINE_ALPHA)))
}

private fun agoLabel(at: Long, now: Long = System.currentTimeMillis() / 1000): String {
    val s = (now - at).coerceAtLeast(0)
    return when {
        s < 3600 -> "${maxOf(1, s / 60)}m"
        s < 86_400 -> "${s / 3600}h"
        else -> "${s / 86_400}d"
    }
}

@Composable
internal fun EmptyPane(text: String) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ChuText(text, style = type.labelSmall, color = colors.textMuted)
    }
}


private fun pctColor(value: Double?, colors: ChuColorPalette): Color = when {
    value == null -> colors.textMuted
    value >= 0 -> colors.success
    else -> colors.error
}



private fun openUrl(context: Context, url: String?) {
    if (url.isNullOrBlank()) return
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** Link thiếu scheme (vd "bittensor.com") vẫn phải mở được — thêm https. */
private fun httpUrl(raw: String): String {
    val t = raw.trim()
    return if (Regex("^[A-Za-z][A-Za-z0-9+.-]*://").containsMatchIn(t)) t else "https://$t"
}
