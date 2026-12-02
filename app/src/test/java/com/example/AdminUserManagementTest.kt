package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.AdminPermission
import com.example.data.model.AdminPolicyState
import com.example.data.model.AdminRole
import com.example.data.model.UserAccountStatus
import com.example.service.AdminUserManagementManager
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdminUserManagementTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        AdminUserManagementManager.resetForTesting()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        AdminUserManagementManager.init(context, db)
        AdminUserManagementManager.ensureInitializedSync(context)
    }

    @After
    fun tearDown() {
        AdminUserManagementManager.resetForTesting()
        db.close()
    }

    @Test
    fun testSeedRosterAndSuperAdminActiveByDefault() {
        val users = AdminUserManagementManager.users.value
        assertEquals(4, users.size)

        val active = AdminUserManagementManager.activeUser.value
        assertNotNull(active)
        assertEquals("GOIS9836", active?.operatorCode)
        assertEquals(AdminRole.SUPER_ADMIN.name, active?.role)
        assertTrue(AdminUserManagementManager.hasPermission(AdminPermission.MANAGE_USERS))
        assertTrue(AdminUserManagementManager.hasPermission(AdminPermission.MANAGE_POLICIES))
    }

    @Test
    fun testProvisionUserPotrazMinimizationAndIdempotency() = runBlocking {
        val first = AdminUserManagementManager.createOrUpdateUser(
            displayName = "Tinashe Moyo +263772528739",
            operatorCode = "opx sec 510",
            rawEmail = "tinashe.moyo@opifex.io",
            role = AdminRole.NETWORK_ANALYST,
            workspaceId = "WS-PERGAMUS-DISTRIB",
            mfaEnabled = true
        )
        assertTrue(first.success)
        assertTrue(first.stateChanged)

        val created = AdminUserManagementManager.users.value.firstOrNull { it.operatorCode == "OPX-SEC-510" }
        assertNotNull(created)
        assertEquals("ti***@opifex.io", created?.maskedEmail)
        assertEquals(64, created?.pseudonymHash?.length)
        assertFalse(created?.displayName?.contains("+263772528739") == true)

        // Mathematical Idempotency f(f(x)) = f(x) -> 0.00% drift
        val second = AdminUserManagementManager.createOrUpdateUser(
            displayName = "Tinashe Moyo +263772528739",
            operatorCode = "OPX-SEC-510",
            rawEmail = "tinashe.moyo@opifex.io",
            role = AdminRole.NETWORK_ANALYST,
            workspaceId = "WS-PERGAMUS-DISTRIB",
            mfaEnabled = true
        )
        assertTrue(second.success)
        assertFalse(second.stateChanged)
    }

    @Test
    fun testLastSuperAdminGuardrailPreventsLockout() = runBlocking {
        val demoteRes = AdminUserManagementManager.assignRole("USR-GOIS-9836", AdminRole.VIEWER)
        assertFalse(demoteRes.success)
        assertFalse(demoteRes.stateChanged)

        val deleteRes = AdminUserManagementManager.removeUser("USR-GOIS-9836")
        assertFalse(deleteRes.success)
        assertFalse(deleteRes.stateChanged)
    }

    @Test
    fun testRbacBlocksLowPrivilegeOperatorAndLogsDenial() = runBlocking {
        val switchRes = AdminUserManagementManager.switchActiveOperator("USR-OPX-405") // AUDITOR
        assertTrue(switchRes.success)
        assertFalse(AdminUserManagementManager.hasPermission(AdminPermission.MANAGE_USERS))
        assertFalse(AdminUserManagementManager.hasPermission(AdminPermission.MANAGE_POLICIES))
        assertTrue(AdminUserManagementManager.hasPermission(AdminPermission.EXPORT_AUDIT_REPORTS))

        val blockedCreate = AdminUserManagementManager.createOrUpdateUser(
            displayName = "Unauthorized Actor",
            operatorCode = "ROGUE-001",
            rawEmail = "rogue@example.com",
            role = AdminRole.SUPER_ADMIN,
            workspaceId = "WS-OPIFEX-01",
            mfaEnabled = true
        )
        assertFalse(blockedCreate.success)

        val blockedPolicy = AdminUserManagementManager.updatePolicy(
            AdminPolicyState(enforceZeroTrustRbac = false)
        )
        assertFalse(blockedPolicy.success)

        val logs = AdminUserManagementManager.auditLogs.value
        assertTrue(logs.any { it.actionType == "RBAC_DENIED" })
    }

    @Test
    fun testPolicyIdempotencyAndSanitizedSummaryExport() = runBlocking {
        val updatedPolicy = AdminPolicyState(
            enforceZeroTrustRbac = true,
            requireMfaForAdmins = true,
            strictPotrazPiiMinimization = true,
            requireDualApprovalForOverrides = false,
            sessionTimeoutMinutes = 30,
            maxFailedAuthAttempts = 5,
            auditRetentionDays = 180
        )

        val r1 = AdminUserManagementManager.updatePolicy(updatedPolicy)
        assertTrue(r1.success)
        assertTrue(r1.stateChanged)

        // Idempotent repeat call must not report state change
        val r2 = AdminUserManagementManager.updatePolicy(updatedPolicy)
        assertTrue(r2.success)
        assertFalse(r2.stateChanged)

        val summary = JSONObject(AdminUserManagementManager.buildSanitizedAdminSummaryJson())
        assertEquals("BENEDICTUS", summary.getString("status"))
        assertEquals("STRICT_CH_12_07", summary.getString("potrazCompliance"))
        assertEquals(4, summary.getInt("totalUsers"))
        val rawStr = summary.toString()
        assertFalse(rawStr.contains("libertykondo9836@gmail.com"))
        assertTrue(rawStr.contains("li***@gmail.com"))
    }
}
