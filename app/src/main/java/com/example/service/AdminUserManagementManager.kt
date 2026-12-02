package com.example.service

import android.content.Context
import com.example.data.local.AdminAuditLogEntity
import com.example.data.local.AdminPolicyEntity
import com.example.data.local.AdminUserEntity
import com.example.data.local.AppDatabase
import com.example.data.model.AdminActionResult
import com.example.data.model.AdminPermission
import com.example.data.model.AdminPolicyState
import com.example.data.model.AdminRole
import com.example.data.model.UserAccountStatus
import com.example.security.MacSanitizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Coordinates Administration & User Management across WiFi Sentinel:
 * - Room v6 persistence for RBAC users, global governance policies, and immutable audit logs
 * - POTRAZ CDPA [Chapter 12:07] data minimization (masked emails + SHA-256 pseudonym hashes)
 * - Mathematical idempotency f(f(x)) = f(x) with zero-drift protection
 * - Last active Super Admin guardrail to prevent lockouts
 */
object AdminUserManagementManager {

    private const val PREFS_NAME = "sentinel_admin_prefs"
    private const val KEY_ACTIVE_OPERATOR_ID = "active_operator_id"
    private const val DEFAULT_OWNER_ID = "USR-GOIS-9836"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var overrideDatabase: AppDatabase? = null

    @Volatile
    private var isSeeded = false

    private val _users = MutableStateFlow<List<AdminUserEntity>>(emptyList())
    val users: StateFlow<List<AdminUserEntity>> = _users.asStateFlow()

    private val _activeUser = MutableStateFlow<AdminUserEntity?>(null)
    val activeUser: StateFlow<AdminUserEntity?> = _activeUser.asStateFlow()

    private val _policy = MutableStateFlow(AdminPolicyState())
    val policy: StateFlow<AdminPolicyState> = _policy.asStateFlow()

    private val _auditLogs = MutableStateFlow<List<AdminAuditLogEntity>>(emptyList())
    val auditLogs: StateFlow<List<AdminAuditLogEntity>> = _auditLogs.asStateFlow()

    fun init(context: Context, customDatabase: AppDatabase? = null) {
        val ctx = context.applicationContext
        appContext = ctx
        if (customDatabase != null) {
            overrideDatabase = customDatabase
        }
        if (isSeeded && overrideDatabase == null && _users.value.isNotEmpty()) {
            return
        }
        scope.launch {
            ensureInitializedSync(ctx)
        }
    }

    suspend fun ensureInitializedSync(context: Context? = appContext) {
        val db = resolveDb(context) ?: return
        val existingUsers = db.adminUserDao().getAllUsersList()
        if (existingUsers.isEmpty()) {
            val now = System.currentTimeMillis()
            val seeds = listOf(
                buildSeedUser(
                    userId = DEFAULT_OWNER_ID,
                    operatorCode = "GOIS9836",
                    displayName = "Liberty Tendai Kondo",
                    rawEmail = "libertykondo9836@gmail.com",
                    role = AdminRole.SUPER_ADMIN,
                    status = UserAccountStatus.ACTIVE,
                    workspaceId = "WS-OPIFEX-01",
                    mfaEnabled = true,
                    protectedAccount = true,
                    now = now
                ),
                buildSeedUser(
                    userId = "USR-OPX-208",
                    operatorCode = "OPX-SEC-208",
                    displayName = "Elena Rostova",
                    rawEmail = "elena.rostova@opifex.io",
                    role = AdminRole.SECURITY_ADMIN,
                    status = UserAccountStatus.ACTIVE,
                    workspaceId = "WS-OPIFEX-01",
                    mfaEnabled = true,
                    protectedAccount = false,
                    now = now - 3600_000L
                ),
                buildSeedUser(
                    userId = "USR-OPX-312",
                    operatorCode = "OPX-NET-312",
                    displayName = "Alex Chen",
                    rawEmail = "alex.chen@secops.global",
                    role = AdminRole.NETWORK_ANALYST,
                    status = UserAccountStatus.ACTIVE,
                    workspaceId = "WS-PERGAMUS-DISTRIB",
                    mfaEnabled = true,
                    protectedAccount = false,
                    now = now - 7200_000L
                ),
                buildSeedUser(
                    userId = "USR-OPX-405",
                    operatorCode = "OPX-AUD-405",
                    displayName = "Marcus Vance",
                    rawEmail = "marcus.vance@opifex.io",
                    role = AdminRole.AUDITOR,
                    status = UserAccountStatus.ACTIVE,
                    workspaceId = "WS-ZERO-TRUST-03",
                    mfaEnabled = true,
                    protectedAccount = false,
                    now = now - 10800_000L
                )
            )
            seeds.forEach { db.adminUserDao().insertOrUpdate(it) }
        }

        if (db.adminPolicyDao().getGlobalPolicy() == null) {
            val defaultPolicy = AdminPolicyState()
            val checksum = computePolicyChecksum(defaultPolicy)
            db.adminPolicyDao().upsertPolicy(defaultPolicy.copy(policyChecksumSha256 = checksum).toEntity())
        }

        if (db.adminAuditLogDao().getRecentLogsList(1).isEmpty()) {
            db.adminAuditLogDao().insert(
                AdminAuditLogEntity(
                    actionType = "SYSTEM_RBAC_INIT",
                    actorUserId = DEFAULT_OWNER_ID,
                    actorRole = AdminRole.SUPER_ADMIN.name,
                    targetIdentifier = "GLOBAL_POLICY",
                    summary = "Initialized Zero-Trust RBAC roster & POTRAZ Ch. 12:07 governance policy.",
                    idempotentDigest = MacSanitizer.hashIdentifier("SYSTEM_RBAC_INIT:$DEFAULT_OWNER_ID")
                )
            )
        }

        isSeeded = true
        refreshStateFromDb(db)
    }

    suspend fun refreshStateFromDb(db: AppDatabase? = resolveDb(appContext)) {
        db ?: return
        val allUsers = db.adminUserDao().getAllUsersList()
        _users.value = allUsers

        val savedId = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.getString(KEY_ACTIVE_OPERATOR_ID, DEFAULT_OWNER_ID) ?: DEFAULT_OWNER_ID
        val resolvedActive = allUsers.firstOrNull {
            it.userId == savedId && it.status == UserAccountStatus.ACTIVE.name
        } ?: allUsers.firstOrNull {
            it.role == AdminRole.SUPER_ADMIN.name && it.status == UserAccountStatus.ACTIVE.name
        } ?: allUsers.firstOrNull()
        _activeUser.value = resolvedActive

        db.adminPolicyDao().getGlobalPolicy()?.let { entity ->
            _policy.value = entity.toState()
        }
        _auditLogs.value = db.adminAuditLogDao().getRecentLogsList(50)
    }

    fun hasPermission(permission: AdminPermission): Boolean {
        val current = _activeUser.value ?: return false
        if (current.status != UserAccountStatus.ACTIVE.name) return false
        val currentPolicy = _policy.value
        val role = AdminRole.fromName(current.role)
        if (!currentPolicy.enforceZeroTrustRbac) {
            return true
        }
        if (currentPolicy.requireMfaForAdmins &&
            (role == AdminRole.SUPER_ADMIN || role == AdminRole.SECURITY_ADMIN) &&
            !current.mfaEnabled
        ) {
            return false
        }
        return permission in role.permissions
    }

    suspend fun createOrUpdateUser(
        displayName: String,
        operatorCode: String,
        rawEmail: String,
        role: AdminRole,
        workspaceId: String,
        mfaEnabled: Boolean
    ): AdminActionResult {
        val db = resolveDb(appContext)
            ?: return AdminActionResult(false, false, "Admin database unavailable.")
        ensureInitializedSync(appContext)

        if (!hasPermission(AdminPermission.MANAGE_USERS)) {
            logBlockedAction(db, "RBAC_DENIED", operatorCode, "Blocked user provisioning: insufficient RBAC privileges.")
            return AdminActionResult(false, false, "Access denied: MANAGE_USERS permission required.")
        }

        val cleanName = MacSanitizer.sanitizeTelecomPii(displayName.trim())
        val cleanCode = MacSanitizer.sanitizeTelecomPii(operatorCode.trim().uppercase().replace(" ", "-"))
        val cleanEmail = MacSanitizer.sanitizeTelecomPii(rawEmail.trim().lowercase())

        if (cleanName.isBlank() || cleanCode.isBlank() || cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            return AdminActionResult(false, false, "Valid operator name, code, and email are required.")
        }

        val masked = maskEmail(cleanEmail)
        val pseudonym = MacSanitizer.hashIdentifier(cleanEmail)
        val existing = db.adminUserDao().getUserByOperatorCode(cleanCode)
            ?: db.adminUserDao().getUserByPseudonymHash(pseudonym)

        val status = if (_policy.value.requireMfaForAdmins &&
            (role == AdminRole.SUPER_ADMIN || role == AdminRole.SECURITY_ADMIN) && !mfaEnabled
        ) {
            UserAccountStatus.PENDING_MFA
        } else {
            UserAccountStatus.ACTIVE
        }

        if (existing != null) {
            val isSame = existing.displayName == cleanName &&
                existing.maskedEmail == masked &&
                existing.role == role.name &&
                existing.assignedWorkspaceId == workspaceId &&
                existing.mfaEnabled == mfaEnabled &&
                existing.status == status.name
            if (isSame) {
                return AdminActionResult(true, false, "Operator $cleanCode already matches desired state (0.00% drift).")
            }
            if (existing.role == AdminRole.SUPER_ADMIN.name &&
                role != AdminRole.SUPER_ADMIN &&
                db.adminUserDao().countActiveSuperAdmins() <= 1
            ) {
                return AdminActionResult(false, false, "Cannot demote the last active Super Admin.")
            }

            val updated = existing.copy(
                displayName = cleanName,
                maskedEmail = masked,
                pseudonymHash = pseudonym,
                role = role.name,
                status = status.name,
                assignedWorkspaceId = workspaceId,
                mfaEnabled = mfaEnabled,
                updatedAtTimestamp = System.currentTimeMillis()
            )
            db.adminUserDao().insertOrUpdate(updated)
            recordAudit(db, "USER_UPDATED", existing.userId, "Updated $cleanCode role=${role.name} ws=$workspaceId.")
            refreshStateFromDb(db)
            return AdminActionResult(true, true, "Updated operator $cleanCode (${role.label}).")
        }

        val userId = "USR-${cleanCode.take(16)}"
        val now = System.currentTimeMillis()
        val entity = AdminUserEntity(
            userId = userId,
            operatorCode = cleanCode,
            displayName = cleanName,
            maskedEmail = masked,
            pseudonymHash = pseudonym,
            role = role.name,
            status = status.name,
            assignedWorkspaceId = workspaceId.ifBlank { "WS-OPIFEX-01" },
            mfaEnabled = mfaEnabled,
            isSystemProtected = false,
            lastLoginTimestamp = now,
            createdAtTimestamp = now,
            updatedAtTimestamp = now
        )
        db.adminUserDao().insertOrUpdate(entity)
        recordAudit(db, "USER_CREATED", userId, "Provisioned $cleanCode (${role.label}) for $workspaceId.")
        refreshStateFromDb(db)
        return AdminActionResult(true, true, "Provisioned operator $cleanCode (${role.label}).")
    }

    suspend fun assignRole(targetUserId: String, newRole: AdminRole): AdminActionResult {
        val db = resolveDb(appContext)
            ?: return AdminActionResult(false, false, "Admin database unavailable.")
        ensureInitializedSync(appContext)

        if (!hasPermission(AdminPermission.MANAGE_USERS)) {
            logBlockedAction(db, "RBAC_DENIED", targetUserId, "Blocked role assignment to ${newRole.name}.")
            return AdminActionResult(false, false, "Access denied: MANAGE_USERS permission required.")
        }

        val target = db.adminUserDao().getUserById(targetUserId)
            ?: return AdminActionResult(false, false, "User $targetUserId not found.")

        if (target.role == newRole.name) {
            return AdminActionResult(true, false, "${target.operatorCode} already holds ${newRole.label}.")
        }

        if (target.role == AdminRole.SUPER_ADMIN.name &&
            newRole != AdminRole.SUPER_ADMIN &&
            db.adminUserDao().countActiveSuperAdmins() <= 1
        ) {
            return AdminActionResult(false, false, "Guardrail: Cannot demote the last active Super Admin.")
        }

        val nextStatus = if (_policy.value.requireMfaForAdmins &&
            (newRole == AdminRole.SUPER_ADMIN || newRole == AdminRole.SECURITY_ADMIN) &&
            !target.mfaEnabled
        ) {
            UserAccountStatus.PENDING_MFA.name
        } else {
            target.status
        }

        db.adminUserDao().insertOrUpdate(
            target.copy(
                role = newRole.name,
                status = nextStatus,
                updatedAtTimestamp = System.currentTimeMillis()
            )
        )
        recordAudit(db, "ROLE_UPDATED", targetUserId, "Changed ${target.operatorCode} role ${target.role} -> ${newRole.name}.")
        refreshStateFromDb(db)
        return AdminActionResult(true, true, "Assigned ${newRole.label} to ${target.operatorCode}.")
    }

    suspend fun setUserStatus(targetUserId: String, newStatus: UserAccountStatus): AdminActionResult {
        val db = resolveDb(appContext)
            ?: return AdminActionResult(false, false, "Admin database unavailable.")
        ensureInitializedSync(appContext)

        if (!hasPermission(AdminPermission.MANAGE_USERS)) {
            logBlockedAction(db, "RBAC_DENIED", targetUserId, "Blocked status change to ${newStatus.name}.")
            return AdminActionResult(false, false, "Access denied: MANAGE_USERS permission required.")
        }

        val target = db.adminUserDao().getUserById(targetUserId)
            ?: return AdminActionResult(false, false, "User $targetUserId not found.")

        if (target.status == newStatus.name) {
            return AdminActionResult(true, false, "${target.operatorCode} is already ${newStatus.label}.")
        }

        if (newStatus != UserAccountStatus.ACTIVE) {
            if (target.userId == _activeUser.value?.userId) {
                return AdminActionResult(false, false, "Cannot suspend or lock the currently active session operator.")
            }
            if (target.role == AdminRole.SUPER_ADMIN.name && db.adminUserDao().countActiveSuperAdmins() <= 1) {
                return AdminActionResult(false, false, "Guardrail: Cannot deactivate the last active Super Admin.")
            }
        }

        db.adminUserDao().insertOrUpdate(
            target.copy(
                status = newStatus.name,
                updatedAtTimestamp = System.currentTimeMillis()
            )
        )
        recordAudit(db, "USER_STATUS_CHANGED", targetUserId, "Set ${target.operatorCode} status -> ${newStatus.name}.")
        refreshStateFromDb(db)
        return AdminActionResult(true, true, "${target.operatorCode} marked ${newStatus.label}.")
    }

    suspend fun setUserMfa(targetUserId: String, enabled: Boolean): AdminActionResult {
        val db = resolveDb(appContext)
            ?: return AdminActionResult(false, false, "Admin database unavailable.")
        ensureInitializedSync(appContext)

        if (!hasPermission(AdminPermission.MANAGE_USERS)) {
            return AdminActionResult(false, false, "Access denied: MANAGE_USERS permission required.")
        }

        val target = db.adminUserDao().getUserById(targetUserId)
            ?: return AdminActionResult(false, false, "User $targetUserId not found.")

        if (target.mfaEnabled == enabled) {
            return AdminActionResult(true, false, "MFA for ${target.operatorCode} already ${if (enabled) "enabled" else "disabled"}.")
        }

        val nextStatus = when {
            enabled && target.status == UserAccountStatus.PENDING_MFA.name -> UserAccountStatus.ACTIVE.name
            !enabled && _policy.value.requireMfaForAdmins &&
                (target.role == AdminRole.SUPER_ADMIN.name || target.role == AdminRole.SECURITY_ADMIN.name) -> {
                if (target.role == AdminRole.SUPER_ADMIN.name && db.adminUserDao().countActiveSuperAdmins() <= 1) {
                    return AdminActionResult(false, false, "Cannot disable MFA on the last active Super Admin while MFA policy is enforced.")
                }
                UserAccountStatus.PENDING_MFA.name
            }
            else -> target.status
        }

        db.adminUserDao().insertOrUpdate(
            target.copy(
                mfaEnabled = enabled,
                status = nextStatus,
                updatedAtTimestamp = System.currentTimeMillis()
            )
        )
        recordAudit(db, "MFA_UPDATED", targetUserId, "MFA ${if (enabled) "enabled" else "revoked"} for ${target.operatorCode}.")
        refreshStateFromDb(db)
        return AdminActionResult(true, true, "MFA ${if (enabled) "enabled" else "disabled"} for ${target.operatorCode}.")
    }

    suspend fun removeUser(targetUserId: String): AdminActionResult {
        val db = resolveDb(appContext)
            ?: return AdminActionResult(false, false, "Admin database unavailable.")
        ensureInitializedSync(appContext)

        if (!hasPermission(AdminPermission.MANAGE_USERS)) {
            return AdminActionResult(false, false, "Access denied: MANAGE_USERS permission required.")
        }

        val target = db.adminUserDao().getUserById(targetUserId)
            ?: return AdminActionResult(true, false, "User $targetUserId already absent (0.00% drift).")

        if (target.isSystemProtected) {
            return AdminActionResult(false, false, "Cannot delete protected root architect account ${target.operatorCode}.")
        }
        if (target.userId == _activeUser.value?.userId) {
            return AdminActionResult(false, false, "Cannot remove the currently active operator.")
        }
        if (target.role == AdminRole.SUPER_ADMIN.name &&
            target.status == UserAccountStatus.ACTIVE.name &&
            db.adminUserDao().countActiveSuperAdmins() <= 1
        ) {
            return AdminActionResult(false, false, "Guardrail: Last active Super Admin cannot be removed.")
        }

        db.adminUserDao().deleteById(targetUserId)
        recordAudit(db, "USER_REMOVED", targetUserId, "Removed operator ${target.operatorCode} (${target.role}).")
        refreshStateFromDb(db)
        return AdminActionResult(true, true, "Removed operator ${target.operatorCode}.")
    }

    suspend fun switchActiveOperator(userId: String): AdminActionResult {
        val db = resolveDb(appContext)
            ?: return AdminActionResult(false, false, "Admin database unavailable.")
        ensureInitializedSync(appContext)

        val target = db.adminUserDao().getUserById(userId)
            ?: return AdminActionResult(false, false, "Operator $userId not found.")

        if (target.status != UserAccountStatus.ACTIVE.name) {
            return AdminActionResult(false, false, "Operator ${target.operatorCode} is ${target.status} and cannot start a session.")
        }
        if (_activeUser.value?.userId == userId) {
            return AdminActionResult(true, false, "Session already active as ${target.operatorCode}.")
        }

        val updated = target.copy(lastLoginTimestamp = System.currentTimeMillis())
        db.adminUserDao().insertOrUpdate(updated)
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
            ?.putString(KEY_ACTIVE_OPERATOR_ID, userId)
            ?.apply()
        recordAudit(db, "SESSION_SWITCHED", userId, "Active operator switched to ${target.operatorCode} (${target.role}).")
        refreshStateFromDb(db)
        return AdminActionResult(true, true, "Active session switched to ${target.displayName} (${AdminRole.fromName(target.role).label}).")
    }

    suspend fun updatePolicy(newState: AdminPolicyState): AdminActionResult {
        val db = resolveDb(appContext)
            ?: return AdminActionResult(false, false, "Admin database unavailable.")
        ensureInitializedSync(appContext)

        if (!hasPermission(AdminPermission.MANAGE_POLICIES)) {
            logBlockedAction(db, "RBAC_DENIED", "GLOBAL_POLICY", "Blocked governance policy mutation.")
            return AdminActionResult(false, false, "Access denied: MANAGE_POLICIES permission required.")
        }

        val sanitized = newState.copy(
            sessionTimeoutMinutes = newState.sessionTimeoutMinutes.coerceIn(5, 120),
            maxFailedAuthAttempts = newState.maxFailedAuthAttempts.coerceIn(1, 10),
            auditRetentionDays = newState.auditRetentionDays.coerceIn(7, 365)
        )
        val newChecksum = computePolicyChecksum(sanitized)
        val currentChecksum = computePolicyChecksum(_policy.value)
        if (newChecksum == currentChecksum) {
            return AdminActionResult(true, false, "Governance policy already synchronized (0.00% drift).")
        }

        val actorId = _activeUser.value?.userId ?: DEFAULT_OWNER_ID
        val finalized = sanitized.copy(
            policyChecksumSha256 = newChecksum,
            updatedByUserId = actorId,
            updatedAtTimestamp = System.currentTimeMillis()
        )
        db.adminPolicyDao().upsertPolicy(finalized.toEntity())
        recordAudit(
            db,
            "POLICY_UPDATED",
            "GLOBAL_POLICY",
            "Updated governance policy (RBAC=${finalized.enforceZeroTrustRbac}, MFA=${finalized.requireMfaForAdmins}, POTRAZ=${finalized.strictPotrazPiiMinimization}, Timeout=${finalized.sessionTimeoutMinutes}m)."
        )
        refreshStateFromDb(db)
        return AdminActionResult(true, true, "Governance policy saved (SHA-256 verified).")
    }

    fun buildSanitizedAdminSummaryJson(): String {
        val active = _activeUser.value
        val pol = _policy.value
        val usersArr = JSONArray()
        _users.value.forEach { user ->
            usersArr.put(
                JSONObject()
                    .put("userId", user.userId)
                    .put("operatorCode", user.operatorCode)
                    .put("displayName", MacSanitizer.sanitizeTelecomPii(user.displayName))
                    .put("maskedEmail", user.maskedEmail)
                    .put("pseudonymHash", user.pseudonymHash)
                    .put("role", user.role)
                    .put("status", user.status)
                    .put("assignedWorkspaceId", user.assignedWorkspaceId)
                    .put("mfaEnabled", user.mfaEnabled)
            )
        }
        return JSONObject()
            .put("status", "BENEDICTUS")
            .put("potrazCompliance", if (pol.strictPotrazPiiMinimization) "STRICT_CH_12_07" else "STANDARD")
            .put("activeOperatorCode", active?.operatorCode ?: "NONE")
            .put("activeRole", active?.role ?: "NONE")
            .put("totalUsers", _users.value.size)
            .put("activeUsers", _users.value.count { it.status == UserAccountStatus.ACTIVE.name })
            .put("policyChecksumSha256", pol.policyChecksumSha256)
            .put("users", usersArr)
            .put("auditLogCount", _auditLogs.value.size)
            .toString(2)
    }

    fun maskEmail(email: String): String {
        val clean = MacSanitizer.sanitizeTelecomPii(email.trim())
        val atIdx = clean.indexOf('@')
        if (atIdx <= 0) return "****"
        val local = clean.substring(0, atIdx)
        val domain = clean.substring(atIdx)
        val visible = local.take(2)
        return "$visible***$domain"
    }

    private fun computePolicyChecksum(state: AdminPolicyState): String {
        val canonical = "${state.enforceZeroTrustRbac}|${state.requireMfaForAdmins}|" +
            "${state.strictPotrazPiiMinimization}|${state.requireDualApprovalForOverrides}|" +
            "${state.sessionTimeoutMinutes}|${state.maxFailedAuthAttempts}|${state.auditRetentionDays}"
        return MacSanitizer.hashIdentifier(canonical, "AdminPolicy-V1")
    }

    private fun buildSeedUser(
        userId: String,
        operatorCode: String,
        displayName: String,
        rawEmail: String,
        role: AdminRole,
        status: UserAccountStatus,
        workspaceId: String,
        mfaEnabled: Boolean,
        protectedAccount: Boolean,
        now: Long
    ): AdminUserEntity {
        val normalizedEmail = rawEmail.trim().lowercase()
        return AdminUserEntity(
            userId = userId,
            operatorCode = operatorCode,
            displayName = displayName,
            maskedEmail = maskEmail(normalizedEmail),
            pseudonymHash = MacSanitizer.hashIdentifier(normalizedEmail),
            role = role.name,
            status = status.name,
            assignedWorkspaceId = workspaceId,
            mfaEnabled = mfaEnabled,
            isSystemProtected = protectedAccount,
            lastLoginTimestamp = now,
            createdAtTimestamp = now,
            updatedAtTimestamp = now
        )
    }

    private suspend fun recordAudit(
        db: AppDatabase,
        actionType: String,
        targetId: String,
        summary: String
    ) {
        val actor = _activeUser.value
        val actorId = actor?.userId ?: DEFAULT_OWNER_ID
        val actorRole = actor?.role ?: AdminRole.SUPER_ADMIN.name
        val cleanSummary = MacSanitizer.sanitizeTelecomPii(summary)
        db.adminAuditLogDao().insert(
            AdminAuditLogEntity(
                actionType = actionType,
                actorUserId = actorId,
                actorRole = actorRole,
                targetIdentifier = targetId,
                summary = cleanSummary,
                idempotentDigest = MacSanitizer.hashIdentifier("$actionType:$actorId:$targetId:$cleanSummary")
            )
        )
    }

    private suspend fun logBlockedAction(
        db: AppDatabase,
        actionType: String,
        targetId: String,
        summary: String
    ) {
        recordAudit(db, actionType, targetId, summary)
        _auditLogs.value = db.adminAuditLogDao().getRecentLogsList(50)
    }

    private fun resolveDb(context: Context?): AppDatabase? {
        overrideDatabase?.let { return it }
        return context?.let { AppDatabase.getInstance(it) }
    }

    private fun AdminPolicyState.toEntity(): AdminPolicyEntity = AdminPolicyEntity(
        policyId = "GLOBAL_POLICY",
        enforceZeroTrustRbac = enforceZeroTrustRbac,
        requireMfaForAdmins = requireMfaForAdmins,
        strictPotrazPiiMinimization = strictPotrazPiiMinimization,
        requireDualApprovalForOverrides = requireDualApprovalForOverrides,
        sessionTimeoutMinutes = sessionTimeoutMinutes,
        maxFailedAuthAttempts = maxFailedAuthAttempts,
        auditRetentionDays = auditRetentionDays,
        policyChecksumSha256 = policyChecksumSha256,
        updatedByUserId = updatedByUserId,
        updatedAtTimestamp = updatedAtTimestamp
    )

    private fun AdminPolicyEntity.toState(): AdminPolicyState = AdminPolicyState(
        enforceZeroTrustRbac = enforceZeroTrustRbac,
        requireMfaForAdmins = requireMfaForAdmins,
        strictPotrazPiiMinimization = strictPotrazPiiMinimization,
        requireDualApprovalForOverrides = requireDualApprovalForOverrides,
        sessionTimeoutMinutes = sessionTimeoutMinutes,
        maxFailedAuthAttempts = maxFailedAuthAttempts,
        auditRetentionDays = auditRetentionDays,
        policyChecksumSha256 = policyChecksumSha256,
        updatedByUserId = updatedByUserId,
        updatedAtTimestamp = updatedAtTimestamp
    )

    fun resetForTesting() {
        isSeeded = false
        overrideDatabase = null
        _users.value = emptyList()
        _activeUser.value = null
        _policy.value = AdminPolicyState()
        _auditLogs.value = emptyList()
    }
}
