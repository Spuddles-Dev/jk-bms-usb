package com.horse.jk_bms.data.local.dao

import androidx.room.Dao
import androidx.room.OnConflictStrategy
import androidx.room.Insert
import androidx.room.Query
import com.horse.jk_bms.data.local.entity.FaultRecordEntity

@Dao
interface FaultDao {
    @Query("SELECT MAX(id) FROM fault_record")
    suspend fun lastId(): Long?

    @Query("SELECT COUNT(*) FROM fault_record WHERE id <= :end")
    suspend fun exportCount(end: Long): Int

    @Query("SELECT * FROM fault_record WHERE id > :after AND id <= :end ORDER BY id LIMIT 256")
    suspend fun page(after: Long, end: Long): List<FaultRecordEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: FaultRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entities: List<FaultRecordEntity>): List<Long>

    @Query("SELECT * FROM fault_record ORDER BY timestamp DESC")
    suspend fun getAll(): List<FaultRecordEntity>

    @Query("DELETE FROM fault_record WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long): Int
}
