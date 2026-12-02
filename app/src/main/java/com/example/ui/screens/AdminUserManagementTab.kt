package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.AdminAuditLogEntity
import com.example.data.local.AdminUserEntity
import com.example.data.model.AdminActionResult
import com.example.data.model.AdminPermission
import com.example.data.model.AdminPolicyState
import com.example.data.model.AdminRole
import com.example.data.model.UserAccountStatus
import com.example.data.model.WorkspaceProfile
import com.example.ui.theme.CyberAmber
import com.example.ui.theme.CyberBackground
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberGreen
import com.example.ui.theme.CyberPurple
import com.example.ui.theme.CyberRed
import com.example.ui.theme.CyberSurface
import com.example.ui.theme.CyberSurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminUserManagementTab(
    users: List<AdminUserEntity>,
    activeUser: AdminUserEntity?,
    policy: AdminPolicyState,
    auditLogs: List<AdminAuditLogEntity>,
    workspaces: List<WorkspaceProfile>,
    lastActionResult: AdminActionResult?,
    onProvisionUser: (String, String, String, AdminRole, String, Boolean) -> Unit,
    onAssignRole: (String, AdminRole) -> Unit,
    onSetStatus: (String, UserAccountStatus) -> Unit,
    onToggleMfa: (String, Boolean) -> Unit,
    onRemoveUser: (String) -> Unit,
    onSwitchOperator: (String) -> Unit,
    onUpdatePolicy: (AdminPolicyState) -> Unit,
    onBuildExportJson: () -> String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("ALL") }
    var showProvisionDialog by remember { mutableStateOf(false) }
    var roleEditingUser by remember { mutableStateOf<AdminUserEntity?>(null) }

    val activeRole = activeUser?.let { AdminRole.fromName(it.role) } ?: AdminRole.VIEWER
    val canManageUsers = !policy.enforceZeroTrustRbac || AdminPermission.MANAGE_USERS in activeRole.permissions
    val canManagePolicies = !policy.enforceZeroTrustRbac || AdminPermission.MANAGE_POLICIES in activeRole.permissions

    val filteredUsers = remember(users, searchQuery, selectedFilter) {
        users.filter { user ->
            val matchesFilter = when (selectedFilter) {
                "SUPER_ADMIN" -> user.role == AdminRole.SUPER_ADMIN.name
                "SECURITY_ADMIN" -> user.role == AdminRole.SECURITY_ADMIN.name
                "ANALYST" -> user.role == AdminRole.NETWORK_ANALYST.name
                "AUDITOR" -> user.role == AdminRole.AUDITOR.name || user.role == AdminRole.VIEWER.name
                "SUSPENDED" -> user.status != UserAccountStatus.ACTIVE.name
                else -> true
            }
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isBlank() ||
                user.displayName.lowercase().contains(q) ||
                user.operatorCode.lowercase().contains(q) ||
                user.assignedWorkspaceId.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(CyberBackground)
            .testTag("admin_user_management_tab"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Hero Header Card & Active Session Operator
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                CyberCyan.copy(alpha = 0.16f),
                                CyberPurple.copy(alpha = 0.18f),
                                CyberSurface
                            )
                        )
                    )
                    .border(1.dp, CyberCyan.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = Icons.Default.AdminPanelSettings,
                                contentDescription = stringResource(R.string.admin_tab_title),
                                tint = CyberCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.admin_tab_title),
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = stringResource(R.string.admin_tab_subtitle),
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        AdminStatusPill(
                            label = if (policy.enforceZeroTrustRbac) "RBAC LOCK" else "OPEN",
                            color = if (policy.enforceZeroTrustRbac) CyberGreen else CyberAmber
                        )
                    }

                    // Active session banner
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CyberSurfaceElevated)
                            .border(1.dp, CyberBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Active Operator: ${activeUser?.displayName ?: "Initializing..."}",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "Code: ${activeUser?.operatorCode ?: "--"} • Permissions: ${activeRole.permissions.size}/${AdminPermission.entries.size}",
                                color = CyberCyan,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        AdminStatusPill(label = activeRole.label.uppercase(), color = CyberPurple)
                    }

                    // Summary metrics row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AdminMetricChip(
                            label = "Operators",
                            value = "${users.size} Total",
                            accent = CyberCyan,
                            modifier = Modifier.weight(1f)
                        )
                        AdminMetricChip(
                            label = "Active",
                            value = "${users.count { it.status == UserAccountStatus.ACTIVE.name }} Online",
                            accent = CyberGreen,
                            modifier = Modifier.weight(1f)
                        )
                        AdminMetricChip(
                            label = "Audit Trail",
                            value = "${auditLogs.size} Logs",
                            accent = CyberPurple,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showProvisionDialog = true },
                            enabled = canManageUsers,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyberCyan,
                                contentColor = CyberBackground
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("btn_open_provision_user")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.admin_provision_user_btn),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val json = onBuildExportJson()
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Sentinel Admin Compliance", json))
                                Toast.makeText(context, "Copied POTRAZ-sanitized Admin JSON", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("btn_copy_admin_json")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = CyberCyan,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.admin_copy_audit_btn),
                                color = CyberCyan,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // Last Action Feedback Banner
        lastActionResult?.let { res ->
            item {
                val accent = if (res.success) CyberGreen else CyberRed
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("banner_admin_action_result"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (res.success) Icons.Default.CheckCircle else Icons.Default.Lock,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = res.message,
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 2. Search & Role Filter Bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search operators",
                            tint = CyberCyan
                        )
                    },
                    placeholder = { Text("Filter by operator name, code, or workspace...", fontSize = 11.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyberCyan,
                        unfocusedBorderColor = CyberBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_admin_user_search")
                )

                val filters = listOf(
                    "ALL" to "All (${users.size})",
                    "SUPER_ADMIN" to "Super Admin",
                    "SECURITY_ADMIN" to "SecOps",
                    "ANALYST" to "Analyst",
                    "AUDITOR" to "Auditor",
                    "SUSPENDED" to "Restricted"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    filters.forEach { (key, label) ->
                        val selected = selectedFilter == key
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) CyberCyan.copy(alpha = 0.2f) else CyberSurface)
                                .border(1.dp, if (selected) CyberCyan else CyberBorder, RoundedCornerShape(8.dp))
                                .clickable { selectedFilter = key }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("chip_admin_filter_$key")
                        ) {
                            Text(
                                text = label,
                                color = if (selected) CyberCyan else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }

        // 3. Operator Roster Title & Cards
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Badge,
                    contentDescription = null,
                    tint = CyberCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${stringResource(R.string.admin_roster_title)} (${filteredUsers.size})",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }

        items(filteredUsers, key = { it.userId }) { user ->
            AdminUserCard(
                user = user,
                isCurrentSession = activeUser?.userId == user.userId,
                canManageUsers = canManageUsers,
                onAssignRole = { roleEditingUser = user },
                onToggleStatus = {
                    val next = if (user.status == UserAccountStatus.ACTIVE.name) {
                        UserAccountStatus.SUSPENDED
                    } else {
                        UserAccountStatus.ACTIVE
                    }
                    onSetStatus(user.userId, next)
                },
                onToggleMfa = { onToggleMfa(user.userId, !user.mfaEnabled) },
                onSwitchSession = { onSwitchOperator(user.userId) },
                onRemove = { onRemoveUser(user.userId) }
            )
        }

        // 4. Governance & Access Policies Card
        item {
            AdminGovernancePolicyCard(
                policy = policy,
                canManagePolicies = canManagePolicies,
                onUpdatePolicy = onUpdatePolicy
            )
        }

        // 5. Role Permission Matrix
        item {
            RolePermissionMatrixCard()
        }

        // 6. Immutable Audit Log Header & Entries
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = CyberPurple,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${stringResource(R.string.admin_audit_log_title)} (${auditLogs.size})",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }

        if (auditLogs.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CyberSurface)
                        .border(1.dp, CyberBorder, RoundedCornerShape(10.dp))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.admin_audit_empty),
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
            }
        } else {
            items(auditLogs.take(15), key = { "${it.id}_${it.timestamp}" }) { log ->
                AdminAuditRow(log = log)
            }
        }
    }

    if (showProvisionDialog) {
        ProvisionAdminUserDialog(
            workspaces = workspaces,
            onDismiss = { showProvisionDialog = false },
            onConfirm = { name, code, email, role, wsId, mfa ->
                onProvisionUser(name, code, email, role, wsId, mfa)
                showProvisionDialog = false
            }
        )
    }

    roleEditingUser?.let { target ->
        AssignRoleDialog(
            user = target,
            onDismiss = { roleEditingUser = null },
            onSelectRole = { newRole ->
                onAssignRole(target.userId, newRole)
                roleEditingUser = null
            }
        )
    }
}

@Composable
private fun AdminUserCard(
    user: AdminUserEntity,
    isCurrentSession: Boolean,
    canManageUsers: Boolean,
    onAssignRole: () -> Unit,
    onToggleStatus: () -> Unit,
    onToggleMfa: () -> Unit,
    onSwitchSession: () -> Unit,
    onRemove: () -> Unit
) {
    val role = AdminRole.fromName(user.role)
    val status = UserAccountStatus.fromName(user.status)
    val statusColor = when (status) {
        UserAccountStatus.ACTIVE -> CyberGreen
        UserAccountStatus.PENDING_MFA -> CyberAmber
        UserAccountStatus.SUSPENDED, UserAccountStatus.LOCKED -> CyberRed
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CyberSurface)
            .border(
                1.dp,
                if (isCurrentSession) CyberCyan.copy(alpha = 0.7f) else CyberBorder,
                RoundedCornerShape(12.dp)
            )
            .padding(14.dp)
            .testTag("card_admin_user_${user.operatorCode}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = user.displayName,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isCurrentSession) {
                        Spacer(modifier = Modifier.width(6.dp))
                        AdminStatusPill(label = "YOU", color = CyberCyan)
                    }
                }
                Text(
                    text = "${user.operatorCode} • ${user.maskedEmail} • ${user.assignedWorkspaceId}",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
            AdminStatusPill(label = status.label.uppercase(), color = statusColor)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AdminStatusPill(label = role.label, color = CyberPurple)
            Text(
                text = "SHA-256: ${user.pseudonymHash.take(14)}…",
                color = TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onAssignRole,
                enabled = canManageUsers,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("btn_role_${user.operatorCode}")
            ) {
                Text("Role", color = CyberCyan, fontSize = 11.sp)
            }

            OutlinedButton(
                onClick = onToggleMfa,
                enabled = canManageUsers,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("btn_mfa_${user.operatorCode}")
            ) {
                Icon(
                    imageVector = Icons.Default.VerifiedUser,
                    contentDescription = "Toggle MFA",
                    tint = if (user.mfaEnabled) CyberGreen else CyberAmber,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (user.mfaEnabled) "MFA On" else "MFA Off",
                    color = if (user.mfaEnabled) CyberGreen else CyberAmber,
                    fontSize = 11.sp
                )
            }

            if (!isCurrentSession) {
                OutlinedButton(
                    onClick = onSwitchSession,
                    enabled = status == UserAccountStatus.ACTIVE,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("btn_switch_${user.operatorCode}")
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = "Switch active operator",
                        tint = CyberPurple,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Assume", color = CyberPurple, fontSize = 11.sp)
                }

                OutlinedButton(
                    onClick = onToggleStatus,
                    enabled = canManageUsers && !user.isSystemProtected,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("btn_status_${user.operatorCode}")
                ) {
                    Text(
                        text = if (status == UserAccountStatus.ACTIVE) "Suspend" else "Activate",
                        color = if (status == UserAccountStatus.ACTIVE) CyberAmber else CyberGreen,
                        fontSize = 11.sp
                    )
                }

                if (!user.isSystemProtected) {
                    IconButton(
                        onClick = onRemove,
                        enabled = canManageUsers,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("btn_remove_${user.operatorCode}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove operator",
                            tint = CyberRed,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminGovernancePolicyCard(
    policy: AdminPolicyState,
    canManagePolicies: Boolean,
    onUpdatePolicy: (AdminPolicyState) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CyberSurface)
            .border(1.dp, CyberBorder, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Policy,
                    contentDescription = null,
                    tint = CyberGreen,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.admin_policy_section_title),
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
            AdminStatusPill(
                label = if (canManagePolicies) "EDITABLE" else "READ-ONLY",
                color = if (canManagePolicies) CyberGreen else CyberAmber
            )
        }

        PolicyToggleRow(
            label = "Enforce Zero-Trust RBAC Guardrails",
            checked = policy.enforceZeroTrustRbac,
            enabled = canManagePolicies,
            tag = "switch_policy_rbac",
            onCheckedChange = { onUpdatePolicy(policy.copy(enforceZeroTrustRbac = it)) }
        )
        PolicyToggleRow(
            label = "Require MFA for Super Admin & SecOps",
            checked = policy.requireMfaForAdmins,
            enabled = canManagePolicies,
            tag = "switch_policy_mfa",
            onCheckedChange = { onUpdatePolicy(policy.copy(requireMfaForAdmins = it)) }
        )
        PolicyToggleRow(
            label = "POTRAZ Ch. 12:07 Strict PII Minimization",
            checked = policy.strictPotrazPiiMinimization,
            enabled = canManagePolicies,
            tag = "switch_policy_potraz",
            onCheckedChange = { onUpdatePolicy(policy.copy(strictPotrazPiiMinimization = it)) }
        )
        PolicyToggleRow(
            label = "Dual-Approval for Quarantine Overrides",
            checked = policy.requireDualApprovalForOverrides,
            enabled = canManagePolicies,
            tag = "switch_policy_dual_approval",
            onCheckedChange = { onUpdatePolicy(policy.copy(requireDualApprovalForOverrides = it)) }
        )

        Text(
            text = "Session Timeout (Idle Lock):",
            color = TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(5, 15, 30, 60).forEach { mins ->
                val selected = policy.sessionTimeoutMinutes == mins
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) CyberCyan.copy(alpha = 0.2f) else CyberSurfaceElevated)
                        .border(1.dp, if (selected) CyberCyan else CyberBorder, RoundedCornerShape(8.dp))
                        .clickable(enabled = canManagePolicies) {
                            onUpdatePolicy(policy.copy(sessionTimeoutMinutes = mins))
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("btn_timeout_${mins}m")
                ) {
                    Text(
                        text = "${mins}m",
                        color = if (selected) CyberCyan else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun PolicyToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(CyberSurfaceElevated)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 11.sp,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = CyberBackground,
                checkedTrackColor = CyberGreen
            ),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag(tag)
        )
    }
}

@Composable
private fun RolePermissionMatrixCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CyberSurface)
            .border(1.dp, CyberBorder, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = CyberCyan,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.admin_rbac_matrix_title),
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
        }
        AdminRole.entries.forEach { role ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(CyberSurfaceElevated)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = role.label,
                        color = CyberCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Text(
                        text = role.permissions.joinToString(" • ") { it.label },
                        color = TextMuted,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                AdminStatusPill(
                    label = "${role.permissions.size}/${AdminPermission.entries.size}",
                    color = CyberPurple
                )
            }
        }
    }
}

@Composable
private fun AdminAuditRow(log: AdminAuditLogEntity) {
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CyberSurface)
            .border(1.dp, CyberBorder, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = log.actionType,
                color = if (log.actionType.contains("DENIED")) CyberRed else CyberCyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
            Text(
                text = timeFormat.format(Date(log.timestamp)),
                color = TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
        Text(
            text = log.summary,
            color = TextPrimary,
            fontSize = 11.sp
        )
        HorizontalDivider(color = CyberBorder.copy(alpha = 0.4f))
        Text(
            text = "Actor: ${log.actorUserId} (${log.actorRole}) • Digest: ${log.idempotentDigest.take(12)}…",
            color = TextMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp
        )
    }
}

@Composable
private fun AdminStatusPill(label: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun AdminMetricChip(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CyberSurfaceElevated)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(text = label, color = TextMuted, fontSize = 10.sp)
        Text(text = value, color = accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}
