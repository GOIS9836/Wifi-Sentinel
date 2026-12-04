package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TrustedSimBaselineDao {
    @Query("SELECT * FROM trusted_sim_baselines ORDER BY slotIndex ASC")
    fun observeAllBaselines(): Flow<List<TrustedSimBaselineEntity>>

    @Query("SELECT * FROM trusted_sim_baselines ORDER BY slotIndex ASC")
    suspend fun getAllBaselinesList(): List<TrustedSimBaselineEntity>

    @Query("SELECT * FROM trusted_sim_baselines WHERE slotKey = :slotKey LIMIT 1")
    suspend fun getBaselineByKey(slotKey: String): TrustedSimBaselineEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBaseline(baseline: TrustedSimBaselineEntity)

    @Query("DELETE FROM trusted_sim_baselines WHERE slotKey = :slotKey")
    suspend fun deleteBaseline(slotKey: String): Int

    @Query("DELETE FROM trusted_sim_baselines")
    suspend fun clearAll()
}

@Dao
interface SimGuardEventDao {
    @Query("SELECT * FROM sim_guard_events ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecentEvents(limit: Int = 50): Flow<List<SimGuardEventEntity>>

    @Query("SELECT * FROM sim_guard_events ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentEventsList(limit: Int = 50): List<SimGuardEventEntity>

    @Query("SELECT * FROM sim_guard_events WHERE id = :id LIMIT 1")
    suspend fun getEventById(id: Long): SimGuardEventEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: SimGuardEventEntity): Long

    @Query("UPDATE sim_guard_events SET isAcknowledged = 1 WHERE id = :id")
    suspend fun acknowledgeEvent(id: Long): Int

    @Query("UPDATE sim_guard_events SET isAcknowledged = 1, isMitigated = 1 WHERE id = :id")
    suspend fun mitigateEvent(id: Long): Int

    @Query("UPDATE sim_guard_events SET isAcknowledged = 1 WHERE isAcknowledged = 0")
    suspend fun acknowledgeAll(): Int

    @Query("DELETE FROM sim_guard_events")
    suspend fun clearAll()
}
