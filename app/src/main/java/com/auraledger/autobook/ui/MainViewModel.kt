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
     * 一键真实走通「PaymentParser 解析 -> 双引擎防重中枢 -> 灵动岛弹窗 + Room 落库」全链路
     */
    fun simulateChannelPayment(channel: PayChannel) {
        viewModelScope.launch {
            val parsed = when (channel) {
                PayChannel.ALIPAY -> PaymentParser.parseNotification(
                    packageName = PayChannel.ALIPAY.packageName,
                    title = "交易提醒",
                    text = "你有一笔32.50元的支出，收款方：霸王茶姬·伯牙绝弦"
                )
                PayChannel.WECHAT -> PaymentParser.parseAccessibilityNodes(
                    packageName = PayChannel.WECHAT.packageName,
                    nodeTexts = listOf("支付成功", "喜茶上海环贸店", "￥", "29.00", "完成")
                )
                PayChannel.UNIONPAY -> PaymentParser.parseNotification(
                    packageName = PayChannel.UNIONPAY.packageName,
                    title = "云闪付动账通知",
                    text = "您使用云闪付成功支付18.80元，商户名称：罗森便利店"
                )
                PayChannel.MANUAL -> null
            } ?: return@launch

            coordinator.handleParsedPayment(parsed)
        }
    }

    /**
     * 演示亮屏无障碍 + 通知栏在 1 秒内先后捕获同一笔 ¥66.00 微信消费时的自动融合去重效果
     */
    fun simulateDualEngineMergeDemo() {
        viewModelScope.launch {
            val fromScreen = PaymentParser.parseAccessibilityNodes(
                packageName = PayChannel.WECHAT.packageName,
                nodeTexts = listOf("支付成功", "山姆会员商店", "¥66.00", "完成")
            ) ?: return@launch
            coordinator.handleParsedPayment(fromScreen)

            delay(650L)

            val fromNotification = PaymentParser.parseNotification(
                packageName = PayChannel.WECHAT.packageName,
                title = "微信支付",
                text = "微信支付：¥66.00，收款方：山姆会员商店·极速达"
            ) ?: return@launch
            coordinator.handleParsedPayment(fromNotification)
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
            val all = bills.value
            val existing = all.firstOrNull { it.id == billId } ?: return@launch
            repository.update(existing.copy(photoUri = uri.toString()))
        }
    }

    fun addManualBill(
        amountYuan: Double,
        merchant: String,
        category: ExpenseCategory,
        channel: PayChannel,
        sceneArtIndex: Int
    ) {
        val cents = (amountYuan * 100).toLong()
        if (cents <= 0L) return
        viewModelScope.launch {
            repository.insert(
                BillRecord(
                    amountCents = cents,
                    merchant = merchant.ifBlank { category.title },
                    category = category,
                    channel = channel,
                    detectSource = DetectSource.MANUAL,
                    sceneArtIndex = sceneArtIndex
                )
            )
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
