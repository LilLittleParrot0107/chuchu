package com.jossephus.chuchu.ui.screens.Dbtop

import com.jossephus.chuchu.ui.components.chart.CashflowEngine
import com.jossephus.chuchu.ui.components.chart.DailyCashflowPoint
import com.jossephus.chuchu.ui.components.chart.NetRatePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GROSS APR phải đo CÙNG cửa sổ với NET RUN-RATE APR, nếu không hai số cạnh nhau
 * trên dashboard không so sánh được.
 *
 * Lỗi thật 24/10 (ảnh user): `NET RUN-RATE APR +38,0%` cao hơn `GROSS APR 29,3%`.
 * Nguyên nhân không phải số học mà là hai khung thời gian: gross lấy trung bình 30
 * ngày, net lấy `currentPerDay` tức thời. Net = gross − chi tiêu chỉ đúng khi cả
 * hai cùng khung.
 */
class GrossAprTrailingTest {

    private fun cp(date: String, gross: Double, spend: Double = 0.0) =
        DailyCashflowPoint(date = date, gross = gross, spend = spend, net = gross - spend, coverage = 1.0)

    private fun pt(date: String, gross: Double, coverage: Double, grossRate: Double) =
        NetRatePoint(
            date = date,
            gross = gross,
            spend = 0.0,
            coverage = coverage,
            grossRate = grossRate,
            trailGross = grossRate,
            trailSpend = 0.0,
            trailNet = grossRate,
        )

    @Test
    fun `net khong the cao hon gross khi cung khung`() {
        // 7 ngày, mỗi ngày kiếm 10 USD trên vốn 3650 → gross 100%/năm.
        val points = (1..7).map { pt("2026-10-0$it", gross = 10.0, coverage = 1.0, grossRate = 10.0) }
        val cap = 3650.0
        val gross = CashflowEngine.grossAprTrailing(currentPerDay = 10.0, points = points, cap = cap)!!
        val kpis = CashflowEngine.computeKpis(
            cap = cap,
            currentPerDay = 10.0,
            grossApr = gross,
            avgDailySpend = 0.0,
            points = points.map { cp(it.date, it.gross) },
        )
        assertEquals("gross 10/ngày trên 3650 vốn = 100%/năm", 100.0, gross, 0.01)
        assertTrue(
            "net (${kpis.netRunRateApr}) không được vượt gross ($gross) khi cùng khung",
            kpis.netRunRateApr!! <= gross + 0.01,
        )
    }

    @Test
    fun `co chi tieu thi net thap hon gross ro ret`() {
        val points = (1..7).map { pt("2026-10-0$it", gross = 10.0, coverage = 1.0, grossRate = 10.0) }
        val cap = 3650.0
        val gross = CashflowEngine.grossAprTrailing(10.0, points, cap)!!
        val kpis = CashflowEngine.computeKpis(
            cap = cap,
            currentPerDay = 10.0,
            grossApr = gross,
            avgDailySpend = 4.0,          // tiêu 4/10 → net 6/ngày = 60%/năm
            points = points.map { cp(it.date, it.gross, spend = 4.0) },
        )
        assertEquals(100.0, gross, 0.01)
        assertEquals(60.0, kpis.netRunRateApr!!, 0.01)
    }

    @Test
    fun `thieu currentPerDay thi suy tu tong chia coverage`() {
        val points = listOf(
            pt("2026-10-01", gross = 5.0, coverage = 0.5, grossRate = 10.0),
            pt("2026-10-02", gross = 5.0, coverage = 0.5, grossRate = 10.0),
        )
        // tổng 10 USD trên coverage 1.0 ngày → 10/ngày, vốn 3650 → 100%/năm
        val gross = CashflowEngine.grossAprTrailing(null, points, 3650.0)!!
        assertEquals(100.0, gross, 0.01)
    }

    @Test
    fun `khong co von thi null chu khong bia so`() {
        val points = listOf(pt("2026-10-01", gross = 5.0, coverage = 1.0, grossRate = 5.0))
        assertNull(CashflowEngine.grossAprTrailing(5.0, points, cap = 0.0))
    }

    @Test
    fun `khong kiem duoc gi thi null`() {
        val points = listOf(pt("2026-10-01", gross = 0.0, coverage = 0.0, grossRate = 0.0))
        assertNull(CashflowEngine.grossAprTrailing(null, points, 3650.0))
    }
}
