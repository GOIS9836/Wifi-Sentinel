package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.SimGuardEventEntity
import com.example.data.local.TrustedSimBaselineEntity
import com.example.data.model.BasebandInterfaceInfo
import com.example.data.model.SimGuardUiState
import com.example.data.model.SimSlotState
import com.example.data.model.SimSlotTelemetry
import com.example.service.SimGuardManager
import com.example.ui.MainViewModel
import com.example.ui.theme.AlertRedGlow
import com.example.ui.theme.CyberAmber
import com.example.ui.theme.CyberBackground
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberGreen
import com.example.ui.theme.CyberPurple
import com.example.ui.theme.CyberRed
import com.example.ui.theme.CyberSurface
import com.example.ui.theme.CyberSurfaceElevated
import com.example.ui.theme.CyberTeal
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.TimeUtils

@Composable
fun SimGuardScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.simGuardState.collectAsStateWithLifecycle()
    val baselines by viewModel.trustedSimBaselines.collectAsStateWithLifecycle()
    val events by viewModel.simGuardEvents.collectAsStateWithLifecycle()
    val actionBanner by viewModel.lastSimGuardActionResult.collectAsStateWithLifecycle()

    val phoneStateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        SimGuardManager.startBackgroundMonitoring(context)
        viewModel.refreshSimGuardAudit()
        val msg = if (granted) {
            "Phone State access granted — live SIM & 2G radio listeners active."
        } else {
            "Running in zero-permission fallback SIM & baseband telemetry mode."
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(Unit) {
        SimGuardManager.startBackgroundMonitoring(context)
        viewModel.refreshSimGuardAudit()
    }

    val statusColor = when (state.postureStatus) {
        "CRITICAL_BREACH", "LOCKDOWN" -> CyberRed
        "WARNING" -> CyberAmber
        "PAUSED" -> TextMuted
        else -> CyberGreen
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(CyberBackground)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. SIM Guard Hero Header Card
        item {
            SimGuardHeroCard(
                state = state,
                statusColor = statusColor,
                onRefresh = { viewModel.refreshSimGuardAudit() },
                onCopyComplianceJson = {
                    val json = viewModel.exportSimGuardComplianceJson()
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("SIM Guard Compliance JSON", json))
                    Toast.makeText(context, "POTRAZ Ch. 12:07 SIM Audit JSON copied", Toast.LENGTH_SHORT).show()
                }
            )
        }

        // 2. Action Feedback Banner
        item {
            AnimatedVisibility(visible = actionBanner != null) {
                actionBanner?.let { banner ->
                    val accent = if (banner.success) CyberGreen else CyberRed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.14f))
                            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = banner.message,
                            color = TextPrimary,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { viewModel.clearSimGuardActionBanner() },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("sim_guard_dismiss_banner_btn")
                        ) {
                            Text("OK", color = accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // 3. Runtime READ_PHONE_STATE Rationale Card (shown cleanly if not yet granted)
        if (!state.hasPhoneStatePermission) {
            item {
                SimPermissionRationaleCard(
                    onGrantClick = { phoneStateLauncher.launch(Manifest.permission.READ_PHONE_STATE) }
                )
            }
        }

        // 4. Controls: Shield Toggles, Baseline Lock & Safe Lockdown
        item {
            SimGuardControlsCard(
                state = state,
                baselines = baselines,
                onToggleGuard = { viewModel.toggleSimGuardEnabled(it) },
                onToggleImsiShield = { viewModel.toggleImsiCatcherShield(it) },
                onLockBaseline = { viewModel.lockCurrentSimBaseline() },
                onResetBaseline = { viewModel.resetSimBaseline() },
                onEngageLockdown = { viewModel.triggerSimSafeLockdown() },
                onReleaseLockdown = { viewModel.releaseSimSafeLockdown() }
            )
        }

        // 5. Observed SIM / eSIM Slot Telemetry
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Active SIM & Radio Telemetry (${state.simSlots.size})",
                    color = CyberCyan,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                if (state.cellularTransportActive) {
                    Text(
                        text = "CELLULAR UP • ${state.activeCellularDownstreamKbps} kbps",
                        color = CyberTeal,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (state.simSlots.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CyberSurface)
                        .border(1.dp, CyberBorder, RoundedCornerShape(12.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        text = "No active cellular SIM hardware detected (Wi-Fi only or airplane mode).",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            items(state.simSlots, key = { "${it.slotIndex}_${it.pseudonymHash}" }) { slot ->
                SimSlotTelemetryCard(slot = slot)
            }
        }

        // 6. Cellular Baseband Enclave & Harvester Malware Correlation
        item {
            CellularBasebandAndHarvesterCard(
                interfaces = state.basebandInterfaces,
                harvesterApps = state.harvesterAppPackages,
                deviceAuthorized = state.deviceAuthorizedForBaseband
            )
        }

        // 7. Diagnostic Simulation Sandbox (labeled)
        item {
            SimGuardDiagnosticsCard(
                isSimulatedActive = state.isSimulatedOverrideActive,
                onSimulateSimSwap = { viewModel.simulateSimSwapAttack() },
                onSimulate2gDowngrade = { viewModel.simulate2gImsiCatcherDowngrade() },
                onResetSimulation = { viewModel.clearSimGuardSimulation() }
            )
        }

        // 8. Persistent Room Event & Anomaly Ledger
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.sim_guard_events_title) + " (${events.size})",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                if (events.any { !it.isAcknowledged }) {
                    TextButton(
                        onClick = { viewModel.acknowledgeAllSimGuardEvents() },
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("sim_guard_ack_all_btn")
                    ) {
                        Text("Acknowledge All", color = CyberCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (events.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CyberSurface)
                        .border(1.dp, CyberBorder, RoundedCornerShape(12.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        text = stringResource(R.string.sim_guard_events_empty),
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            items(events, key = { it.id }) { event ->
                SimGuardEventRow(
                    event = event,
                    onAcknowledge = { viewModel.acknowledgeSimGuardEvent(event.id) }
                )
            }
        }
    }
}

@Composable
private fun SimGuardHeroCard(
    state: SimGuardUiState,
    statusColor: Color,
    onRefresh: () -> Unit,
    onCopyComplianceJson: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(CyberSurface, statusColor.copy(alpha = 0.14f))
                )
            )
            .border(1.dp, statusColor.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(statusColor.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SimCard,
                            contentDescription = "SIM Guard Icon",
                            tint = statusColor,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.sim_guard_title),
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.sim_guard_subtitle),
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("sim_guard_refresh_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh SIM Audit",
                        tint = CyberCyan
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPillBadge(label = state.postureStatus, color = statusColor)
                StatusPillBadge(
                    label = if (state.isBaselineLocked) "LOCKED" else "UNLOCKED",
                    color = if (state.isBaselineLocked) CyberGreen else CyberAmber
                )
                StatusPillBadge(
                    label = if (state.isBackgroundListenersActive) "LIVE BG" else "ON-DEMAND",
                    color = if (state.isBackgroundListenersActive) CyberTeal else TextMuted
                )
                StatusPillBadge(
                    label = "${state.activeAnomalyCount} ALERTS",
                    color = if (state.activeAnomalyCount > 0) CyberRed else CyberCyan
                )
            }

            Text(
                text = state.statusMessage,
                color = TextPrimary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )

            if (state.lockedBaselineHash.isNotBlank()) {
                Text(
                    text = "POTRAZ SHA-256 Token: ${state.lockedBaselineHash.take(24)}...",
                    color = CyberTeal,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            OutlinedButton(
                onClick = onCopyComplianceJson,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CyberCyan),
                modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("sim_guard_copy_json_btn")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sim_guard_copy_audit_btn), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SimPermissionRationaleCard(onGrantClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CyberAmber.copy(alpha = 0.1f))
            .border(1.dp, CyberAmber.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.sim_guard_permission_title),
            color = CyberAmber,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        )
        Text(
            text = stringResource(R.string.sim_guard_permission_desc),
            color = TextSecondary,
            fontSize = 11.5.sp,
            lineHeight = 16.sp
        )
        Button(
            onClick = onGrantClick,
            colors = ButtonDefaults.buttonColors(containerColor = CyberAmber),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("sim_guard_grant_perm_btn")
        ) {
            Text(
                text = stringResource(R.string.sim_guard_grant_permission_btn),
                color = Color.Black,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun SimGuardControlsCard(
    state: SimGuardUiState,
    baselines: List<TrustedSimBaselineEntity>,
    onToggleGuard: (Boolean) -> Unit,
    onToggleImsiShield: (Boolean) -> Unit,
    onLockBaseline: () -> Unit,
    onResetBaseline: () -> Unit,
    onEngageLockdown: () -> Unit,
    onReleaseLockdown: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CyberSurface)
            .border(1.dp, CyberBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Zero-Trust SIM & Anti-Stingray Controls",
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 13.5.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Real-Time SIM Swap Monitor", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("Detects slot changes, carrier shifts, and dual-eSIM intrusions", color = TextMuted, fontSize = 10.5.sp)
            }
            Switch(
                checked = state.isGuardEnabled,
                onCheckedChange = onToggleGuard,
                colors = SwitchDefaults.colors(checkedThumbColor = CyberCyan, checkedTrackColor = CyberCyan.copy(alpha = 0.3f)),
                modifier = Modifier.testTag("sim_guard_enabled_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("2G IMSI-Catcher Downgrade Shield", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("Alerts if radio degrades to GSM/GPRS/EDGE weak cipher", color = TextMuted, fontSize = 10.5.sp)
            }
            Switch(
                checked = state.isImsiCatcherShieldEnabled,
                onCheckedChange = onToggleImsiShield,
                colors = SwitchDefaults.colors(checkedThumbColor = CyberGreen, checkedTrackColor = CyberGreen.copy(alpha = 0.3f)),
                modifier = Modifier.testTag("sim_guard_imsi_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onLockBaseline,
                colors = ButtonDefaults.buttonColors(containerColor = CyberCyan),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("sim_guard_lock_baseline_btn")
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.sim_guard_lock_baseline_btn), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
            }

            OutlinedButton(
                onClick = onResetBaseline,
                enabled = baselines.isNotEmpty(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CyberAmber),
                modifier = Modifier.weight(0.8f).minimumInteractiveComponentSize().testTag("sim_guard_reset_baseline_btn")
            ) {
                Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.sim_guard_unlock_baseline_btn), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        Button(
            onClick = if (state.isCellularLockdownActive) onReleaseLockdown else onEngageLockdown,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isCellularLockdownActive) CyberGreen else CyberRed
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("sim_guard_lockdown_btn")
        ) {
            Icon(
                imageVector = if (state.isCellularLockdownActive) Icons.Default.CheckCircle else Icons.Default.Shield,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (state.isCellularLockdownActive) {
                    stringResource(R.string.sim_guard_release_lockdown_btn)
                } else {
                    stringResource(R.string.sim_guard_safe_lockdown_btn)
                },
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun SimSlotTelemetryCard(slot: SimSlotTelemetry) {
    val accent = when {
        slot.is2gDowngradeRisk || slot.simState == SimSlotState.TAMPER_DETECTED || slot.simState == SimSlotState.ABSENT -> CyberRed
        slot.isBaselineLocked -> CyberGreen
        else -> CyberCyan
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CyberSurfaceElevated)
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${slot.displaySlotTag} • ${slot.carrierName}",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            StatusPillBadge(label = slot.simState.label, color = accent)
        }

        Text(
            text = "MCC/MNC: ${slot.mccMnc} (${slot.countryIso}) • Radio: ${slot.radioGeneration}" +
                if (slot.isRoaming) " • ROAMING" else "",
            color = if (slot.is2gDowngradeRisk) CyberRed else TextSecondary,
            fontSize = 11.5.sp
        )

        Text(
            text = "SHA-256 Token: ${slot.pseudonymHash.take(28)}... • ${if (slot.isBaselineLocked) "BASELINE MATCH" else "UNVERIFIED"}",
            color = CyberTeal,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun CellularBasebandAndHarvesterCard(
    interfaces: List<BasebandInterfaceInfo>,
    harvesterApps: List<String>,
    deviceAuthorized: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CyberSurface)
            .border(1.dp, CyberBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.CellTower, contentDescription = "Cellular Baseband", tint = CyberPurple, modifier = Modifier.size(18.dp))
            Text(
                text = "Baseband Enclaves & Telephony Harvester Audit",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
        }

        val ifSummary = if (interfaces.isEmpty()) {
            "No active ccmni*/rmnet* cellular tunnel interfaces visible on non-root surface."
        } else {
            interfaces.joinToString(" | ") { "${it.interfaceName} (${if (it.isUp) "UP" else "DOWN"})" }
        }
        Text(text = ifSummary, color = TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)

        if (deviceAuthorized) {
            Text(
                text = "Authorized Sovereign Hardware Enclave: CUBOT KingKong 8 Baseband Allowed",
                color = CyberGreen,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (harvesterApps.isEmpty()) {
            Text(
                text = "POTRAZ Ch. 12:07 Harvester Scan: 0 unverified READ_PHONE_STATE malware threats flagged.",
                color = CyberGreen,
                fontSize = 11.sp
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(AlertRedGlow)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "⚠️ Flagged Telephony Identifier Harvesters (${harvesterApps.size}):",
                    color = CyberRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp
                )
                harvesterApps.take(5).forEach { app ->
                    Text(text = "• $app", color = TextPrimary, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun SimGuardDiagnosticsCard(
    isSimulatedActive: Boolean,
    onSimulateSimSwap: () -> Unit,
    onSimulate2gDowngrade: () -> Unit,
    onResetSimulation: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CyberSurface)
            .border(1.dp, if (isSimulatedActive) CyberAmber else CyberBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "SOC Verification & Anomaly Simulation",
            color = CyberCyan,
            fontWeight = FontWeight.Bold,
            fontSize = 12.5.sp
        )
        Text(
            text = "Test SIM swap alerts and 2G IMSI-catcher downgrade posture responses deterministically.",
            color = TextSecondary,
            fontSize = 11.sp
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSimulateSimSwap,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CyberRed),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("sim_guard_sim_swap_btn")
            ) {
                Text("Simulate SIM Swap", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onSimulate2gDowngrade,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CyberAmber),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("sim_guard_sim_2g_btn")
            ) {
                Text("Simulate 2G Stingray", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (isSimulatedActive) {
            TextButton(
                onClick = onResetSimulation,
                modifier = Modifier.align(Alignment.End).minimumInteractiveComponentSize().testTag("sim_guard_clear_sim_btn")
            ) {
                Text("Restore Live Telemetry", color = CyberGreen, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
            }
        }
    }
}

@Composable
private fun SimGuardEventRow(
    event: SimGuardEventEntity,
    onAcknowledge: () -> Unit
) {
    val color = when (event.severity) {
        "CRITICAL" -> CyberRed
        "WARNING" -> CyberAmber
        else -> CyberCyan
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CyberSurface)
            .border(1.dp, color.copy(alpha = if (event.isAcknowledged) 0.25f else 0.65f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (event.severity == "INFO") Icons.Default.Security else Icons.Default.Warning,
                    contentDescription = event.severity,
                    tint = color,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = event.title,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = TimeUtils.formatTime(event.timestamp),
                color = TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Text(text = event.description, color = TextSecondary, fontSize = 11.5.sp, lineHeight = 16.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Digest: ${event.pseudonymHash.take(16)}...",
                color = CyberTeal,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
            if (!event.isAcknowledged) {
                OutlinedButton(
                    onClick = onAcknowledge,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CyberGreen),
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("sim_guard_ack_event_${event.id}")
                ) {
                    Text("Mitigate / Ack", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Text("ACKNOWLEDGED", color = CyberGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun StatusPillBadge(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}
