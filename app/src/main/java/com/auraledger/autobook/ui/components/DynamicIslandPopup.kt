package com.auraledger.autobook.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraledger.autobook.data.model.ExpenseCategory
import com.auraledger.autobook.engine.IslandPopupEvent
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 流体灵动岛自动记账弹窗组件
 * - 默认紧凑态：展示支付渠道发光徽标、商户、金额与 3.0 秒炫彩倒计时圆环，倒计时结束自动丝滑收起归档
 * - 触碰展开态：立即暂停倒计时，支持一键点选分类、切换光影封面或唤起相册配图
 */
@Composable
fun DynamicIslandPopup(
    event: IslandPopupEvent,
    onUpdateBill: (ExpenseCategory, Int) -> Unit,
    onRequestPickPhoto: ((Long) -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember(event.billId) { mutableStateOf(false) }
    var selectedCategory by remember(event.billId) { mutableStateOf(event.category) }
    var selectedScene by remember(event.billId) { mutableIntStateOf(event.sceneArtIndex) }
    var remainingRatio by remember(event.billId) { mutableFloatStateOf(1f) }

    // 未展开时执行 3.0 秒丝滑倒计时，展开后立即暂停倒计时让用户从容编辑
    LaunchedEffect(event.billId, expanded) {
        if (!expanded) {
            val stepMs = 30L
            val totalMs = 3000f
            var elapsed = (1f - remainingRatio) * totalMs
            while (elapsed < totalMs && !expanded) {
                delay(stepMs)
                elapsed += stepMs
                remainingRatio = (1f - elapsed / totalMs).coerceIn(0f, 1f)
            }
            if (!expanded && remainingRatio <= 0.01f) {
                onDismiss()
            }
        }
    }

    val infinite = rememberInfiniteTransition(label = "islandGlow")
    val glowPulse by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glowPulse"
    )

    val islandShape = RoundedCornerShape(if (expanded) 30.dp else 40.dp)

    Box(modifier = modifier.fillMaxWidth()) {
        // 入账粒子烟花绽放层
        ParticleBurstOverlay(
            triggerKey = event.billId,
            accentColor = event.channel.primaryColor,
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(islandShape)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0E152C).copy(alpha = 0.95f),
                            Color(0xFF151E3D).copy(alpha = 0.93f)
                        )
                    )
                )
                .border(
                    BorderStroke(
                        width = 1.5.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                event.channel.primaryColor.copy(alpha = glowPulse),
                                Color(0xFFC084FC).copy(alpha = glowPulse),
                                Color(0xFF38BDF8).copy(alpha = glowPulse)
                            )
                        )
                    ),
                    shape = islandShape
                )
                .clickable {
                    if (!expanded) expanded = true
                }
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // 顶部紧凑胶囊行
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // 渠道流光徽章（支 / 微 / 云）
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(event.channel.primaryColor, event.channel.secondaryColor)
                            )
                        )
                ) {
                    Text(
                        text = event.channel.shortTag,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${selectedCategory.emoji} ${event.merchant}",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(event.channel.primaryColor.copy(alpha = 0.22f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = event.detectSource.label,
                                color = event.channel.secondaryColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (expanded) "已暂停自动收起 · 点选分类或更换光影画报"
                        else "已自动入账 · 轻触展开配图与分类",
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 11.sp
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = String.format(Locale.US, "-¥%.2f", event.amountCents / 100.0),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )

                Spacer(modifier = Modifier.width(10.dp))

                // 3 秒炫彩倒计时光环（或已展开完成勾）
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable { onDismiss() }
                ) {
                    Canvas(modifier = Modifier.size(28.dp)) {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.14f),
                            style = Stroke(width = 3.dp.toPx())
                        )
                        if (!expanded) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    listOf(Color(0xFF38BDF8), Color(0xFFC084FC), Color(0xFF34D399))
                                ),
                                startAngle = -90f,
                                sweepAngle = 360f * remainingRatio,
                                useCenter = false,
                                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }
                    if (expanded) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "完成归档",
                            tint = Color(0xFF34D399),
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        val sec = ((remainingRatio * 3f) + 0.9f).toInt().coerceIn(1, 3)
                        Text(
                            text = "${sec}s",
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // 触碰展开区域：分类胶囊 + 艺术光影插画缩略图 + 实拍上传入口
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(modifier = Modifier.padding(top = 14.dp)) {
                    Text(
                        text = "秒选分类",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        ExpenseCategory.entries.forEach { cat ->
                            val isSelected = cat == selectedCategory
                            Box(
                                modifier = Modifier
                                    .bouncePress()
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (isSelected) Brush.linearGradient(
                                            listOf(cat.accentStart, cat.accentEnd)
                                        ) else Brush.linearGradient(
                                            listOf(
                                                Color.White.copy(alpha = 0.08f),
                                                Color.White.copy(alpha = 0.08f)
                                            )
                                        )
                                    )
                                    .clickable {
                                        selectedCategory = cat
                                        onUpdateBill(cat, selectedScene)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "${cat.emoji} ${cat.title}",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "选择账单光影画报 / 附加实拍照片",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        if (onRequestPickPhoto != null) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(width = 76.dp, height = 52.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .border(
                                        1.dp,
                                        Color.White.copy(alpha = 0.28f),
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        onRequestPickPhoto(event.billId)
                                        onDismiss()
                                    }
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Rounded.AddPhotoAlternate,
                                        contentDescription = "相册配图",
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "实拍图",
                                        color = Color.White,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }

                        for (idx in 0..5) {
                            val selectedArt = selectedScene == idx
                            Box(
                                modifier = Modifier
                                    .bouncePress()
                                    .size(width = 76.dp, height = 52.dp)
                                    .border(
                                        width = if (selectedArt) 2.dp else 0.dp,
                                        color = if (selectedArt) Color.White else Color.Transparent,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        selectedScene = idx
                                        onUpdateBill(selectedCategory, idx)
                                    }
                            ) {
                                BillSceneArtwork(
                                    sceneArtIndex = idx,
                                    photoUri = null,
                                    cornerRadius = 14.dp,
                                    modifier = Modifier.matchParentSize()
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .bouncePress()
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        selectedCategory.accentStart,
                                        selectedCategory.accentEnd
                                    )
                                )
                            )
                            .clickable { onDismiss() }
                            .padding(vertical = 10.dp)
                    ) {
                        Text(
                            text = "确认归档至流光账本 ✨",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}
