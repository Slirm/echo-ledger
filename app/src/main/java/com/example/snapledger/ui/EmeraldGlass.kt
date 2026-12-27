package com.example.snapledger.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.launch

object EmeraldTokens {
    val CanvasBg = Color(0xFFF3F5F8)
    val CharcoalTop = Color(0xFF323744)
    val CharcoalBottom = Color(0xFF21252E)
    val WhiteCard = Color(0xFFFFFFFF)

    val CardShadow = Color(0x1E0F172A)
    val HeroShadow = Color(0x4A0F172A)

    val Emerald = Color(0xFF10B981)
    val Mint = Color(0xFF34D399)
    val AccentBlue = Color(0xFF3B82F6)
    val TextPrimary = Color(0xFF181B22)
    val TextSecondary = Color(0xFF8A92A0)
    val TextMuted = Color(0xFFA3AAB6)
    val OnHeroPrimary = Color(0xFFFFFFFF)
    val OnHeroSecondary = Color(0xFF9CA3AF)
    val Divider = Color(0x12181B22)
    val TagBg = Color(0xFFF1F3F6)
    val WarningAmber = Color(0xFFF59E0B)
    val DangerCoral = Color(0xFFEF4444)
    val DialogBg = Color(0xFFFFFFFF)
    val GlassNavFill = Color(0xFAFFFFFF)
    val GlassShadow = Color(0x280F172A)
}

@Composable
fun EmeraldBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EmeraldTokens.CanvasBg),
        content = content
    )
}

private val HeroBgBrush = Brush.linearGradient(listOf(EmeraldTokens.CharcoalTop, EmeraldTokens.CharcoalBottom))
private val HeroRimBrush = Brush.linearGradient(listOf(Color(0x36FFFFFF), Color(0x06FFFFFF)))
private val CardRimBrush = Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0x0E0F172A)))
private val ScrollTopBorderBrush = Brush.linearGradient(listOf(Color.White, Color(0x220F172A)))

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    hero: Boolean = false,
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape: Shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val bgModifier = if (hero) {
        Modifier.background(HeroBgBrush)
    } else {
        Modifier.background(EmeraldTokens.WhiteCard)
    }
    val rimBrush = if (hero) HeroRimBrush else CardRimBrush
    val clickModifier = when {
        onLongClick != null -> Modifier.combinedClickable(
            onClick = { onClick?.invoke() },
            onLongClick = onLongClick
        )
        onClick != null -> Modifier.clickable(onClick = onClick)
        else -> Modifier
    }
    Box(
        modifier = modifier
            .shadow(
                elevation = if (hero) 22.dp else 11.dp,
                shape = shape,
                ambientColor = if (hero) EmeraldTokens.HeroShadow else EmeraldTokens.CardShadow,
                spotColor = if (hero) EmeraldTokens.HeroShadow else EmeraldTokens.CardShadow
            )
            .clip(shape)
            .then(bgModifier)
            .border(0.8.dp, rimBrush, shape)
            .then(clickModifier),
        content = content
    )
}

@Composable
fun GlassProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = EmeraldTokens.AccentBlue,
    height: Dp = 4.dp
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(Color(0xFFEDF0F5))
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(height)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@Composable
fun TickPaceBar(
    progress: Float,
    modifier: Modifier = Modifier,
    totalTicks: Int = 10
) {
    val clamped = progress.coerceIn(0f, 1f)
    val activeCount = (clamped * totalTicks).toInt().coerceIn(0, totalTicks)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until totalTicks) {
            val isMarker = i == activeCount.coerceAtMost(totalTicks - 1) && clamped > 0f
            val color = when {
                isMarker -> EmeraldTokens.AccentBlue
                i < activeCount -> Color(0xFFE5E7EB)
                else -> Color(0xFF4B5162)
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(if (isMarker) 13.dp else 10.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@Composable
fun TabularAmountText(
    text: String,
    style: TextStyle,
    color: Color,
    fontWeight: FontWeight = FontWeight.Bold,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = style.copy(fontFeatureSettings = "tnum"),
        color = color,
        fontWeight = fontWeight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
fun ScrollToTopButton(
    listState: LazyListState,
    bottomPadding: Dp,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var isScrollingTowardTop by remember { mutableStateOf(false) }
    var isAutoScrollingToTop by remember { mutableStateOf(false) }

    LaunchedEffect(listState) {
        var prevIndex = listState.firstVisibleItemIndex
        var prevOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                if (!isAutoScrollingToTop) {
                    if (index != prevIndex) {
                        isScrollingTowardTop = index < prevIndex
                    } else if (offset != prevOffset) {
                        isScrollingTowardTop = offset < prevOffset
                    }
                }
                prevIndex = index
                prevOffset = offset
            }
    }

    val visible by remember(listState) {
        derivedStateOf {
            if (isAutoScrollingToTop) return@derivedStateOf false
            val awayFromTop = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120
            awayFromTop && (!listState.isScrollInProgress || isScrollingTowardTop)
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.82f, animationSpec = tween(180)),
        exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.82f, animationSpec = tween(140)),
        modifier = modifier.padding(bottom = bottomPadding)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .shadow(
                    elevation = 8.dp,
                    shape = CircleShape,
                    ambientColor = EmeraldTokens.CardShadow,
                    spotColor = EmeraldTokens.CardShadow
                )
                .clip(CircleShape)
                .background(Color(0xF5FFFFFF))
                .border(0.8.dp, ScrollTopBorderBrush, CircleShape)
                .clickable {
                    if (isAutoScrollingToTop) return@clickable
                    scope.launch {
                        isAutoScrollingToTop = true
                        try {
                            smoothScrollToTop(listState, density)
                        } finally {
                            isAutoScrollingToTop = false
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.KeyboardArrowUp,
                contentDescription = "回到顶部",
                tint = Color(0xFF525A69),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Single velocity-continuous decelerating glide to index 0, avoiding LazyListState.animateScrollToItem's
 * 2-phase ItemFoundInScroll cancellation/restart stutter on heterogeneous header heights.
 */
private suspend fun smoothScrollToTop(listState: LazyListState, density: Density) {
    if (listState.firstVisibleItemIndex > 14) {
        listState.scrollToItem(10)
    }

    val minSpeedPxPerSec = with(density) { 420.dp.toPx() }
    val maxSpeedPxPerSec = with(density) { 6400.dp.toPx() }
    val defaultItemHeightPx = with(density) { 84.dp.toPx() }

    listState.scroll {
        var lastFrameNanos = withFrameNanos { it }
        var currentSpeed = 0f
        var stalledFrames = 0

        while (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
            val frameNanos = withFrameNanos { it }
            val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.032f)
            lastFrameNanos = frameNanos

            val idx = listState.firstVisibleItemIndex
            val off = listState.firstVisibleItemScrollOffset
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            val avgHeight = if (visibleItems.isNotEmpty()) {
                visibleItems.sumOf { it.size }.toFloat() / visibleItems.size
            } else {
                defaultItemHeightPx
            }
            val remainingPx = if (idx == 0) off.toFloat() else idx * avgHeight + off
            if (remainingPx <= 0.5f) break

            val targetSpeed = (remainingPx * 11f).coerceIn(minSpeedPxPerSec, maxSpeedPxPerSec)
            val blend = 1f - exp(-22f * dt)
            currentSpeed += (targetSpeed - currentSpeed) * blend

            val step = (currentSpeed * dt).coerceAtMost(remainingPx)
            val consumed = scrollBy(-step)
            if (abs(consumed) < 0.5f) {
                stalledFrames++
                if (stalledFrames >= 2) break
            } else {
                stalledFrames = 0
            }
        }
    }

    if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
        listState.scrollToItem(0, 0)
    }
}

/**
 * Unified dialog container used across the entire app so every confirmation,
 * picker, and input dialog shares identical corners, elevation, padding, and button geometry.
 */
@Composable
fun SnapDialog(
    title: String,
    onDismiss: () -> Unit,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
    actions: @Composable () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = EmeraldTokens.DialogBg,
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldTokens.TextPrimary
                    )
                    headerAction?.invoke()
                }
                Spacer(Modifier.height(14.dp))
                content()
                Spacer(Modifier.height(18.dp))
                actions()
            }
        }
    }
}

@Composable
fun SnapDialogActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = EmeraldTokens.TagBg,
    contentColor: Color = EmeraldTokens.TextPrimary,
    fontWeight: FontWeight = FontWeight.SemiBold
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = fontWeight,
            color = contentColor,
            maxLines = 1
        )
    }
}

@Composable
fun SnapConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确认",
    cancelText: String = "取消",
    destructive: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    SnapDialog(
        title = title,
        onDismiss = onDismiss,
        content = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = EmeraldTokens.TextSecondary
            )
        },
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SnapDialogActionButton(
                    text = cancelText,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    containerColor = EmeraldTokens.TagBg,
                    contentColor = EmeraldTokens.TextSecondary
                )
                SnapDialogActionButton(
                    text = confirmText,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    containerColor = if (destructive) EmeraldTokens.DangerCoral else EmeraldTokens.CharcoalTop,
                    contentColor = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}
