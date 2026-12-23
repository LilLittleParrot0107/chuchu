package com.jossephus.chuchu.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.theme.ChuColors

@Composable
fun ChuSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = ChuColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val trackColor = if (checked) colors.accent else colors.surface
    val thumbColor = if (checked) colors.onAccentFill else colors.textPrimary
    val thumbOffset by animateDpAsState(if (checked) 18.dp else 2.dp, label = "chu-switch")

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 36.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = null,
                onValueChange = { onCheckedChange(it) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 18.dp)
                .background(trackColor)
                .border(1.dp, colors.border),
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset, y = 1.dp)
                    .size(16.dp)
                    .background(thumbColor),
            )
        }
    }
}
