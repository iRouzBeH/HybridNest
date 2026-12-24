package dev.rouzbeh.hybridvpn.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role

internal val LocalReducedMotion = compositionLocalOf { false }

object HybridMotion {

    const val ControlPressScale = 0.985f
    const val PowerPressScale = 0.978f
    const val PressDurationMs = 85
    const val ReleaseDurationMs = 180

    internal fun pressTarget(
        isPressed: Boolean,
        reducedMotion: Boolean,
        scale: Float,
        enabled: Boolean = true
    ): Float = if (enabled && isPressed && !reducedMotion) scale else 1f

    fun <T> colorSpec(reducedMotion: Boolean = false): AnimationSpec<T> =
        if (reducedMotion) snap() else tween(260)

    fun pressScaleSpec(isPressed: Boolean, reducedMotion: Boolean): AnimationSpec<Float> =
        if (reducedMotion) snap() else tween(
            durationMillis = if (isPressed) PressDurationMs else ReleaseDurationMs,
            easing = FastOutSlowInEasing
        )

}

@Composable
fun rememberReducedMotionEnabled(): Boolean = LocalReducedMotion.current

/** A single entrance pulse. A stalled or waiting connection settles at full contrast. */
@Composable
fun rememberHybridTransientPulse(active: Boolean, durationMs: Int = 850): State<Float>? {
    if (!active || rememberReducedMotionEnabled()) return null
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(pulse) {
        pulse.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing))
    }
    return pulse.asState()
}

/**
 * Scales the control in the graphics layer
 * (zero layout movement, zero hit-target shift, zero recomposition during scale settle).
 */
fun Modifier.hybridPressScale(
    interactionSource: InteractionSource,
    targetScale: Float = HybridMotion.ControlPressScale,
    enabled: Boolean = true
): Modifier = if (targetScale >= 1f) {
    this
} else {
    composed {
        val reducedMotion = rememberReducedMotionEnabled()
        val isPressed by interactionSource.collectIsPressedAsState()
        val activePress = enabled && isPressed
        val scaleState = animateFloatAsState(
            targetValue = HybridMotion.pressTarget(
                isPressed = activePress,
                reducedMotion = reducedMotion,
                scale = targetScale,
                enabled = enabled
            ),
            animationSpec = HybridMotion.pressScaleSpec(
                isPressed = activePress,
                reducedMotion = reducedMotion
            ),
            label = "hybrid_press_scale"
        )

        graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
        }
    }
}

/**
 * Native accessible Compose click/long-click modifier paired with subtle tactile press scale.
 * Always keeps callbacks fresh via [rememberUpdatedState] and attaches [Role.Button] semantics.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.hybridTactileClickable(
    enabled: Boolean = true,
    pressScale: Float = HybridMotion.ControlPressScale,
    role: Role = Role.Button,
    interactionSource: MutableInteractionSource? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val resolvedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val resolvedIndication = LocalIndication.current
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)

    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = resolvedInteractionSource,
            indication = resolvedIndication,
            enabled = enabled,
            role = role,
            onLongClick = { currentOnLongClick?.invoke() },
            onClick = { currentOnClick() }
        )
    } else {
        Modifier.clickable(
            interactionSource = resolvedInteractionSource,
            indication = resolvedIndication,
            enabled = enabled,
            role = role,
            onClick = { currentOnClick() }
        )
    }

    val scaledModifier = if (pressScale < 0.999f) {
        this.hybridPressScale(
            interactionSource = resolvedInteractionSource,
            targetScale = pressScale,
            enabled = enabled
        )
    } else {
        this
    }

    scaledModifier.then(clickModifier)
}

/** Keeps the Material surface's clipping, click semantics and minimum touch target. */
@Composable
internal fun TactileSurface(
    onClick: () -> Unit,
    shape: Shape,
    color: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    border: BorderStroke? = null,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = modifier.hybridPressScale(interactionSource, enabled = enabled),
        enabled = enabled,
        shape = shape,
        color = color,
        border = border,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        interactionSource = interactionSource,
        content = content
    )
}
