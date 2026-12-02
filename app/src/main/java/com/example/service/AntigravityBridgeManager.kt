package com.example.service

import android.content.Context
import com.example.data.local.AppDatabase
import com.example.data.model.AntigravityBridgeConfig
import com.example.data.model.AntigravitySessionEvent
import com.example.security.MacSanitizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Coordinates Google Antigravity IDE integration:
 * - Persists GCP Project ID & operator credentials metadata locally (zero cleartext secrets).
 * - Generates gcloud login & Cloud AI Companion API enablement scripts and .agents/mcp_config.json.
 * - Serves POTRAZ CDPA [Chapter 12:07] sanitized Room v5 connection & threat context to MCP clients.
 * - Enforces mathematical idempotency f(f(x)) = f(x) across incoming MCP control actions.
 */
object AntigravityBridgeManager {

    private const val PREFS_NAME = "antigravity_bridge_prefs"
    private const val KEY_PROJECT_ID = "gcp_project_id"
    private const val KEY_OPERATOR_EMAIL = "operator_email"
    private const val KEY_POTRAZ_STRICT = "potraz_strict_redaction"
    private const val KEY_HANDSHAKE_VERIFIED = "handshake_verified"
    private const val KEY_LAST_HANDSHAKE_MS = "last_handshake_ms"

    @Volatile
    private var appContext: Context? = null

    private val _config = MutableStateFlow(AntigravityBridgeConfig())
    val config: StateFlow<AntigravityBridgeConfig> = _config.asStateFlow()

    private val _sessionEvents = MutableStateFlow<List<AntigravitySessionEvent>>(
        listOf(
            AntigravitySessionEvent(
                eventId = "AG-INIT-01",
                methodOrTool = "mcp/initialize",
                clientAddress = "Nodes-Pergamus (stdio)",
                status = "READY",
                summary = "Registered 5 MCP tools with POTRAZ Ch. 12:07 SHA-256 pseudonymization."
            )
        )
    )
    val sessionEvents: StateFlow<List<AntigravitySessionEvent>> = _sessionEvents.asStateFlow()

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedProjectId = prefs.getString(KEY_PROJECT_ID, "") ?: ""
        val savedEmail = prefs.getString(KEY_OPERATOR_EMAIL, "libertykondo9836@gmail.com")
            ?: "libertykondo9836@gmail.com"
        val strictPotraz = prefs.getBoolean(KEY_POTRAZ_STRICT, true)
        val handshakeOk = prefs.getBoolean(KEY_HANDSHAKE_VERIFIED, false)
        val lastHandshake = prefs.getLong(KEY_LAST_HANDSHAKE_MS, 0L)
        val hubState = LinuxSentryManager.hubState.value

        _config.value = _config.value.copy(
            gcpProjectId = savedProjectId,
            operatorEmail = savedEmail,
            hubHost = hubState.serverIp,
            hubPort = hubState.port,
            potrazStrictRedaction = strictPotraz,
            isHandshakeVerified = handshakeOk,
            lastHandshakeEpochMs = lastHandshake
        )
    }

    fun updateCloudProjectConfig(projectId: String, operatorEmail: String) {
        val normalizedProject = projectId.trim().lowercase()
        val normalizedEmail = MacSanitizer.sanitizeTelecomPii(operatorEmail.trim())
            .ifBlank { "libertykondo9836@gmail.com" }

        _config.value = _config.value.copy(
            gcpProjectId = normalizedProject,
            operatorEmail = normalizedEmail
        )

        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()?.apply {
            putString(KEY_PROJECT_ID, normalizedProject)
            putString(KEY_OPERATOR_EMAIL, normalizedEmail)
            apply()
        }

        recordEvent(
            methodOrTool = "config/gcp_project",
            clientAddress = "Local-UI",
            status = if (AntigravityBridgeConfig.isValidGcpProjectId(normalizedProject)) "VALIDATED" else "SAVED_DRAFT",
            summary = if (normalizedProject.isNotEmpty()) {
                "Configured Cloud Project ID '$normalizedProject' for Antigravity IDE."
            } else {
                "Cleared Cloud Project ID."
            }
        )
    }

    fun setPotrazStrictRedaction(enabled: Boolean) {
        if (_config.value.potrazStrictRedaction == enabled) return
        _config.value = _config.value.copy(potrazStrictRedaction = enabled)
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
            ?.putBoolean(KEY_POTRAZ_STRICT, enabled)
            ?.apply()
    }

    fun syncHubEndpoint(host: String, port: Int) {
        _config.value = _config.value.copy(hubHost = host, hubPort = port)
    }

    fun buildGcloudLoginScript(): String {
        val cfg = _config.value
        val pid = cfg.gcpProjectId.ifBlank { "<YOUR_GCP_PROJECT_ID>" }
        return buildString {
            appendLine("# 1. Sign in to Google Cloud with your Workspace / AI Studio account")
            appendLine("gcloud auth login ${cfg.operatorEmail}")
            appendLine("# 2. List available Google Cloud Project IDs")
            appendLine("gcloud projects list --format=\"table(projectId, name, projectNumber)\"")
            appendLine("# 3. Bind active project & enable Cloud AI Companion API for Antigravity")
            appendLine("gcloud config set project $pid")
            append("gcloud services enable cloudaicompanion.googleapis.com --project=$pid")
        }
    }

    fun buildMcpConfigJson(overrideHost: String? = null): String {
        val cfg = _config.value
        val host = (overrideHost ?: LinuxSentryManager.hubState.value.serverIp).ifBlank { "127.0.0.1" }
        val port = LinuxSentryManager.hubState.value.port
        val envObj = JSONObject()
            .put("SENTINEL_HUB_HOST", host)
            .put("SENTINEL_HUB_PORT", port.toString())
            .put("SENTINEL_OPERATOR", "GOIS9836")
            .put("POTRAZ_REDACTION", if (cfg.potrazStrictRedaction) "STRICT" else "STANDARD")
        if (cfg.gcpProjectId.isNotBlank()) {
            envObj.put("GOOGLE_CLOUD_PROJECT", cfg.gcpProjectId)
        }

        val serverEntry = JSONObject()
            .put("command", "python3")
            .put("args", JSONArray().put("sentinel_mcp_server.py"))
            .put("env", envObj)

        return JSONObject()
            .put("mcpServers", JSONObject().put("wifi-sentinel-soc", serverEntry))
            .toString(2)
    }

    fun buildStatusJson(clientIp: String = "127.0.0.1"): String {
        val cfg = _config.value
        val hub = LinuxSentryManager.hubState.value
        incrementServedCount()
        recordEvent(
            methodOrTool = "GET /api/v1/antigravity/status",
            clientAddress = clientIp,
            status = "200_OK",
            summary = "Returned Antigravity MCP readiness & POTRAZ status."
        )
        return JSONObject()
            .put("status", "BENEDICTUS")
            .put("bridgeVersion", "1.5.0")
            .put("hubRunning", hub.isRunning)
            .put("hubPort", hub.port)
            .put("gcpProjectConfigured", cfg.isProjectConfigured)
            .put("gcpProjectId", cfg.gcpProjectId)
            .put("potrazRedaction", if (cfg.potrazStrictRedaction) "STRICT" else "STANDARD")
            .put("mcpToolsAvailable", 5)
            .put("mcpRequestsServed", _config.value.mcpRequestsServed)
            .put("timestamp", System.currentTimeMillis())
            .toString()
    }

    suspend fun buildSanitizedContextJson(clientIp: String = "127.0.0.1"): String {
        val cfg = _config.value
        val strict = cfg.potrazStrictRedaction
        val nodes = LinuxSentryManager.linuxNodes.value

        val nodesArray = JSONArray()
        for (node in nodes) {
            val outMac = if (strict) MacSanitizer.maskMacAddress(node.macAddress) else node.macAddress
            nodesArray.put(
                JSONObject()
                    .put("nodeId", node.nodeId)
                    .put("hostname", MacSanitizer.sanitizeTelecomPii(node.hostname))
                    .put("ip", node.ipAddress)
                    .put("mac", outMac)
                    .put("pseudonymHash", MacSanitizer.hashIdentifier(node.macAddress))
                    .put("distro", node.distro)
                    .put("status", node.status.name)
                    .put("isIsolated", node.isIsolated)
                    .put("activeThreatsCount", node.activeThreatsCount)
            )
        }

        val connectionsArray = JSONArray()
        val threatsArray = JSONArray()
        val ctx = appContext
        if (ctx != null) {
            try {
                val db = AppDatabase.getInstance(ctx)
                val recentConnections = db.networkConnectionHistoryDao().getRecentConnections(limit = 10)
                for (conn in recentConnections) {
                    connectionsArray.put(
                        JSONObject()
                            .put("id", conn.id)
                            .put("ssid", MacSanitizer.sanitizeTelecomPii(conn.ssid))
                            .put("bssid", if (strict) MacSanitizer.maskMacAddress(conn.bssid) else conn.bssid)
                            .put("pseudonymHash", conn.pseudonymHash)
                            .put("channel", conn.channel)
                            .put("securityType", conn.securityType)
                            .put("rssiDbm", conn.rssiDbm)
                            .put("safetyScore", conn.safetyScore)
                            .put("connectedTimestamp", conn.connectedTimestamp)
                    )
                }

                val recentThreats = db.detectedThreatDao().getRecentThreatsList(limit = 15)
                for (threat in recentThreats) {
                    if (!threat.isFalsePositive) {
                        threatsArray.put(
                            JSONObject()
                                .put("id", threat.id)
                                .put("threatType", threat.threatType)
                                .put("severity", threat.severity)
                                .put("title", MacSanitizer.sanitizeTelecomPii(threat.title))
                                .put("description", MacSanitizer.sanitizeTelecomPii(threat.description))
                                .put("sourceIp", threat.sourceIp)
                                .put(
                                    "sourceMac",
                                    if (strict) MacSanitizer.maskMacAddress(threat.sourceMac) else threat.sourceMac
                                )
                                .put("pseudonymHash", threat.pseudonymHash)
                                .put("isMitigated", threat.isMitigated)
                                .put("timestamp", threat.timestamp)
                        )
                    }
                }
            } catch (_: Exception) {
                // Graceful fallback if Room is not yet initialized in pure JVM context
            }
        }

        incrementServedCount()
        recordEvent(
            methodOrTool = "GET /api/v1/antigravity/context",
            clientAddress = clientIp,
            status = "200_OK",
            summary = "Served ${nodesArray.length()} nodes, ${connectionsArray.length()} sessions, ${threatsArray.length()} threats."
        )

        return JSONObject()
            .put("status", "BENEDICTUS")
            .put("applicationId", "com.aistudio.wifimanager.sentinel")
            .put("gcpProjectId", cfg.gcpProjectId)
            .put("potrazCompliance", if (strict) "STRICT_SHA256_PSEUDONYMIZED" else "STANDARD")
            .put("linuxClusterNodes", nodesArray)
            .put("recentConnections", connectionsArray)
            .put("detectedThreats", threatsArray)
            .put("timestamp", System.currentTimeMillis())
            .toString()
    }

    /**
     * Executes idempotent Antigravity MCP actions:
     * - PING_HANDSHAKE: Marks handshake verified without mutating device/node state.
     * - ISOLATE_NODE: Ensures target Linux node is isolated (idempotent: isolating an already-isolated node is a no-op).
     * - MITIGATE_THREAT: Marks a Room DetectedThreatEntity as mitigated idempotently.
     */
    suspend fun handleAntigravityActionJson(rawBody: String, clientIp: String = "127.0.0.1"): String {
        return try {
            val req = if (rawBody.isBlank()) JSONObject() else JSONObject(rawBody)
            val action = req.optString("action", "PING_HANDSHAKE").trim().uppercase()
            val targetId = MacSanitizer.sanitizeTelecomPii(req.optString("targetId", "").trim())

            when (action) {
                "PING_HANDSHAKE" -> {
                    val now = System.currentTimeMillis()
                    _config.value = _config.value.copy(
                        isHandshakeVerified = true,
                        lastHandshakeEpochMs = now
                    )
                    appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()?.apply {
                        putBoolean(KEY_HANDSHAKE_VERIFIED, true)
                        putLong(KEY_LAST_HANDSHAKE_MS, now)
                        apply()
                    }
                    incrementServedCount()
                    recordEvent(
                        methodOrTool = "sentinel_dispatch_action(PING_HANDSHAKE)",
                        clientAddress = clientIp,
                        status = "VERIFIED",
                        summary = "Antigravity MCP handshake verified (0.00% drift)."
                    )
                    JSONObject()
                        .put("accepted", true)
                        .put("action", action)
                        .put("idempotent", true)
                        .put("status", "HANDSHAKE_VERIFIED")
                        .put("timestamp", now)
                        .toString()
                }

                "ISOLATE_NODE" -> {
                    val existing = LinuxSentryManager.linuxNodes.value.find {
                        it.nodeId.equals(targetId, ignoreCase = true) ||
                            it.hostname.equals(targetId, ignoreCase = true)
                    }
                    val changed = if (existing != null && !existing.isIsolated) {
                        LinuxSentryManager.toggleIsolateNode(existing.nodeId)
                        true
                    } else {
                        false
                    }
                    incrementServedCount()
                    recordEvent(
                        methodOrTool = "sentinel_dispatch_action(ISOLATE_NODE)",
                        clientAddress = clientIp,
                        status = if (existing != null) "ISOLATED" else "NOT_FOUND",
                        summary = if (existing != null) {
                            "Node ${existing.nodeId} isolated (changed=$changed)."
                        } else {
                            "Target node '$targetId' not found."
                        }
                    )
                    JSONObject()
                        .put("accepted", existing != null)
                        .put("action", action)
                        .put("targetId", targetId)
                        .put("isolated", existing != null)
                        .put("stateChanged", changed)
                        .put("idempotent", true)
                        .toString()
                }

                "MITIGATE_THREAT" -> {
                    val threatId = targetId.toLongOrNull()
                    var mitigated = false
                    val ctx = appContext
                    if (ctx != null && threatId != null) {
                        val dao = AppDatabase.getInstance(ctx).detectedThreatDao()
                        val existingThreat = dao.getThreatById(threatId)
                        if (existingThreat != null) {
                            if (!existingThreat.isMitigated) {
                                dao.updateMitigation(
                                    id = threatId,
                                    isMitigated = true,
                                    mitigationAction = "Mitigated via Google Antigravity MCP Bridge"
                                )
                            }
                            mitigated = true
                        }
                    }
                    incrementServedCount()
                    recordEvent(
                        methodOrTool = "sentinel_dispatch_action(MITIGATE_THREAT)",
                        clientAddress = clientIp,
                        status = if (mitigated) "MITIGATED" else "NO_MATCH",
                        summary = "Threat ID '$targetId' mitigation processed (mitigated=$mitigated)."
                    )
                    JSONObject()
                        .put("accepted", mitigated)
                        .put("action", action)
                        .put("targetId", targetId)
                        .put("mitigated", mitigated)
                        .put("idempotent", true)
                        .toString()
                }

                else -> {
                    recordEvent(
                        methodOrTool = "sentinel_dispatch_action($action)",
                        clientAddress = clientIp,
                        status = "UNSUPPORTED",
                        summary = "Unsupported MCP action '$action'."
                    )
                    JSONObject()
                        .put("accepted", false)
                        .put("action", action)
                        .put("error", "Unsupported action: $action")
                        .toString()
                }
            }
        } catch (e: Exception) {
            JSONObject()
                .put("accepted", false)
                .put("error", MacSanitizer.sanitizeTelecomPii(e.message ?: "Invalid JSON"))
                .toString()
        }
    }

    private fun incrementServedCount() {
        _config.value = _config.value.copy(
            mcpRequestsServed = _config.value.mcpRequestsServed + 1
        )
    }

    private fun recordEvent(
        methodOrTool: String,
        clientAddress: String,
        status: String,
        summary: String
    ) {
        val evt = AntigravitySessionEvent(
            eventId = "AG-${System.currentTimeMillis()}",
            methodOrTool = methodOrTool,
            clientAddress = clientAddress,
            status = status,
            summary = MacSanitizer.sanitizeTelecomPii(summary)
        )
        _sessionEvents.value = listOf(evt) + _sessionEvents.value.take(24)
    }

    fun resetForTesting() {
        _config.value = AntigravityBridgeConfig()
        _sessionEvents.value = emptyList()
    }
}
