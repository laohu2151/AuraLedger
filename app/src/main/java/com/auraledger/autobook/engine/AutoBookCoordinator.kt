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
 * 双引擎协调、智能学习与持久化防重中枢（v1.1 升级版）：
 * 1. 基于 Room 数据库的 5 分钟智能防重（彻底解决支付宝收银台 + 生活缴费二次回执、无障碍 + 通知延迟、以及银行卡跨渠道通知导致的 10 元燃气费记两笔问题！）
 * 2. 内置「商户分类记忆库」：你手动把某家店改成「餐饮美食」或「抖音购买」后，下次同商户自动按你的习惯归类！
 */
class AutoBookCoordinator(
    private val appContext: Context,
    private val repository: BillRepository,
    private val scope: CoroutineScope
) {
    private val mutex = Mutex()
    private val memoryPrefs =
        appContext.getSharedPreferences("merchant_category_memory", Context.MODE_PRIVATE)
    private val statsPrefs =
        appContext.getSharedPreferences("aura_prefs", Context.MODE_PRIVATE)

    private val _activeIslandEvent = MutableStateFlow<IslandPopupEvent?>(null)
    val activeIslandEvent: StateFlow<IslandPopupEvent?> = _activeIslandEvent.asStateFlow()

    private val _dedupCount = MutableStateFlow(statsPrefs.getInt("dedup_total_count", 0))
    val dedupCount: StateFlow<Int> = _dedupCount.asStateFlow()

    /**
     * 记录用户手动修改过的「商户 -> 分类」偏好，越用越聪明
     */
    fun rememberMerchantCategory(merchant: String, category: ExpenseCategory) {
        val cleanKey = normalizeMerchantKey(merchant)
        if (cleanKey.length >= 2) {
            memoryPrefs.edit().putString(cleanKey, category.name).apply()
        }
    }

    private fun lookupLearnedCategory(merchant: String): ExpenseCategory? {
        val cleanKey = normalizeMerchantKey(merchant)
        if (cleanKey.length < 2) return null
        memoryPrefs.getString(cleanKey, null)?.let { saved ->
            return runCatching { ExpenseCategory.valueOf(saved) }.getOrNull()
        }
        // 子串模糊匹配已学习过的固定商户名
        for ((key, value) in memoryPrefs.all) {
            if (key.length >= 3 && cleanKey.contains(key)) {
                val catName = value as? String ?: continue
                return runCatching { ExpenseCategory.valueOf(catName) }.getOrNull()
            }
        }
        return null
    }

    private fun normalizeMerchantKey(merchant: String): String {
        return merchant.lowercase()
            .replace("自动入账", "")
            .replace("支付宝消费", "")
            .replace("微信支付消费", "")
            .replace("云闪付消费", "")
            .trim()
    }

    fun onPaymentCaptured(parsed: ParsedPayment) {
        scope.launch {
            handleParsedPayment(parsed)
        }
    }

    suspend fun handleParsedPayment(parsed: ParsedPayment) = mutex.withLock {
        val now = System.currentTimeMillis()
        val learnedCat = lookupLearnedCategory(parsed.merchant)
        val finalCategory = ExpenseCategory.inferFromMerchant(
            merchant = parsed.merchant,
            rawText = parsed.rawSnippet,
            learnedCategory = learnedCat,
            appFallback = parsed.appFallbackCategory
        )

        // 从 Room 数据库查询过去 5 分钟内所有同金额的自动记账记录（即使进程重启也不丢防重状态）
        val recentSameAmountBills = repository.findRecentSameAmountBills(
            amountCents = parsed.amountCents,
            sinceTimestamp = now - 5 * 60_000L
        )

        val matchedExisting = recentSameAmountBills.firstOrNull { prev ->
            val deltaMs = abs(now - prev.timestamp)
            when {
                // 1) 3 分钟（180秒）内同金额：无论是同软件二次通知（如支付宝扣款通知+燃气缴费成功回执），
                //    还是跨软件银行卡动账回声（如支付宝付款触发云闪付银联卡动账通知），只要不是两家完全不同且明确的实体店，一律防重合并！
                deltaMs <= 180_000L -> !areClearlyTwoDifferentShops(prev, parsed.merchant, finalCategory)

                // 2) 3~5 分钟内同支付渠道 + 同金额：若其中一方是宽泛名称或同属生活缴费等类别，合并防重
                prev.channel == parsed.channel && deltaMs <= 300_000L ->
                    !areClearlyTwoDifferentShops(prev, parsed.merchant, finalCategory)

                else -> false
            }
        }

        if (matchedExisting != null) {
            val isCrossEngine = matchedExisting.detectSource != parsed.source
            val mergedRecord = repository.mergeDuplicateCapture(
                billId = matchedExisting.id,
                newMerchant = parsed.merchant,
                newCategory = finalCategory,
                markDualMerged = isCrossEngine || matchedExisting.detectSource == DetectSource.DUAL_MERGED
            )
            val nextDedup = _dedupCount.value + 1
            _dedupCount.value = nextDedup
            statsPrefs.edit().putInt("dedup_total_count", nextDedup).apply()

            val currentEvent = _activeIslandEvent.value
            if (currentEvent != null && currentEvent.billId == matchedExisting.id && mergedRecord != null) {
                _activeIslandEvent.value = currentEvent.copy(
                    merchant = mergedRecord.merchant,
                    category = mergedRecord.category,
                    detectSource = mergedRecord.detectSource,
                    isDualMergedUpgrade = true
                )
            }
            return@withLock
        }

        val defaultSceneIndex = finalCategory.defaultSceneIndex
        val record = BillRecord(
            amountCents = parsed.amountCents,
            merchant = parsed.merchant,
            category = finalCategory,
            channel = parsed.channel,
            detectSource = parsed.source,
            sceneArtIndex = defaultSceneIndex,
            timestamp = now
        )
        val insertedId = repository.insert(record)

        val popupEvent = IslandPopupEvent(
            billId = insertedId,
            amountCents = parsed.amountCents,
            merchant = parsed.merchant,
            category = finalCategory,
            channel = parsed.channel,
            detectSource = parsed.source,
            sceneArtIndex = defaultSceneIndex,
            triggerTimestamp = now
        )
        _activeIslandEvent.value = popupEvent

        if (Settings.canDrawOverlays(appContext)) {
            DynamicIslandOverlayService.showPopup(appContext, popupEvent)
        }
    }

    /**
     * 判断两笔同金额账单是否属于「短时间内在两家完全不同商户的真实独立消费」
     * 例如：先在「瑞幸咖啡」买 ¥10 咖啡，2分钟后在「全家便利店」买 ¥10 面包 -> 允许分开记两笔；
     * 而「支付宝消费 ¥10」+「生活缴费·燃气费 ¥10」或「中燃公司 ¥10」+「燃气费缴费成功 ¥10」 -> 判定为同一笔防重！
     */
    private fun areClearlyTwoDifferentShops(
        prev: BillRecord,
        newMerchant: String,
        newCategory: ExpenseCategory
    ): Boolean {
        val genericWords = listOf("自动入账", "支付宝消费", "微信支付消费", "云闪付消费", "生活缴费", "交易提醒", "动账")
        if (genericWords.any { prev.merchant.contains(it) || newMerchant.contains(it) }) {
            return false
        }
        val a = prev.merchant.trim()
        val b = newMerchant.trim()
        if (a.equals(b, ignoreCase = true) || a.contains(b) || b.contains(a)) {
            return false
        }
        // 同属生活缴费（如「XX天然气公司」与「燃气费」）视为同一笔缴费的不同通知表述
        if (prev.category == ExpenseCategory.UTILITIES || newCategory == ExpenseCategory.UTILITIES) {
            return false
        }
        // 60 秒以内的同金额默认防重优先（真人极少在 60 秒内完成两次不同商户的同金额扫码支付）
        if (abs(System.currentTimeMillis() - prev.timestamp) <= 60_000L) {
            return false
        }
        return prev.category != ExpenseCategory.OTHER &&
            newCategory != ExpenseCategory.OTHER &&
            prev.category != newCategory
    }

    fun updateActiveIslandBill(
        billId: Long,
        category: ExpenseCategory,
        photoUri: String? = null,
        sceneArtIndex: Int? = null,
        note: String? = null
    ) {
        scope.launch {
            repository.getById(billId)?.let { existing ->
                rememberMerchantCategory(existing.merchant, category)
            }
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
