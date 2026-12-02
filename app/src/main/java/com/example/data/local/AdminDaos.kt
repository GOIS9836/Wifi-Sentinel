package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AdminUserDao {
    @Query("SELECT * FROM admin_users ORDER BY isSystemProtected DESC, role ASC, displayName ASC")
    fun getAllUsers(): Flow<List<AdminUserEntity>>

    @Query("SELECT * FROM admin_users ORDER BY isSystemProtected DESC, role ASC, displayName ASC")
    suspend fun getAllUsersList(): List<AdminUserEntity>

    @Query("SELECT * FROM admin_users WHERE userId = :userId LIMIT 1")
    suspend fun getUserById(userId: String): AdminUserEntity?

    @Query("SELECT * FROM admin_users WHERE operatorCode = :operatorCode LIMIT 1")
    suspend fun getUserByOperatorCode(operatorCode: String): AdminUserEntity?

    @Query("SELECT * FROM admin_users WHERE pseudonymHash = :hash LIMIT 1")
    suspend fun getUserByPseudonymHash(hash: String): AdminUserEntity?

    @Query("SELECT COUNT(*) FROM admin_users WHERE role = 'SUPER_ADMIN' AND status = 'ACTIVE'")
    suspend fun countActiveSuperAdmins(): Int

    @Query("SELECT COUNT(*) FROM admin_users")
    suspend fun countUsers(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(user: AdminUserEntity)

    @Update
    suspend fun update(user: AdminUserEntity)

    @Query("DELETE FROM admin_users WHERE userId = :userId")
    suspend fun deleteById(userId: String): Int

    @Query("DELETE FROM admin_users")
    suspend fun clearAll()
}

@Dao
interface AdminPolicyDao {
    @Query("SELECT * FROM admin_policies WHERE policyId = 'GLOBAL_POLICY' LIMIT 1")
    fun observeGlobalPolicy(): Flow<AdminPolicyEntity?>

    @Query("SELECT * FROM admin_policies WHERE policyId = 'GLOBAL_POLICY' LIMIT 1")
    suspend fun getGlobalPolicy(): AdminPolicyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPolicy(policy: AdminPolicyEntity)
}

@Dao
interface AdminAuditLogDao {
    @Query("SELECT * FROM admin_audit_logs ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 50): Flow<List<AdminAuditLogEntity>>

    @Query("SELECT * FROM admin_audit_logs ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentLogsList(limit: Int = 50): List<AdminAuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: AdminAuditLogEntity): Long

    @Query("DELETE FROM admin_audit_logs WHERE timestamp < :cutoffTimestamp")
    suspend fun pruneOlderThan(cutoffTimestamp: Long): Int

    @Query("DELETE FROM admin_audit_logs")
    suspend fun clearAll()
}
