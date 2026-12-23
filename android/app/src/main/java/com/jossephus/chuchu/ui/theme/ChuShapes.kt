package com.jossephus.chuchu.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp

/**
 * Shared corner-radius tokens for Kohi's TUI grammar.
 *
 * Keeps chrome sharp while giving inline tags/bubbles and text inputs one
 * consistent radius everywhere instead of ad-hoc 2/3/4/6/8/16dp shapes.
 */
object ChuShapes {
    val Sharp = RectangleShape
    val Tag = RoundedCornerShape(4.dp)
    val Input = RoundedCornerShape(6.dp)
}
