package com.jossephus.chuchu.ui.layout

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Ba bậc bề rộng của app — một nguồn duy nhất thay cho `>= 600.dp` rải ở 5 file.
 *
 * 26/10: trước đây mỗi màn tự so `maxWidth >= 600.dp`, nên hai widget cạnh nhau
 * có thể quyết định khác nhau về cùng một cửa sổ (xem `MachineStrip` vs
 * `QueueScreen`), và không có bậc nào cho màn trong của foldable.
 *
 * Ngưỡng chọn theo máy thật, không theo cảm giác:
 *
 * | Máy | pixel | ppi | density | dp |
 * |---|---|---|---|---|
 * | Vivo X Fold 5 màn ngoài | 1172×2748 | 458 | 2.86 | **410** |
 * | Vivo X Fold 5 màn trong | 2200×2480 | 413 | 2.58 | **853** |
 *
 * 600 nằm giữa 410 và 853 nên hai màn rơi vào hai bậc khác nhau — đúng ý. 840 là
 * ngưỡng Material cho "expanded", và 853 vượt qua nó.
 */
enum class WindowSize(val minWidth: Dp) {
    /** Điện thoại, màn ngoài khi gập. */
    Compact(0.dp),

    /** Cửa sổ freeform / chia đôi màn. Bubble ghi 614dp rơi vào đây. */
    Medium(600.dp),

    /** Màn trong foldable (853dp), tablet. */
    Expanded(840.dp),
    ;

    val isAtLeastMedium: Boolean get() = this != Compact
    val isExpanded: Boolean get() = this == Expanded

    companion object {
        fun of(width: Dp): WindowSize = when {
            width >= Expanded.minWidth -> Expanded
            width >= Medium.minWidth -> Medium
            else -> Compact
        }
    }
}

/** Bậc của bề rộng hiện tại. Gọi trong `BoxWithConstraints` với `maxWidth`. */
@Composable
fun windowSizeOf(width: Dp): WindowSize = WindowSize.of(width)

/**
 * Số cột cho một lưới, tính từ bề rộng thật và bề rộng tối thiểu mỗi ô.
 *
 * Vì sao không dùng số cố định: `DbtopViews.kt` cũ dùng `chunked(4)` cho lưới
 * tháng/ngày của SPEND. Ở 853dp, 4 cột cho ra ô 208dp trong khi nội dung cần
 * ~120dp — lãng phí 47% chiều ngang, và các con số nằm cách xa nhau.
 */
fun gridColumns(width: Dp, minCellWidth: Dp, gap: Dp = 0.dp): Int {
    if (minCellWidth <= 0.dp) return 1
    // Trừ gap TRƯỚC khi chia: với n cột thì có (n-1) khoảng, nên chia thô
    // `width / minCellWidth` cho ra n cột nhưng mỗi ô thật lại hẹp hơn ngưỡng
    // (600dp / 190 = 3 cột, nhưng 3 cột + 2 gap 10dp chỉ còn 186dp/ô).
    // Lặp xuống tới khi bề rộng ô thật >= ngưỡng.
    var n = ((width.value + gap.value) / (minCellWidth.value + gap.value)).toInt()
    n = n.coerceIn(1, 12)
    while (n > 1) {
        val cell = (width.value - gap.value * (n - 1)) / n
        if (cell >= minCellWidth.value) break
        n--
    }
    return n
}
