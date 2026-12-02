package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AdminUserEntity
import com.example.data.model.AdminRole
import com.example.data.model.WorkspaceProfile
import com.example.ui.theme.CyberBackground
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberGreen
import com.example.ui.theme.CyberPurple
import com.example.ui.theme.CyberSurface
import com.example.ui.theme.CyberSurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ProvisionAdminUserDialog(
    workspaces: List<WorkspaceProfile>,
    onDismiss: () -> Unit,
    onConfirm: (
        displayName: String,
        operatorCode: String,
        email: String,
        role: AdminRole,
        workspaceId: String,
        mfaEnabled: Boolean
    ) -> Unit
) {
    var displayName by remember { mutableStateOf("") }
    var operatorCode by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf(AdminRole.NETWORK_ANALYST) }
    var selectedWorkspaceId by remember {
        mutableStateOf(workspaces.firstOrNull()?.id ?: "WS-OPIFEX-01")
    }
    var mfaEnabled by remember { mutableStateOf(true) }

    val canSubmit = displayName.isNotBlank() &&
        operatorCode.isNotBlank() &&
        email.contains("@")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberSurface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.PersonAdd,
                    contentDescription = "Add Operator",
                    tint = CyberCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Provision SOC Operator",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Contact identifiers are masked & hashed via POTRAZ Ch. 12:07 SHA-256 before persistence.",
                    color = TextMuted,
                    fontSize = 11.sp
                )

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Operator Full Name", fontSize = 11.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyberCyan,
                        unfocusedBorderColor = CyberBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_admin_display_name")
                )

                OutlinedTextField(
                    value = operatorCode,
                    onValueChange = { operatorCode = it.uppercase() },
                    label = { Text("Operator Code (e.g. OPX-SOC-510)", fontSize = 11.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyberCyan,
                        unfocusedBorderColor = CyberBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_admin_operator_code")
                )

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Operator Email (Pseudonymized)", fontSize = 11.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyberCyan,
                        unfocusedBorderColor = CyberBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_admin_email")
                )

                Text(
                    text = "Assign RBAC Role:",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AdminRole.entries.forEach { role ->
                        val isSelected = selectedRole == role
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) CyberCyan.copy(alpha = 0.22f) else CyberSurfaceElevated)
                                .border(1.dp, if (isSelected) CyberCyan else CyberBorder, RoundedCornerShape(8.dp))
                                .clickable { selectedRole = role }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                .testTag("chip_select_role_${role.name}")
                        ) {
                            Text(
                                text = role.label,
                                color = if (isSelected) CyberCyan else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                if (workspaces.isNotEmpty()) {
                    Text(
                        text = "Tenant Workspace:",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        workspaces.forEach { ws ->
                            val isSelected = selectedWorkspaceId == ws.id
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) CyberPurple.copy(alpha = 0.22f) else CyberSurfaceElevated)
                                    .border(1.dp, if (isSelected) CyberPurple else CyberBorder, RoundedCornerShape(8.dp))
                                    .clickable { selectedWorkspaceId = ws.id }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = ws.id,
                                    color = if (isSelected) CyberPurple else TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Require Hardware / TOTP MFA",
                        color = TextPrimary,
                        fontSize = 12.sp
                    )
                    Switch(
                        checked = mfaEnabled,
                        onCheckedChange = { mfaEnabled = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CyberBackground,
                            checkedTrackColor = CyberGreen
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("switch_new_user_mfa")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(displayName, operatorCode, email, selectedRole, selectedWorkspaceId, mfaEnabled)
                },
                enabled = canSubmit,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyberCyan,
                    contentColor = CyberBackground
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("btn_confirm_provision_user")
            ) {
                Text("Provision", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
fun AssignRoleDialog(
    user: AdminUserEntity,
    onDismiss: () -> Unit,
    onSelectRole: (AdminRole) -> Unit
) {
    var chosenRole by remember(user.userId) { mutableStateOf(AdminRole.fromName(user.role)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberSurface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.AdminPanelSettings,
                    contentDescription = "Assign Role",
                    tint = CyberPurple,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Assign Role • ${user.operatorCode}",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Select RBAC role for ${user.displayName}:",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                AdminRole.entries.forEach { role ->
                    val isSelected = chosenRole == role
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) CyberCyan.copy(alpha = 0.16f) else CyberSurfaceElevated)
                            .border(1.dp, if (isSelected) CyberCyan else CyberBorder, RoundedCornerShape(8.dp))
                            .clickable { chosenRole = role }
                            .padding(10.dp)
                            .testTag("role_option_${role.name}")
                    ) {
                        Text(
                            text = "${role.label} (${role.permissions.size} permissions)",
                            color = if (isSelected) CyberCyan else TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = role.permissions.joinToString(", ") { it.label },
                            color = TextMuted,
                            fontSize = 10.sp,
                            lineHeight = 13.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSelectRole(chosenRole) },
                colors = ButtonDefaults.buttonColors(containerColor = CyberCyan, contentColor = CyberBackground),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("btn_confirm_assign_role")
            ) {
                Text("Apply Role", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
