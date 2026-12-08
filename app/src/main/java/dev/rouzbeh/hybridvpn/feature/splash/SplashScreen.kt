package dev.rouzbeh.hybridvpn.feature.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceDark
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun SplashScreen(onTimeout: () -> Unit) {
    val auraProgress = remember { Animatable(0f) }
    val traceProgress = remember { Animatable(0f) }
    val fillAlpha = remember { Animatable(0f) }
    val logoScale = remember { Animatable(0.94f) }
    val ringProgress = remember { Animatable(0f) }

    val hPath = remember {
        Path().apply {
            moveTo(51.01f, 78.16f)
            lineTo(51.01f, 55.36f)
            lineTo(37.08f, 55.36f)
            lineTo(37.08f, 73.24f)
            lineTo(28.00f, 68.85f)
            lineTo(28.00f, 29.84f)
            lineTo(37.08f, 29.84f)
            lineTo(37.08f, 46.70f)
            lineTo(54.46f, 46.70f)
            lineTo(59.84f, 52.23f)
            lineTo(59.84f, 74.37f)
            close()
        }
    }
    val nPath = remember {
        Path().apply {
            moveTo(80.00f, 70.56f)
            lineTo(55.75f, 44.55f)
            lineTo(51.01f, 44.55f)
            lineTo(51.01f, 29.84f)
            lineTo(51.86f, 29.84f)
            lineTo(71.12f, 47.22f)
            lineTo(71.12f, 29.84f)
            lineTo(80.00f, 29.84f)
            close()
        }
    }
    val hnCombinedPath = remember(hPath, nPath) {
        Path().apply {
            addPath(hPath)
            addPath(nPath)
        }
    }
    val lowerDepthPath = remember {
        Path().apply {
            moveTo(26f, 54f)
            cubicTo(46f, 48f, 64f, 45f, 82f, 47f)
            lineTo(82f, 80f)
            lineTo(26f, 80f)
            close()
        }
    }
    val sheenPath = remember {
        Path().apply {
            moveTo(26f, 28f)
            lineTo(82f, 28f)
            lineTo(82f, 44f)
            cubicTo(64f, 44f, 45f, 49f, 26f, 60f)
            close()
        }
    }
    val topBandPath = remember {
        Path().apply {
            moveTo(26f, 28f)
            lineTo(82f, 28f)
            lineTo(82f, 36f)
            cubicTo(64f, 37f, 44f, 41f, 26f, 47f)
            close()
        }
    }
    val bevelPath = remember {
        Path().apply {
            moveTo(28.30f, 30.15f)
            lineTo(36.78f, 30.15f)
            moveTo(37.08f, 47.00f)
            lineTo(54.35f, 47.00f)
            lineTo(59.54f, 52.35f)
            moveTo(51.25f, 30.15f)
            lineTo(51.86f, 30.15f)
            lineTo(71.12f, 47.55f)
            moveTo(71.35f, 30.15f)
            lineTo(79.70f, 30.15f)
        }
    }

    val hMeasure = remember(hPath) { PathMeasure().apply { setPath(hPath, false) } }
    val nMeasure = remember(nPath) { PathMeasure().apply { setPath(nPath, false) } }
    val hTracePath = remember { Path() }
    val nTracePath = remember { Path() }

    val hnFillBrush = remember {
        Brush.linearGradient(
            0f to Color(0xFF009EC7),
            0.50f to Color(0xFF09CFF2),
            1f to Color(0xFF2CEBFF),
            start = Offset(28f, 76f),
            end = Offset(80f, 29f)
        )
    }
    val lowerDepthBrush = remember {
        Brush.linearGradient(
            0f to Color(0x00004B75),
            1f to Color(0x2E004B75),
            start = Offset(54f, 46f),
            end = Offset(54f, 79f)
        )
    }
    val sheenBrush = remember {
        Brush.linearGradient(
            0f to Color(0x52E8FFFF),
            0.55f to Color(0x24D4FBFF),
            1f to Color(0x0DFFFFFF),
            start = Offset(46f, 28f),
            end = Offset(56f, 58f)
        )
    }
    val hnRimBrush = remember {
        Brush.linearGradient(
            0f to Color(0xFFD6FEFF),
            0.50f to Color(0xFFA6FAFF),
            1f to Color(0xFF4DF3FF),
            start = Offset(28f, 29f),
            end = Offset(80f, 78f)
        )
    }

    val glowStroke = remember {
        Stroke(width = 3.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val traceStroke = remember {
        Stroke(width = 1.25f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val rimStroke = remember {
        Stroke(width = 0.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val bevelStroke = remember {
        Stroke(width = 0.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    LaunchedEffect(Unit) {
        coroutineScope {
            launch {
                auraProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
                )
            }
            launch {
                traceProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                )
            }
            launch {
                delay(260)
                launch {
                    fillAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing)
                    )
                }
                launch {
                    logoScale.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                    )
                }
                launch {
                    ringProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 540, easing = LinearOutSlowInEasing)
                    )
                }
            }
        }
        delay(120)
        onTimeout()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier.size(128.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.requiredSize(260.dp)) {
                    val aura = auraProgress.value
                    if (aura > 0f) {
                        val auraRadius = size.minDimension * (0.28f + 0.22f * aura)
                        drawCircle(
                            brush = Brush.radialGradient(
                                0f to Color(0xFF18EBFF).copy(alpha = 0.16f * aura),
                                0.45f to Color(0xFF0A355B).copy(alpha = 0.26f * aura),
                                1f to Color.Transparent,
                                center = center,
                                radius = auraRadius
                            ),
                            radius = auraRadius,
                            center = center
                        )
                    }

                    val ring = ringProgress.value
                    if (ring > 0f && ring < 1f) {
                        val ringAlpha = (sin(ring * PI).toFloat() * 0.35f).coerceIn(0f, 0.35f)
                        val ringRadius = size.minDimension * (0.22f + 0.24f * ring)
                        drawCircle(
                            color = Color(0xFF28F0FF).copy(alpha = ringAlpha),
                            radius = ringRadius,
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                }

                Canvas(
                    modifier = Modifier
                        .size(128.dp)
                        .graphicsLayer {
                            val s = logoScale.value
                            scaleX = s
                            scaleY = s
                        }
                ) {
                    val unit = size.minDimension / 64f
                    val trace = traceProgress.value
                    val fill = fillAlpha.value

                    withTransform({
                        scale(unit, unit, pivot = Offset.Zero)
                        translate(left = -22f, top = -22f)
                    }) {
                        val traceAlpha = (1f - fill).coerceIn(0f, 1f)
                        if (trace > 0f && traceAlpha > 0f) {
                            hTracePath.reset()
                            nTracePath.reset()
                            hMeasure.getSegment(0f, hMeasure.length * trace, hTracePath, true)
                            nMeasure.getSegment(0f, nMeasure.length * trace, nTracePath, true)

                            val glowColor = Color(0xFF28F0FF).copy(alpha = 0.24f * traceAlpha)
                            val lineColor = Color(0xFF28F0FF).copy(alpha = 0.95f * traceAlpha)

                            drawPath(path = hTracePath, color = glowColor, style = glowStroke)
                            drawPath(path = nTracePath, color = glowColor, style = glowStroke)
                            drawPath(path = hTracePath, color = lineColor, style = traceStroke)
                            drawPath(path = nTracePath, color = lineColor, style = traceStroke)
                        }

                        if (fill > 0f) {
                            val shadowColor = Color(0xFF000610).copy(alpha = 0.32f * fill)
                            translate(top = 1.4f) {
                                drawPath(path = hnCombinedPath, color = shadowColor)
                            }

                            drawPath(path = hnCombinedPath, brush = hnFillBrush, alpha = fill)

                            clipPath(hnCombinedPath) {
                                drawPath(path = lowerDepthPath, brush = lowerDepthBrush, alpha = fill)
                                drawPath(path = sheenPath, brush = sheenBrush, alpha = fill)
                                drawPath(
                                    path = topBandPath,
                                    color = Color(0xFFE8FFFF).copy(alpha = 0.14f * fill)
                                )
                            }

                            drawPath(
                                path = hnCombinedPath,
                                brush = hnRimBrush,
                                alpha = 0.72f * fill,
                                style = rimStroke
                            )

                            drawPath(
                                path = bevelPath,
                                color = Color(0xFFE8FFFF).copy(alpha = 0.72f * fill),
                                style = bevelStroke
                            )
                        }
                    }
                }
            }
        }
    }
}
