package com.auraledger.autobook.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.TypeConverter
import androidx.room.Update
import com.auraledger.autobook.data.model.BillRecord
import com.auraledger.autobook.data.model.DetectSource
import com.auraledger.autobook.data.model.ExpenseCategory
import com.auraledger.autobook.data.model.PayChannel
import kotlinx.coroutines.flow.Flow

class Converters {
    @TypeConverter
    fun fromChannel(value: PayChannel): String = value.name

    @TypeConverter
    fun toChannel(value: String): PayChannel =
        runCatching { PayChannel.valueOf(value) }.getOrDefault(PayChannel.MANUAL)

    @TypeConverter
    fun fromCategory(value: ExpenseCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): ExpenseCategory =
        runCatching { ExpenseCategory.valueOf(value) }.getOrDefault(ExpenseCategory.OTHER)

    @TypeConverter
    fun fromSource(value: DetectSource): String = value.name

    @TypeConverter
    fun toSource(value: String): DetectSource =
        runCatching { DetectSource.valueOf(value) }.getOrDefault(DetectSource.MANUAL)
}

@Dao
interface BillDao {
    @Query("SELECT * FROM bill_records ORDER BY timestamp DESC")
    fun observeAllBills(): Flow<List<BillRecord>>

    @Query("SELECT COUNT(*) FROM bill_records")
    suspend fun count(): Int

    @Query("SELECT * FROM bill_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BillRecord?

    /**
     * 数据库级持久化防重复查询：查找指定时间窗口内金额完全相同的自动入账记录
     * （即使后台服务被系统重启，或生活缴费 2 分钟后二次推送到账通知，或银行卡跨渠道通知，也能精准拦截！）
     */
    @Query(
        "SELECT * FROM bill_records " +
            "WHERE amountCents = :amountCents AND timestamp >= :sinceTimestamp AND detectSource != 'MANUAL' " +
            "ORDER BY timestamp DESC"
    )
    suspend fun findRecentSameAmountBills(amountCents: Long, sinceTimestamp: Long): List<BillRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: BillRecord): Long

    @Update
    suspend fun update(record: BillRecord)

    @Delete
    suspend fun delete(record: BillRecord)
}
