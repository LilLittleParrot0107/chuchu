package com.jossephus.chuchu.data.model.explorer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tab PROJECTS gộp ba nguồn của `out/explorer.json`. Luật cần giữ:
 *
 * 1. Không dự án nào rơi khỏi tab chỉ vì nó nằm ở `hot` hoặc chỉ còn trong `details`
 *    — trước 22/10 đúng chuyện đó xảy ra và không ai thấy dự án biến mất.
 * 2. Cùng một slug ở nhiều nguồn thì ra ĐÚNG MỘT dòng, và số lấy theo nguồn ưu tiên
 *    (`hot` mới nhất), không phải theo lần xuất hiện cuối.
 * 3. Dự án chỉ có trong dossier thì đọc số từ `facts` — payload không lặp tvl/g7
 *    ở cấp ngoài của detail.
 */
class ExplorerProjectRowsTest {

    private fun project(
        name: String,
        slug: String,
        tvl: Double? = null,
        g7: Double? = null,
        age: Int? = null,
        chains: List<String> = emptyList(),
    ) = ExplorerProject(name = name, slug = slug, tvl = tvl, g7 = g7, age = age, chains = chains)

    private fun detail(
        slug: String,
        name: String,
        summary: String = "",
        status: String = "ok",
        tvl: Double? = null,
        g7: Double? = null,
        age: Int? = null,
        chains: List<String> = emptyList(),
    ) = ExplorerProjectDetail(
        slug = slug,
        name = name,
        summary = summary,
        status = status,
        facts = ExplorerDetailFacts(tvl = tvl, g7 = g7, age = age, chains = chains),
    )

    @Test
    fun mergesEverySource() {
        val state = ExplorerState(
            hot = ExplorerHot(projects = listOf(project("Keyrock", "keyrock", tvl = 83.0, g7 = 986.7))),
            projects = listOf(project("Metric V1", "metric-v1", tvl = 12.9, g7 = 197.6)),
            details = mapOf(
                "cardboard-trade" to detail("cardboard-trade", "Cardboard Trade", summary = "Perps trên Solana."),
            ),
        )

        val rows = state.projectRows()
        val keys = rows.map { it.key }.toSet()
        assertEquals(setOf("keyrock", "metric-v1", "cardboard-trade"), keys)
        assertEquals("xếp TVL giảm dần", "keyrock", rows.first().key)
    }

    @Test
    fun sameSlugAppearsOnceAndHotWinsTheNumbers() {
        val state = ExplorerState(
            // hot: TVL mới nhất; projects: cùng dự án nhưng số cũ hơn.
            hot = ExplorerHot(projects = listOf(project("Keyrock", "keyrock", tvl = 83.3, g7 = 986.7))),
            projects = listOf(project("Keyrock", "keyrock", tvl = 40.0, g7 = 10.0)),
            details = mapOf("keyrock" to detail("keyrock", "Keyrock", summary = "Risk curator.")),
        )

        val rows = state.projectRows()
        assertEquals(1, rows.size)
        assertEquals(83.3, rows[0].tvl!!, 0.001)
        assertEquals(986.7, rows[0].g7!!, 0.001)
        // dossier vẫn được gắn vào dòng lấy từ hot.
        assertEquals("Risk curator.", rows[0].summary)
    }

    @Test
    fun dossierOnlyProjectReadsFactsNotDetailLevel() {
        val state = ExplorerState(
            details = mapOf(
                "aero" to detail(
                    "aero", "Aero",
                    summary = "Sáp nhập Aerodrome và Velodrome.",
                    tvl = 376.8, g7 = 20.8, age = 32, chains = listOf("Base", "Optimism"),
                ),
            ),
        )

        val rows = state.projectRows()
        assertEquals(1, rows.size)
        val r = rows[0]
        assertEquals(376.8, r.tvl!!, 0.001)
        assertEquals(20.8, r.g7!!, 0.001)
        assertEquals(32, r.age)
        assertEquals("Base", r.chain)
        assertEquals(2, r.chainCount)
        assertEquals("Sáp nhập Aerodrome và Velodrome.", r.summary)
    }

    @Test
    fun staleDossierKeepsItsSummaryAndIsMarked() {
        val state = ExplorerState(
            details = mapOf(
                "derive-v3" to detail("derive-v3", "Derive V3", summary = "Sàn options.", status = "stale", tvl = 184.0),
            ),
        )

        val rows = state.projectRows()
        assertTrue("dossier quá hạn phải có cờ stale", rows[0].stale)
        assertEquals("Sàn options.", rows[0].summary)
    }

    @Test
    fun blankSlugFallsBackToNameAndMissingDossierIsNull() {
        val state = ExplorerState(
            projects = listOf(project("Some New Project", slug = "", tvl = 5.0)),
        )

        val rows = state.projectRows()
        assertEquals("some new project", rows[0].key)
        assertNull("ngoài details ra thì không được bịa summary", rows[0].summary)
        assertEquals(false, rows[0].stale)
    }

    @Test
    fun emptySourcesGiveEmptyList() {
        assertTrue(ExplorerState().projectRows().isEmpty())
    }

    @Test
    fun followAccountsBecomeRowsAfterEveryProject() {
        val state = ExplorerState(
            projects = listOf(project("Metric V1", "metric-v1", tvl = 12.9)),
            follow = listOf(
                ExplorerFollow(handle = "prlnet", name = "Pearl Research Labs", followers = "17,3",
                    nPosts = 2, endorsers = listOf("a", "b", "c"), bio = "Research lab."),
                ExplorerFollow(handle = "inkonchain", name = "ink", followers = "137,6",
                    nPosts = 8, endorsers = listOf("a"), bio = ""),
            ),
        )

        val rows = state.projectRows()
        assertEquals(3, rows.size)
        // Dự án đứng trước vì có TVL để so; account xếp sau, endorsers giảm dần.
        assertEquals("metric-v1", rows[0].key)
        assertEquals(ProjectRowKind.PROJECT, rows[0].kind)
        assertEquals(listOf("acct:prlnet", "acct:inkonchain"), rows.drop(1).map { it.key })
        assertTrue(rows.drop(1).all { it.kind == ProjectRowKind.ACCOUNT })

        val pearl = rows[1]
        assertEquals("Pearl Research Labs", pearl.name)
        assertEquals("17,3", pearl.followers)
        assertEquals(2, pearl.posts)
        assertEquals(3, pearl.endorsers)
        assertEquals("Research lab.", pearl.summary)
        assertEquals("@prlnet", pearl.chain)
        // Account không có TVL/7D — thẻ không được bịa số.
        assertNull(pearl.tvl)
        assertNull(pearl.g7)
    }

    @Test
    fun accountWithoutBioFallsBackToHeadline() {
        val state = ExplorerState(
            follow = listOf(
                ExplorerFollow(handle = "strategy", name = "Strategy", bio = "", head = "Digital Credit"),
            ),
        )
        assertEquals("Digital Credit", state.projectRows()[0].summary)
    }

    @Test
    fun blankAccountHandleIsSkipped() {
        val state = ExplorerState(follow = listOf(ExplorerFollow(handle = "  ", name = "Ghost")))
        assertTrue(state.projectRows().isEmpty())
    }

    @Test
    fun accountWithDefiLlamaTvlShowsTvlNotFollowers() {
        // 23/10: account là dự án — khớp được DefiLlama thì phải mang TVL như dự án
        // thường, vì đó mới là số người ta so. followers chỉ là chỗ lui khi chưa có.
        val state = ExplorerState(
            follow = listOf(
                ExplorerFollow(handle = "paradex", name = "Paradex", followers = "65,3",
                    tvl = 26_117_472.06, llamaSlug = "paradex-bridge", website = "app.paradex.trade"),
            ),
        )
        val row = state.projectRows().single()
        assertEquals(ProjectRowKind.ACCOUNT, row.kind)
        assertEquals(26_117_472.06, row.tvl!!, 0.01)
        assertEquals("app.paradex.trade", row.website)
        assertEquals("65,3", row.followers)
    }

    @Test
    fun accountWithoutTvlKeepsTvlNull() {
        // null = DefiLlama chưa có, KHÔNG phải 0 — thẻ phải lui về followers chứ
        // không vẽ "$0" (người đọc sẽ tưởng dự án đã chết).
        val state = ExplorerState(
            follow = listOf(
                ExplorerFollow(handle = "axisrobotics", name = "Axis Robotics", followers = "67,1",
                    website = "linktr.ee/axisrobotics"),
            ),
        )
        val row = state.projectRows().single()
        assertNull(row.tvl)
        assertEquals("67,1", row.followers)
        assertEquals("linktr.ee/axisrobotics", row.website)
    }
}
