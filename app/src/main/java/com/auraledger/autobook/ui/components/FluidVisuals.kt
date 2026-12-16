package com.auraledger.autobook.ui.components

import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 1. 全局流体极光动态背景（Fluid Aurora Mesh Canvas）
 * 四团柔和发光流体色球随时间在深空底色上呼吸漂移
 */
@Composable
fun FluidAuroraBackground(modifier: Modifier = Modifier) {
    val infinite = rememberInfiniteTransition(label = "aurora")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF070B19))
    ) {
        val w = size.width
        val h = size.height

        val c1 = Offset(
            x = w * (0.25f + 0.18f * cos(phase)),
            y = h * (0.18f + 0.10f * sin(phase))
        )
        val c2 = Offset(
            x = w * (0.80f + 0.15f * sin(phase * 0.8f)),
            y = h * (0.32f + 0.12f * cos(phase * 0.8f))
        )
        val c3 = Offset(
            x = w * (0.35f + 0.20f * sin(phase + 1.4f)),
            y = h * (0.76f + 0.10f * cos(phase + 1.1f))
        )
        val c4 = Offset(
            x = w * (0.78f + 0.12f * cos(phase + 2.2f)),
            y = h * (0.85f + 0.08f * sin(phase + 2.2f))
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x6638BDF8), Color.Transparent),
                center = c1,
                radius = w * 0.72f
            ),
            radius = w * 0.72f,
            center = c1
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x5CC084FC), Color.Transparent),
                center = c2,
                radius = w * 0.68f
            ),
            radius = w * 0.68f,
            center = c2
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x4DF43F5E), Color.Transparent),
                center = c3,
                radius = w * 0.65f
            ),
            radius = w * 0.65f,
            center = c3
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x452DD4BF), Color.Transparent),
                center = c4,
                radius = w * 0.60f
            ),
            radius = w * 0.60f,
            center = c4
        )
    }
}

/**
 * 2. 流体毛玻璃高光容器（带顶部镜面折射边缘与柔和渐变雾面）
 */
@Composable
fun FluidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    tintColor: Color = Color.White,
    tintAlpha: Float = 0.09f,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        tintColor.copy(alpha = tintAlpha + 0.06f),
                        Color(0xFF131B36).copy(alpha = 0.72f),
                        tintColor.copy(alpha = tintAlpha * 0.6f)
                    ),
                    start = Offset.Zero,
                    end = Offset(700f, 700f)
                )
            )
            .border(
                BorderStroke(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.38f),
                            Color.White.copy(alpha = 0.08f),
                            tintColor.copy(alpha = 0.25f)
                        )
                    )
                ),
                shape = shape
            ),
        content = content
    )
}

/**
 * 3. Q弹按压回弹微交互修饰符
 */
fun Modifier.bouncePress(scaleDown: Float = 0.95f): Modifier = composed {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) scaleDown else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "bounceScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(Unit) {
            while (true) {
                awaitPointerEventScope {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    waitForUpOrCancellation()
                    pressed = false
                }
            }
        }
}

/**
 * 4. 账单光影画报封面（若用户上传了实拍照片则展示实拍图，否则绘制精美几何光影插画）
 */
@Composable
fun BillSceneArtwork(
    sceneArtIndex: Int,
    photoUri: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp
) {
    val shape = RoundedCornerShape(cornerRadius)
    if (!photoUri.isNullOrBlank()) {
        AsyncImage(
            model = Uri.parse(photoUri),
            contentDescription = "账单配图",
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape)
        )
        return
    }

    val palettes = listOf(
        // 0: 暖橘落日居酒屋（美食）
        listOf(Color(0xFFFF6B4A), Color(0xFFFFB347), Color(0xFF3B1D5E)),
        // 1: 粉紫琥珀冰拿铁（咖啡）
        listOf(Color(0xFFC084FC), Color(0xFFF472B6), Color(0xFF1E1B4B)),
        // 2: 霓虹电光橱窗（购物）
        listOf(Color(0xFF38BDF8), Color(0xFF818CF8), Color(0xFF0F172A)),
        // 3: 城市流光轨道（交通）
        listOf(Color(0xFF2DD4BF), Color(0xFF3B82F6), Color(0xFF09152B)),
        // 4: 翡翠森林果园（超市生鲜）
        listOf(Color(0xFF34D399), Color(0xFFA3E635), Color(0xFF062C24)),
        // 5: 星云极光剧场（娱乐日常）
        listOf(Color(0xFFF43F5E), Color(0xFFA855F7), Color(0xFF170F2E))
    )
    val colors = palettes[sceneArtIndex.mod(palettes.size)]

    Canvas(modifier = modifier.clip(shape)) {
        val w = size.width
        val h = size.height

        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(colors[0], colors[1], colors[2]),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )
        )

        // 光晕太阳/月亮球体
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0f)),
                center = Offset(w * 0.72f, h * 0.30f),
                radius = w * 0.36f
            ),
            radius = w * 0.36f,
            center = Offset(w * 0.72f, h * 0.30f)
        )

        // 层叠流线山峦/波浪剪影
        val wavePath = Path().apply {
            moveTo(0f, h * 0.68f)
            cubicTo(
                w * 0.28f, h * 0.48f,
                w * 0.64f, h * 0.82f,
                w, h * 0.56f
            )
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = wavePath,
            color = colors[2].copy(alpha = 0.48f)
        )

        // 玻璃折射光环装饰
        drawRoundRect(
            color = Color.White.copy(alpha = 0.24f),
            topLeft = Offset(w * 0.10f, h * 0.14f),
            size = Size(w * 0.32f, h * 0.22f),
            cornerRadius = CornerRadius(18f, 18f),
            style = Stroke(width = 2f)
        )
    }
}

/**
 * 5. 入账瞬间光影粒子绽放特效（Particle Burst）
 */
@Composable
fun ParticleBurstOverlay(
    triggerKey: Any,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    var progress by remember(triggerKey) { mutableStateOf(0f) }
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 950, easing = FastOutSlowInEasing),
        label = "particleBurst"
    )

    LaunchedEffect(triggerKey) {
        progress = 0f
        progress = 1f
    }

    if (animatedProgress < 0.99f) {
        Canvas(modifier = modifier) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.width * 0.52f
            val count = 18
            for (i in 0 until count) {
                val angle = (i * 2.0 * PI / count).toFloat()
                val distance = maxRadius * animatedProgress * (if (i % 2 == 0) 1f else 0.68f)
                val alpha = (1f - animatedProgress).coerceIn(0f, 1f)
                val dotRadius = (1f - animatedProgress * 0.6f) * if (i % 3 == 0) 8f else 5f
                val color = if (i % 2 == 0) accentColor else Color.White
                drawCircle(
                    color = color.copy(alpha = alpha * 0.85f),
                    radius = dotRadius,
                    center = Offset(
                        x = center.x + cos(angle) * distance,
                        y = center.y + sin(angle) * distance * 0.65f
                    )
                )
            }
        }
    }
}
