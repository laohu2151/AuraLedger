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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: BillRecord): Long

    @Update
    suspend fun update(record: BillRecord)

    @Delete
    suspend fun delete(record: BillRecord)
}
