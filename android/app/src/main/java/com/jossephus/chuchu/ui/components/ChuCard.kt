package com.jossephus.chuchu.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.theme.ChuColors

/** true trong Dashboard ([DashboardTheme]): card nền phẳng, không viền. */
val LocalDashboardRefined = compositionLocalOf { false }

@Composable
fun ChuCard(
    modifier: Modifier = Modifier,
    background: Color = ChuColors.current.surface,
    border: Color = ChuColors.current.border,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RectangleShape
    // 27/10: Dashboard nhuộm theme — card đã khác nền bằng sắc, viền chỉ thêm một
    // đường kẻ nữa vào màn vốn đã nhiều vạch (user: "gạch ngang nhiều quá").
    val dashboard = LocalDashboardRefined.current
    Column(
        modifier = modifier
            .background(background, shape)
            .then(if (dashboard) Modifier else Modifier.border(BorderStroke(1.dp, border), shape)),
        content = content,
    )
}
