package com.auraledger.autobook.data.local

import com.auraledger.autobook.data.model.BillRecord
import com.auraledger.autobook.data.model.DetectSource
import com.auraledger.autobook.data.model.ExpenseCategory
import com.auraledger.autobook.data.model.PayChannel
import kotlinx.coroutines.flow.Flow

class BillRepository(private val dao: BillDao) {

    val allBills: Flow<List<BillRecord>> = dao.observeAllBills()

    suspend fun insert(record: BillRecord): Long = dao.insert(record)

    suspend fun update(record: BillRecord) = dao.update(record)

    suspend fun delete(record: BillRecord) = dao.delete(record)

    suspend fun getById(id: Long): BillRecord? = dao.getById(id)

    suspend fun findRecentSameAmountBills(amountCents: Long, sinceTimestamp: Long): List<BillRecord> =
        dao.findRecentSameAmountBills(amountCents, sinceTimestamp)

    suspend fun updateCategoryAndPhoto(
        billId: Long,
        category: ExpenseCategory,
        photoUri: String? = null,
        sceneArtIndex: Int? = null,
        note: String? = null
    ) {
        val existing = dao.getById(billId) ?: return
        dao.update(
            existing.copy(
                category = category,
                photoUri = photoUri ?: existing.photoUri,
                sceneArtIndex = sceneArtIndex ?: existing.sceneArtIndex,
                note = note ?: existing.note
            )
        )
    }

    /**
     * 智能防重融合升级：择优保留更具体的商户名和更精准的消费分类（例如把「支付宝自动入账」升级为「燃气费 · 生活缴费」）
     */
    suspend fun mergeDuplicateCapture(
        billId: Long,
        newMerchant: String?,
        newCategory: ExpenseCategory,
        markDualMerged: Boolean
    ): BillRecord? {
        val existing = dao.getById(billId) ?: return null
        val isExistingGeneric = isGenericMerchant(existing.merchant)
        val isNewGeneric = newMerchant.isNullOrBlank() || isGenericMerchant(newMerchant)

        val chosenMerchant = when {
            !isNewGeneric && isExistingGeneric -> newMerchant!!
            !isNewGeneric && !isExistingGeneric && newMerchant!!.length > existing.merchant.length -> newMerchant
            else -> existing.merchant
        }

        val chosenCategory = if (existing.category == ExpenseCategory.OTHER && newCategory != ExpenseCategory.OTHER) {
            newCategory
        } else {
            existing.category
        }

        val chosenArt = if (existing.category == ExpenseCategory.OTHER && chosenCategory != ExpenseCategory.OTHER) {
            chosenCategory.defaultSceneIndex
        } else {
            existing.sceneArtIndex
        }

        val updated = existing.copy(
            merchant = chosenMerchant,
            category = chosenCategory,
            sceneArtIndex = chosenArt,
            detectSource = if (markDualMerged) DetectSource.DUAL_MERGED else existing.detectSource
        )
        dao.update(updated)
        return updated
    }

    private fun isGenericMerchant(name: String): Boolean {
        val genericHints = listOf("自动入账", "支付宝消费", "微信支付消费", "云闪付消费", "交易提醒", "动账通知")
        return genericHints.any { name.contains(it) } || name.length <= 2
    }

    /**
     * 首次安装写入几张自带艺术光影封面的示例账单
     */
    suspend fun seedSampleBillsIfEmpty() {
        if (dao.count() > 0) return
        val now = System.currentTimeMillis()
        val samples = listOf(
            BillRecord(
                amountCents = 1000,
                merchant = "生活缴费 · 燃气费",
                category = ExpenseCategory.UTILITIES,
                channel = PayChannel.ALIPAY,
                detectSource = DetectSource.DUAL_MERGED,
                sceneArtIndex = 3,
                note = "自动识别水电燃气",
                timestamp = now - 25 * 60 * 1000L
            ),
            BillRecord(
                amountCents = 3990,
                merchant = "抖音商城 · 居家日用百货",
                category = ExpenseCategory.DOUYIN,
                channel = PayChannel.ALIPAY,
                detectSource = DetectSource.NOTIFICATION,
                sceneArtIndex = 2,
                note = "抖音直播间下单",
                timestamp = now - 2 * 3600 * 1000L
            ),
            BillRecord(
                amountCents = 2850,
                merchant = "霸王茶姬 · 伯牙绝弦",
                category = ExpenseCategory.COFFEE,
                channel = PayChannel.WECHAT,
                detectSource = DetectSource.DUAL_MERGED,
                sceneArtIndex = 1,
                note = "下午茶时光",
                timestamp = now - 6 * 3600 * 1000L
            ),
            BillRecord(
                amountCents = 400,
                merchant = "城市地铁乘车码 · 过闸扣费",
                category = ExpenseCategory.TRANSPORT,
                channel = PayChannel.UNIONPAY,
                detectSource = DetectSource.ACCESSIBILITY,
                sceneArtIndex = 3,
                note = "云闪付乘车立减",
                timestamp = now - 20 * 3600 * 1000L
            )
        )
        samples.forEach { dao.insert(it) }
    }
}
