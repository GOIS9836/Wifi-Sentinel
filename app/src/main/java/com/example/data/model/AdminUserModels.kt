package com.example.data.model

enum class AdminPermission(val label: String) {
    MANAGE_USERS("Manage Users & Roles"),
    MANAGE_POLICIES("Configure Governance Policies"),
    QUARANTINE_NODES("Quarantine / Isolate Nodes"),
    WHITELIST_DEVICES("Whitelist Known Devices"),
    OVERRIDE_GATEWAY_LOCK("Override Gateway Lockdown"),
    RUN_DEEP_SCANS("Execute Deep Network Scans"),
    EXPORT_AUDIT_REPORTS("Export Audit & POTRAZ Reports"),
    VIEW_TELEMETRY("View Network & Threat Telemetry")
}

enum class AdminRole(
    val label: String,
    val rank: Int,
    val permissions: Set<AdminPermission>
) {
    SUPER_ADMIN(
        label = "Super Admin",
        rank = 100,
        permissions = AdminPermission.entries.toSet()
    ),
    SECURITY_ADMIN(
        label = "SecOps Admin",
        rank = 80,
        permissions = setOf(
            AdminPermission.MANAGE_USERS,
            AdminPermission.MANAGE_POLICIES,
            AdminPermission.QUARANTINE_NODES,
            AdminPermission.WHITELIST_DEVICES,
            AdminPermission.RUN_DEEP_SCANS,
            AdminPermission.EXPORT_AUDIT_REPORTS,
            AdminPermission.VIEW_TELEMETRY
        )
    ),
    NETWORK_ANALYST(
        label = "Network Analyst",
        rank = 50,
        permissions = setOf(
            AdminPermission.QUARANTINE_NODES,
            AdminPermission.WHITELIST_DEVICES,
            AdminPermission.RUN_DEEP_SCANS,
            AdminPermission.VIEW_TELEMETRY
        )
    ),
    AUDITOR(
        label = "Compliance Auditor",
        rank = 30,
        permissions = setOf(
            AdminPermission.EXPORT_AUDIT_REPORTS,
            AdminPermission.VIEW_TELEMETRY
        )
    ),
    VIEWER(
        label = "Read-Only Viewer",
        rank = 10,
        permissions = setOf(
            AdminPermission.VIEW_TELEMETRY
        )
    );

    companion object {
        fun fromName(name: String): AdminRole =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: VIEWER
    }
}

enum class UserAccountStatus(val label: String) {
    ACTIVE("Active"),
    PENDING_MFA("Pending MFA"),
    SUSPENDED("Suspended"),
    LOCKED("Locked");

    companion object {
        fun fromName(name: String): UserAccountStatus =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SUSPENDED
    }
}

data class AdminPolicyState(
    val enforceZeroTrustRbac: Boolean = true,
    val requireMfaForAdmins: Boolean = true,
    val strictPotrazPiiMinimization: Boolean = true,
    val requireDualApprovalForOverrides: Boolean = true,
    val sessionTimeoutMinutes: Int = 15,
    val maxFailedAuthAttempts: Int = 3,
    val auditRetentionDays: Int = 90,
    val policyChecksumSha256: String = "",
    val updatedByUserId: String = "USR-GOIS-9836",
    val updatedAtTimestamp: Long = 0L
)

data class AdminActionResult(
    val success: Boolean,
    val stateChanged: Boolean,
    val message: String
)
