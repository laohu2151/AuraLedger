package com.auraledger.autobook.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.auraledger.autobook.AuraLedgerApp
import com.auraledger.autobook.data.model.BillRecord
import com.auraledger.autobook.data.model.DetectSource
import com.auraledger.autobook.data.model.ExpenseCategory
import com.auraledger.autobook.data.model.PayChannel
import com.auraledger.autobook.engine.IslandPopupEvent
import com.auraledger.autobook.engine.PaymentParser
import com.auraledger.autobook.service.EnginePermissionState
import com.auraledger.autobook.service.PermissionHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AuraLedgerApp
    private val repository = app.repository
    private val coordinator = app.coordinator

    val bills: StateFlow<List<BillRecord>> = repository.allBills.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val activeIslandEvent: StateFlow<IslandPopupEvent?> = coordinator.activeIslandEvent
    val dedupCount: StateFlow<Int> = coordinator.dedupCount

    private val prefs = application.getSharedPreferences("aura_prefs", Context.MODE_PRIVATE)

    private val _monthlyBudgetYuan = MutableStateFlow(
        prefs.getFloat("monthly_budget_yuan", 3000f)
    )
    val monthlyBudgetYuan: StateFlow<Float> = _monthlyBudgetYuan.asStateFlow()

    private val _permissionState = MutableStateFlow(PermissionHelper.checkPermissions(application))
    val permissionState: StateFlow<EnginePermissionState> = _permissionState.asStateFlow()

    fun updateMonthlyBudget(newBudgetYuan: Float) {
        val clamped = newBudgetYuan.coerceIn(100f, 100_000f)
        _monthlyBudgetYuan.value = clamped
        prefs.edit().putFloat("monthly_budget_yuan", clamped).apply()
    }

    fun refreshPermissions() {
        _permissionState.value = PermissionHelper.checkPermissions(getApplication())
    }

    /**
     * 演练各大高频场景（含支付宝燃气费生活缴费、抖音购买、云闪付交通、双引擎并发去重）
     */
    fun simulateChannelPayment(channel: PayChannel) {
        viewModelScope.launch {
            val parsed = when (channel) {
                PayChannel.ALIPAY -> PaymentParser.parseNotification(
                    packageName = PayChannel.ALIPAY.packageName,
                    title = "交易提醒",
                    text = "你有一笔10.00元的支出，商品说明：燃气费"
                )
                PayChannel.WECHAT -> PaymentParser.parseAccessibilityNodes(
                    packageName = PayChannel.WECHAT.packageName,
                    nodeTexts = listOf("支付成功", "抖音生活服务团购", "￥", "39.90", "完成")
                )
                PayChannel.UNIONPAY -> PaymentParser.parseNotification(
                    packageName = PayChannel.UNIONPAY.packageName,
                    title = "云闪付动账通知",
                    text = "您使用云闪付乘车码成功支付4.00元，商户名称：地铁乘车出行"
                )
                PayChannel.MANUAL -> null
            } ?: return@launch

            coordinator.handleParsedPayment(parsed)
        }
    }

    /**
     * 演示「支付宝付款 10 元燃气费 + 二次回执通知」自动拦截重复并融合升级
     */
    fun simulateDualEngineMergeDemo() {
        viewModelScope.launch {
            val firstCapture = PaymentParser.parseAccessibilityNodes(
                packageName = PayChannel.ALIPAY.packageName,
                nodeTexts = listOf("付款成功", "¥10.00", "支付宝消费", "完成")
            ) ?: return@launch
            coordinator.handleParsedPayment(firstCapture)

            delay(700L)

            val secondNotification = PaymentParser.parseNotification(
                packageName = PayChannel.ALIPAY.packageName,
                title = "生活缴费",
                text = "成功付款10.00元，缴费项目：燃气费"
            ) ?: return@launch
            coordinator.handleParsedPayment(secondNotification)
        }
    }

    fun updateIslandBill(billId: Long, category: ExpenseCategory, sceneArtIndex: Int) {
        coordinator.updateActiveIslandBill(
            billId = billId,
            category = category,
            sceneArtIndex = sceneArtIndex
        )
    }

    fun attachPhotoToBill(billId: Long, uri: Uri) {
        runCatching {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        viewModelScope.launch {
            val existing = bills.value.firstOrNull { it.id == billId } ?: return@launch
            repository.update(existing.copy(photoUri = uri.toString()))
        }
    }

    /**
     * 手动修改已有账单 或 手动新增一笔账单（同时自动记忆该商户对应的分类偏好！）
     */
    fun saveOrUpdateBill(
        existingBill: BillRecord?,
        amountYuan: Double,
        merchant: String,
        category: ExpenseCategory,
        channel: PayChannel,
        note: String,
        sceneArtIndex: Int
    ) {
        val cents = (amountYuan * 100.0).roundToLong()
        if (cents <= 0L) return
        val finalMerchant = merchant.trim().ifBlank { category.title }

        // 自动学习用户对该商户设置的分类，下次自动归类
        coordinator.rememberMerchantCategory(finalMerchant, category)

        viewModelScope.launch {
            if (existingBill != null) {
                repository.update(
                    existingBill.copy(
                        amountCents = cents,
                        merchant = finalMerchant,
                        category = category,
                        channel = channel,
                        note = note.trim(),
                        sceneArtIndex = sceneArtIndex
                    )
                )
            } else {
                repository.insert(
                    BillRecord(
                        amountCents = cents,
                        merchant = finalMerchant,
                        category = category,
                        channel = channel,
                        detectSource = DetectSource.MANUAL,
                        note = note.trim(),
                        sceneArtIndex = sceneArtIndex
                    )
                )
            }
        }
    }

    fun deleteBill(record: BillRecord) {
        viewModelScope.launch {
            repository.delete(record)
        }
    }

    fun dismissIsland() {
        coordinator.dismissActiveIsland()
    }
}
