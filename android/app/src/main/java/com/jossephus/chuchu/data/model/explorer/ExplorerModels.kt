package com.jossephus.chuchu.data.model.explorer

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Payload out/explorer.json do mkt/explorer.py gộp (26/9): newprojects + scout +
 * discover + WATCH (trend/gain/imgs, 27/9). Dashboard chỉ đọc đúng file này —
 * logic gộp nằm bên pipeline, app không port lại.
 */
@Serializable
data class ExplorerState(
    val ts: String = "",
    val tsnp: String = "",
    val tssc: String = "",
    val tsdc: String = "",
    /** Giờ cập nhật bảng TRENDING (mkt_snap/trending) — band WATCH · TRENDING. */
    val tstr: String = "",
    /** Lần refresh dossier dự án gần nhất (out/project_details.json). */
    val tsdt: String = "",
    /** Sàn volume của danh sách gainer (gainers.json min_vol) — band GAINERS in "VOL ≥ …". */
    val gmin: Double? = null,
    /** {SYM: ảnh} top 500 CoinGecko — logo cho hàng token trong WATCH (mock chốt 27/9). */
    val imgs: Map<String, String> = emptyMap(),
    val trend: List<ExplorerTrend> = emptyList(),
    val gain: List<ExplorerGain> = emptyList(),
    val projects: List<ExplorerProject> = emptyList(),
    val yields: List<ExplorerYield> = emptyList(),
    val x: List<ExplorerBuzz> = emptyList(),
    /** Buzz V3 tách lane MARKET (macro/AI/KOL) khỏi ALPHA. App chưa render tab này. */
    val market: List<ExplorerMarket> = emptyList(),
    /** Dossier 24h theo slug: nguồn sự thật cho ProjectSheet và NEW-project Buzz cards. */
    val details: Map<String, ExplorerProjectDetail> = emptyMap(),
    /** Subtab FOLLOW (29/9): account mới trên For You + chưa follow + ≥2 endorsers. */
    val follow: List<ExplorerFollow> = emptyList(),
    /**
     * Khối `hot` do pipeline ghi (22/10): dự án TVL tăng mạnh nhất 7 ngày, gồm
     * `projects` · `pools` · `gainers`. App chỉ dùng `projects` — nó là nguồn
     * DUY NHẤT có những dự án không nằm trong `projects` (dự án mới/đang nổi),
     * nên bỏ qua là mất dự án khỏi tab PROJECTS.
     */
    val hot: ExplorerHot? = null,
)

/**
 * `out/explorer.json` → `hot`: dự án có TVL tăng mạnh nhất 7 ngày (g7), cộng pool
 * và gainer đi kèm. Chỉ `projects` được dùng; `pools`/`gainers` để dành cho
 * band khác, khai ở đây để payload đầy đủ rõ ràng thay vì bị parser bỏ im lặng.
 */
@Serializable
data class ExplorerHot(
    val projects: List<ExplorerProject> = emptyList(),
)

/**
 * Một dòng FOLLOW: account dự án mới toanh, user chưa follow, được các account
 * user follow nhắc/repost lại (endorsers). 30/9: thẻ hiện bio luôn (pipeline scrape
 * profile, cache 7 ngày) — ấn avatar → X, thân thẻ không bấm.
 */
@Serializable
data class ExplorerFollow(
    val handle: String = "",
    val name: String = "",
    val img: String? = null,
    val endorsers: List<String> = emptyList(),
    @SerialName("n_posts") val nPosts: Int = 0,
    val url: String? = null,
    val head: String = "",
    val bio: String = "",
    val followers: String = "",
    /**
     * TVL DefiLlama khớp cho dự án này (23/10). Cộng các protocol cùng `twitter`
     * nếu một dự án có nhiều phần (paradex = Bridge+Perps+Spot+Options). null =
     * DefiLlama chưa có — KHÔNG phải 0, và không được vẽ thành $0.
     */
    val tvl: Double? = null,
    @SerialName("llama_slug") val llamaSlug: String? = null,
    /**
     * Website dự án tự khai trên X (khối UserUrl). Khi DefiLlama không có dự án,
     * đây là trang để agent đọc trước khi viết dossier; app cũng hiện link này.
     */
    val website: String? = null,
)

/** Một dòng TRENDING: thứ tự = hạng trending CoinGecko, mc_rank = hạng vốn hoá. */
@Serializable
data class ExplorerTrend(
    val sym: String,
    val name: String = "",
    val px: Double? = null,
    val chg: Double? = null,
    val img: String? = null,
    @SerialName("mc_rank") val mcRank: Int? = null,
    val vol: Double? = null,
)

/** Một dòng GAINERS: 24h trước, phần chỉ lọt top 7 ngày xếp sau (pipeline sắp). */
@Serializable
data class ExplorerGain(
    val sym: String,
    /** id CoinGecko (out/gainers.json "asset") — nút COINGECKO ↗ trong sheet. */
    val asset: String? = null,
    val name: String = "",
    val rank: Int? = null,
    val mcap: Double? = null,
    val vol24: Double? = null,
    /** vol 24h / vol trung bình 30 ngày. */
    val volx: Double? = null,
    val chg24: Double? = null,
    /** Giá USD hiện tại (28/9, user: gainer show cả giá) — pipeline lấy từ CoinGecko. */
    val px: Double? = null,
    val chg7d: Double? = null,
    val chg30d: Double? = null,
    val img: String? = null,
    val driver: String? = null,
    val why: String = "",
    val family: String = "",
)

@Serializable
data class ExplorerProject(
    val name: String,
    val img: String? = null,
    val slug: String = "",
    val cat: String? = null,
    val chains: List<String> = emptyList(),
    val age: Int? = null,
    val tvl: Double? = null,
    val g7: Double? = null,
    val g30: Double? = null,
    val up14: Double? = null,
    val flags: List<String> = emptyList(),
    val action: String? = null,
    val why: String? = null,
    val audits: Int? = null,
    val tw: String? = null,
    val url: String? = null,
    val desc: String = "",
    @SerialName("n_pools") val nPools: Int? = null,
    val points: String = "",
)

@Serializable
data class ExplorerYield(
    val name: String,
    val img: String? = null,
    val chain: String? = null,
    val project: String? = null,
    val kind: String? = null,
    val lane: String? = null,
    val net: Double? = null,
    val risk: Double? = null,
    val why: String = "",
    val tvl: Double? = null,
    val flags: List<String> = emptyList(),
    val url: String? = null,
    val lltv: Double? = null,
    val lev: Double? = null,
    val bnet: Double? = null,
    val cy: Double? = null,
)

@Serializable
data class ExplorerProjectDetail(
    val slug: String = "",
    val name: String = "",
    @SerialName("checked_at") val checkedAt: Long? = null,
    @SerialName("as_of") val asOf: Long? = null,
    val status: String = "",
    val verdict: String = "UNKNOWN",
    val confidence: Double = 0.0,
    val summary: String = "",
    val what: String = "",
    val why: String = "",
    val traction: String = "",
    val token: String = "",
    @SerialName("yield") val yieldText: String = "",
    val risks: List<String> = emptyList(),
    val catalysts: List<String> = emptyList(),
    val team: String = "",
    val backers: String = "",
    val sources: List<ExplorerSource> = emptyList(),
    val facts: ExplorerDetailFacts = ExplorerDetailFacts(),
    val error: String? = null,
)

@Serializable
data class ExplorerSource(
    val label: String = "",
    val url: String = "",
)

@Serializable
data class ExplorerDetailFacts(
    val tvl: Double? = null,
    val g7: Double? = null,
    val g30: Double? = null,
    @SerialName("age_d") val age: Int? = null,
    val up14: Double? = null,
    val audits: Int? = null,
    val chains: List<String> = emptyList(),
    val category: String? = null,
    val action: String? = null,
    val token: String? = null,
    val description: String = "",
    val pools: List<ExplorerDetailPool> = emptyList(),
)

@Serializable
data class ExplorerDetailPool(
    val symbol: String? = null,
    val chain: String? = null,
    val apy: Double? = null,
    val base: Double? = null,
    val reward: Double? = null,
    val tvl: Double? = null,
)

@Serializable
data class ExplorerMarket(
    val name: String = "",
    val kind: String? = null,
    val event: String? = null,
    val score: Double? = null,
    val head: String = "",
    val url: String? = null,
    @SerialName("when") val postTs: Long? = null,
    val why: String = "",
)

@Serializable
data class ExplorerBuzz(
    val name: String,
    val img: String? = null,
    val kind: String? = null,
    val score: Double? = null,
    val n: Int? = null,
    val likes: Int? = null,
    val head: String = "",
    val url: String? = null,
    @SerialName("by") val by: List<String> = emptyList(),
    val launch: Boolean = false,
    val yields: List<String> = emptyList(),
    /** Buzz V3: new | official | signal; NEW projects get their own dossier. */
    val lane: String? = null,
    val event: String? = null,
    val why: String = "",
    val newProject: Boolean = false,
    val age: Int? = null,
    val slug: String? = null,
    // 26/9 user: BUZZ phải hiện NGÀY ĐĂNG bài dẫn — epoch giây do explorer.py tính
    // từ headline_ts; x cũ sắp mới → cũ theo trường này.
    @SerialName("when") val postTs: Long? = null,
)

/**
 * Một dòng của tab PROJECTS — đã GỘP mọi nguồn, sẵn sàng vẽ.
 *
 * Trước 22/10 tab này chỉ đọc `ExplorerState.projects`, nên dự án nằm trong
 * `hot.projects` (TVL tăng mạnh) hoặc chỉ còn trong `details` (rớt khỏi danh sách
 * newprojects) biến mất khỏi app dù dữ liệu vẫn còn trong file. Ba nguồn đó cùng
 * mô tả MỘT dự án bằng `slug`, nên gộp theo slug thay vì bắt pipeline giữ đúng thứ tự.
 *
 * Thứ tự ưu tiên khi cùng một slug có mặt ở nhiều nguồn: `hot` → `projects` →
 * `details`, vì `hot` mới nhất về TVL, `details` chỉ là bản dossier (có thể cũ hơn
 * về số, nhưng là nguồn duy nhất cho dự án đã rớt khỏi hai danh sách kia).
 */
data class ExplorerProjectRow(
    /** Slug để tra dossier và làm key danh sách; dự án cũ không có slug thì dùng tên. */
    val key: String,
    val name: String,
    val img: String?,
    val tvl: Double?,
    val g7: Double?,
    val age: Int?,
    val chain: String?,
    /** Số chain, để vẽ "+N" khi dự án nằm trên nhiều chain. */
    val chainCount: Int,
    /** Dossier của dự án (null = chưa có). */
    val summary: String?,
    /** Dossier quá hạn (pipeline ghi status=stale) — số TVL/g7 có thể đã cũ. */
    val stale: Boolean,
    /**
     * Nguồn gốc của dòng: `PROJECT` = TVL/7D/tuổi; `ACCOUNT` = account X bên
     * subtab FOLLOW (không có TVL, ba số là followers/bài đăng/endorsers).
     * Cùng một khuôn thẻ, khác bộ số — user chốt "gộp tất cả, đổi ba số".
     */
    val kind: ProjectRowKind = ProjectRowKind.PROJECT,
    /** Chỉ ACCOUNT: handle chữ thường, dùng cho URL X khi bấm thẻ. */
    val handle: String? = null,
    /** Chỉ ACCOUNT: số dạng chuỗi như pipeline ghi ("17,3"). */
    val followers: String? = null,
    val posts: Int? = null,
    val endorsers: Int = 0,
    /** Chỉ ACCOUNT: bài mới nhất để lấp chỗ summary. */
    val head: String? = null,
    /** Chỉ ACCOUNT: website dự án tự khai trên X — mở được, và là trang agent đọc. */
    val website: String? = null,
)

enum class ProjectRowKind { PROJECT, ACCOUNT }

/** Gộp `hot.projects` + `projects` + `details` thành một danh sách, xếp TVL giảm dần. */
fun ExplorerState.projectRows(): List<ExplorerProjectRow> {
    // slug → hàng; LinkedHashMap để lần xuất hiện đầu giữ vị trí, rồi sort ở cuối.
    val bySlug = LinkedHashMap<String, ExplorerProjectRow>()

    fun keyOf(slug: String?, name: String): String =
        slug?.trim()?.takeIf { it.isNotBlank() } ?: name.trim().lowercase()

    // 1) hot: ưu tiên cao nhất vì là snapshot TVL mới nhất của pipeline.
    hot?.projects?.forEach { p ->
        val k = keyOf(p.slug, p.name)
        if (k.isBlank()) return@forEach
        bySlug[k] = ExplorerProjectRow(
            key = k,
            name = p.name,
            img = p.img,
            tvl = p.tvl,
            g7 = p.g7,
            age = p.age,
            chain = p.chains.firstOrNull(),
            chainCount = p.chains.size,
            summary = null,   // điền ở bước dossier
            stale = false,
        )
    }
    // 2) projects: chỉ thêm slug CHƯA có, không ghi đè số của hot.
    projects.forEach { p ->
        val k = keyOf(p.slug, p.name)
        if (k.isBlank() || bySlug.containsKey(k)) return@forEach
        bySlug[k] = ExplorerProjectRow(
            key = k,
            name = p.name,
            img = p.img,
            tvl = p.tvl,
            g7 = p.g7,
            age = p.age,
            chain = p.chains.firstOrNull(),
            chainCount = p.chains.size,
            summary = null,
            stale = false,
        )
    }
    // 3) details: dự án chỉ còn trong dossier (đã rớt khỏi hai danh sách) vẫn phải
    // hiện — đây chính là chỗ trước đây làm dự án "mất tích".
    details.forEach { (slug, d) ->
        val k = keyOf(slug, d.name)
        if (k.isBlank()) return@forEach
        val dossier = d.summary.trim().takeIf { it.isNotBlank() }
        val existing = bySlug[k]
        if (existing != null) {
            // Đã có từ hot/projects: chỉ bổ sung dossier, giữ số của nguồn ưu tiên.
            bySlug[k] = existing.copy(
                summary = dossier,
                img = existing.img ?: null,
                stale = d.status.equals("stale", ignoreCase = true),
            )
        } else {
            // Dự án chỉ còn trong dossier: số nằm ở `facts` (payload không lặp
            // tvl/g7/chains ở cấp ngoài), không phải ở detail.
            val f = d.facts
            bySlug[k] = ExplorerProjectRow(
                key = k,
                name = d.name.ifBlank { slug },
                img = null,
                tvl = f.tvl,
                g7 = f.g7,
                age = f.age,
                chain = f.chains.firstOrNull(),
                chainCount = f.chains.size,
                summary = dossier,
                stale = d.status.equals("stale", ignoreCase = true),
            )
        }
    }

    // 22/10 (user: "cả proj, buzz, to follow về hết thành project — mục đích cuối
    // vẫn là săn project"): account FOLLOW cũng thành một dòng trong cùng lưới.
    // Không khớp được với dự án nào (đo thật: 0/19 khớp qua handle, tên, hay tw)
    // nên chúng là dòng RIÊNG, đứng sau mọi dự án; ba số đổi thành followers /
    // bài đăng / endorsers. Thẻ dự án xếp trước vì có TVL để so, account không có.
    follow.forEach { f ->
        val handle = f.handle.trim().lowercase()
        if (handle.isBlank()) return@forEach
        val key = "acct:$handle"
        if (bySlug.containsKey(key)) return@forEach
        bySlug[key] = ExplorerProjectRow(
            key = key,
            name = f.name.ifBlank { f.handle },
            img = f.img,
            // 23/10: TVL DefiLlama khớp qua twitter (cộng các phần cùng dự án).
            // null = chưa có trên DefiLlama, không phải 0.
            tvl = f.tvl,
            g7 = null,
            age = null,
            chain = "@" + f.handle,
            chainCount = 0,
            summary = f.bio.trim().takeIf { it.isNotBlank() }
                ?: f.head.trim().takeIf { it.isNotBlank() },
            stale = false,
            kind = ProjectRowKind.ACCOUNT,
            handle = handle,
            followers = f.followers.trim().takeIf { it.isNotBlank() },
            posts = f.nPosts,
            endorsers = f.endorsers.size,
            website = f.website?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    // Dự án trước (có TVL để xếp), rồi account theo followers giảm dần.
    val projects = bySlug.values.filter { it.kind == ProjectRowKind.PROJECT }
        .sortedByDescending { it.tvl ?: -1.0 }
    val accounts = bySlug.values.filter { it.kind == ProjectRowKind.ACCOUNT }
        .sortedByDescending { it.endorsers }
    return projects + accounts
}
