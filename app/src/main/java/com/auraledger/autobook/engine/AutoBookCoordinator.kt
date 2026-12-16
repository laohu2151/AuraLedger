package com.auraledger.autobook.engine

import android.content.Context
import android.provider.Settings
import com.auraledger.autobook.data.local.BillRepository
import com.auraledger.autobook.data.model.BillRecord
import com.auraledger.autobook.data.model.DetectSource
import com.auraledger.autobook.data.model.ExpenseCategory
import com.auraledger.autobook.data.model.PayChannel
import com.auraledger.autobook.overlay.DynamicIslandOverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

data class IslandPopupEvent(
    val billId: Long,
    val amountCents: Long,
    val merchant: String,
    val category: ExpenseCategory,
    val channel: PayChannel,
    val detectSource: DetectSource,
    val sceneArtIndex: Int,
    val isDualMergedUpgrade: Boolean = false,
    val triggerTimestamp: Long = System.currentTimeMillis()
)

/**
 * 双引擎协调与防重中枢：
 * 1. 当无障碍服务与通知栏监听在 45 秒窗口内先后捕获同一笔（同渠道 + 同金额）交易时，
 *    自动融合为一条「双擎融合校验」账单，绝不重复记两笔！
 * 2. 入库同时唤醒系统灵动岛悬浮窗（若已授悬浮窗权限）及 App 内灵动岛状态流。
 */
class AutoBookCoordinator(
    private val appContext: Context,
    private val repository: BillRepository,
    private val scope: CoroutineScope
) {
    private val mutex = Mutex()

    private data class RecentCapture(
        val billId: Long,
        val channel: PayChannel,
        val amountCents: Long,
        val source: DetectSource,
        val merchant: String,
        val timestamp: Long
    )

    private val recentCaptures = ArrayDeque<RecentCapture>()

    private val _activeIslandEvent = MutableStateFlow<IslandPopupEvent?>(null)
    val activeIslandEvent: StateFlow<IslandPopupEvent?> = _activeIslandEvent.asStateFlow()

    private val _dedupCount = MutableStateFlow(0)
    val dedupCount: StateFlow<Int> = _dedupCount.asStateFlow()

    fun onPaymentCaptured(parsed: ParsedPayment) {
        scope.launch {
            handleParsedPayment(parsed)
        }
    }

    suspend fun handleParsedPayment(parsed: ParsedPayment) = mutex.withLock {
        val now = System.currentTimeMillis()
        // 清理超过 60 秒的滑动窗口缓存
        while (recentCaptures.isNotEmpty() && now - recentCaptures.first().timestamp > 60_000L) {
            recentCaptures.removeFirst()
        }

        // 查找 45 秒内同渠道、同金额的已捕获交易
        val duplicate = recentCaptures.lastOrNull { prev ->
            prev.channel == parsed.channel &&
                prev.amountCents == parsed.amountCents &&
                abs(now - prev.timestamp) <= 45_000L
        }

        if (duplicate != null) {
            // 若同源短时间重入（例如无障碍页面局部刷新），直接静默过滤
            if (duplicate.source == parsed.source) {
                return@withLock
            }
            // 不同引擎先后命中同一笔付款 -> 升级为「双擎融合校验」并择优补全商户名称！
            repository.upgradeToDualMerged(
                billId = duplicate.billId,
                richerMerchant = parsed.merchant
            )
            _dedupCount.value += 1

            val currentEvent = _activeIslandEvent.value
            if (currentEvent != null && currentEvent.billId == duplicate.billId) {
                _activeIslandEvent.value = currentEvent.copy(
                    detectSource = DetectSource.DUAL_MERGED,
                    isDualMergedUpgrade = true
                )
            }
            return@withLock
        }

        val defaultSceneIndex = when (parsed.inferredCategory) {
            ExpenseCategory.DINING -> 0
            ExpenseCategory.COFFEE -> 1
            ExpenseCategory.SHOPPING -> 2
            ExpenseCategory.TRANSPORT -> 3
            ExpenseCategory.GROCERY -> 4
            ExpenseCategory.ENTERTAINMENT, ExpenseCategory.OTHER -> 5
        }

        val record = BillRecord(
            amountCents = parsed.amountCents,
            merchant = parsed.merchant,
            category = parsed.inferredCategory,
            channel = parsed.channel,
            detectSource = parsed.source,
            sceneArtIndex = defaultSceneIndex,
            timestamp = now
        )
        val insertedId = repository.insert(record)

        recentCaptures.addLast(
            RecentCapture(
                billId = insertedId,
                channel = parsed.channel,
                amountCents = parsed.amountCents,
                source = parsed.source,
                merchant = parsed.merchant,
                timestamp = now
            )
        )

        val popupEvent = IslandPopupEvent(
            billId = insertedId,
            amountCents = parsed.amountCents,
            merchant = parsed.merchant,
            category = parsed.inferredCategory,
            channel = parsed.channel,
            detectSource = parsed.source,
            sceneArtIndex = defaultSceneIndex,
            triggerTimestamp = now
        )
        _activeIslandEvent.value = popupEvent

        // 若已授予系统悬浮窗权限，则在支付宝/微信/云闪付界面顶部直接弹出流体灵动岛！
        if (Settings.canDrawOverlays(appContext)) {
            DynamicIslandOverlayService.showPopup(appContext, popupEvent)
        }
    }

    fun updateActiveIslandBill(
        billId: Long,
        category: ExpenseCategory,
        photoUri: String? = null,
        sceneArtIndex: Int? = null,
        note: String? = null
    ) {
        scope.launch {
            repository.updateCategoryAndPhoto(
                billId = billId,
                category = category,
                photoUri = photoUri,
                sceneArtIndex = sceneArtIndex,
                note = note
            )
            val current = _activeIslandEvent.value
            if (current != null && current.billId == billId) {
                _activeIslandEvent.value = current.copy(
                    category = category,
                    sceneArtIndex = sceneArtIndex ?: current.sceneArtIndex
                )
            }
        }
    }

    fun dismissActiveIsland() {
        _activeIslandEvent.value = null
    }
}
