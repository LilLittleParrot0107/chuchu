package com.jossephus.chuchu.ui.screens.Dbtop

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.data.model.dbtop.DeFiFormatter
import com.jossephus.chuchu.data.model.explorer.ExplorerBuzz
import com.jossephus.chuchu.data.model.explorer.ExplorerGain
import com.jossephus.chuchu.data.model.explorer.ExplorerProject
import com.jossephus.chuchu.data.model.explorer.ExplorerProjectDetail
import com.jossephus.chuchu.data.model.explorer.ExplorerProjectRow
import com.jossephus.chuchu.data.model.explorer.ProjectRowKind
import com.jossephus.chuchu.data.model.explorer.projectRows
import com.jossephus.chuchu.data.model.explorer.ExplorerSource
import com.jossephus.chuchu.data.model.explorer.ExplorerState
import com.jossephus.chuchu.data.network.GeminiTranslator
import com.jossephus.chuchu.data.repository.BuzzTranslationStore
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuCard
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.KohiSelectableRow
import com.jossephus.chuchu.ui.components.RemoteLogo
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColorPalette
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PROJ: 3 sub-tab BUZZ · PROJECTS · YIELD là 3 TRANG của pager phẳng (28/9 BUZZ lên
 * đầu) — dải sub-tab do DbtopScreen vẽ, ở đây chỉ còn nội dung theo `sub`.
 * Dữ liệu từ out/explorer.json (mkt/explorer.py).
 */
@Composable
internal fun ProjectsSubPane(
    sub: Int,
    explorer: ExplorerState?,
    geminiKey: String,
    hiddenFollows: Set<String> = emptySet(),
    onHideFollow: (String) -> Unit = {},
    onUnhideAllFollows: () -> Unit = {},
) {
    if (explorer == null) {
        DashboardEmpty("NO EXPLORER DATA (SCAN PENDING)")
        return
    }
    when (sub.coerceIn(0, 2)) {
        0 -> BuzzPane(explorer, geminiKey)
        1 -> FollowPane(
            explorer = explorer,
            hidden = hiddenFollows,
            onHide = onHideFollow,
            onUnhideAll = onUnhideAllFollows,
        )
        else -> ProjectsPane(explorer)
    }
}

@Composable
private fun ProjectsPane(explorer: ExplorerState) {
    val context = LocalContext.current
    var projectSheet by remember { mutableStateOf<ExplorerProject?>(null) }
    // 22/10 (user): một list tổng — gộp hot + projects + details, không để dự án
    // nào rơi khỏi tab chỉ vì nó nằm ở nguồn khác. Xếp TVL giảm dần.
    val rows = remember(explorer) { explorer.projectRows() }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(rows, key = { it.key }) { row ->
            ProjectCard(
                row = row,
                onClick = {
                    if (row.kind == ProjectRowKind.ACCOUNT) {
                        // Account: có website tự khai thì mở trang dự án (đúng chỗ
                        // agent đọc), không có mới rơi về hồ sơ X.
                        val web = row.website
                        if (!web.isNullOrBlank()) {
                            openUrl(context, httpUrl(web))
                        } else {
                            row.handle?.let { openUrl(context, "https://x.com/" + it) }
                        }
                    } else {
                        // Dự án chỉ còn trong details không có ExplorerProject để mở
                        // sheet; dựng một bản mỏng từ dòng đã gộp để sheet vẫn mở
                        // được (dossier nằm ở explorer.details như mọi dự án khác).
                        projectSheet = explorer.projects.firstOrNull { it.slug == row.key }
                            ?: explorer.hot?.projects?.firstOrNull { it.slug == row.key }
                            ?: ExplorerProject(
                                name = row.name,
                                slug = row.key,
                                img = row.img,
                                tvl = row.tvl,
                                g7 = row.g7,
                                age = row.age,
                                chains = listOfNotNull(row.chain),
                            )
                    }
                },
            )
        }
        if (rows.isEmpty()) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                EmptyPane("NO PROJECT DATA · CHECK PIPELINE")
            }
        }
    }

    projectSheet?.let { p ->
        ProjectSheet(
            project = p,
            detail = explorer.details[p.slug],
            onDismiss = { projectSheet = null },
        )
    }
}

/**
 * Ô của grid PROJECTS (22/10, chốt từ preview `proj-real-ui.html`).
 *
 * Ba con số theo thứ tự đọc: tên → TVL (to nhất, vì đó là thứ người ta so) →
 * cặp 7 ngày/tuổi. Dossier nằm ngay trên thẻ thay vì bắt mở sheet, cắt ở 3 dòng
 * bằng dấu "…" để hai thẻ cạnh nhau luôn cân nhau.
 *
 * Hai vạch ngang là đủ: dưới khối TVL và trên footer. Khung thẻ đã tách các thẻ,
 * thêm vạch giữa chúng là nhiễu.
 */
@Composable
private fun ProjectCard(
    row: ExplorerProjectRow,
    onClick: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // 22/10 (user: "bỏ kiểu bo cong, m không thấy style UI hiện tại à?"): app này
    // KHÔNG bo góc — ChuCard dùng RectangleShape + viền border. Dùng lại chính
    // ChuCard thay vì tự vẽ nền, để thẻ project khớp summary card và mọi card khác
    // (kể cả gradient nửa trên/nửa dưới khi LocalDashboardRefined bật).
    ChuCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(start = 11.dp, end = 11.dp, top = 11.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                RemoteLogo(url = row.img, fallback = "◆", tint = colors.accent, size = 24.dp)
                Spacer(Modifier.width(8.dp))
                ChuText(
                    row.name,
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.heightIn(min = (13.sp.value * 1.3f * 2).dp),
                )
            }
            // Số chính: dự án = TVL, account = followers. Cùng một vị trí trên thẻ
            // để hai loại dòng đọc được cùng một nhịp mắt.
            val isAccount = row.kind == ProjectRowKind.ACCOUNT
            // 23/10: account là DỰ ÁN — có TVL thì hiện TVL như mọi dự án, chỉ
            // khi DefiLlama chưa có mới lui về followers. Không vẽ "$0" cho dự án
            // chưa có TVL (người đọc sẽ tưởng dự án chết).
            val hasTvl = row.tvl != null && row.tvl > 0.0
            Column {
                ChuText(
                    when {
                        !isAccount -> "TVL"
                        hasTvl -> "TVL"
                        else -> "FOLLOWERS"
                    },
                    style = type.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                )
                ChuText(
                    when {
                        !isAccount -> DeFiFormatter.formatUsdCompact(row.tvl)
                        hasTvl -> DeFiFormatter.formatUsdCompact(row.tvl)
                        else -> row.followers ?: "—"
                    },
                    style = type.title.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.textPrimary,
                    maxLines = 1,
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 9.dp)
                    .height(1.dp)
                    .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f)) {
                    ChuText(
                        if (isAccount) "Bài đăng" else "7 ngày",
                        style = type.labelSmall,
                        color = colors.textMuted,
                        maxLines = 1,
                    )
                    ChuText(
                        if (isAccount) (row.posts?.toString() ?: "—")
                        else DeFiFormatter.formatPercent(row.g7, decimals = 1),
                        style = type.label.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (isAccount) colors.textPrimary else pctColor(row.g7, colors),
                        maxLines = 1,
                    )
                }
                Column(Modifier.weight(1f)) {
                    ChuText(
                        if (isAccount) "Endorsers" else "Tuổi",
                        style = type.labelSmall,
                        color = colors.textMuted,
                        maxLines = 1,
                    )
                    ChuText(
                        if (isAccount) "${row.endorsers}"
                        else when {
                            row.age == null -> "—"
                            row.age == 0 -> "mới"
                            else -> "${row.age}d"
                        },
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
            val summary = row.summary
            if (summary != null) {
                ChuText(
                    summary,
                    style = type.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                // 23/10 (user: "vẫn hiển thị nhưng coi như là không thu thập được"):
                // account không khớp DefiLlama và không có website thì nói đúng sự
                // thật là chưa thu thập được, thay vì "chưa có dossier" (câu đó dành
                // cho dự án đã biết tới nhưng dossier chưa viết xong).
                ChuText(
                    if (isAccount) "Chưa thu thập được thông tin dự án."
                    else "Chưa có dossier cho dự án này.",
                    style = type.labelSmall,
                    color = colors.textMuted,
                    maxLines = 2,
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .height(1.dp)
                    .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Chấm vàng nhỏ = số TVL/g7 lấy từ dossier quá hạn. 13/31 dự án rơi
                // vào trạng thái này, nên nó phải đọc được mà không la thành cảnh báo.
                if (row.stale) {
                    Box(
                        Modifier
                            .size(5.dp)
                            .background(colors.warning.copy(alpha = 0.85f), RoundedCornerShape(50)),
                    )
                    Spacer(Modifier.width(5.dp))
                }
                ChuText(
                    buildString {
                        // Account có website tự khai thì hiện nó — đó là trang agent
                        // đọc khi DefiLlama không có dự án, và bấm được để mở.
                        val web = row.website
                        if (isAccount && !web.isNullOrBlank()) {
                            append(web)
                        } else {
                            append(row.chain ?: "DefiLlama")
                            if (row.chainCount > 1) append(" +").append(row.chainCount - 1)
                        }
                    },
                    style = type.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BuzzPane(explorer: ExplorerState, geminiKey: String) {
    val context = LocalContext.current
    // Bản dịch nằm trong store theo tweet; tick này ép hàng đọc lại sau khi sheet dịch xong.
    var viTick by remember { mutableIntStateOf(0) }
    var buzzSheet by remember { mutableStateOf<ExplorerBuzz?>(null) }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        // 30/9 review: key theo name crash "Key was already used" khi 2 buzz cùng
        // account — key theo translationKey (url, fallback name|ts).
        items(explorer.x, key = { it.translationKey() }) { b ->
            val vi = remember(b.translationKey(), viTick) {
                BuzzTranslationStore.get(context, b.translationKey())
            }
            BuzzCard(buzz = b, vi = vi, onClick = { buzzSheet = b })
        }
        if (explorer.x.isEmpty()) {
            item(key = "empty") { EmptyPane("NO X DATA · CHECK PIPELINE") }
        }
    }

    buzzSheet?.let { b ->
        if (b.newProject) {
            ProjectDetailSheet(
                title = b.name,
                subtitle = listOfNotNull(b.age?.let { "${it}D" }, b.event?.replace("_", " ")).joinToString(" · "),
                detail = explorer.details[b.slug],
                headline = b.head,
                url = b.url,
                onDismiss = { buzzSheet = null },
            )
        } else {
            BuzzSheet(
                buzz = b,
                geminiKey = geminiKey,
                onTranslated = { viTick++ },
                onDismiss = { buzzSheet = null },
            )
        }
    }
}

/**
 * FOLLOW (29/9, user): account MỚI toanh trên For You + user chưa follow + được ≥2
 * account user follow repost/nhắc (pipeline explorer.py `_follow`).
 * 30/9 (user chốt B): thẻ hiện bio luôn (pipeline scrape profile) — ấn AVATAR → X
 * để follow tay, thân thẻ không bấm (app không tự follow, chỉ đọc).
 */
@Composable
internal fun FollowPane(
    explorer: ExplorerState,
    hidden: Set<String> = emptySet(),
    onHide: (String) -> Unit = {},
    onUnhideAll: () -> Unit = {},
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val context = LocalContext.current
    // Ẩn theo handle thường (29/9 user: acc to không muốn follow) — pref local, khớp
    // cả @Handle lẫn handle.
    val norm = { h: String -> h.trim().lowercase().removePrefix("@") }
    // 30/9 review: normalize CẢ set ẩn (handle lưu thô @Foo/hoa là ẩn không dính) +
    // distinctBy chống pipeline trả trùng handle văng app.
    val hiddenNorm = remember(hidden) { hidden.map(norm).toSet() }
    val visible = remember(explorer.follow, hiddenNorm) {
        explorer.follow.filter { norm(it.handle) !in hiddenNorm }
            .distinctBy { norm(it.handle) }
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        if (hidden.isNotEmpty()) {
            item(key = "unhide") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onUnhideAll)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChuText(
                        "đang ẩn ${hidden.size} · BỎ ẨN",
                        style = type.labelSmall,
                        color = colors.textMuted,
                    )
                }
            }
        }
        items(visible, key = { it.handle }) { f ->
            val endorsers = f.endorsers.take(3).joinToString(" · ")
            // 30/9 review: handle rỗng thì avatar không bấm (trước rơi về x.com/).
            val goX = { openUrl(context, f.url?.takeIf { it.isNotBlank() } ?: xUrl(f.handle)) }
            val canX = f.handle.isNotBlank()
            // Tên hiển thị = display name pipeline scrape (rỗng trên data cũ → handle).
            val showName = f.name.takeIf { it.isNotBlank() && !it.equals(f.handle, ignoreCase = true) }
            KohiSelectableRow(
                selected = false,
                tone = colors.accent,
                onClick = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = if (canX) Modifier.clickable(onClick = goX) else Modifier,
                            contentAlignment = Alignment.Center,
                        ) {
                            RemoteLogo(url = f.img, fallback = "@", tint = colors.accent, size = 30.dp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            if (showName != null) {
                                ChuText(
                                    showName,
                                    style = type.label.copy(fontWeight = FontWeight.Bold),
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            ChuText(
                                "@${f.handle}",
                                style = if (showName != null) type.labelSmall else type.label.copy(fontWeight = FontWeight.Bold),
                                color = if (showName != null) colors.textMuted else colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        ChuText(
                            "✕",
                            style = type.label.copy(fontWeight = FontWeight.Bold),
                            color = colors.textMuted,
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .clickable { onHide(f.handle) },
                        )
                    }
                    if (f.bio.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        ChuText(
                            f.bio,
                            style = type.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val stats = buildList {
                        if (f.followers.isNotBlank()) add("${f.followers} followers")
                        if (endorsers.isNotBlank()) add("via $endorsers")
                        if (f.nPosts > 0) add("${f.nPosts} posts")
                    }.joinToString(" · ")
                    if (stats.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        ChuText(
                            stats,
                            style = type.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                            ),
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (visible.isEmpty()) {
            item(key = "empty") { EmptyPane(if (explorer.follow.isEmpty()) "NO NEW ACCOUNTS · CHECK PIPELINE" else "ĐÃ ẨN HẾT · BỎ ẨN Ở TRÊN") }
        }
    }
}

/**
 * Pane WATCH (5/10, user: "gộp gainer vs token vào làm 1 tab, hiện hết token của mình
 * xong nối xuống gainer luôn"): MỘT LazyColumn — token của mình trước, rồi tới
 * gainer; cuộn liền một mạch (không lồng LazyColumn). Sheet chi tiết gainer giữ
 * nguyên như pane GAINERS cũ.
 *
 * [merged] (22/10, chốt PA C): bubble MONEY bật cờ này — bỏ hẳn nhãn "GAINERS"
 * (logo mũi tên ▲ đã nói gainer là gì, không cần một dòng chữ nữa) và bỏ hairline
 * từng dòng, chỉ còn MỘT vạch làm mốc giữa token của mình và phần gainer.
 * Dashboard gọi với merged=false: user chốt "đừng bỏ vạch phân cách giữa các đồng
 * coin, nó làm việc nhìn khó hơn" — ở đó vạch từng dòng là phụ trợ đọc, không
 * phải trang trí.
 */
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
    val imgs = explorer?.imgs ?: emptyMap()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        items(items, key = { "tok:" + it.symbol }) { token ->
            WatchlistTokenRow(
                token = token,
                img = imgs[token.symbol],
                // 6/10 (user: "riêng btc thì bỏ dòng hold bao nhiêu"): BTC ẩn số đang giữ.
                hold = if (token.symbol.equals("BTC", ignoreCase = true)) {
                    null
                } else if (token.totalUsd > 0.0) {
                    formatMoney(token.totalUsd, moneyDisplay, vndRate, compact = true)
                } else {
                    "—"
                },
                compact = compact,
                // Bubble gộp: chữ "hold" không cần nói, số to bên cạnh đã là giá
                // trị giữ. Dashboard giữ nguyên (ở đó có cả giá và số đang giữ).
                bareHold = merged,
                showDivider = !merged,
            )
        }
        if (items.isEmpty()) {
            item(key = "empty-tok") { EmptyPane("NO TOKENS IN WATCHLIST") }
        }
        if (!merged) {
            item(key = "gain-head") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, top = if (compact) 6.dp else 10.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChuText("GAINERS", style = type.labelSmall, color = colors.textMuted)
                    Box(
                        Modifier
                            .weight(1f)
                            .height(1.dp)
                            .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
                    )
                }
            }
        } else if (gains.isNotEmpty() && items.isNotEmpty()) {
            // PA C: đúng MỘT vạch giữa hai vùng, làm mốc khi cuộn. Không nhãn chữ.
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
            GainRow(
                gain = g,
                onClick = { gainSheet = g },
                compact = compact,
                showDivider = !merged,
            )
        }
        if (gains.isEmpty()) {
            item(key = "empty-gain") {
                EmptyPane(if (explorer == null) "NO EXPLORER DATA (SCAN PENDING)" else "NO GAINER DATA · CHECK PIPELINE")
            }
        }
    }

    gainSheet?.let { g ->
        GainerSheet(gain = g, onDismiss = { gainSheet = null })
    }
}

@Composable
private fun GainRow(
    gain: ExplorerGain,
    onClick: () -> Unit,
    compact: Boolean = false,
    /** false = bỏ hairline dưới dòng (bubble gộp: chỉ còn một vạch phân vùng). */
    showDivider: Boolean = true,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val line2 = if (compact) {
        null
    } else {
        buildString {
            append("#").append(gain.rank ?: "—")
            append(" · vol ").append(gain.vol24?.let { DeFiFormatter.formatUsdCompact(it) } ?: "—")
            gain.volx?.let { append(" · ×").append(String.format(Locale.US, "%.1f", it)) }
        }
    }
    KohiSelectableRow(
        selected = false,
        tone = colors.accent,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = if (compact) 4.dp else 6.dp),
        divider = showDivider,
    ) {
        // Bubble gộp (PA C): logo mũi tên ▲ thay vì icon của token — đây là cách
        // nói "không phải token của mình" mà không tốn một dòng chữ "GAINERS" nào.
        if (compact) {
            // 18dp = size mặc định của RemoteLogo, để cột ticker thẳng hàng với
            // các dòng token phía trên.
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                ChuText("▲", style = type.labelSmall, color = colors.textMuted)
            }
        } else {
            RemoteLogo(url = gain.img, fallback = "◆", tint = colors.accent)
        }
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
                if (!compact && gain.name.isNotBlank()) {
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
 * Thẻ BUZZ nền trong suốt như các hàng khác, phân cách bằng vạch mỏng (user chốt 27/9:
 * "để cùng màu, phân cách bằng vạch mỏng như mấy cái kia" — trước là ChuCard nền surface
 * + viền). Có bản dịch thì thân chuyển xanh + chip BẢN GỐC.
 */
@Composable
private fun BuzzCard(
    buzz: ExplorerBuzz,
    vi: String?,
    onClick: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val likes = buzz.likes?.takeIf { it > 0 }?.let {
        if (it >= 1000) String.format(Locale.US, "%.1fk", it / 1000.0) else "$it"
    }
    val meta = if (buzz.newProject) {
        listOfNotNull(buzz.age?.let { "${it}D" }, buzz.event?.replace("_", " "))
            .joinToString(" · ")
    } else {
        listOfNotNull(buzzWhen(buzz.postTs), likes?.let { "♥ $it" }).joinToString(" · ")
    }
    val body = vi ?: buzz.head
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RemoteLogo(url = buzz.img, fallback = "@", tint = colors.accent, size = 28.dp)
                Spacer(Modifier.width(8.dp))
                if (buzz.newProject) {
                    Box(
                        modifier = Modifier
                            .background(colors.warning, RoundedCornerShape(2.dp))
                            .padding(horizontal = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ChuText(
                            "NEW",
                            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.onAccent,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(5.dp))
                }
                ChuText(
                    buzz.name,
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (meta.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    ChuText(
                        meta,
                        style = type.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.textMuted,
                        maxLines = 1,
                    )
                }
            }
            if (body.isNotBlank()) {
                // 28/9 (user: content buzz to lên xíu) bodySmall 12 -> body 14.
                // 1/10 (user: buzz detail dễ đọc hơn): $ticker xanh lá, @mention xanh dương.
                BasicText(
                    text = highlightBuzz(body, colors.success, colors.accentSecondary),
                    style = type.body.copy(color = if (vi != null) colors.success else colors.textSecondary),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChuText(
                    if (buzz.newProject) {
                        "project dossier · ${buzz.event?.replace("_", " ") ?: "new"}"
                    } else {
                        "${buzz.n ?: 0} accounts" + if (buzz.launch) " · launch" else ""
                    },
                    style = type.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                )
                // Chip chỉ là dấu hiệu — chạm cả thẻ mở sheet, nút DỊCH thật nằm trong đó.
                Box(
                    modifier = Modifier
                        .border(1.dp, colors.accent, RoundedCornerShape(2.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    ChuText(
                        if (vi != null) "BẢN GỐC" else "DỊCH",
                        style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.accent,
                        maxLines = 1,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
        )
    }
}

@Composable
private fun ProjectSheet(
    project: ExplorerProject,
    detail: ExplorerProjectDetail?,
    onDismiss: () -> Unit,
) {
    ProjectDetailSheet(
        title = project.name,
        subtitle = listOfNotNull(project.cat, project.chains.joinToString(" · ").ifBlank { null }).joinToString(" · "),
        detail = detail,
        fallback = project,
        url = project.url,
        onDismiss = onDismiss,
    )
}

/**
 * One project = one dossier.  The app never uses a generic market sheet for a
 * project: facts come from the pipeline, prose comes from the daily researcher,
 * and every source is tappable.  If the dossier is missing/stale the sheet says
 * so instead of silently presenting old data as fresh.
 */
@Composable
private fun ProjectDetailSheet(
    title: String,
    subtitle: String,
    detail: ExplorerProjectDetail?,
    fallback: ExplorerProject? = null,
    headline: String? = null,
    url: String? = null,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val f = detail?.facts
    val tvl = f?.tvl ?: fallback?.tvl
    val g7 = f?.g7 ?: fallback?.g7
    val g30 = f?.g30 ?: fallback?.g30
    val age = f?.age ?: fallback?.age
    val audits = f?.audits ?: fallback?.audits
    val up14 = f?.up14 ?: fallback?.up14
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
                "AGE" to (age?.let { "${it}D" } ?: "—"),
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
            headline?.takeIf { it.isNotBlank() }?.let {
                SheetSection("LATEST SIGNAL")
                ChuText(it, style = type.bodySmall, color = colors.textSecondary)
            }
            fallback?.why?.takeIf { it.isNotBlank() }?.let {
                SheetSection("PIPELINE CALL")
                ChuText(it, style = type.bodySmall, color = colors.textSecondary)
            }
            fallback?.desc?.takeIf { it.isNotBlank() }?.let {
                SheetSection("ABOUT")
                ChuText(it, style = type.bodySmall, color = colors.textSecondary)
            }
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
            if (detail.summary.isNotBlank()) {
                SheetSection("SUMMARY")
                ChuText(detail.summary, style = type.bodySmall, color = colors.textSecondary)
            }
            if (detail.what.isNotBlank()) {
                SheetSection("WHAT IT DOES")
                ChuText(detail.what, style = type.bodySmall, color = colors.textSecondary)
            }
            if (detail.why.isNotBlank()) {
                SheetSection("WHY NOW")
                ChuText(detail.why, style = type.bodySmall, color = colors.textSecondary)
            }
            if (detail.traction.isNotBlank()) {
                SheetSection("TRACTION")
                ChuText(detail.traction, style = type.bodySmall, color = colors.textSecondary)
            }
            if (detail.token.isNotBlank()) {
                SheetSection("TOKEN / POINTS")
                ChuText(detail.token, style = type.bodySmall, color = colors.textSecondary)
            }
            if (detail.yieldText.isNotBlank()) {
                SheetSection("YIELD")
                ChuText(detail.yieldText, style = type.bodySmall, color = colors.textSecondary)
            }
            DetailBullets("RISKS", detail.risks)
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
        val tw = fallback?.tw?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }
        val site = (fallback?.url ?: url)?.takeIf { it.isNotBlank() }
        if (tw != null || site != null) {
            SheetSection("LINKS")
            tw?.let { LinkLine("x.com/$it", xUrl(it)) }
            site?.let { LinkLine(it, httpUrl(it)) }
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

private fun verdictColor(verdict: String?, colors: ChuColorPalette): Color? = when (verdict) {
    "ENTRY" -> colors.success
    "AVOID" -> colors.error
    "WATCH" -> colors.warning
    else -> null
}

/** Tấm chi tiết gainer (mock 27/9): grid 5 ô + DRIVER / VÌ SAO / HỌ, nút COINGECKO ↗. */
@Composable
private fun GainerSheet(
    gain: ExplorerGain,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val context = LocalContext.current
    SheetFrame(
        title = "${gain.sym} · ${gain.name}",
        subtitle = "#${gain.rank ?: "—"} · mcap ${DeFiFormatter.formatUsdCompact(gain.mcap)}",
        onDismiss = onDismiss,
    ) {
        SheetGrid(
            listOf(
                "VOL 24H" to (gain.vol24?.let { DeFiFormatter.formatUsdCompact(it) } ?: "—"),
                "VOL ×30D" to (gain.volx?.let { String.format(Locale.US, "×%.1f", it) } ?: "—"),
                "24H" to (gain.chg24?.let { DeFiFormatter.formatPercent(it, decimals = 1) } ?: "—"),
                "7D" to (gain.chg7d?.let { DeFiFormatter.formatPercent(it, decimals = 1) } ?: "—"),
                "30D" to (gain.chg30d?.let { DeFiFormatter.formatPercent(it, decimals = 1) } ?: "—"),
            ),
        )
        gain.driver?.takeIf { it.isNotBlank() }?.let { d ->
            SheetSection("DRIVER")
            ChuText(d, style = type.bodySmall, color = colors.textSecondary)
        }
        if (gain.why.isNotBlank()) {
            SheetSection("VÌ SAO")
            ChuText(gain.why, style = type.bodySmall, color = colors.textSecondary)
        }
        if (gain.family.isNotBlank()) {
            SheetSection("HỌ / PEER")
            ChuText(gain.family, style = type.bodySmall, color = colors.textSecondary)
        }
        gain.asset?.let { asset ->
            ChuButton(
                onClick = { openUrl(context, "https://www.coingecko.com/en/coins/$asset") },
                variant = ChuButtonVariant.Outlined,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                ChuText("COINGECKO ↗", style = type.label.copy(fontWeight = FontWeight.Bold), color = colors.accent)
            }
        }
    }
}

/**
 * Tấm chi tiết buzz (mock 27/9): POST 14/21, DỊCH ▸ → ĐANG DỊCH… → VI (badge xanh)
 * → BẢN GỐC; bản dịch cache theo tweet (BuzzTranslationStore), gọi Gemini bằng khoá
 * dán trong Settings. Bấm MỞ X mở bài gốc.
 */
@Composable
private fun BuzzSheet(
    buzz: ExplorerBuzz,
    geminiKey: String,
    onTranslated: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transKey = buzz.translationKey()
    var vi by remember(transKey) { mutableStateOf(BuzzTranslationStore.get(context, transKey)) }
    var showVi by remember(transKey) { mutableStateOf(vi != null) }
    var busy by remember(transKey) { mutableStateOf(false) }
    var failed by remember(transKey) { mutableStateOf(false) }

    SheetFrame(
        title = buzz.name,
        subtitle = listOfNotNull(
            buzzWhen(buzz.postTs),
            "♥ ${buzz.likes ?: 0}",
            "${buzz.n ?: 0} accounts",
            if (buzz.launch) "launch" else null,
        ).joinToString(" · "),
        badge = if (vi != null) "VI" else null,
        onDismiss = onDismiss,
    ) {
        val viet = if (showVi) vi else null
        if (viet != null) {
            SheetSection("POST · TIẾNG VIỆT")
            BasicText(
                text = highlightBuzz(viet, colors.success, colors.accentSecondary),
                style = type.body.copy(color = colors.success),
            )
            ChuText(buzz.head, style = type.labelSmall, color = colors.textMuted)
        } else {
            SheetSection("POST")
            BasicText(
                text = highlightBuzz(buzz.head, colors.success, colors.accentSecondary),
                style = type.body.copy(color = colors.textSecondary),
            )
        }
        if (buzz.by.isNotEmpty()) {
            SheetSection("MENTIONED BY (${buzz.by.size})")
            BasicText(
                text = highlightBuzz(buzz.by.joinToString("  "), colors.success, colors.accentSecondary),
                style = type.bodySmall.copy(color = colors.textSecondary),
            )
        }
        if (buzz.yields.isNotEmpty()) {
            SheetSection("YIELDS")
            ChuText(buzz.yields.joinToString("  ·  "), style = type.bodySmall, color = colors.textSecondary)
        }
        if (buzz.url != null) {
            SheetSection("LINKS")
            LinkLine(buzz.url, buzz.url)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ChuButton(
                onClick = {
                    when {
                        busy -> Unit
                        vi != null -> showVi = !showVi
                        // Chưa có khoá: hint "CẦN KHOÁ GEMINI" ngay dưới hàng nút.
                        geminiKey.isBlank() -> failed = false
                        else -> scope.launch {
                            busy = true
                            failed = false
                            val out = withContext(Dispatchers.IO) { GeminiTranslator.translate(geminiKey, buzz.head) }
                            busy = false
                            if (out != null) {
                                BuzzTranslationStore.put(context, transKey, out)
                                vi = out
                                showVi = true
                                onTranslated()
                            } else {
                                failed = true
                            }
                        }
                    }
                },
                variant = ChuButtonVariant.Outlined,
                modifier = Modifier.weight(1f),
                enabled = !busy,
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                ChuText(
                    when {
                        busy -> "ĐANG DỊCH…"
                        vi != null && showVi -> "BẢN GỐC"
                        else -> "DỊCH ▸"
                    },
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = if (busy) colors.textMuted else colors.accent,
                )
            }
            ChuButton(
                onClick = { openUrl(context, buzz.url) },
                variant = ChuButtonVariant.Filled,
                modifier = Modifier.weight(1f),
                enabled = buzz.url != null,
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                ChuText(
                    "MỞ X ↗",
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = colors.onAccent,
                )
            }
        }
        if (geminiKey.isBlank()) {
            ChuText("CẦN KHOÁ GEMINI · SETTINGS", style = type.labelSmall, color = colors.warning)
        }
        if (failed) {
            ChuText("DỊCH LỖI — THỬ LẠI", style = type.labelSmall, color = colors.error)
        }
    }
}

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
    KohiBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 560.dp riêng từng sheet, đừng gộp const chung.
                .heightIn(max = 560.dp)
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
                KohiCompactAction(label = "CLOSE", onClick = onDismiss)
            }
            content()
        }
    }
}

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

@Composable
internal fun EmptyPane(text: String) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ChuText(text, style = type.labelSmall, color = colors.textMuted)
    }
}

/** Epoch giây (explorer.json "when") → "26/09 08:59" theo giờ máy. */
private fun buzzWhen(ts: Long?): String? =
    ts?.let { SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(it * 1000L)) }

private fun pctColor(value: Double?, colors: ChuColorPalette): Color = when {
    value == null -> colors.textMuted
    value >= 0 -> colors.success
    else -> colors.error
}

/** Khoá cache bản dịch — url bài là định danh bền nhất. */
private fun ExplorerBuzz.translationKey(): String =
    url ?: "$name|${postTs ?: 0L}"

/**
 * Tô màu thực thể trong text buzz (1/10 user: dễ đọc hơn): $ticker xanh lá,
 * @mention xanh dương, còn lại giữ màu style gọi. Cùng họ với highlightName của portal.
 */
internal fun highlightBuzz(text: String, ticker: Color, mention: Color): AnnotatedString {
    if (text.isEmpty()) return AnnotatedString("")
    val marks = arrayOfNulls<Color>(text.length)
    val tickRe = Regex("\\\$[A-Za-z][A-Za-z0-9]{1,14}")
    val menRe = Regex("@[A-Za-z0-9_]{3,15}")
    for (m in tickRe.findAll(text)) {
        for (j in m.range) marks[j] = ticker
    }
    for (m in menRe.findAll(text)) {
        for (j in m.range) if (marks[j] == null) marks[j] = mention
    }
    return buildAnnotatedString {
        var start = 0
        while (start < text.length) {
            val c = marks[start]
            var end = start
            while (end < text.length && marks[end] == c) end++
            val seg = text.substring(start, end)
            if (c != null) withStyle(SpanStyle(color = c)) { append(seg) } else append(seg)
            start = end
        }
    }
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

/** handle X (explorer.json không kèm @) → link; lỡ là URL đầy đủ thì giữ nguyên. */
private fun xUrl(handle: String): String {
    val h = handle.trim().removePrefix("@")
    return if (h.startsWith("http://") || h.startsWith("https://")) h else "https://x.com/$h"
}
