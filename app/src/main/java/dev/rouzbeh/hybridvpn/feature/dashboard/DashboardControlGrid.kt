package dev.rouzbeh.hybridvpn.feature.dashboard

import android.os.SystemClock
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.rouzbeh.hybridvpn.core.designsystem.HybridMotion
import dev.rouzbeh.hybridvpn.core.designsystem.hybridPressScale
import dev.rouzbeh.hybridvpn.core.designsystem.hybridTactileClickable
import dev.rouzbeh.hybridvpn.core.designsystem.rememberReducedMotionEnabled
import dev.rouzbeh.hybridvpn.core.designsystem.rememberHybridTransientPulse
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.rouzbeh.hybridvpn.core.designsystem.BorderGlass
import dev.rouzbeh.hybridvpn.core.designsystem.PrimaryCyan
import dev.rouzbeh.hybridvpn.core.designsystem.SoraFamily
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceGlass
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceDark
import dev.rouzbeh.hybridvpn.service.ConnectionState
import dev.rouzbeh.hybridvpn.service.VpnStateManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

private val KillSwitchAmber = Color(0xFFFBBF24)
private val ActiveCyanText = Color(0xFF00D8E6)
private val TileIdleSurface = SurfaceGlass.compositeOver(SurfaceDark)

/**
 * Isolated bottom 4-tile Dashboard control grid (Status, Ping, Uptime, Power).
 *
 * Isolating animated connection colors and leaf-scoped flows (`pingResultFlow`,
 * `fallbackUptimeStartFlow`, `selectionLockedFlow`) prevents high-frequency transition animations
 * and ping/uptime ticks from recomposing the parent Dashboard layout.
 */
@Composable
fun DashboardControlGrid(
    layoutMetrics: DashboardLayoutMetrics,
    gridGap: Dp,
    canConnect: Boolean,
    connectionState: ConnectionState,
    isWaitingForNetwork: Boolean,
    pingResultFlow: StateFlow<String?>,
    fallbackUptimeStartFlow: StateFlow<Long>,
    selectionLockedFlow: StateFlow<Boolean>,
    killSwitchPulse: State<Float>?,
    onTestPing: () -> Unit,
    onPowerClick: (isConnected: Boolean, isConnecting: Boolean, isDisconnecting: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val statusFontSize = when {
        layoutMetrics.bottomGridHeightDp < 126f -> 13.5.sp
        layoutMetrics.bottomGridHeightDp < 138f -> 15.sp
        else -> 17.sp
    }
    val subTileFontSize = when {
        layoutMetrics.bottomGridHeightDp < 126f -> 12.5.sp
        layoutMetrics.bottomGridHeightDp < 138f -> 14.sp
        else -> 16.sp
    }
    val bottomTileGap = when {
        layoutMetrics.bottomGridHeightDp < 126f -> 5.dp
        layoutMetrics.isCompact -> 6.dp
        else -> 8.dp
    }
    val powerIconSize = when {
        layoutMetrics.bottomGridHeightDp < 126f -> 46.dp
        layoutMetrics.bottomGridHeightDp < 138f -> 52.dp
        else -> 60.dp
    }

    val isConnected = connectionState == ConnectionState.CONNECTED
    val isConnecting =
        connectionState == ConnectionState.CONNECTING || connectionState == ConnectionState.RECONNECTING
    val isDisconnecting = ConnectionLockGuard.isDisconnectingAnimationActive(connectionState)
    val isKillSwitchWaiting = isConnected && isWaitingForNetwork

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(layoutMetrics.bottomGridHeightDp.dp),
        horizontalArrangement = Arrangement.spacedBy(gridGap)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(bottomTileGap)
        ) {
            ConnectionStatusTile(
                canConnect = canConnect,
                connectionState = connectionState,
                isKillSwitchWaiting = isKillSwitchWaiting,
                statusFontSize = statusFontSize,
                subTileFontSize = subTileFontSize,
                killSwitchPulse = killSwitchPulse,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )

            PingStatusTile(
                pingResultFlow = pingResultFlow,
                isConnected = isConnected,
                isKillSwitchWaiting = isKillSwitchWaiting,
                subTileFontSize = subTileFontSize,
                onTestPing = onTestPing,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )

            UptimeStatusTile(
                fallbackUptimeStartFlow = fallbackUptimeStartFlow,
                connectionState = connectionState,
                isKillSwitchWaiting = isKillSwitchWaiting,
                subTileFontSize = subTileFontSize,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }

        PowerControlTile(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            canConnect = canConnect,
            connectionState = connectionState,
            isConnected = isConnected,
            isConnecting = isConnecting,
            isDisconnecting = isDisconnecting,
            isKillSwitchWaiting = isKillSwitchWaiting,
            selectionLockedFlow = selectionLockedFlow,
            powerIconSize = powerIconSize,
            killSwitchPulse = killSwitchPulse,
            onClick = { onPowerClick(isConnected, isConnecting, isDisconnecting) }
        )
    }
}

@Composable
private fun ConnectionStatusTile(
    canConnect: Boolean,
    connectionState: ConnectionState,
    isKillSwitchWaiting: Boolean,
    statusFontSize: TextUnit,
    subTileFontSize: TextUnit,
    killSwitchPulse: State<Float>?,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val shape = RoundedCornerShape(16.dp)
    val bgColorState = animateColorAsState(
        targetValue = when {
            isKillSwitchWaiting -> KillSwitchAmber.copy(alpha = 0.12f).compositeOver(SurfaceDark)
            connectionState == ConnectionState.CONNECTING -> PrimaryCyan.copy(alpha = 0.06f).compositeOver(SurfaceDark)
            connectionState == ConnectionState.RECONNECTING -> Color(0xFFFFD700).copy(alpha = 0.08f).compositeOver(SurfaceDark)
            connectionState == ConnectionState.DISCONNECTING -> Color(0xFFFF5252).copy(alpha = 0.08f).compositeOver(SurfaceDark)
            connectionState == ConnectionState.CANCELING || connectionState == ConnectionState.CANCELLED -> Color.White.copy(alpha = 0.06f).compositeOver(SurfaceDark)
            connectionState == ConnectionState.ERROR || connectionState == ConnectionState.FAILED -> Color(0xFFFF5252).copy(alpha = 0.10f).compositeOver(SurfaceDark)
            else -> TileIdleSurface
        },
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "statusBoxBg"
    )
    val borderColorState = animateColorAsState(
        targetValue = when {
            isKillSwitchWaiting -> KillSwitchAmber.copy(alpha = 0.65f)
            connectionState == ConnectionState.CONNECTING -> PrimaryCyan.copy(alpha = 0.35f)
            connectionState == ConnectionState.RECONNECTING -> Color(0xFFFFD700).copy(alpha = 0.45f)
            connectionState == ConnectionState.DISCONNECTING -> Color(0xFFFF5252).copy(alpha = 0.45f)
            connectionState == ConnectionState.CANCELING || connectionState == ConnectionState.CANCELLED -> Color.White.copy(alpha = 0.35f)
            connectionState == ConnectionState.ERROR || connectionState == ConnectionState.FAILED -> Color(0xFFFF5252).copy(alpha = 0.55f)
            else -> BorderGlass
        },
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "statusBoxBorder"
    )

    Box(
        modifier = modifier
            .clip(shape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .matchParentSize()
                .drawAnimatedRoundedTile(
                    cornerRadiusDp = 16.dp,
                    bgColorState = bgColorState,
                    borderColorState = borderColorState
                )
        )
        Box(
            modifier = Modifier.padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
            targetState = Triple(canConnect, connectionState, isKillSwitchWaiting),
            transitionSpec = {
                fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(160))
            },
            contentAlignment = Alignment.Center,
            label = "StatusCardTransition"
        ) { (targetCanConnect, targetConnectionState, targetKillSwitchWaiting) ->
            if (!targetCanConnect) {
                Text(
                    text = "Select Server",
                    color = Color.Gray,
                    fontSize = subTileFontSize,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SoraFamily,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (targetKillSwitchWaiting) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KillSwitchStatusDot(
                        color = KillSwitchAmber,
                        pulseState = killSwitchPulse
                    )
                    Text(
                        text = "Waiting...",
                        color = KillSwitchAmber,
                        fontSize = statusFontSize,
                        fontWeight = FontWeight.Black,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                when (targetConnectionState) {
                    ConnectionState.CONNECTED -> Text(
                        text = "Connected",
                        color = ActiveCyanText,
                        fontSize = statusFontSize,
                        fontWeight = FontWeight.Black,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )

                    ConnectionState.CONNECTING -> ShimmerText(
                        "Connecting",
                        Color.Gray.copy(alpha = 0.5f),
                        PrimaryCyan,
                        fontSize = statusFontSize
                    )

                    ConnectionState.RECONNECTING -> ShimmerText(
                        "Reconnecting",
                        Color.Gray.copy(alpha = 0.5f),
                        Color(0xFFFFD700),
                        fontSize = statusFontSize
                    )

                    ConnectionState.DISCONNECTING -> ShimmerText(
                        "Disconnecting",
                        Color.Gray.copy(alpha = 0.5f),
                        Color(0xFFFF5252),
                        fontSize = statusFontSize
                    )

                    ConnectionState.CANCELING -> ShimmerText(
                        "Canceling",
                        Color.Gray.copy(alpha = 0.5f),
                        Color.White,
                        fontSize = statusFontSize
                    )

                    ConnectionState.CANCELLED -> Text(
                        text = "Canceling",
                        color = Color.White,
                        fontSize = statusFontSize,
                        fontWeight = FontWeight.Black,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )

                    ConnectionState.ERROR, ConnectionState.FAILED -> Text(
                        text = "Failed",
                        color = Color(0xFFFF5252),
                        fontSize = statusFontSize,
                        fontWeight = FontWeight.Black,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )

                    else -> Text(
                        text = "Ready",
                        color = Color.White,
                        fontSize = statusFontSize,
                        fontWeight = FontWeight.Black,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun PingStatusTile(
    pingResultFlow: StateFlow<String?>,
    isConnected: Boolean,
    isKillSwitchWaiting: Boolean,
    subTileFontSize: TextUnit,
    onTestPing: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pingResult by pingResultFlow.collectAsStateWithLifecycle()
    val pingTileState = remember(isConnected, isKillSwitchWaiting, pingResult) {
        PingTileStateResolver.resolve(
            isConnected = isConnected,
            isKillSwitchWaiting = isKillSwitchWaiting,
            pingResult = pingResult
        )
    }

    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val isInteractive = isConnected && !isKillSwitchWaiting
    val shape = RoundedCornerShape(16.dp)

    val bgColorState = animateColorAsState(
        targetValue = if (isKillSwitchWaiting) KillSwitchAmber.copy(alpha = 0.12f).compositeOver(SurfaceDark) else TileIdleSurface,
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "pingTileBg"
    )
    val borderColorState = animateColorAsState(
        targetValue = if (isKillSwitchWaiting) KillSwitchAmber.copy(alpha = 0.65f) else BorderGlass,
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "pingTileBorder"
    )
    val pingTextColor by animateColorAsState(
        targetValue = if (isKillSwitchWaiting) KillSwitchAmber else ActiveCyanText,
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "pingTextColor"
    )

    Box(
        modifier = modifier
            .hybridPressScale(
                interactionSource = interactionSource,
                targetScale = HybridMotion.ControlPressScale,
                enabled = isInteractive
            )
            .clip(shape)
            .semantics { stateDescription = "Ping, ${pingTileState.label}" }
            .hybridTactileClickable(
                pressScale = 1f,
                interactionSource = interactionSource,
                enabled = isInteractive,
                role = Role.Button,
                onClick = onTestPing
            ),
        contentAlignment = Alignment.Center
    ) {
        // Keep the fill and outline on a full-size child with a stable draw node.
        Box(
            Modifier
                .matchParentSize()
                .drawAnimatedRoundedTile(
                    cornerRadiusDp = 16.dp,
                    bgColorState = bgColorState,
                    borderColorState = borderColorState
                )
        )
        Box(
            modifier = Modifier.padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            when (pingTileState.status) {
                PingTileStatus.TESTING -> {
                    ShimmerText(
                        pingTileState.label,
                        Color.Gray.copy(alpha = 0.5f),
                        PrimaryCyan,
                        subTileFontSize
                    )
                }
                PingTileStatus.RETRY -> {
                    Text(
                        text = pingTileState.label,
                        color = Color(0xFFFFB74D),
                        fontWeight = FontWeight.Bold,
                        fontSize = subTileFontSize,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                PingTileStatus.IDLE, PingTileStatus.MEASURED -> {
                    Text(
                        text = pingTileState.label,
                        color = pingTextColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = subTileFontSize,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun UptimeStatusTile(
    fallbackUptimeStartFlow: StateFlow<Long>,
    connectionState: ConnectionState,
    isKillSwitchWaiting: Boolean,
    subTileFontSize: TextUnit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val shape = RoundedCornerShape(16.dp)
    val bgColorState = animateColorAsState(
        targetValue = if (isKillSwitchWaiting) KillSwitchAmber.copy(alpha = 0.12f).compositeOver(SurfaceDark) else TileIdleSurface,
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "uptimeTileBg"
    )
    val borderColorState = animateColorAsState(
        targetValue = if (isKillSwitchWaiting) KillSwitchAmber.copy(alpha = 0.65f) else BorderGlass,
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "uptimeTileBorder"
    )
    val uptimeActiveColor by animateColorAsState(
        targetValue = if (isKillSwitchWaiting) KillSwitchAmber else ActiveCyanText,
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "uptimeActiveColor"
    )
    val uptimeBaseColor by animateColorAsState(
        targetValue = if (isKillSwitchWaiting) KillSwitchAmber.copy(alpha = 0.72f) else Color.White,
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "uptimeBaseColor"
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    val frozenUptimeMs by VpnStateManager.frozenUptimeMs.collectAsStateWithLifecycle()
    val connectionStartTimeMs by VpnStateManager.connectionStartTimeFlow.collectAsStateWithLifecycle()
    val fallbackUptimeStartMs = if (
        connectionState == ConnectionState.CONNECTED &&
        frozenUptimeMs == null &&
        connectionStartTimeMs <= 0L
    ) {
        fallbackUptimeStartFlow.collectAsStateWithLifecycle().value
    } else {
        0L
    }
    var tickCounter by remember { mutableLongStateOf(0L) }
    LaunchedEffect(lifecycleOwner, connectionState, frozenUptimeMs, connectionStartTimeMs, fallbackUptimeStartMs) {
        if (frozenUptimeMs == null &&
            connectionState == ConnectionState.CONNECTED &&
            (connectionStartTimeMs > 0L || fallbackUptimeStartMs > 0L)
        ) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                tickCounter++
                while (true) {
                    val elapsedMs = if (connectionStartTimeMs > 0L) {
                        (System.currentTimeMillis() - connectionStartTimeMs).coerceAtLeast(0L)
                    } else {
                        (SystemClock.elapsedRealtime() - fallbackUptimeStartMs).coerceAtLeast(0L)
                    }
                    val delayMs = (1000L - (elapsedMs % 1000L)).coerceIn(50L, 1000L)
                    delay(delayMs)
                    tickCounter++
                }
            }
        }
    }
    val showActiveUptime = connectionState == ConnectionState.CONNECTED || frozenUptimeMs != null
    val effectiveUptimeSecs = remember(tickCounter, connectionState, frozenUptimeMs, connectionStartTimeMs, fallbackUptimeStartMs) {
        val frozen = frozenUptimeMs
        when {
            frozen != null -> (frozen / 1000L).coerceAtLeast(0L)
            connectionState == ConnectionState.CONNECTED && connectionStartTimeMs > 0L ->
                ((System.currentTimeMillis() - connectionStartTimeMs) / 1000L).coerceAtLeast(0L)
            connectionState == ConnectionState.CONNECTED && fallbackUptimeStartMs > 0L ->
                ((SystemClock.elapsedRealtime() - fallbackUptimeStartMs) / 1000L).coerceAtLeast(0L)
            else -> 0L
        }
    }
    val formattedTime = remember(effectiveUptimeSecs, showActiveUptime, uptimeActiveColor, uptimeBaseColor) {
        if (!showActiveUptime) {
            buildAnnotatedString {
                withStyle(SpanStyle(color = Color.White)) { append("00:00:00") }
            }
        } else if (effectiveUptimeSecs == -1L) {
            buildAnnotatedString { append("Syncing") }
        } else {
            val h = effectiveUptimeSecs / 3600
            val m = (effectiveUptimeSecs % 3600) / 60
            val s = effectiveUptimeSecs % 60

            fun androidx.compose.ui.text.AnnotatedString.Builder.appendTimeUnit(
                value: Long,
                forceColorAll: Boolean
            ) {
                val str = String.format(Locale.US, "%02d", value)
                if (forceColorAll) {
                    withStyle(SpanStyle(color = uptimeActiveColor)) { append(str) }
                } else if (value == 0L) {
                    withStyle(SpanStyle(color = uptimeBaseColor)) { append(str) }
                } else if (value < 10L) {
                    withStyle(SpanStyle(color = uptimeBaseColor)) { append(str[0].toString()) }
                    withStyle(SpanStyle(color = uptimeActiveColor)) { append(str[1].toString()) }
                } else {
                    withStyle(SpanStyle(color = uptimeActiveColor)) { append(str) }
                }
            }

            buildAnnotatedString {
                appendTimeUnit(h, forceColorAll = false)
                withStyle(SpanStyle(color = uptimeBaseColor)) { append(":") }
                appendTimeUnit(m, forceColorAll = effectiveUptimeSecs >= 3600)
                withStyle(SpanStyle(color = uptimeBaseColor)) { append(":") }
                appendTimeUnit(s, forceColorAll = effectiveUptimeSecs >= 60)
            }
        }
    }

    Box(
        modifier = modifier
            .clip(shape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .matchParentSize()
                .drawAnimatedRoundedTile(
                    cornerRadiusDp = 16.dp,
                    bgColorState = bgColorState,
                    borderColorState = borderColorState
                )
        )
        Box(
            modifier = Modifier.padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            if (showActiveUptime && effectiveUptimeSecs == -1L) {
                ShimmerText(
                    "Syncing",
                    Color.Gray.copy(alpha = 0.5f),
                    PrimaryCyan,
                    subTileFontSize
                )
            } else {
                Text(
                    text = formattedTime,
                    fontSize = subTileFontSize,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SoraFamily,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PowerControlTile(
    modifier: Modifier = Modifier,
    canConnect: Boolean,
    connectionState: ConnectionState,
    isConnected: Boolean,
    isConnecting: Boolean,
    isDisconnecting: Boolean,
    isKillSwitchWaiting: Boolean,
    selectionLockedFlow: StateFlow<Boolean>,
    powerIconSize: Dp,
    killSwitchPulse: State<Float>?,
    onClick: () -> Unit
) {
    val selectionLocked by selectionLockedFlow.collectAsStateWithLifecycle()
    val isConnectEnabled =
        (canConnect && !isConnecting && !isDisconnecting && !selectionLocked) || isConnected || isConnecting || isDisconnecting

    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(24.dp)
    val targetBtnAccent = when {
        isKillSwitchWaiting -> KillSwitchAmber
        connectionState == ConnectionState.DISCONNECTING -> Color(0xFFFF5252)
        connectionState == ConnectionState.CANCELING -> Color.White
        else -> PrimaryCyan
    }

    val btnBgColorState = animateColorAsState(
        targetValue = when {
            isKillSwitchWaiting -> KillSwitchAmber.copy(alpha = 0.16f).compositeOver(SurfaceDark)
            isConnected || isDisconnecting -> targetBtnAccent.copy(alpha = 0.15f).compositeOver(SurfaceDark)
            else -> TileIdleSurface
        },
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "btnBgColor"
    )
    val borderColorState = animateColorAsState(
        targetValue = when {
            isKillSwitchWaiting -> KillSwitchAmber
            isConnected || isDisconnecting -> targetBtnAccent
            else -> BorderGlass
        },
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "borderColor"
    )
    val animatedIconColor by animateColorAsState(
        targetValue = when {
            isKillSwitchWaiting -> KillSwitchAmber
            isConnected || isDisconnecting || isConnecting -> targetBtnAccent
            else -> Color.White
        },
        animationSpec = HybridMotion.colorSpec(reducedMotion),
        label = "iconColor"
    )

    // Share the single Kill-Switch pulse when waiting; only create a local transient
    // pulse during active Connecting / Disconnecting transitions. Zero loops when idle or connected.
    val localTransitionPulse = rememberHybridTransientPulse(
        active = !isKillSwitchWaiting && (isConnecting || isDisconnecting)
    )
    val effectivePulse = if (isKillSwitchWaiting) killSwitchPulse else localTransitionPulse

    val powerContentDescription = when {
        isKillSwitchWaiting -> "Disconnect VPN (Kill-Switch waiting for network)"
        isConnected -> "Disconnect VPN"
        isConnecting -> "Cancel VPN connection"
        connectionState == ConnectionState.CANCELING -> "Canceling VPN connection"
        isDisconnecting -> "Disconnecting VPN"
        canConnect -> "Connect VPN"
        else -> "Select a server to connect"
    }

    val killSwitchGlowBrush = remember {
        Brush.radialGradient(
            colors = listOf(
                KillSwitchAmber,
                Color.Transparent
            )
        )
    }

    Box(
        modifier = modifier
            .hybridPressScale(
                interactionSource = interactionSource,
                targetScale = HybridMotion.PowerPressScale,
                enabled = isConnectEnabled
            )
            .clip(shape)
            .semantics { contentDescription = powerContentDescription }
            .hybridTactileClickable(
                pressScale = 1f,
                interactionSource = interactionSource,
                enabled = isConnectEnabled,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        // Keep the fill and outline on a full-size child with a stable draw node.
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val radiusPx = 24.dp.toPx()
                    val cr = CornerRadius(radiusPx)
                    drawRoundRect(color = btnBgColorState.value, cornerRadius = cr)

                    val pulseValue = if (isKillSwitchWaiting) effectivePulse?.value ?: 0.85f else 1f
                    if (isKillSwitchWaiting) {
                        drawRect(brush = killSwitchGlowBrush, alpha = 0.16f + 0.14f * pulseValue)
                    }
                    val strokePx = (if (isKillSwitchWaiting) 1.5.dp else 1.dp).toPx()
                    val half = strokePx / 2f
                    val border = borderColorState.value
                    drawRoundRect(
                        color = if (isKillSwitchWaiting) border.copy(alpha = 0.45f + 0.55f * pulseValue) else border,
                        topLeft = Offset(half, half),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = cr,
                        style = Stroke(width = strokePx)
                    )
                }
        )
        Icon(
            imageVector = Icons.Default.PowerSettingsNew,
            contentDescription = null,
            tint = animatedIconColor,
            modifier = Modifier
                .size(powerIconSize)
                .then(
                    if (effectivePulse != null) {
                        Modifier.graphicsLayer {
                            alpha = if (isKillSwitchWaiting) {
                                0.55f + 0.45f * effectivePulse.value
                            } else {
                                0.30f + 0.70f * effectivePulse.value
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        )
    }
}

@Composable
private fun KillSwitchStatusDot(
    color: Color,
    pulseState: State<Float>?
) {
    Box(
        modifier = Modifier
            .size(7.dp)
            .then(
                if (pulseState != null) {
                    Modifier.graphicsLayer { alpha = 0.55f + 0.45f * pulseState.value }
                } else {
                    Modifier
                }
            )
            .clip(CircleShape)
            .background(color)
    )
}

private fun Modifier.drawAnimatedRoundedTile(
    cornerRadiusDp: Dp,
    bgColorState: State<Color>,
    borderColorState: State<Color>
): Modifier = drawBehind {
    val radiusPx = cornerRadiusDp.toPx()
    val cornerRadius = CornerRadius(radiusPx, radiusPx)
    drawRoundRect(
        color = bgColorState.value,
        cornerRadius = cornerRadius
    )
    val strokePx = 1.dp.toPx()
    val half = strokePx / 2f
    drawRoundRect(
        color = borderColorState.value,
        topLeft = Offset(half, half),
        size = Size(size.width - strokePx, size.height - strokePx),
        cornerRadius = cornerRadius,
        style = Stroke(width = strokePx)
    )
}
