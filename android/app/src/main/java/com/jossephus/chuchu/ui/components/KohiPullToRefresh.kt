package com.jossephus.chuchu.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import kotlinx.coroutines.launch

/**
 * Pure Compose Foundation pull-to-refresh container without Material3.
 * Intercepts downward overscroll via [NestedScrollConnection] and shows a
 * compact TUI status strip until the refresh settles.
 */
@Composable
fun KohiPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentRefreshing = rememberUpdatedState(isRefreshing)
    val currentOnRefresh = rememberUpdatedState(onRefresh)

    val thresholdPx = with(density) { 56.dp.toPx() }
    val maxPullPx = with(density) { 72.dp.toPx() }
    val indicatorHeightPx = with(density) { 28.dp.toPx() }
    val pullPx = remember { Animatable(0f) }

    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            pullPx.animateTo(indicatorHeightPx, animationSpec = tween(120))
        } else {
            pullPx.animateTo(0f, animationSpec = tween(180))
        }
    }

    val nestedScrollConnection = remember(thresholdPx, maxPullPx, indicatorHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0f && pullPx.value > 0f && !currentRefreshing.value) {
                    val consumed = available.y.coerceAtLeast(-pullPx.value)
                    scope.launch { pullPx.snapTo((pullPx.value + consumed).coerceAtLeast(0f)) }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && !currentRefreshing.value) {
                    val delta = available.y * 0.55f
                    val next = (pullPx.value + delta).coerceAtMost(maxPullPx)
                    val consumedY = (next - pullPx.value) / 0.55f
                    scope.launch { pullPx.snapTo(next) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!currentRefreshing.value && pullPx.value >= thresholdPx) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnRefresh.value()
                    pullPx.animateTo(indicatorHeightPx, animationSpec = tween(120))
                    return available
                } else if (pullPx.value > 0f && !currentRefreshing.value) {
                    pullPx.animateTo(0f, animationSpec = tween(180))
                }
                return Velocity.Zero
            }
        }
    }

    val currentPullDp = with(density) { pullPx.value.toDp() }
    val showStrip = isRefreshing || pullPx.value > 2f
    val statusText = when {
        isRefreshing -> "↻ REFRESHING…"
        pullPx.value >= thresholdPx -> "↑ RELEASE TO REFRESH"
        else -> "↓ PULL TO REFRESH"
    }

    Column(modifier = modifier.nestedScroll(nestedScrollConnection)) {
        if (showStrip) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(currentPullDp.coerceAtLeast(0.dp))
                    .background(colors.background)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                ChuText(
                    statusText,
                    style = type.labelSmall,
                    color = if (isRefreshing || pullPx.value >= thresholdPx) colors.accent else colors.textMuted,
                    maxLines = 1,
                )
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            content()
        }
    }
}
