package com.example.snapledger.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlin.math.sign

private object TransparentIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = object : Modifier.Node() {}
    override fun hashCode(): Int = -1
    override fun equals(other: Any?): Boolean = other === this
}

/**
 * Standard iOS-style single-spring vertical overscroll bounce.
 * Uses one continuous critically-damped spring driven by remaining fling velocity
 * so the list pulls out smoothly and returns immediately with zero pause at the peak.
 */
private object SnappyBounceOverscrollFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = SnappyBounceOverscrollEffect()
    override fun hashCode(): Int = -2
    override fun equals(other: Any?): Boolean = other === this
}

private class SnappyBounceOverscrollEffect : OverscrollEffect {
    private val offsetPx = mutableFloatStateOf(0f)
    private val maxPullPx = 120f

    override val isInProgress: Boolean
        get() = abs(offsetPx.floatValue) > 0.5f

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val placeable = measurable.measure(constraints)
            return layout(placeable.width, placeable.height) {
                placeable.placeWithLayer(0, 0) {
                    translationY = offsetPx.floatValue
                }
            }
        }
    }

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset
    ): Offset {
        val current = offsetPx.floatValue
        var preConsumedY = 0f

        // Release existing overscroll offset first when dragging back toward content
        if (current != 0f && delta.y != 0f && sign(current) != sign(delta.y)) {
            val next = current + delta.y * 0.5f
            if (sign(next) != sign(current)) {
                preConsumedY = -current / 0.5f
                offsetPx.floatValue = 0f
            } else {
                preConsumedY = delta.y
                offsetPx.floatValue = next
            }
        }

        val availableForContent = Offset(delta.x, delta.y - preConsumedY)
        val consumedByContent = performScroll(availableForContent)
        val leftoverY = availableForContent.y - consumedByContent.y

        var postConsumedY = 0f
        if (source == NestedScrollSource.UserInput && leftoverY != 0f) {
            val cur = offsetPx.floatValue
            val resistance = 0.35f / (1f + abs(cur) / maxPullPx)
            offsetPx.floatValue = (cur + leftoverY * resistance).coerceIn(-maxPullPx, maxPullPx)
            postConsumedY = leftoverY
        }

        return Offset(
            x = consumedByContent.x,
            y = preConsumedY + consumedByContent.y + postConsumedY
        )
    }

    override suspend fun applyToFling(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity
    ) {
        val startOffset = offsetPx.floatValue
        if (abs(startOffset) > 0.5f) {
            performFling(Velocity.Zero)
            val carryVelocity = if (sign(velocity.y) == sign(startOffset)) {
                (velocity.y * 0.25f).coerceIn(-1200f, 1200f)
            } else 0f
            animate(
                initialValue = startOffset,
                targetValue = 0f,
                initialVelocity = carryVelocity,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 460f,
                    visibilityThreshold = 0.5f
                )
            ) { value, _ ->
                offsetPx.floatValue = value
            }
            offsetPx.floatValue = 0f
            return
        }

        val consumed = performFling(velocity)
        val leftoverY = velocity.y - consumed.y
        if (abs(leftoverY) > 120f) {
            val v0 = (leftoverY * 0.55f).coerceIn(-2600f, 2600f)
            animate(
                initialValue = 0f,
                targetValue = 0f,
                initialVelocity = v0,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 380f,
                    visibilityThreshold = 0.5f
                )
            ) { value, _ ->
                offsetPx.floatValue = value
            }
            offsetPx.floatValue = 0f
        }
    }
}

private val CharcoalMistColorScheme = lightColorScheme(
    primary = Color(0xFF282C36),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE9ECF2),
    onPrimaryContainer = Color(0xFF181B22),
    secondary = Color(0xFF3B82F6),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEFF6FF),
    onSecondaryContainer = Color(0xFF1D4ED8),
    tertiary = Color(0xFF10B981),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF181B22),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF181B22),
    surfaceVariant = Color(0xFFECEEF2),
    onSurfaceVariant = Color(0xFF8A92A0),
    outline = Color(0x1F181B22),
    outlineVariant = Color(0x12181B22),
    error = Color(0xFFEF4444),
    onError = Color(0xFFFFFFFF)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnapLedgerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CharcoalMistColorScheme,
        typography = Typography
    ) {
        CompositionLocalProvider(
            LocalOverscrollFactory provides SnappyBounceOverscrollFactory,
            LocalIndication provides TransparentIndication,
            LocalRippleConfiguration provides null,
            content = content
        )
    }
}
