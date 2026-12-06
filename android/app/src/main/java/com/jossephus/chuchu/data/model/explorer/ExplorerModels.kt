package com.jossephus.chuchu.data.model.explorer

import com.jossephus.chuchu.data.model.dbtop.DbtopJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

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
    /** Coin user đang hold/benchmark (cùng khuôn ExplorerGain để mở sheet dossier). */
    val held: List<ExplorerGain> = emptyList(),
    val yields: List<ExplorerYield> = emptyList(),
    // 23/10: `x`, `market`, `follow` đã bị bỏ khỏi payload cùng pipeline BUZZ/FOLLOW.
    // Tab PROJECTS đọc `ProjectsPayload` (out/projects.json) thay cho ba danh sách này.
    /** Dossier 24h theo slug: nguồn sự thật cho sheet dự án. */
    val details: Map<String, ExplorerProjectDetail> = emptyMap(),
    /** 4/11: dossier coin của GAINERS, theo id CoinGecko (`gain[].asset`). */
    @SerialName("coin_details") val coinDetails: Map<String, ExplorerCoinDetail> = emptyMap(),
    /** 25/11: radar chiến dịch thưởng mới / APR tăng thật trên chain của user (mkt/radar.py). */
    val radar: List<ExplorerRadar> = emptyList(),
)

/** Một sự kiện radar: `kind` = "new" (cơ hội mới) | "boost" (APR tăng thật so với ~24h trước). */
@Serializable
data class ExplorerRadar(
    val id: String = "",
    val src: String? = null,
    val kind: String = "",
    val at: Long = 0L,
    val chain: String? = null,
    val protocol: String? = null,
    val name: String = "",
    val tvl: Double? = null,
    val apr: Double? = null,
    @SerialName("reward_apr") val rewardApr: Double? = null,
    @SerialName("base_apr") val baseApr: Double? = null,
    @SerialName("prev_apr") val prevApr: Double? = null,
    @SerialName("days_left") val daysLeft: Double? = null,
    val rewards: List<String> = emptyList(),
    val url: String? = null,
    val unverified: Boolean = false,
    val live: Boolean = true,
)

/**
 * Decode explorer.json mà một phần tử hỏng KHÔNG kéo chết cả file.
 *
 * 31/10 (user: "sao thi thoảng explorer data của watch lại chết"): kotlinx ném lỗi cho cả
 * payload khi một trường lệch kiểu — 26–27/10 một `age_d` lẻ trong MỘT dossier làm WATCH
 * trống 448 lượt poll liền. Lenient serializer chỉ vá đúng trường đã biết; pipeline đổi
 * thêm trường nào là lại có cơ hội chết. Nên: thử decode nguyên khối (đường nhanh), hỏng
 * thì tách từng mục — gainer/trend/dossier lỗi bị bỏ riêng, phần còn lại vẫn lên.
 * Body không phải JSON (cụt, HTML lỗi) thì vẫn ném — để client giữ bản cũ.
 */
fun decodeExplorer(body: String): ExplorerState =
    runCatching { DbtopJson.decodeFromString(ExplorerState.serializer(), body) }
        .getOrElse { decodeExplorerPiecewise(body) }

private fun decodeExplorerPiecewise(body: String): ExplorerState {
    val root = DbtopJson.parseToJsonElement(body).jsonObject
    fun str(k: String) = (root[k] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
    fun <T> list(k: String, s: KSerializer<T>): List<T> =
        (root[k] as? JsonArray).orEmpty().mapNotNull { runCatching { DbtopJson.decodeFromJsonElement(s, it) }.getOrNull() }
    fun <T> map(k: String, s: KSerializer<T>): Map<String, T> =
        (root[k] as? JsonObject).orEmpty().mapNotNull { (key, el) ->
            runCatching { DbtopJson.decodeFromJsonElement(s, el) }.getOrNull()?.let { key to it }
        }.toMap()
    return ExplorerState(
        ts = str("ts"), tsnp = str("tsnp"), tssc = str("tssc"), tsdc = str("tsdc"),
        tstr = str("tstr"), tsdt = str("tsdt"),
        gmin = (root["gmin"] as? JsonPrimitive)?.doubleOrNull,
        imgs = map("imgs", String.serializer()),
        trend = list("trend", ExplorerTrend.serializer()),
        gain = list("gain", ExplorerGain.serializer()),
        held = list("held", ExplorerGain.serializer()),
        yields = list("yields", ExplorerYield.serializer()),
        details = map("details", ExplorerProjectDetail.serializer()),
        coinDetails = map("coin_details", ExplorerCoinDetail.serializer()),
        radar = list("radar", ExplorerRadar.serializer()),
    )
}

/**
 * `out/projects.json` (23/10) — bảng dự án duy nhất do `mkt discover2` ghi.
 *
 * Tách khỏi `ExplorerState`: bảng này thay cho ba sub-tab cũ (buzz/follow/projects),
 * nên nó có nhịp cập nhật riêng và không nên phụ thuộc explorer.json.
 * Mỗi dòng tự khai `sources` (nguồn nào bắt được) và `signals` (vì sao nó ở đây) —
 * đó là thứ danh sách phẳng cũ không có.
 */
@Serializable
data class ProjectsPayload(
    val ts: Long = 0L,
    val count: Int = 0,
    val projects: List<ProjectEntry> = emptyList(),
)

@Serializable
data class ProjectEntry(
    /** Slug DefiLlama, hoặc `x:<handle>` / `dex:<name>` khi chưa có protocol. */
    val key: String = "",
    val name: String = "",
    val img: String? = null,
    val category: String? = null,
    val chains: List<String> = emptyList(),
    val tvl: Double? = null,
    @SerialName("growth7d") val growth7d: Double? = null,
    @SerialName("age_days") val ageDays: Double? = null,
    @SerialName("handle_x") val handleX: String? = null,
    val website: String? = null,
    /** Mô tả ngắn từ DefiLlama / X bio để hiện ngay cả khi chưa có dossier AI. */
    val description: String = "",
    @Serializable(with = LenientIntSerializer::class)
    val audits: Int? = null,
    /** "none" (chưa có token trên DefiLlama) hoặc ticker (vd "HYPE"). */
    @SerialName("token_status") val tokenStatus: String? = null,
    /** Dự án nằm trên ít nhất một chain user đang chơi/hold. */
    @SerialName("my_chain") val myChain: Boolean = false,
    /** Nguồn đã xác nhận dự án: defillama · x · dexscreener · known. */
    val sources: List<String> = emptyList(),
    /** Vì sao nó ở đây: "list 10d", "TVL +196%/7d", "6 endorsers". */
    val signals: List<String> = emptyList(),
    /** Từng bị exploit — vẫn hiện nhưng không chen vào top "mới". */
    val risky: Boolean = false,
    /** Điểm xếp hạng do pipeline tính (nguồn + độ mới + đà tăng). */
    val score: Double = 0.0,
    /** Giao thức mẹ nếu là sản phẩm con (vd "lido", "aerodrome"). */
    val parent: String? = null,
    @SerialName("parent_age_days") val parentAgeDays: Double? = null,
    /** Bằng chứng dùng thật: phí & volume DEX 7 ngày (USD). */
    val fees7d: Double? = null,
    val volume7d: Double? = null,
    /** Lợi suất / chiến dịch Merkl live trên dự án này. */
    @SerialName("best_apy") val bestApy: Double? = null,
    @Serializable(with = LenientIntSerializer::class)
    @SerialName("merkl_count") val merklCount: Int? = null,
    val pools: List<ExplorerDetailPool> = emptyList(),
    /** Tín hiệu X 7 ngày từ tg_msg. */
    @Serializable(with = LenientIntSerializer::class)
    @SerialName("x_mentions_7d") val xMentions7d: Int? = null,
    @SerialName("x_endorsers") val xEndorsers: List<String> = emptyList(),
    @SerialName("points_hint") val pointsHint: String = "",
    @SerialName("tge_hint") val tgeHint: String = "",
    @SerialName("x_snippet") val xSnippet: String = "",
    @SerialName("x_url") val xUrl: String? = null,
    /** Các phiên bản đã gộp vào dòng này ("Aero Basic", "Aero Lite"...). */
    val versions: List<String> = emptyList(),
    /** Slug của mọi phiên bản — để tra dossier của bản đã gộp. */
    @SerialName("merged_keys") val mergedKeys: List<String> = emptyList(),
)

/** Một dòng TRENDING: thứ tự = hạng trending CoinGecko, mc_rank = hạng vốn hoá. */
@Serializable
data class ExplorerTrend(
    val sym: String,
    val name: String = "",
    val px: Double? = null,
    val chg: Double? = null,
    val img: String? = null,
    @Serializable(with = LenientIntSerializer::class)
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
    @Serializable(with = LenientIntSerializer::class)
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
    /** Link bằng chứng của `why` (tin / thông báo niêm yết sàn) — null khi không có tin. */
    @SerialName("why_url") val whyUrl: String? = null,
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
    @Serializable(with = LenientLongSerializer::class)
    @SerialName("checked_at") val checkedAt: Long? = null,
    @Serializable(with = LenientLongSerializer::class)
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
    /** 4/11 (dossier viết lại): luận điểm mua, hành động, khi nào rút, đối thủ. */
    val bull: List<String> = emptyList(),
    val play: String = "",
    val exit: String = "",
    val competitors: String = "",
    val sources: List<ExplorerSource> = emptyList(),
    val facts: ExplorerDetailFacts = ExplorerDetailFacts(),
    val error: String? = null,
)

/** Dossier một coin GAINERS (market/mkt/coin_detail.py, 4/11). */
@Serializable
data class ExplorerCoinDetail(
    val asset: String = "",
    val sym: String = "",
    val verdict: String = "UNKNOWN",
    val confidence: Double = 0.0,
    val headline: String = "",
    val summary: String = "",
    val why: String = "",
    val sustain: String = "",
    val bull: List<String> = emptyList(),
    val risks: List<String> = emptyList(),
    val play: String = "",
    val exit: String = "",
    val token: String = "",
    val catalysts: List<String> = emptyList(),
    val sources: List<ExplorerSource> = emptyList(),
    @Serializable(with = LenientLongSerializer::class)
    @SerialName("checked_at") val checkedAt: Long? = null,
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
    /**
     * Tuổi dự án theo ngày — số LẺ (pipeline ghi 6.5, 2.7…). 27/10: từng khai `Int`, một
     * dossier có `6.5` là kotlinx ném lỗi cho CẢ explorer.json → `details` rỗng (bấm dự án
     * không ra tóm tắt AI) và WATCH trống. Giữ Double, làm tròn lúc hiển thị.
     */
    @SerialName("age_d") val age: Double? = null,
    val up14: Double? = null,
    @Serializable(with = LenientIntSerializer::class)
    val audits: Int? = null,
    val chains: List<String> = emptyList(),
    val category: String? = null,
    val action: String? = null,
    val token: String? = null,
    val description: String = "",
    val pools: List<ExplorerDetailPool> = emptyList(),
    val fees7d: Double? = null,
    val volume7d: Double? = null,
    val parent: String? = null,
)

@Serializable
data class ExplorerDetailPool(
    val symbol: String? = null,
    val chain: String? = null,
    val apy: Double? = null,
    val base: Double? = null,
    val reward: Double? = null,
    val tvl: Double? = null,
    val url: String? = null,
    val src: String? = null,
)

/**
 * Số nguyên nhận cả số thực (`12.0`, `6.5` → 6) và chuỗi số. Pipeline Python ghi số
 * theo kiểu của phép tính (`time.time()`, chia trung bình…), còn kotlinx gặp số thực ở
 * trường Int là ném lỗi cho CẢ file — một trường lệch kiểu từng làm mất toàn bộ
 * explorer.json (27/10). Giá trị không đọc được thì null, không làm hỏng phần còn lại.
 */
private fun lenientNumber(decoder: Decoder): Double? {
    val el = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return null
    if (el is JsonNull || el !is JsonPrimitive) return null
    return el.doubleOrNull?.takeIf { it.isFinite() }
}

object LenientIntSerializer : KSerializer<Int?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("LenientInt", PrimitiveKind.INT).nullable
    override fun deserialize(decoder: Decoder): Int? = lenientNumber(decoder)?.toInt()
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    override fun serialize(encoder: Encoder, value: Int?) {
        if (value == null) encoder.encodeNull() else encoder.encodeInt(value)
    }
}

object LenientLongSerializer : KSerializer<Long?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("LenientLong", PrimitiveKind.LONG).nullable
    override fun deserialize(decoder: Decoder): Long? = lenientNumber(decoder)?.toLong()
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    override fun serialize(encoder: Encoder, value: Long?) {
        if (value == null) encoder.encodeNull() else encoder.encodeLong(value)
    }
}
