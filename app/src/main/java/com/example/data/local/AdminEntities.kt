package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity representing an authorized operator / user account for WiFi Sentinel.
 * Follows POTRAZ CDPA [Chapter 12:07] data minimization: stores masked display contact
 * and deterministic salted SHA-256 pseudonymHash rather than cleartext subscriber PII.
 */
@Entity(
    tableName = "admin_users",
    indices = [
        Index(value = ["operatorCode"], unique = true),
        Index(value = ["pseudonymHash"]),
        Index(value = ["role"]),
        Index(value = ["status"])
    ]
)
data class AdminUserEntity(
    @PrimaryKey
    val userId: String,
    val operatorCode: String,
    val displayName: String,
    val maskedEmail: String,
    val pseudonymHash: String,
    val role: String,
    val status: String,
    val assignedWorkspaceId: String = "WS-OPIFEX-01",
    val mfaEnabled: Boolean = true,
    val isSystemProtected: Boolean = false,
    val lastLoginTimestamp: Long = System.currentTimeMillis(),
    val createdAtTimestamp: Long = System.currentTimeMillis(),
    val updatedAtTimestamp: Long = System.currentTimeMillis()
)

/**
 * Room entity storing global Administration & Governance security policies.
 */
@Entity(tableName = "admin_policies")
data class AdminPolicyEntity(
    @PrimaryKey
    val policyId: String = "GLOBAL_POLICY",
    val enforceZeroTrustRbac: Boolean = true,
    val requireMfaForAdmins: Boolean = true,
    val strictPotrazPiiMinimization: Boolean = true,
    val requireDualApprovalForOverrides: Boolean = true,
    val sessionTimeoutMinutes: Int = 15,
    val maxFailedAuthAttempts: Int = 3,
    val auditRetentionDays: Int = 90,
    val policyChecksumSha256: String = "",
    val updatedByUserId: String = "USR-GOIS-9836",
    val updatedAtTimestamp: Long = System.currentTimeMillis()
)

/**
 * Room entity recording immutable governance, RBAC, and policy audit trail events.
 */
@Entity(
    tableName = "admin_audit_logs",
    indices = [
        Index(value = ["actionType"]),
        Index(value = ["actorUserId"]),
        Index(value = ["timestamp"])
    ]
)
data class AdminAuditLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val actionType: String,
    val actorUserId: String,
    val actorRole: String,
    val targetIdentifier: String,
    val summary: String,
    val idempotentDigest: String,
    val timestamp: Long = System.currentTimeMillis()
)
