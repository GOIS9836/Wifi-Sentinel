package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "anti_fraud_incidents")
data class AntiFraudIncidentEntity(
    @PrimaryKey val incidentKey: String,
    val surface: String, // "WEB" or "MOBILE"
    val targetLabel: String, // POTRAZ-sanitized domain/URL or app package
    val category: String,
    val verdict: String,
    val riskScore: Int,
    val indicatorsSummary: String,
    val pseudonymHash: String,
    val isBlocked: Boolean = true,
    val isAcknowledged: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface AntiFraudDao {
    @Query("SELECT * FROM anti_fraud_incidents ORDER BY timestamp DESC")
    fun getAllIncidents(): Flow<List<AntiFraudIncidentEntity>>

    @Query("SELECT * FROM anti_fraud_incidents ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentIncidentsList(limit: Int = 50): List<AntiFraudIncidentEntity>

    @Query("SELECT * FROM anti_fraud_incidents WHERE incidentKey = :key LIMIT 1")
    suspend fun getIncidentByKey(key: String): AntiFraudIncidentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIncident(incident: AntiFraudIncidentEntity)

    @Query("UPDATE anti_fraud_incidents SET isAcknowledged = 1 WHERE incidentKey = :key")
    suspend fun acknowledgeIncident(key: String)

    @Query("UPDATE anti_fraud_incidents SET isBlocked = :blocked WHERE incidentKey = :key")
    suspend fun setBlocked(key: String, blocked: Boolean)

    @Query("DELETE FROM anti_fraud_incidents")
    suspend fun clearAll()
}
