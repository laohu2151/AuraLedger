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

    suspend fun upgradeToDualMerged(billId: Long, richerMerchant: String?) {
        val existing = dao.getById(billId) ?: return
        val finalMerchant = if (!richerMerchant.isNullOrBlank() &&
            (existing.merchant.contains("收款") || existing.merchant.length < richerMerchant.length)
        ) {
            richerMerchant
        } else {
            existing.merchant
        }
        dao.update(
            existing.copy(
                merchant = finalMerchant,
                detectSource = DetectSource.DUAL_MERGED
            )
        )
    }

    /**
     * 首次安装写入几张自带艺术光影封面的示例账单，开箱即可体验画廊与流体动效
     */
    suspend fun seedSampleBillsIfEmpty() {
        if (dao.count() > 0) return
        val now = System.currentTimeMillis()
        val samples = listOf(
            BillRecord(
                amountCents = 3200,
                merchant = "Manner Coffee · 桂花燕麦拿铁",
                category = ExpenseCategory.COFFEE,
                channel = PayChannel.ALIPAY,
                detectSource = DetectSource.DUAL_MERGED,
                sceneArtIndex = 1,
                note = "阳光窗边的冰拿铁",
                timestamp = now - 45 * 60 * 1000L
            ),
            BillRecord(
                amountCents = 6850,
                merchant = "盒马鲜生 · 草莓牛油果沙拉",
                category = ExpenseCategory.GROCERY,
                channel = PayChannel.WECHAT,
                detectSource = DetectSource.NOTIFICATION,
                sceneArtIndex = 4,
                note = "周末健康晚餐食材",
                timestamp = now - 4 * 3600 * 1000L
            ),
            BillRecord(
                amountCents = 400,
                merchant = "城市地铁乘车码 · 二维码过闸",
                category = ExpenseCategory.TRANSPORT,
                channel = PayChannel.UNIONPAY,
                detectSource = DetectSource.ACCESSIBILITY,
                sceneArtIndex = 3,
                note = "云闪付乘车立减",
                timestamp = now - 9 * 3600 * 1000L
            ),
            BillRecord(
                amountCents = 12800,
                merchant = "炙景台 · 炭火和牛寿喜烧",
                category = ExpenseCategory.DINING,
                channel = PayChannel.WECHAT,
                detectSource = DetectSource.DUAL_MERGED,
                sceneArtIndex = 0,
                note = "和朋友聚餐纪念照",
                timestamp = now - 26 * 3600 * 1000L
            )
        )
        samples.forEach { dao.insert(it) }
    }
}
