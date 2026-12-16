package com.auraledger.autobook.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.auraledger.autobook.data.model.BillRecord
import com.auraledger.autobook.data.model.ExpenseCategory
import com.auraledger.autobook.data.model.PayChannel
import java.util.Locale

/**
 * 流体毛玻璃「修改支付记录 / 手动新增账单」全功能编辑面板
 * 支持修改：金额、商户/商品说明、10大消费类型、支付渠道、备注、封面画报/相册配图，以及一键删除
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BillEditorDialog(
    initialBill: BillRecord?,
    onSave: (
        amountYuan: Double,
        merchant: String,
        category: ExpenseCategory,
        channel: PayChannel,
        note: String,
        sceneArtIndex: Int
    ) -> Unit,
    onDelete: ((BillRecord) -> Unit)? = null,
    onPickPhoto: ((Long) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val isEditing = initialBill != null

    var amountText by remember(initialBill) {
        mutableStateOf(
            if (initialBill != null) String.format(Locale.US, "%.2f", initialBill.amountYuan)
            else ""
        )
    }
    var merchantText by remember(initialBill) {
        mutableStateOf(initialBill?.merchant ?: "")
    }
    var selectedCategory by remember(initialBill) {
        mutableStateOf(initialBill?.category ?: ExpenseCategory.DINING)
    }
    var selectedChannel by remember(initialBill) {
        mutableStateOf(initialBill?.channel ?: PayChannel.ALIPAY)
    }
    var noteText by remember(initialBill) {
        mutableStateOf(initialBill?.note ?: "")
    }
    var selectedSceneIdx by remember(initialBill) {
        mutableIntStateOf(initialBill?.sceneArtIndex ?: selectedCategory.defaultSceneIndex)
    }
    var errorHint by remember { mutableStateOf<String?>(null) }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = Color(0xFF38BDF8),
        unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
        focusedLabelColor = Color(0xFF38BDF8),
        unfocusedLabelColor = Color.White.copy(alpha = 0.6f),
        cursorColor = Color(0xFF38BDF8)
    )

    Dialog(onDismissRequest = onDismiss) {
        FluidGlassCard(
            cornerRadius = 28.dp,
            tintColor = selectedCategory.accentStart,
            tintAlpha = 0.16f,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isEditing) "✎ 修改支付记录" else "＋ 手动记一笔",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (isEditing && initialBill != null && onDelete != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFFF43F5E).copy(alpha = 0.18f))
                                .clickable {
                                    onDelete(initialBill)
                                    onDismiss()
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除记录",
                                tint = Color(0xFFFB7185),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "删除",
                                color = Color(0xFFFB7185),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 1. 金额输入
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        errorHint = null
                    },
                    label = { Text("金额 (元)") },
                    placeholder = { Text("例如 10.00", color = Color.White.copy(alpha = 0.35f)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = textFieldColors,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                // 2. 商户 / 消费内容输入
                OutlinedTextField(
                    value = merchantText,
                    onValueChange = { merchantText = it },
                    label = { Text("商户 / 费用名称") },
                    placeholder = { Text("例如：燃气费、抖音买纸巾、早餐", color = Color.White.copy(alpha = 0.35f)) },
                    singleLine = true,
                    colors = textFieldColors,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (errorHint != null) {
                    Text(
                        text = errorHint!!,
                        color = Color(0xFFFB7185),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 3. 10 大精细费用类型（生活缴费、抖音购买、餐饮、交通等）
                Text(
                    text = "选择费用类型（保存后将自动记住该商户分类）",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ExpenseCategory.entries.forEach { cat ->
                        val active = cat == selectedCategory
                        Box(
                            modifier = Modifier
                                .bouncePress()
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) Brush.horizontalGradient(
                                        listOf(cat.accentStart, cat.accentEnd)
                                    ) else Brush.horizontalGradient(
                                        listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.08f))
                                    )
                                )
                                .border(
                                    1.dp,
                                    if (active) Color.White.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.12f),
                                    RoundedCornerShape(50)
                                )
                                .clickable {
                                    selectedCategory = cat
                                    selectedSceneIdx = cat.defaultSceneIndex
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${cat.emoji} ${cat.title}",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 4. 支付渠道选择
                Text(
                    text = "支付渠道",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    PayChannel.entries.forEach { ch ->
                        val active = ch == selectedChannel
                        Box(
                            modifier = Modifier
                                .bouncePress()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (active) ch.primaryColor.copy(alpha = 0.38f)
                                    else Color.White.copy(alpha = 0.07f)
                                )
                                .border(
                                    1.dp,
                                    if (active) ch.secondaryColor else Color.White.copy(alpha = 0.12f),
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { selectedChannel = ch }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = ch.displayName,
                                color = if (active) Color.White else Color.White.copy(alpha = 0.7f),
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 5. 备注输入
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("备注说明（选填）") },
                    placeholder = { Text("例如：12月燃气费、朋友聚餐AA", color = Color.White.copy(alpha = 0.35f)) },
                    singleLine = true,
                    colors = textFieldColors,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))

                // 6. 光影封面切换或相册配图
                Text(
                    text = "卡片封面画报",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(7.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    if (isEditing && initialBill != null && onPickPhoto != null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 68.dp, height = 46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(12.dp))
                                .clickable {
                                    onPickPhoto(initialBill.id)
                                    onDismiss()
                                }
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = "相册选图",
                                    tint = Color(0xFF38BDF8),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text("换实拍图", color = Color.White, fontSize = 9.5.sp)
                            }
                        }
                    }
                    for (idx in 0..5) {
                        val activeArt = selectedSceneIdx == idx
                        Box(
                            modifier = Modifier
                                .size(width = 68.dp, height = 46.dp)
                                .border(
                                    width = if (activeArt) 2.dp else 0.dp,
                                    color = if (activeArt) Color.White else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { selectedSceneIdx = idx }
                        ) {
                            BillSceneArtwork(
                                sceneArtIndex = idx,
                                photoUri = null,
                                cornerRadius = 12.dp,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // 7. 取消 / 保存按钮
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
                            .weight(1.3f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(selectedCategory.accentStart, selectedCategory.accentEnd)
                                )
                            )
                            .clickable {
                                val parsedVal = amountText.trim().replace("¥", "").toDoubleOrNull()
                                if (parsedVal == null || parsedVal <= 0.0) {
                                    errorHint = "请输入大于 0 的有效金额（例如 10.00）"
                                } else {
                                    onSave(
                                        parsedVal,
                                        merchantText,
                                        selectedCategory,
                                        selectedChannel,
                                        noteText,
                                        selectedSceneIdx
                                    )
                                    onDismiss()
                                }
                            }
                            .padding(vertical = 11.dp)
                    ) {
                        Text(
                            text = if (isEditing) "保存修改 ✨" else "保存记账 ✨",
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
