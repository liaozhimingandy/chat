package com.aim.core.design.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * 微信式下拉刷新：在列表顶部下拉时，整块内容跟着手指往下走，顶部露出一个小转圈；
 * 拉过阈值松手即触发刷新，转圈持续到 [refreshing] 变回 false 再收起。
 *
 * 与 Material3 的 PullToRefreshBox 不同，这里没有额外依赖，纯 nestedScroll 实现，
 * 手势和阻尼与微信一致（下拉阻尼 0.55，阈值 64dp，刷新中停留 54dp）。
 *
 * [canPullDown] 用来判断当前列表是否在顶部：只有顶部才接管下拉，其余交给列表自己滚。
 */
@Composable
fun AimPullToRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    canPullDown: () -> Boolean = { true },
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val thresholdPx = with(density) { 64.dp.toPx() }
    val restPx = with(density) { 54.dp.toPx() }
    val maxPullPx = with(density) { 140.dp.toPx() }
    val spinnerPx = with(density) { 20.dp.toPx() }

    var offsetPx by remember { mutableFloatStateOf(0f) }
    /** 本地转圈状态：松手触发后立刻转，避免 refreshing 还没冒泡上来时列表已经弹回 */
    var spinning by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    val refreshingState = rememberUpdatedState(refreshing)
    val enabledState = rememberUpdatedState(enabled)
    val canPullState = rememberUpdatedState(canPullDown)
    val onRefreshState = rememberUpdatedState(onRefresh)

    fun cancelSettle() {
        settleJob?.cancel()
        settleJob = null
    }

    fun animateTo(target: Float, velocity: Float = 0f) {
        cancelSettle()
        settleJob = scope.launch {
            animate(offsetPx, target, velocity) { value, _ -> offsetPx = value }
        }
    }

    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // 已经拉出来了，手指往上一推就先把位移收回去，收完再交给列表滚
                if (offsetPx <= 0f || available.y >= 0f) return Offset.Zero
                val before = offsetPx
                cancelSettle()
                offsetPx = (offsetPx + available.y).coerceAtLeast(0f)
                return Offset(0f, offsetPx - before)
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.Drag) return Offset.Zero
                if (!enabledState.value || refreshingState.value || spinning) return Offset.Zero
                // available.y > 0 才是下拉（Compose 的滚动增量与手指方向相反）；列表还能滚时 consumed 已经吃掉了，这里只剩余量
                if (available.y <= 0f) return Offset.Zero
                if (offsetPx <= 0f && !canPullState.value()) return Offset.Zero
                cancelSettle()
                val delta = available.y * 0.55f
                offsetPx = (offsetPx + delta).coerceIn(0f, maxPullPx)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offsetPx <= 0f) return Velocity.Zero
                cancelSettle()
                if (!refreshingState.value && !spinning && offsetPx >= thresholdPx) {
                    // 松手即刷新：指示器停在停留位置，回调交给上层
                    animate(offsetPx, restPx, available.y) { value, _ -> offsetPx = value }
                    spinning = true
                    onRefreshState.value()
                } else if (!refreshingState.value && !spinning) {
                    animate(offsetPx, 0f, available.y) { value, _ -> offsetPx = value }
                }
                return Velocity.Zero
            }
        }
    }

    // 外部刷新（重试按钮、自动刷新）也把指示器放下来
    LaunchedEffect(refreshing) {
        if (refreshing && offsetPx < restPx) {
            cancelSettle()
            animate(offsetPx, restPx) { value, _ -> offsetPx = value }
        }
    }

    // 刷新结束收起：至少转 400ms，避免一闪而过；最多等 8s 兜底
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        val start = System.currentTimeMillis()
        val sawRefresh = withTimeoutOrNull(1_500) { snapshotFlow { refreshing }.first { it } } ?: false
        if (sawRefresh) {
            withTimeoutOrNull(8_000) { snapshotFlow { refreshing }.first { !it } }
        }
        val elapsed = System.currentTimeMillis() - start
        if (elapsed < 400) delay(400 - elapsed)
        animateTo(0f)
        spinning = false
    }

    Box(modifier.clipToBounds().nestedScroll(connection)) {
        val progress = (offsetPx / thresholdPx).coerceIn(0f, 1f)
        if (offsetPx > 1f) {
            PullSpinner(
                progress = progress,
                spinning = refreshing || spinning,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, ((offsetPx - spinnerPx) / 2f).roundToInt()) }
                    .alpha(progress),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, offsetPx.roundToInt()) },
            content = content,
        )
    }
}

@Composable
private fun PullSpinner(
    progress: Float,
    spinning: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "aim-pull-refresh")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 720, easing = LinearEasing)),
        label = "aim-pull-spin",
    )
    val strokeWidth = with(LocalDensity.current) { 2.dp.toPx() }
    Canvas(modifier.size(20.dp)) {
        // 底圈：淡淡的轨道
        drawCircle(color = color.copy(alpha = 0.16f), style = Stroke(strokeWidth))
        // 进度弧：下拉时随位移走位，刷新时自己转
        val sweep = if (spinning) 100f else 30f + progress * 270f
        rotate(if (spinning) spin else progress * 180f) {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = sweep.coerceAtMost(300f),
                useCenter = false,
                topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
                size = Size(this.size.width - strokeWidth, this.size.height - strokeWidth),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
    }
}

