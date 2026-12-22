package com.auraledger.autobook.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import com.auraledger.autobook.data.model.BillRecord
import com.auraledger.autobook.data.model.ExpenseCategory
import com.auraledger.autobook.data.model.PayChannel
import com.auraledger.autobook.engine.DiagnosticLogStore
import com.auraledger.autobook.service.EnginePermissionState
import com.auraledger.autobook.service.PermissionHelper
import com.auraledger.autobook.ui.MainViewModel
import com.auraledger.autobook.ui.components.BillEditorDialog
import com.auraledger.autobook.ui.components.BillSceneArtwork
import com.auraledger.autobook.ui.components.DynamicIslandPopup
import com.auraledger.autobook.ui.components.FluidAuroraBackground
import com.auraledger.autobook.ui.components.FluidGlassCard
import com.auraledger.autobook.ui.components.bouncePress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class NavTab(val label: String) {
    STREAM("流光账本"),
    GALLERY("光影画廊"),
    INSIGHTS("炫彩洞察"),
    ENGINES("双擎中枢")
}

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val bills by viewModel.bills.collectAsState()
    val islandEvent by viewModel.activeIslandEvent.collectAsState()
    val permissionState by viewModel.permissionState.collectAsState()
    val dedupCount by viewModel.dedupCount.collectAsState()
    val monthlyBudgetYuan by viewModel.monthlyBudgetYuan.collectAsState()

    var currentTab by remember { mutableStateOf(NavTab.STREAM) }
    var pendingPhotoBillId by remember { mutableStateOf<Long?>(null) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var editingBill by remember { mutableStateOf<BillRecord?>(null) }
    var showBillEditor by remember { mutableStateOf(false) }

    // Android 原生系统照片选择器（无需申请存储全盘读取权限，保护隐私）
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val targetId = pendingPhotoBillId
        if (uri != null && targetId != null) {
            viewModel.attachPhotoToBill(targetId, uri)
        }
        pendingPhotoBillId = null
    }

    val triggerPhotoPick: (Long) -> Unit = { billId ->
        pendingPhotoBillId = billId
        photoPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. 流体极光动态底层画布
        FluidAuroraBackground()

        // 2. 主体四页丝滑切换容器
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            TopBrandHeader(
                permissionState = permissionState,
                onClickAddManual = {
                    editingBill = null
                    showBillEditor = true
                },
                onClickEngineStatus = { currentTab = NavTab.ENGINES }
            )

            Box(modifier = Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = {
                        fadeIn(tween(260)) togetherWith fadeOut(tween(200))
                    },
                    label = "tabSwitch"
                ) { tab ->
                    when (tab) {
                        NavTab.STREAM -> StreamTabContent(
                            bills = bills,
                            dedupCount = dedupCount,
                            monthlyBudgetYuan = monthlyBudgetYuan,
                            onEditBudget = { showBudgetDialog = true },
                            onSimulateChannel = { viewModel.simulateChannelPayment(it) },
                            onSimulateDualMerge = { viewModel.simulateDualEngineMergeDemo() },
                            onPickPhoto = triggerPhotoPick,
                            onEditBill = { target ->
                                editingBill = target
                                showBillEditor = true
                            },
                            onDeleteBill = { viewModel.deleteBill(it) }
                        )

                        NavTab.GALLERY -> GalleryTabContent(
                            bills = bills,
                            onPickPhoto = triggerPhotoPick
                        )

                        NavTab.INSIGHTS -> InsightsTabContent(bills = bills)

                        NavTab.ENGINES -> EnginesTabContent(
                            permissionState = permissionState,
                            dedupCount = dedupCount
                        )
                    }
                }
            }
        }

        // 3. 顶部应用内流体灵动岛悬浮预览层（即使未开系统级悬浮窗权限，在 App 内也能完整体验 3s 灵动岛动效）
        AnimatedVisibility(
            visible = islandEvent != null,
            enter = slideInVertically(
                initialOffsetY = { -it },
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy)
            ) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            islandEvent?.let { ev ->
                DynamicIslandPopup(
                    event = ev,
                    onUpdateBill = { cat, sceneIdx ->
                        viewModel.updateIslandBill(ev.billId, cat, sceneIdx)
                    },
                    onRequestPickPhoto = triggerPhotoPick,
                    onDismiss = { viewModel.dismissIsland() }
                )
            }
        }

        // 4. 底部悬浮毛玻璃胶囊导航坞（Floating Glass Dock）
        FloatingGlassDock(
            currentTab = currentTab,
            onSelectTab = { currentTab = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        )

        // 5. 月度预算调节毛玻璃弹窗
        if (showBudgetDialog) {
            BudgetEditDialog(
                currentBudget = monthlyBudgetYuan,
                onConfirm = { newBudget ->
                    viewModel.updateMonthlyBudget(newBudget)
                    showBudgetDialog = false
                },
                onDismiss = { showBudgetDialog = false }
            )
        }

        // 6. 支付记录手动修改 / 新增账单全功能弹窗
        if (showBillEditor) {
            BillEditorDialog(
                initialBill = editingBill,
                onSave = { amountYuan, merchant, category, channel, note, sceneIdx ->
                    viewModel.saveOrUpdateBill(
                        existingBill = editingBill,
                        amountYuan = amountYuan,
                        merchant = merchant,
                        category = category,
                        channel = channel,
                        note = note,
                        sceneArtIndex = sceneIdx
                    )
                },
                onDelete = { billToDelete -> viewModel.deleteBill(billToDelete) },
                onPickPhoto = triggerPhotoPick,
                onDismiss = { showBillEditor = false }
            )
        }
    }
}

@Composable
private fun TopBrandHeader(
    permissionState: EnginePermissionState,
    onClickAddManual: () -> Unit,
    onClickEngineStatus: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "流光记账 · Aura",
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "自动识别 · 点任意账单可修改",
                color = Color.White.copy(alpha = 0.62f),
                fontSize = 11.5.sp
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 手动记一笔快捷按钮
            Box(
                modifier = Modifier
                    .bouncePress()
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF38BDF8).copy(alpha = 0.28f), Color(0xFFC084FC).copy(alpha = 0.28f))
                        )
                    )
                    .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.55f), RoundedCornerShape(50))
                    .clickable { onClickAddManual() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "记一笔",
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = "记一笔",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            val allReady = permissionState.notificationEnabled && permissionState.accessibilityEnabled
            Box(
                modifier = Modifier
                    .bouncePress()
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (allReady) Color(0xFF34D399).copy(alpha = 0.18f)
                        else Color(0xFF38BDF8).copy(alpha = 0.18f)
                    )
                    .border(
                        1.dp,
                        if (allReady) Color(0xFF34D399).copy(alpha = 0.5f)
                        else Color(0xFF38BDF8).copy(alpha = 0.45f),
                        RoundedCornerShape(50)
                    )
                    .clickable { onClickEngineStatus() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (allReady) Color(0xFF34D399) else Color(0xFFFBBF24))
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (allReady) "双擎守护" else "双擎 ${permissionState.activeCount}/3",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamTabContent(
    bills: List<BillRecord>,
    dedupCount: Int,
    monthlyBudgetYuan: Float,
    onEditBudget: () -> Unit,
    onSimulateChannel: (PayChannel) -> Unit,
    onSimulateDualMerge: () -> Unit,
    onPickPhoto: (Long) -> Unit,
    onEditBill: (BillRecord) -> Unit,
    onDeleteBill: (BillRecord) -> Unit
) {
    val totalYuan = bills.sumOf { it.amountCents } / 100f
    val animatedTotal by animateFloatAsState(
        targetValue = totalYuan,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "totalCounter"
    )

    LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. 炫彩流体总览主卡（含流光液态预算进度条）
        item {
            FluidGlassCard(
                tintColor = Color(0xFF38BDF8),
                tintAlpha = 0.14f,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "本月自动捕获支出",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.sp
                        )
                        Text(
                            text = "已拦截重复记账 $dedupCount 次",
                            color = Color(0xFF34D399),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = String.format(Locale.US, "¥ %.2f", animatedTotal),
                        color = Color.White,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.ExtraBold
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // 流光液态预算进度条（三态智能变色 + 流光扫掠波纹 + 点击调预算）
                    FluidBudgetProgressBar(
                        spentYuan = totalYuan,
                        budgetYuan = monthlyBudgetYuan,
                        onEditBudget = onEditBudget
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // 全渠道实时汇总胶囊（左右滑动可看 NFC交通卡、抖音支付、电商平台付）
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        listOf(
                            PayChannel.ALIPAY,
                            PayChannel.WECHAT,
                            PayChannel.UNIONPAY,
                            PayChannel.NFC_TRANSIT,
                            PayChannel.DOUYIN_PAY,
                            PayChannel.PLATFORM_PAY
                        ).forEach { ch ->
                            val chSum = bills.filter { it.channel == ch }.sumOf { it.amountCents } / 100.0
                            Column(
                                modifier = Modifier
                                    .width(88.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(ch.primaryColor.copy(alpha = 0.16f))
                                    .border(
                                        1.dp,
                                        ch.primaryColor.copy(alpha = 0.35f),
                                        RoundedCornerShape(16.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = ch.displayName,
                                    color = ch.secondaryColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = String.format(Locale.US, "¥%.1f", chSum),
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. 灵动岛实时模拟演练台（无需真花钱即可体验完整灵动岛光影粒子与双引擎去重）
        item {
            FluidGlassCard(
                cornerRadius = 22.dp,
                tintColor = Color(0xFFC084FC),
                tintAlpha = 0.10f,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFFC084FC),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "灵动岛动画演练 · 点按立即触发付款后弹窗",
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        SimButton("🚇 刷NFC交通卡 ¥4.0", PayChannel.NFC_TRANSIT.primaryColor) {
                            onSimulateChannel(PayChannel.NFC_TRANSIT)
                        }
                        SimButton("🎵 红果/抖音下单 ¥19.9", PayChannel.DOUYIN_PAY.primaryColor) {
                            onSimulateChannel(PayChannel.DOUYIN_PAY)
                        }
                        SimButton("🍜 大众点评买单 ¥118", PayChannel.PLATFORM_PAY.primaryColor) {
                            onSimulateChannel(PayChannel.PLATFORM_PAY)
                        }
                        SimButton("🛍️ 淘宝下单 ¥29.9", Color(0xFFFF5000)) {
                            onSimulateChannel(PayChannel.WECHAT)
                        }
                        SimButton("⚡ 10元燃气费防重演练", Color(0xFFA855F7)) {
                            onSimulateDualMerge()
                        }
                    }
                }
            }
        }

        // 3. 光影账单卡片流（点击任意卡片可手动修改金额/分类/名称/备注）
        items(items = bills, key = { it.id }) { bill ->
            BillStreamItemCard(
                bill = bill,
                onPickPhoto = { onPickPhoto(bill.id) },
                onEdit = { onEditBill(bill) },
                onDelete = { onDeleteBill(bill) },
                modifier = Modifier.animateItem()
            )
        }
    }
}

@Composable
private fun SimButton(text: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .bouncePress()
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.24f))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun BillStreamItemCard(
    bill: BillRecord,
    onPickPhoto: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    FluidGlassCard(
        cornerRadius = 22.dp,
        tintColor = bill.category.accentStart,
        tintAlpha = 0.08f,
        modifier = modifier
            .bouncePress(0.98f)
            .fillMaxWidth()
            .clickable { onEdit() }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            // 左侧可点击更换实拍照片的艺术画报缩略图
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clickable { onPickPhoto() }
            ) {
                BillSceneArtwork(
                    sceneArtIndex = bill.sceneArtIndex,
                    photoUri = bill.photoUri,
                    cornerRadius = 16.dp,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = "更换照片",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${bill.category.emoji} ${bill.merchant}",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // 消费类型高亮标签（如：生活缴费 / 抖音购买 / 餐饮美食 / 交通出行）
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(bill.category.accentStart.copy(alpha = 0.25f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = bill.category.title,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    // 支付渠道标签
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(bill.channel.primaryColor.copy(alpha = 0.24f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = bill.channel.displayName,
                            color = bill.channel.secondaryColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = if (bill.note.isNotBlank()) "${bill.note} · ${timeFmt.format(Date(bill.timestamp))}"
                    else "${bill.detectSource.label} · ${timeFmt.format(Date(bill.timestamp))}",
                    color = Color.White.copy(alpha = 0.50f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = String.format(Locale.US, "-¥%.2f", bill.amountYuan),
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.09f))
                        .clickable { onEdit() }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "修改账单",
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "修改",
                        color = Color(0xFF7DD3FC),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * Tab 2：光影照片墙画廊（每一笔消费都是一张可贴实拍照片的拍立得毛玻璃画报）
 */
@Composable
private fun GalleryTabContent(
    bills: List<BillRecord>,
    onPickPhoto: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = "点击任意画报卡片，可从手机相册贴上美食/好物实拍图",
            color = Color.White.copy(alpha = 0.68f),
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        )

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(top = 6.dp, bottom = 110.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(items = bills, key = { "gal_${it.id}" }) { bill ->
                FluidGlassCard(
                    cornerRadius = 22.dp,
                    tintColor = bill.category.accentStart,
                    modifier = Modifier
                        .bouncePress()
                        .fillMaxWidth()
                        .clickable { onPickPhoto(bill.id) }
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.18f)
                        ) {
                            BillSceneArtwork(
                                sceneArtIndex = bill.sceneArtIndex,
                                photoUri = bill.photoUri,
                                cornerRadius = 16.dp,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.48f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "${bill.channel.shortTag} · ¥${String.format(Locale.US, "%.1f", bill.amountYuan)}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${bill.category.emoji} ${bill.merchant}",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = bill.note.ifBlank { bill.category.sceneSubtitle },
                            color = Color.White.copy(alpha = 0.56f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tab 3：炫彩光环统计图表页
 */
@Composable
private fun InsightsTabContent(bills: List<BillRecord>) {
    val totalCents = bills.sumOf { it.amountCents }.coerceAtLeast(1L)
    val categoryTotals = ExpenseCategory.entries.map { cat ->
        cat to bills.filter { it.category == cat }.sumOf { it.amountCents }
    }.filter { it.second > 0L }.sortedByDescending { it.second }

    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "donutSweep"
    )

    LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            FluidGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Text(
                        text = "消费结构光环",
                        color = Color.White.copy(alpha = 0.8f),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Spacer(modifier = Modifier.height(18.dp))

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(190.dp)
                    ) {
                        Canvas(modifier = Modifier.size(170.dp)) {
                            var startAngle = -90f
                            categoryTotals.forEach { (cat, cents) ->
                                val sweep = (cents.toFloat() / totalCents) * 360f * animProgress
                                drawArc(
                                    brush = Brush.linearGradient(listOf(cat.accentStart, cat.accentEnd)),
                                    startAngle = startAngle + 2f,
                                    sweepAngle = (sweep - 4f).coerceAtLeast(2f),
                                    useCenter = false,
                                    style = Stroke(width = 22.dp.toPx(), cap = StrokeCap.Round)
                                )
                                startAngle += sweep
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${bills.size} 笔",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp
                            )
                            Text(
                                text = String.format(Locale.US, "¥%.0f", totalCents / 100.0),
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }

        items(categoryTotals) { (cat, cents) ->
            val ratio = (cents.toFloat() / totalCents).coerceIn(0f, 1f)
            FluidGlassCard(
                cornerRadius = 20.dp,
                tintColor = cat.accentStart,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${cat.emoji} ${cat.title}",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "¥%.2f (%d%%)",
                                cents / 100.0,
                                (ratio * 100).toInt()
                            ),
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ratio * animProgress)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(Brush.horizontalGradient(listOf(cat.accentStart, cat.accentEnd)))
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tab 4：通知栏 + 无障碍双引擎授权与防杀后台指南
 */
@Composable
private fun EnginesTabContent(
    permissionState: EnginePermissionState,
    dedupCount: Int
) {
    val context = LocalContext.current
    val radarLogs by DiagnosticLogStore.logs.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            EngineItemCard(
                title = "引擎一：全场景通知捕获（推荐必开）",
                desc = "锁屏或后台状态下，实时解析微信、支付宝、云闪付、手机NFC交通卡及主流购物平台通知。",
                enabled = permissionState.notificationEnabled,
                onAction = { PermissionHelper.openNotificationListenerSettings(context) }
            )
        }
        item {
            EngineItemCard(
                title = "引擎二：无障碍与虚拟节点穿透（推荐必开）",
                desc = "深度穿透淘宝 DinamicX/UCWebView 虚拟节点、京东白条、抖音红果、美团点评、拼多多及 NFC 刷卡页！",
                enabled = permissionState.accessibilityEnabled,
                onAction = { PermissionHelper.openAccessibilitySettings(context) }
            )
        }
        item {
            EngineItemCard(
                title = "全局灵动岛悬浮卡片权限",
                desc = "付款后无需切回本软件，直接在支付/购物软件顶部弹出 3 秒炫彩毛玻璃灵动岛确认卡。",
                enabled = permissionState.overlayEnabled,
                onAction = { PermissionHelper.openOverlaySettings(context) }
            )
        }
        item {
            FluidGlassCard(
                cornerRadius = 22.dp,
                tintColor = Color(0xFF38BDF8),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "📡 实时捕获雷达日志 (${radarLogs.size})",
                            color = Color(0xFF7DD3FC),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .clickable { DiagnosticLogStore.clear() }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("清空", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xFF38BDF8).copy(alpha = 0.28f))
                                    .clickable {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val text = if (radarLogs.isEmpty()) "暂无日志（请确认无障碍引擎已开启）"
                                        else radarLogs.joinToString("\n")
                                        cm.setPrimaryClip(ClipData.newPlainText("AuraRadarLogs", text))
                                        Toast.makeText(context, "已复制雷达诊断日志", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("复制日志", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (radarLogs.isEmpty()) {
                        Text(
                            text = "等待捕获中… 打开淘宝确认订单或完成一笔付款后，这里会实时显示抓取到的页面节点与快照状态。",
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 11.5.sp,
                            lineHeight = 17.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            radarLogs.take(10).forEach { line ->
                                Text(
                                    text = line,
                                    color = if (line.contains("入账") || line.contains("快照") || line.contains("点击付款"))
                                        Color(0xFF6EE7B7) else Color.White.copy(alpha = 0.72f),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            FluidGlassCard(
                cornerRadius = 22.dp,
                tintColor = Color(0xFF34D399),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "🛡️ 数据库级 5 分钟智能防重复（已拦截 $dedupCount 次重复）",
                        color = Color(0xFF34D399),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "⚠️ 覆盖/卸载重装必看：每次重装新版 APK 后，安卓系统会自动关闭无障碍开关！请务必点上方「引擎二」进入无障碍设置，若开关显示已开但无效，请「关掉再重新打开一次」即可彻底激活新版引擎！",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun EngineItemCard(
    title: String,
    desc: String,
    enabled: Boolean,
    onAction: () -> Unit
) {
    FluidGlassCard(
        cornerRadius = 22.dp,
        tintColor = if (enabled) Color(0xFF34D399) else Color(0xFF38BDF8),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (enabled) Icons.Rounded.CheckCircle else Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = if (enabled) Color(0xFF34D399) else Color(0xFFFBBF24)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = desc,
                color = Color.White.copy(alpha = 0.68f),
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .bouncePress()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (enabled) Color.White.copy(alpha = 0.10f)
                        else Color(0xFF38BDF8).copy(alpha = 0.28f)
                    )
                    .clickable { onAction() }
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text(
                    text = if (enabled) "已开启 · 前往系统设置查看" else "立即前往开启授权 →",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun FloatingGlassDock(
    currentTab: NavTab,
    onSelectTab: (NavTab) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedIdx by remember { mutableIntStateOf(0) }
    selectedIdx = currentTab.ordinal

    FluidGlassCard(
        cornerRadius = 34.dp,
        tintColor = Color(0xFF818CF8),
        tintAlpha = 0.14f,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            NavTab.entries.forEachIndexed { idx, tab ->
                val selected = idx == selectedIdx
                val icon = when (tab) {
                    NavTab.STREAM -> Icons.Rounded.ReceiptLong
                    NavTab.GALLERY -> Icons.Rounded.PhotoLibrary
                    NavTab.INSIGHTS -> Icons.Rounded.DonutLarge
                    NavTab.ENGINES -> Icons.Rounded.Bolt
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .bouncePress()
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            if (selected) Brush.horizontalGradient(
                                listOf(Color(0xFF38BDF8).copy(alpha = 0.35f), Color(0xFFC084FC).copy(alpha = 0.35f))
                            ) else Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.Transparent)
                            )
                        )
                        .clickable { onSelectTab(tab) }
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = icon,
                            contentDescription = tab.label,
                            tint = if (selected) Color.White else Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(19.dp)
                        )
                        if (selected) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tab.label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 流光液态月度预算进度条（充裕极光绿 -> 70% 临界琥珀橙 -> 100% 超支霓虹红 + 流光扫掠波纹）
 */
@Composable
private fun FluidBudgetProgressBar(
    spentYuan: Float,
    budgetYuan: Float,
    onEditBudget: () -> Unit
) {
    val safeBudget = budgetYuan.coerceAtLeast(1f)
    val rawRatio = spentYuan / safeBudget
    val clampedRatio = rawRatio.coerceIn(0f, 1f)

    val animatedFill by animateFloatAsState(
        targetValue = clampedRatio,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "budgetFill"
    )

    val infinite = rememberInfiniteTransition(label = "budgetShimmer")
    val shimmerX by infinite.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerX"
    )

    val (startColor, endColor, statusLabel) = when {
        rawRatio >= 1f -> Triple(
            Color(0xFFF43F5E),
            Color(0xFFE11D48),
            String.format(Locale.US, "🔥 已超预算 ¥%.0f", spentYuan - safeBudget)
        )
        rawRatio >= 0.70f -> Triple(
            Color(0xFFFBBF24),
            Color(0xFFFB7185),
            String.format(Locale.US, "⚠️ 临界预警 · 剩余 ¥%.0f", safeBudget - spentYuan)
        )
        else -> Triple(
            Color(0xFF38BDF8),
            Color(0xFF34D399),
            String.format(Locale.US, "✨ 预算充裕 · 剩余 ¥%.0f", safeBudget - spentYuan)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
            .clickable { onEditBudget() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = String.format(Locale.US, "月度预算 ¥%.0f", safeBudget),
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "调整预算",
                    tint = Color(0xFF38BDF8),
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = "${(rawRatio * 100).toInt()}% · $statusLabel",
                color = endColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 液态流光轨道 + 80% 警戒刻度线 + 光珠前端
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(50))
        ) {
            val w = size.width
            val h = size.height

            // 底槽
            drawRoundRect(
                color = Color.White.copy(alpha = 0.12f),
                size = size
            )

            // 80% 警戒虚刻度
            val warnX = w * 0.80f
            drawLine(
                color = Color.White.copy(alpha = 0.35f),
                start = Offset(warnX, 0f),
                end = Offset(warnX, h),
                strokeWidth = 2.dp.toPx()
            )

            // 动态填充液柱
            val fillW = (w * animatedFill).coerceAtLeast(if (spentYuan > 0f) h else 0f)
            if (fillW > 0f) {
                val pillRadius = CornerRadius(h / 2f, h / 2f)
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(startColor, endColor),
                        startX = 0f,
                        endX = fillW
                    ),
                    size = androidx.compose.ui.geometry.Size(fillW, h),
                    cornerRadius = pillRadius
                )

                // 流光扫掠波纹
                val waveCenter = fillW * shimmerX
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.48f),
                            Color.Transparent
                        ),
                        startX = waveCenter - 60f,
                        endX = waveCenter + 60f
                    ),
                    size = androidx.compose.ui.geometry.Size(fillW, h),
                    cornerRadius = pillRadius
                )

                // 前端发光水滴光珠
                drawCircle(
                    color = Color.White.copy(alpha = 0.92f),
                    radius = h * 0.36f,
                    center = Offset((fillW - h * 0.5f).coerceAtLeast(h * 0.5f), h / 2f)
                )
            }
        }
    }
}

@Composable
private fun BudgetEditDialog(
    currentBudget: Float,
    onConfirm: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    var draftBudget by remember(currentBudget) { mutableFloatStateOf(currentBudget) }
    val presets = listOf(500f, 1500f, 3000f, 5000f, 8000f)

    Dialog(onDismissRequest = onDismiss) {
        FluidGlassCard(
            cornerRadius = 28.dp,
            tintColor = Color(0xFF38BDF8),
            tintAlpha = 0.18f,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                Text(
                    text = "设定月度消费预算",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "自动记账达到 70% 时变琥珀预警，100% 触发超支红光提醒",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = String.format(Locale.US, "¥ %.0f", draftBudget),
                    color = Color(0xFF38BDF8),
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                Slider(
                    value = draftBudget.coerceIn(200f, 15000f),
                    onValueChange = { draftBudget = (it / 50f).toInt() * 50f },
                    valueRange = 200f..15000f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color(0xFF38BDF8),
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                    )
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    presets.forEach { preset ->
                        val active = draftBudget.toInt() == preset.toInt()
                        Box(
                            modifier = Modifier
                                .bouncePress()
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) Color(0xFF38BDF8).copy(alpha = 0.35f)
                                    else Color.White.copy(alpha = 0.08f)
                                )
                                .border(
                                    1.dp,
                                    if (active) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.15f),
                                    RoundedCornerShape(50)
                                )
                                .clickable { draftBudget = preset }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "¥${preset.toInt()}",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .clickable { onDismiss() }
                            .padding(vertical = 11.dp)
                    ) {
                        Text("取消", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .bouncePress()
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF38BDF8), Color(0xFFC084FC))
                                )
                            )
                            .clickable { onConfirm(draftBudget) }
                            .padding(vertical = 11.dp)
                    ) {
                        Text(
                            text = "保存预算",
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
