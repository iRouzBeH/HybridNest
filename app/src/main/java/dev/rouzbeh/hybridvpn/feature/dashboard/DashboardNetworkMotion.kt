package dev.rouzbeh.hybridvpn.feature.dashboard

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.rouzbeh.hybridvpn.core.designsystem.rememberReducedMotionEnabled

@Composable
internal fun rememberDashboardNetworkMotionEnabled(dashboardVisible: Boolean): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by lifecycle.currentStateFlow.collectAsState()
    return dashboardVisible && state.isAtLeast(Lifecycle.State.RESUMED) && !rememberReducedMotionEnabled()
}

@Composable
internal fun rememberDetectingDotAlphas(animate: Boolean): List<State<Float>>? {
    if (!animate) return null
    val transition = rememberInfiniteTransition(label = "Detecting dots")
    return List(3) { index ->
        transition.animateFloat(
            initialValue = 0.2f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 500, delayMillis = index * 150),
                repeatMode = RepeatMode.Reverse
            ),
            label = "Detecting dot ${index + 1}"
        )
    }
}

@Composable
internal fun DetectingLabel(textStyle: TextStyle, alphaStates: List<State<Float>>?) {
    Row(
        modifier = Modifier.clearAndSetSemantics { contentDescription = "Detecting" },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            Text(
                text = ".",
                style = textStyle,
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier.graphicsLayer { alpha = alphaStates?.get(index)?.value ?: 1f }
            )
        }
    }
}
